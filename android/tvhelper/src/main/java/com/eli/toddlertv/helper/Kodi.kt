package com.eli.toddlertv.helper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Plays Plex titles in Kodi, through PlexKodiConnect, and reads and moves Kodi's playback. Kodi's
 * JSON-RPC port 9090 answers apps on the TV itself with no password (Kodi's setting "Allow remote
 * control from applications on this system"), so only the helper can use it. Unlike the Plex app,
 * Kodi starts a title by name, says where it is, and jumps when asked.
 */
internal class Kodi(private val context: Context) : Closeable {
    private val ids = AtomicInteger()
    private val plays = AtomicInteger()
    // The link being started, until it plays.
    @Volatile private var starting: String? = null

    // For KodiStart: when the screen went off, and when Kodi started or said it woke.
    @Volatile private var sleptAt = 0L
    @Volatile private var startedAt = 0L
    @Volatile private var wokeAt = 0L
    @Volatile private var closed = false
    @Volatile private var news: Socket? = null

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            sleptAt = SystemClock.elapsedRealtime()
        }
    }

    /** Listens for the TV going to sleep and for Kodi waking up. */
    fun start() {
        if (!installed) return
        context.registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        thread(name = "kodi-news", isDaemon = true) {
            while (!closed) {
                try {
                    Socket().use { socket ->
                        news = socket
                        socket.connect(InetSocketAddress("127.0.0.1", PORT), TIMEOUT_MS)
                        val input = BufferedInputStream(socket.getInputStream())
                        while (!closed) {
                            if (JSONObject(readObject(input)).optString("method") == "System.OnWake") {
                                wokeAt = SystemClock.elapsedRealtime()
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Kodi is closed, or closing.
                }
                Thread.sleep(NEWS_AGAIN_MS)
            }
        }
    }

    override fun close() {
        closed = true
        plays.incrementAndGet()
        runCatching { news?.close() }
        runCatching { context.unregisterReceiver(screenOff) }
    }

    /** Kodi, for starting [item] as part of [request]. */
    private inner class Door(private val request: Int, private val item: JSONObject?) : KodiDoor {
        override fun now() = SystemClock.elapsedRealtime()
        override fun sleep(ms: Long) = Thread.sleep(ms)
        override fun wanted() = plays.get() == request
        override fun signedIn(): Boolean? = try {
            result("XBMC.GetInfoLabels", JSONObject().put("labels", JSONArray().put(PKC_READY))).optString(PKC_READY) == "true"
        } catch (_: ConnectException) {
            null
        } catch (_: IOException) {
            false // Running, but too busy to answer.
        }
        override val sleptAt get() = this@Kodi.sleptAt
        override val startedAt get() = this@Kodi.startedAt
        override val wokeAt get() = this@Kodi.wokeAt
        override fun started() {
            this@Kodi.startedAt = now()
        }
        // While Kodi starts a video it can be too busy to answer. That is not a failure.
        override fun playing() = try { videoPlayer() != null } catch (_: IOException) { false }
        override fun busy() = shows("busydialog", "busydialognocancel") ?: true
        override fun failureShown() = shows("okdialog") ?: false
        override fun closeFailure() {
            try { call("Input.Select") } catch (_: IOException) {}
        }
        override fun open() {
            // An answer that comes late still means it was asked: KodiStart sees whether it plays.
            try { call("Player.Open", JSONObject().put("item", item)) } catch (_: IOException) {}
        }
    }

    /** Whether Kodi shows any of these dialogs; null when it does not answer. */
    private fun shows(vararg dialogs: String): Boolean? = try {
        val names = dialogs.map { "Window.IsVisible($it)" }
        val answer = result("XBMC.GetInfoBooleans", JSONObject().put("booleans", JSONArray(names)))
        names.any { answer.optBoolean(it) }
    } catch (_: IOException) {
        null
    }

    val installed: Boolean
        get() = try {
            context.packageManager.getPackageInfo(PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }

    class Playing(
        val state: String,
        val positionMs: Long,
        val durationMs: Long,
        val canSeek: Boolean,
        val title: String?,
        val subtitle: String?,
        val poster: String?
    )

    /** Kodi's video playback, or null when Kodi plays nothing. */
    fun playing(): Playing? {
        val player = videoPlayer() ?: return null
        val properties = result("Player.GetProperties", JSONObject().put("playerid", player)
            .put("properties", JSONArray(listOf("time", "totaltime", "speed", "canseek"))))
        val item = result("Player.GetItem", JSONObject().put("playerid", player)
            .put("properties", JSONArray(listOf("title", "showtitle", "season", "episode", "art"))))
            .optJSONObject("item") ?: JSONObject()
        val title = item.optString("title").ifBlank { item.optString("label") }.takeIf { it.isNotBlank() }
        val show = item.optString("showtitle").takeIf { it.isNotBlank() }
        val art = item.optJSONObject("art")
        val poster = listOf("poster", "season.poster", "tvshow.poster", "thumb")
            .firstNotNullOfOrNull { key -> art?.optString(key)?.takeIf { it.isNotBlank() } }
        return Playing(
            state = if (properties.optInt("speed") == 0) "paused" else "playing",
            positionMs = milliseconds(properties.optJSONObject("time")),
            durationMs = milliseconds(properties.optJSONObject("totaltime")),
            canSeek = properties.optBoolean("canseek"),
            title = title?.take(200),
            subtitle = show?.take(200),
            poster = poster
        )
    }

    fun seek(ms: Long): Boolean {
        val player = videoPlayer() ?: return false
        call("Player.Seek", JSONObject().put("playerid", player).put("value", JSONObject().put("time", time(ms))))
        return true
    }

    fun play(playing: Boolean): Boolean {
        val player = videoPlayer() ?: return false
        call("Player.PlayPause", JSONObject().put("playerid", player).put("play", playing))
        return true
    }

    /** The cover picture of what Kodi plays, small enough to send to the phone. */
    fun art(poster: String?): JSONObject {
        val answer = JSONObject().put("ok", true)
        val address = imageAddress(poster ?: return answer) ?: return answer
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 3_000
            connection.readTimeout = 4_000
            if (connection.responseCode != 200) return answer
            val bytes = connection.inputStream.use { readAtMost(it, MAX_ART_BYTES) } ?: return answer
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return answer
            val scale = minOf(1f, ART_WIDTH.toFloat() / bitmap.width)
            val small = if (scale < 1f) {
                Bitmap.createScaledBitmap(bitmap, ART_WIDTH, maxOf(1, (bitmap.height * scale).toInt()), true)
            } else bitmap
            val jpeg = ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG, 75, jpeg)
            return answer.put("jpeg", Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP))
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Brings Kodi to the front and plays the Plex title [link] names, from [startMs]. A show plays
     * on from the first episode not yet watched. Runs on its own: Kodi may take a while to start,
     * and PlexKodiConnect jumps to where Plex last left the title, which has to be undone.
     */
    fun playPlex(link: String, startMs: Long): Boolean {
        val match = plexLink.matchEntire(link) ?: return false
        val isShow = match.groupValues[1].isNotEmpty()
        val item = match.groupValues[2]
        if (starting == link) {
            // Tapped again while it starts: that is under way, and starting over would only take longer.
            Opener.open(context, "app:$PACKAGE")
            return true
        }
        val request = plays.incrementAndGet()
        starting = link
        thread(name = "kodi-play", isDaemon = true) {
            try {
                Opener.open(context, "app:$PACKAGE")
                ScreenWatcher.keepInFront(context, "app:$PACKAGE")
                if (!KodiStart(Door(request, null)).ready()) return@thread
                val target = (if (isShow) show(item) else title(item))
                    // PlexKodiConnect copies the library slowly, and not while something plays. A
                    // movie can be played by its Plex number anyway, the way its own menus do.
                    ?: if (isShow) null else play("$MOVIE_PLAY$item")
                if (target == null) {
                    // A show not in Kodi's library yet: the Plex app shows its page instead.
                    if (plays.get() == request) Opener.open(context, link)
                    return@thread
                }
                if (plays.get() != request) return@thread
                val episodes = target.optJSONArray("episodes")
                if (episodes != null) {
                    playOn(episodes.objects(), startMs, request)
                } else {
                    if (KodiStart(Door(request, target)).play()) {
                        started(request)
                        holdAt(startMs, request)
                    }
                }
            } catch (_: IOException) {
            } catch (_: InterruptedException) {
            } catch (_: RuntimeException) {
            } finally {
                started(request)
            }
        }
        return true
    }

    /** [request] is no longer starting: it plays, or it never will. */
    private fun started(request: Int) {
        if (plays.get() == request) starting = null
    }

    /**
     * Plays [episodes] one after another. A Kodi playlist of PlexKodiConnect addresses crashes
     * Kodi (PlexKodiConnect turns the first try down, and Kodi opens the next ones at once), so
     * start each episode when the one before ends. Stop when someone stops an episode early,
     * something else plays, or a newer request came.
     */
    private fun playOn(episodes: List<JSONObject>, startMs: Long, request: Int) {
        for ((index, episode) in episodes.withIndex()) {
            if (plays.get() != request) return
            if (!KodiStart(Door(request, episode)).play()) return
            started(request)
            holdAt(if (index == 0) startMs else 0, request)
            val title = waitForPlaying(request)?.title ?: return
            var last: Playing? = null
            while (plays.get() == request) {
                Thread.sleep(EPISODE_CHECK_MS)
                val now = try {
                    playing()
                } catch (_: IOException) {
                    return // Kodi was closed.
                }
                if (now == null) break
                if (now.title != title) return
                last = now
            }
            val ended = last != null && last.durationMs > 0 && last.durationMs - last.positionMs < END_SLACK_MS
            if (!ended) return
        }
    }

    private fun waitForPlaying(request: Int): Playing? {
        val started = SystemClock.elapsedRealtime()
        while (plays.get() == request && SystemClock.elapsedRealtime() - started < START_WAIT_MS) {
            playing()?.let { return it }
            Thread.sleep(1_000)
        }
        return null
    }

    // PlexKodiConnect's library entries are plugin addresses with the Plex item number in them.
    private fun title(item: String): JSONObject? {
        val number = Regex("[?&]plex_id=$item(&|$)")
        val movies = result("VideoLibrary.GetMovies", JSONObject().put("properties", JSONArray(listOf("file"))))
            .optJSONArray("movies")
        movies.objects().firstOrNull { number.containsMatchIn(it.optString("file")) }
            ?.let { return play(it.optString("file")) }
        val episodes = result("VideoLibrary.GetEpisodes", JSONObject().put("properties", JSONArray(listOf("file"))))
            .optJSONArray("episodes")
        return episodes.objects().firstOrNull { number.containsMatchIn(it.optString("file")) }
            ?.let { play(it.optString("file")) }
    }

    /**
     * PlexKodiConnect's play address, told not to resume: it reads resume=0 from the address
     * (playback_starter.py). Kodi's own "do not resume" never reaches it.
     */
    private fun play(file: String): JSONObject? =
        file.takeIf { it.startsWith(PLUGIN) && "mode=play" in it }?.let { JSONObject().put("file", "$it&resume=0") }

    /** The show's episodes from the first one after the last watched (or the first, if all were). */
    private fun show(item: String): JSONObject? {
        val shows = result("VideoLibrary.GetTVShows", JSONObject().put("properties", JSONArray(listOf("file"))))
            .optJSONArray("tvshows")
        val show = shows.objects().firstOrNull { it.optString("file").trimEnd('/').endsWith("/$item") } ?: return null
        val episodes = result("VideoLibrary.GetEpisodes", JSONObject().put("tvshowid", show.getInt("tvshowid"))
            .put("properties", JSONArray(listOf("season", "episode", "playcount", "file"))))
            .optJSONArray("episodes").objects()
            .sortedWith(compareBy({ if (it.optInt("season") == 0) Int.MAX_VALUE else it.optInt("season") }, { it.optInt("episode") }))
        if (episodes.isEmpty()) return null
        val lastWatched = episodes.indexOfLast { it.optInt("playcount") > 0 }
        val first = if (lastWatched in 0 until episodes.size - 1) lastWatched + 1 else 0
        val queue = JSONArray()
        episodes.drop(first).take(MAX_QUEUE).forEach { episode -> play(episode.optString("file"))?.let(queue::put) }
        return if (queue.length() > 0) JSONObject().put("episodes", queue) else null
    }

    /**
     * Keeps playback at [startMs] while it settles. PlexKodiConnect jumps to Plex's saved spot a
     * moment after playback starts, and ignores Kodi's "do not resume", so jump back after it.
     */
    private fun holdAt(startMs: Long, request: Int) {
        Thread.sleep(1_000)
        val begun = SystemClock.elapsedRealtime()
        var anchor = 0L // When playback was last at startMs.
        var steady = 0
        while (plays.get() == request && SystemClock.elapsedRealtime() - begun < HOLD_MS) {
            Thread.sleep(700)
            val now = playing()?.takeIf { it.state == "playing" } ?: continue
            val clock = SystemClock.elapsedRealtime()
            if (anchor == 0L) anchor = clock
            val expected = startMs + (clock - anchor)
            if (abs(now.positionMs - expected) > DRIFT_MS) {
                seek(startMs)
                anchor = SystemClock.elapsedRealtime()
                steady = 0
                continue
            }
            if (++steady >= STEADY_CHECKS && clock - anchor >= SETTLE_MS) return
        }
    }

    private fun videoPlayer(): Int? {
        val players = call("Player.GetActivePlayers").optJSONArray("result")
        return players.objects().firstOrNull { it.optString("type") == "video" }?.optInt("playerid")
    }

    private fun result(method: String, params: JSONObject): JSONObject =
        call(method, params).optJSONObject("result") ?: JSONObject()

    private fun call(method: String, params: JSONObject = JSONObject()): JSONObject {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", PORT), TIMEOUT_MS)
            socket.soTimeout = TIMEOUT_MS
            val id = ids.incrementAndGet()
            val request = JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params)
            socket.getOutputStream().write(request.toString().toByteArray(Charsets.UTF_8))
            val input = BufferedInputStream(socket.getInputStream())
            while (true) {
                // Kodi also sends news such as "playback started" on the same line; skip it.
                val answer = JSONObject(readObject(input))
                if (answer.optInt("id", -1) != id) continue
                answer.optJSONObject("error")?.let { throw IOException("Kodi: " + it.optString("message")) }
                return answer
            }
        }
    }

    companion object {
        const val PACKAGE = "org.xbmc.kodi"
        const val PORT = 9090
        const val TIMEOUT_MS = 3_000
        const val NEWS_AGAIN_MS = 2_000L
        const val MAX_QUEUE = 50
        const val START_WAIT_MS = 60_000L
        const val PLUGIN = "plugin://plugin.video.plexkodiconnect"
        /** Set by PlexKodiConnect once it has signed in to Plex. It stays set while the TV sleeps. */
        const val PKC_READY = "Window(10000).Property(plex_authenticated)"
        const val MOVIE_PLAY = "$PLUGIN.movies/?mode=play&plex_type=movie&plex_id="
        const val HOLD_MS = 45_000L
        const val EPISODE_CHECK_MS = 3_000L
        // Kodi stops a little before the very end, and credits may be skipped.
        const val END_SLACK_MS = 90_000L
        const val DRIFT_MS = 5_000L
        const val STEADY_CHECKS = 4
        const val SETTLE_MS = 8_000L
        const val MAX_ANSWER = 8 * 1024 * 1024
        const val MAX_ART_BYTES = 3 * 1024 * 1024
        const val ART_WIDTH = 480
        val plexLink = Regex("plex://libraries/[0-9a-f]{20,64}/unmatched/(tv/)?%2Flibrary%2Fmetadata%2F(\\d{1,10})")

        fun JSONArray?.objects(): List<JSONObject> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

        fun milliseconds(time: JSONObject?): Long = if (time == null) 0 else
            time.optLong("hours") * 3_600_000 + time.optLong("minutes") * 60_000 +
                time.optLong("seconds") * 1_000 + time.optLong("milliseconds")

        fun time(ms: Long): JSONObject = JSONObject().put("hours", ms / 3_600_000).put("minutes", ms / 60_000 % 60)
            .put("seconds", ms / 1_000 % 60).put("milliseconds", ms % 1_000)

        /**
         * Kodi names pictures image://<address, encoded>/. Plex's pictures come from its photo
         * transcoder, so ask it for a small one.
         */
        fun imageAddress(image: String): String? {
            if (!image.startsWith("image://")) return null
            val address = URLDecoder.decode(image.removePrefix("image://").removeSuffix("/"), "UTF-8")
            if (!address.startsWith("https://") && !address.startsWith("http://")) return null
            return if ("/photo/:/transcode" in address) {
                address.replace(Regex("([?&])width=\\d+"), "$1width=$ART_WIDTH")
                    .replace(Regex("([?&])height=\\d+"), "$1height=${ART_WIDTH * 3 / 2}")
            } else address
        }

        fun readAtMost(input: InputStream, limit: Int): ByteArray? {
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count == -1) return bytes.toByteArray()
                if (bytes.size() + count > limit) return null
                bytes.write(buffer, 0, count)
            }
        }

        /** One whole JSON object: Kodi's TCP answers are not split into lines. */
        fun readObject(input: InputStream): String {
            val bytes = ByteArrayOutputStream()
            var depth = 0
            var inString = false
            var escaped = false
            while (true) {
                val next = input.read()
                if (next == -1) throw IOException("Kodi closed the connection.")
                if (depth == 0 && next != '{'.code) continue
                bytes.write(next)
                if (bytes.size() > MAX_ANSWER) throw IOException("Kodi's answer is too long.")
                when {
                    escaped -> escaped = false
                    inString && next == '\\'.code -> escaped = true
                    next == '"'.code -> inString = !inString
                    inString -> {}
                    next == '{'.code -> depth++
                    next == '}'.code -> if (--depth == 0) return bytes.toString("UTF-8")
                }
            }
        }
    }
}
