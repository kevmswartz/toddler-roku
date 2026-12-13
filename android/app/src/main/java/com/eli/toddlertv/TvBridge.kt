package com.eli.toddlertv

import android.content.SharedPreferences
import android.util.Base64
import androidx.webkit.JavaScriptReplyProxy
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.security.cert.Certificate
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Turns messages from the web page into presses and links for the paired TV. */
internal class TvBridge(
    private val settings: SharedPreferences,
    private val postToUi: (Runnable) -> Unit,
    private val chooseTv: () -> Unit,
    private val pairHelper: () -> Unit
) {
    private val executor = ThreadPoolExecutor(
        1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(8)
    )
    // The TV helper has its own line, so a slow answer about playback never holds up a button.
    private val helperExecutor = ThreadPoolExecutor(
        1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(2)
    )
    // Each launch bumps this, so pressing play for an earlier Plex title stops.
    private val launches = AtomicInteger()
    // Only touched on the executor's thread.
    private var session: TvSession? = null
    private var sessionHost = ""

    fun receive(data: String?, reply: JavaScriptReplyProxy) {
        if (data == null || data.length > 1024) return
        val request = try {
            JSONObject(data)
        } catch (_: JSONException) {
            return
        }
        val id = request.opt("id") as? String ?: return
        if (id.isBlank() || id.length > 64) return

        when (request.opt("command")) {
            "pairHelper" -> {
                pairHelper()
                send(reply, id)
                return
            }
            "nowPlaying" -> return askHelper(reply, id, "now", 0)
            "seek" -> {
                val ms = milliseconds(request.opt("ms")) ?: return send(reply, id, error = "Unsupported TV command or key.")
                return askHelper(reply, id, "seek", ms)
            }
            "play", "pause" -> return askHelper(reply, id, request.getString("command"), 0)
        }
        val startMs = milliseconds(request.opt("startMs")) ?: 0L
        val link = if (request.opt("command") == "launch") request.opt("link") as? String else null
        val isPlex = link?.let(plexLink::matches) == true
        val isYouTube = link?.let(youTubeLink::matches) == true

        val action: (TvSession) -> Unit = when (request.opt("command")) {
            "chooseTv" -> {
                chooseTv()
                send(reply, id)
                return
            }
            "getStatus" -> { _ -> }
            "keypress" -> keys[request.opt("key") as? String]?.let { code -> { tv: TvSession -> tv.press(code) } }
            "launch" -> (request.opt("link") as? String)?.takeIf(::isLink)?.let { link -> { tv: TvSession -> tv.open(link) } }
            else -> null
        } ?: return send(reply, id, error = "Unsupported TV command or key.")

        val host = settings.getString(HOST_KEY, null)
        val paired = settings.getString(CERTIFICATE_KEY, null)
        if (host == null || paired == null) {
            send(reply, id, error = "Hold Parents, then tap Choose TV.")
            return
        }

        val queuedAt = System.nanoTime()
        try {
            executor.execute {
                try {
                    if (System.nanoTime() - queuedAt > TimeUnit.SECONDS.toNanos(3)) {
                        throw IOException("The TV was too slow to answer.")
                    }
                    val sentAt = System.nanoTime()
                    val tv = run(host, paired, action)
                    if (request.opt("command") == "launch") {
                        // The TV answers a link it will not open with an error, not with silence.
                        Thread.sleep(LINK_ANSWER_WAIT_MS)
                        val refused = tv.lastError?.takeIf { it.at >= sentAt }
                        if (refused != null) throw LinkRefusedException()
                    }
                    var result = status(tv, settings.getString(NAME_KEY, null) ?: host)
                    if (request.opt("command") == "launch") {
                        val launch = launches.incrementAndGet()
                        val helperCode = settings.getString(HELPER_CODE_KEY, null)
                        if (isPlex && helperCode != null) {
                            playPlexFromStart(host, paired, helperCode, launch)
                        } else if (isYouTube && helperCode != null) {
                            if (startMs > 0) result = startLater(host, startMs, result)
                            playYouTube(host, paired, helperCode, launch)
                        } else if (startMs > 0) {
                            result = startLater(host, startMs, result)
                        }
                    }
                    postToUi(Runnable { send(reply, id, result = result) })
                } catch (error: LinkRefusedException) {
                    postToUi(Runnable { send(reply, id, error = error.message) })
                } catch (error: WrongTvException) {
                    postToUi(Runnable { send(reply, id, error = error.message) })
                } catch (_: IOException) {
                    drop()
                    postToUi(Runnable { send(reply, id, error = "Could not reach the TV. Check that it is on and on this Wi-Fi.") })
                }
            }
        } catch (_: RejectedExecutionException) {
            send(reply, id, error = "The remote is busy. Try again.")
        }
    }

    /**
     * Plex opens its profile picker or the title's page, and neither plays by itself. OK plays: it
     * picks the profile on the picker, starts a new title from the beginning, and resumes a title
     * watched part way. Press it until the helper says Plex is playing. If it resumed part way,
     * Back returns to the page with Resume chosen, and Right then OK is the restart button beside
     * it. (Plex ignores seeking through its media session, so the helper cannot move it.)
     */
    private fun playPlexFromStart(host: String, paired: String, code: String, launch: Int) {
        Thread({
            try {
                val playing = pressUntilPlaying(host, paired, code, launch, PLEX_APP, PLEX_FIRST_WAIT_MS, PLEX_NEXT_WAIT_MS)
                val position = playing?.let { milliseconds(it.opt("positionMs")) } ?: return@Thread
                if (position < PLEX_RESUMED_MS) return@Thread
                if (!pressIn(host, paired, launch, PLEX_APP, BACK_KEY)) return@Thread
                Thread.sleep(PLEX_PAGE_WAIT_MS)
                if (pressIn(host, paired, launch, PLEX_APP, RIGHT_KEY)) {
                    Thread.sleep(PLEX_KEY_GAP_MS)
                    pressIn(host, paired, launch, PLEX_APP, SELECT_KEY)
                }
            } catch (_: InterruptedException) {
            } catch (_: Exception) {
                // The TV or helper stopped answering; leave the rest to the person.
            }
        }, "plex-play").apply { isDaemon = true }.start()
    }

    /**
     * YouTube opened from closed shows its account picker, with the last account chosen; OK picks
     * it and the video then plays. Opened already, it plays straight away and nothing is pressed.
     */
    private fun playYouTube(host: String, paired: String, code: String, launch: Int) {
        Thread({
            try {
                pressUntilPlaying(host, paired, code, launch, YOUTUBE_APP, YOUTUBE_FIRST_WAIT_MS, YOUTUBE_NEXT_WAIT_MS)
            } catch (_: InterruptedException) {
            } catch (_: Exception) {
            }
        }, "youtube-play").apply { isDaemon = true }.start()
    }

    /**
     * Presses OK in [app] until the helper says it is playing, at most [AUTO_PRESSES] times, and
     * never while it is loading (a press then could pause it). Returns what the helper reported.
     */
    private fun pressUntilPlaying(
        host: String, paired: String, code: String, launch: Int, app: String, firstWait: Long, nextWait: Long
    ): JSONObject? {
        for (attempt in 1..AUTO_PRESSES) {
            Thread.sleep(if (attempt == 1) firstWait else nextWait)
            val now = HelperClient.call(host, code, "now").takeIf { it.optString("app") == app }
            if (now?.optString("state") == "playing") return now
            if (now?.optString("state") == "loading") break
            if (!pressIn(host, paired, launch, app, SELECT_KEY)) return null
        }
        repeat(LOADING_CHECKS) {
            Thread.sleep(LOADING_CHECK_MS)
            if (launches.get() != launch) return null
            HelperClient.call(host, code, "now")
                .takeIf { it.optString("app") == app && it.optString("state") == "playing" }?.let { return it }
        }
        return null
    }

    /** Presses [key] on the TV only while this launch is the latest and [app] is in front. */
    private fun pressIn(host: String, paired: String, launch: Int, app: String, key: Int): Boolean {
        val press = FutureTask {
            val tv = run(host, paired) { }
            val ok = launches.get() == launch && (tv.currentApp ?: app) == app
            if (ok) tv.press(key)
            ok
        }
        executor.execute(press)
        return press.get(5, TimeUnit.SECONDS)
    }

    /** Asks the helper to move the title the TV is opening to [ms] once it plays. */
    private fun startLater(host: String, ms: Long, status: String): String {
        val code = settings.getString(HELPER_CODE_KEY, null)
        val skipped = if (code == null) {
            "Set up the TV helper to start at the saved time."
        } else try {
            HelperClient.call(host, code, "startAt", ms)
            null
        } catch (error: IOException) {
            error.message
        }
        return if (skipped == null) status else JSONObject(status).put("startSkipped", skipped).toString()
    }

    private fun askHelper(reply: JavaScriptReplyProxy, id: String, command: String, ms: Long) {
        val host = settings.getString(HOST_KEY, null)
        val code = settings.getString(HELPER_CODE_KEY, null)
        if (command == "now" && (host == null || code == null)) {
            // Not an error: the remote just has nothing to show about playback.
            send(reply, id, result = JSONObject().put("available", false).put("reason", "setup").toString())
            return
        }
        if (host == null || code == null) {
            send(reply, id, error = "Set up the TV helper: hold Parents, then tap Connect TV helper.")
            return
        }
        try {
            helperExecutor.execute {
                val (result, error) = try {
                    val answer = HelperClient.call(host, code, command, ms)
                    (if (command == "now") playing(answer) else "") to null
                } catch (failure: HelperClient.HelperException) {
                    if (command == "now") {
                        JSONObject().put("available", false).put("reason", failure.reason)
                            .put("message", failure.message).toString() to null
                    } else "" to failure.message
                } catch (_: IOException) {
                    if (command == "now") {
                        JSONObject().put("available", false).put("reason", "missing").toString() to null
                    } else "" to "Could not reach the TV helper. Check that the TV is on."
                }
                postToUi(Runnable { send(reply, id, result = result, error = error) })
            }
        } catch (_: RejectedExecutionException) {
            send(reply, id, error = "The remote is busy. Try again.")
        }
    }

    // Only the fields the page shows, checked, whatever the helper sent.
    private fun playing(answer: JSONObject): String {
        val shown = JSONObject().put("available", true)
        val state = answer.optString("state")
        shown.put("state", if (state in setOf("playing", "paused", "loading", "seeking", "stopped")) state else "none")
        answer.optString("app").takeIf { packageName.matches(it) }?.let { shown.put("app", it) }
        answer.optString("title").takeIf { it.isNotBlank() }?.let { shown.put("title", it.take(200)) }
        answer.optString("subtitle").takeIf { it.isNotBlank() }?.let { shown.put("subtitle", it.take(200)) }
        milliseconds(answer.opt("positionMs"))?.let { shown.put("positionMs", it) }
        milliseconds(answer.opt("durationMs"))?.let { shown.put("durationMs", it) }
        shown.put("canSeek", answer.optBoolean("canSeek"))
        return shown.toString()
    }

    private fun status(tv: TvSession, name: String): String {
        val status = JSONObject().put("name", name)
        tv.isOn?.let { status.put("on", it) }
        tv.currentApp?.let { status.put("app", it) }
        tv.volume?.let { status.put("volume", it.level).put("volumeMax", it.max).put("muted", it.muted) }
        return status.toString()
    }

    private fun run(host: String, paired: String, action: (TvSession) -> Unit): TvSession {
        session?.takeIf { it.alive && sessionHost == host }?.let { open ->
            try {
                action(open)
                return open
            } catch (_: IOException) {
                // The connection went stale; connect again below.
            }
        }
        drop()
        val fresh = TvSession(TvIdentity.context, host)
        if (fingerprint(fresh.serverCertificate) != paired) {
            fresh.close()
            throw WrongTvException()
        }
        session = fresh
        sessionHost = host
        // The TV sends its volume just after it accepts us. Give it a moment so status has it.
        if (fresh.volume == null) Thread.sleep(FRESH_STATUS_WAIT_MS)
        action(fresh)
        return fresh
    }

    private fun drop() {
        session?.close()
        session = null
    }

    private fun send(reply: JavaScriptReplyProxy, id: String, result: String = "", error: String? = null) {
        if (executor.isShutdown) return
        val message = JSONObject().put("id", id).put("ok", error == null)
        if (error == null) message.put("result", result) else message.put("error", error)
        reply.postMessage(message.toString())
    }

    fun close() {
        executor.shutdownNow()
        helperExecutor.shutdownNow()
        session?.close()
    }

    private class LinkRefusedException : IOException(
        "The TV would not open that link. The app may not be installed, or the link is not one it knows."
    )

    private class WrongTvException : IOException("A different TV answered. Hold Parents, then tap Choose TV.")

    companion object {
        const val HOST_KEY = "tv_host"
        const val NAME_KEY = "tv_name"
        const val CERTIFICATE_KEY = "tv_certificate"
        const val HELPER_CODE_KEY = "helper_code"
        private const val MAX_MS = 48L * 60 * 60 * 1000
        private val packageName = Regex("[A-Za-z][\\w.]{0,150}")

        /** A whole number of milliseconds from the page or the helper, up to two days. */
        fun milliseconds(value: Any?): Long? {
            val number = (value as? Number)?.toDouble() ?: return null
            if (number.isNaN() || number < 0 || number > MAX_MS || number != Math.floor(number)) return null
            return number.toLong()
        }
        private const val LINK_ANSWER_WAIT_MS = 1200L
        private const val PLEX_APP = "com.plexapp.android"
        private const val BACK_KEY = 4
        private const val RIGHT_KEY = 22
        private const val SELECT_KEY = 23
        private const val PLEX_KEY_GAP_MS = 600L
        private const val YOUTUBE_APP = "com.google.android.youtube.tv"
        private const val AUTO_PRESSES = 3
        // Measured on an onn 4K Pro: Plex's page is ready 6 to 11 seconds after a cold start.
        private const val PLEX_FIRST_WAIT_MS = 9_000L
        private const val PLEX_NEXT_WAIT_MS = 7_000L
        private const val YOUTUBE_FIRST_WAIT_MS = 6_000L
        private const val YOUTUBE_NEXT_WAIT_MS = 5_000L
        private const val LOADING_CHECKS = 4
        private const val LOADING_CHECK_MS = 2_000L
        // Further in than this means Plex resumed, so restart it from the beginning.
        private const val PLEX_RESUMED_MS = 15_000L
        private const val PLEX_PAGE_WAIT_MS = 2_500L
        private const val FRESH_STATUS_WAIT_MS = 400L

        // Android key codes.
        private val keys = mapOf(
            "Home" to 3, "Back" to 4, "Up" to 19, "Down" to 20, "Left" to 21, "Right" to 22,
            "Select" to 23, "VolumeUp" to 24, "VolumeDown" to 25, "Power" to 26, "Menu" to 82,
            "PlayPause" to 85, "Rewind" to 89, "FastForward" to 90, "VolumeMute" to 164
        )

        fun fingerprint(certificate: Certificate): String =
            Base64.encodeToString(certificate.encoded, Base64.NO_WRAP)

        // https links, YouTube's own scheme (the TV hands it straight to the YouTube app) and Plex
        // title links. Keep the Plex pattern in step with PLEX_LINK in shared/shortcuts.js.
        private val youTubeLink = Regex("vnd\\.youtube://[\\w-]{11}")
        private val plexLink = Regex(
            "plex://libraries/[0-9a-f]{20,64}/unmatched/(tv/)?%2Flibrary%2Fmetadata%2F\\d{1,10}"
        )

        fun isLink(value: String): Boolean =
            value.length <= 500 && value.none { it.isWhitespace() } &&
                (value.startsWith("https://") || youTubeLink.matches(value) || plexLink.matches(value))
    }
}
