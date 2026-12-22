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
    findTvs: () -> List<TvDiscovery.Device>,
    private val postToUi: (Runnable) -> Unit,
    private val chooseTv: () -> Unit,
    private val pairHelper: () -> Unit
) {
    private val executor = ThreadPoolExecutor(
        1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(8)
    )
    // The TV helper has its own line, so a slow answer about playback never holds up a button.
    private val helperExecutor = ThreadPoolExecutor(
        1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(4)
    )
    // Each launch bumps this, so pressing play for an earlier Plex title stops.
    private val launches = AtomicInteger()
    // Each time a person moves playback, this goes up, so a title being held at its start is let go.
    private val moves = AtomicInteger()
    private val finder = TvFinder(findTvs, { ip ->
        try {
            TvSession(TvIdentity.context, ip).use { fingerprint(it.serverCertificate) }
        } catch (_: IOException) {
            null
        }
    })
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

        // The name to choose on an app's profile picker, if the parent set one, and that app.
        val profile = (request.opt("profile") as? String)?.trim()?.takeIf { it.length <= 60 && '|' !in it }.orEmpty()
        val profileApp = (request.opt("app") as? String)?.takeIf { packageName.matches(it) && profile.isNotEmpty() }

        when (request.opt("command")) {
            "pairHelper" -> {
                pairHelper()
                send(reply, id)
                return
            }
            "nowPlaying" -> return askHelper(reply, id, "now", 0)
            "seek" -> {
                val ms = milliseconds(request.opt("ms")) ?: return send(reply, id, error = "Unsupported TV command or key.")
                moves.incrementAndGet()
                return askHelper(reply, id, "seek", ms)
            }
            "timer" -> {
                // A countdown the helper draws over the video; 0 takes it away.
                val ms = milliseconds(request.opt("ms")) ?: return send(reply, id, error = "Unsupported TV command or key.")
                return askHelper(reply, id, "timer", ms, if (request.optBoolean("pause")) "pause" else "")
            }
            "play", "pause" -> return askHelper(reply, id, request.getString("command"), 0)
            "art" -> return askHelper(reply, id, "art", 0)
            "history" -> return askHelper(reply, id, "history", 0)
            "profiles" -> return askHelper(reply, id, "profiles", 0)
            "launch" -> (request.opt("link") as? String)?.takeIf { appTarget.matches(it) }?.let { target ->
                // A shortcut to an app with no link: the helper on the TV opens it by name.
                val then = profileApp?.takeIf { target == "app:$it" }?.let { app -> "$app|$profile|" }
                return askHelper(reply, id, "open", 0, target, then)
            }
        }
        if (request.opt("command") == "keypress") {
            if (request.opt("key") in movingKeys) moves.incrementAndGet()
            // Leaving the show also ends the presses that were getting it to play.
            if (request.opt("key") in leavingKeys) launches.incrementAndGet()
        }
        val startMs = milliseconds(request.opt("startMs")) ?: 0L
        val link = if (request.opt("command") == "launch") request.opt("link") as? String else null
        val isPlex = link?.let(plexLink::matches) == true
        val isYouTube = link?.let(youTubeLink::matches) == true
        val isDisney = link?.startsWith("https://www.disneyplus.com") == true
        val isDisneyTitle = link?.let(disneyTitleLink::matches) == true

        val action: (TvSession) -> Unit = when (request.opt("command")) {
            "chooseTv" -> {
                chooseTv()
                send(reply, id)
                return
            }
            "getStatus" -> { _ -> }
            "keypress" -> keys[request.opt("key") as? String]?.let { code -> { tv: TvSession -> tv.press(code) } }
            // A sleeping TV ignores links, so wake it first.
            "launch" -> (request.opt("link") as? String)?.takeIf(::isLink)?.let { link -> { tv: TvSession -> wake(tv); tv.open(link) } }
            else -> null
        } ?: return send(reply, id, error = "Unsupported TV command or key.")

        val savedHost = settings.getString(HOST_KEY, null)
        val paired = settings.getString(CERTIFICATE_KEY, null)
        if (savedHost == null || paired == null) {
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
                    val host = reach(savedHost, paired)
                    val sentAt = System.nanoTime()
                    val helperCode = settings.getString(HELPER_CODE_KEY, null)
                    // With Kodi on the TV, the helper plays Plex titles there, from the chosen time.
                    var tv = if (isPlex && helperCode != null) run(host, paired, wake) else null
                    val inKodi = tv != null && playInKodi(host, helperCode!!, link!!, startMs)
                    if (!inKodi) tv = run(host, paired, action)
                    tv!!
                    if (request.opt("command") == "launch" && !inKodi) {
                        // The TV answers a link it will not open with an error, not with silence.
                        if (helperCode != null && link != null) keepInFront(host, helperCode, link)
                        Thread.sleep(LINK_ANSWER_WAIT_MS)
                        val refused = tv.lastError?.takeIf { it.at >= sentAt }
                        if (refused != null) throw LinkRefusedException()
                    }
                    var result = status(tv, settings.getString(NAME_KEY, null) ?: host)
                    if (request.opt("command") == "launch") {
                        val launch = launches.incrementAndGet()
                        if (inKodi) {
                            // The helper does the rest.
                        } else if (isPlex && helperCode != null) {
                            startTitle(host, paired, helperCode, launch) { plex() }
                        } else if (isYouTube && helperCode != null) {
                            if (startMs > 0) result = startLater(host, startMs, result)
                            startTitle(host, paired, helperCode, launch) { youTube() }
                        } else if (isDisney && helperCode != null) {
                            // Disney+ resumes a title where it was left, so a title with no start
                            // time is moved back to the beginning once it plays.
                            if (startMs > 0 || isDisneyTitle) result = startLater(host, startMs, result)
                            startTitle(host, paired, helperCode, launch) { disney(profile, isDisneyTitle, startMs) }
                        } else {
                            if (startMs > 0) result = startLater(host, startMs, result)
                            // Other apps: the helper's screen reader chooses the profile, if it can see it.
                            if (helperCode != null && profileApp != null && !isPlex && !isYouTube) {
                                guide(host, helperCode, "$profileApp|$profile|")
                            }
                        }
                    }
                    postToUi(Runnable { send(reply, id, result = result) })
                } catch (error: LinkRefusedException) {
                    postToUi(Runnable { send(reply, id, error = error.message) })
                } catch (error: WrongTvException) {
                    postToUi(Runnable { send(reply, id, error = error.message) })
                } catch (_: javax.net.ssl.SSLException) {
                    // The TV answered but refused this phone: it has forgotten the pairing.
                    drop()
                    postToUi(Runnable { send(reply, id, error = "The TV has forgotten this phone. Hold Parents, tap Choose TV and pair again.") })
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
     * Asks the helper to play a Plex title in Kodi (with PlexKodiConnect), which starts it by name
     * and jumps to [startMs]. False when it cannot: no Kodi on the TV, or an older helper.
     */
    private fun playInKodi(host: String, code: String, link: String, startMs: Long): Boolean = try {
        HelperClient.call(host, code, "playPlex", startMs, link)
        true
    } catch (_: IOException) {
        false
    }

    // When Power was last pressed to wake the TV. Only touched on the executor's thread.
    private var wokeAt = 0L

    /**
     * Turns the TV on if it says it is off, and waits for it to come on, since a sleeping TV ignores
     * links and the helper cannot wake it. Power only when the TV says it is off, and not again while
     * it is still waking, so this never turns a TV off or stops what is playing.
     *
     * A TV that is on may be showing its screensaver, which stays over an app opened behind it (the
     * show plays, but only its sound comes through). Wake Up ends the screensaver and does nothing
     * else: Android keeps it from apps, so it never pauses or moves what is playing.
     */
    private val wake: (TvSession) -> Unit = { tv ->
        val sinceWoken = System.nanoTime() - wokeAt
        if (tv.isOn == false && (wokeAt == 0L || sinceWoken > TimeUnit.MILLISECONDS.toNanos(WAKE_AGAIN_MS))) {
            tv.press(POWER_KEY)
            wokeAt = System.nanoTime()
            val until = wokeAt + TimeUnit.MILLISECONDS.toNanos(WAKE_WAIT_MS)
            while (tv.alive && tv.isOn != true && System.nanoTime() < until) Thread.sleep(WAKE_CHECK_MS)
            // On is reported before the home screen is ready for a link.
            Thread.sleep(WAKE_SETTLE_MS)
        } else if (tv.isOn != false) {
            tv.press(WAKE_UP_KEY)
            Thread.sleep(SCREENSAVER_WAIT_MS)
        }
    }

    /** Wakes the TV for something the helper opens. Quietly does nothing if the TV cannot be reached. */
    private fun wakeForHelper(host: String) {
        val paired = settings.getString(CERTIFICATE_KEY, null) ?: return
        try {
            val task = FutureTask { run(reach(host, paired), paired, wake) }
            executor.execute(task)
            task.get(WAKE_WAIT_MS + WAKE_SETTLE_MS + 10_000, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            // The helper may still manage; it says so if it cannot.
        }
    }

    /** Gets a title past the app's own screens on a thread of its own. See [TitleStarter]. */
    private fun startTitle(host: String, paired: String, code: String, launch: Int, action: TitleStarter.() -> Unit) {
        val starter = TitleStarter(object : StartingTv {
            override fun now() = TimeUnit.NANOSECONDS.toMillis(System.nanoTime())
            override fun sleep(ms: Long) = Thread.sleep(ms)
            override fun latest() = launches.get() == launch
            override fun moves() = moves.get()
            override fun playback() = playback(HelperClient.call(host, code, "now"))
            override fun press(app: String, key: Int) = pressIn(host, paired, launch, app, key)
            override fun guide(task: String) = guide(host, code, task)
            override fun seek(ms: Long) {
                HelperClient.call(host, code, "seek", ms)
            }
        })
        Thread({
            try {
                starter.action()
            } catch (_: InterruptedException) {
            } catch (_: Exception) {
                // The TV or helper stopped answering; leave the rest to the person.
            }
        }, "start-title").apply { isDaemon = true }.start()
    }

    private fun playback(answer: JSONObject) = Playback(
        app = answer.optString("app"),
        state = answer.optString("state"),
        positionMs = milliseconds(answer.opt("positionMs")),
        guidedApp = answer.optString("guidedApp"),
        guidedMs = answer.optLong("guidedMs", Long.MAX_VALUE)
    )

    /**
     * Tells the helper what was just opened, so it can open it again when Google TV's own profile
     * chooser comes up over it, as it does just after the TV wakes.
     */
    private fun keepInFront(host: String, code: String, link: String) {
        try {
            HelperClient.call(host, code, "opened", 0, link)
        } catch (_: IOException) {
            // An older helper, or none answering. The link is open either way.
        }
    }

    /** Asks the helper to guide the app on screen; true when its screen reader is on. */
    private fun guide(host: String, code: String, task: String): Boolean = try {
        HelperClient.call(host, code, "guide", 0, task).optBoolean("screen")
    } catch (_: IOException) {
        false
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

    /** [then]: a guide task for the helper once [command] succeeds, such as choosing a profile. */
    private fun askHelper(reply: JavaScriptReplyProxy, id: String, command: String, ms: Long, arg: String = "", then: String? = null) {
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
                // Opening an app needs the TV awake.
                if (command == "open") wakeForHelper(host)
                val (result, error) = try {
                    var at: String = host
                    val answer = try {
                        HelperClient.call(at, code, command, ms, arg)
                    } catch (error: IOException) {
                        // "now" is asked every few seconds, so leave the search to something a person did.
                        val silent = error !is HelperClient.HelperException || error.reason == "missing"
                        val paired = settings.getString(CERTIFICATE_KEY, null)
                        if (command == "now" || !silent || paired == null) throw error
                        at = moved(host, paired) ?: throw error
                        HelperClient.call(at, code, command, ms, arg)
                    }
                    then?.let { guide(at, code, it) }
                    when (command) {
                        "now" -> playing(answer)
                        "art" -> art(answer)
                        "history" -> history(answer)
                        "profiles" -> seenProfiles(answer)
                        else -> ""
                    } to null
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
        answer.optString("foreground").takeIf { packageName.matches(it) }?.let { shown.put("foreground", it) }
        answer.optString("mediaId").takeIf { it.isNotBlank() }?.let { shown.put("mediaId", it.take(300)) }
        answer.optString("mediaUri").takeIf { it.isNotBlank() }?.let { shown.put("mediaUri", it.take(300)) }
        answer.optString("artId").takeIf { hexId.matches(it) }?.let { shown.put("artId", it) }
        answer.optString("title").takeIf { it.isNotBlank() }?.let { shown.put("title", it.take(200)) }
        answer.optString("subtitle").takeIf { it.isNotBlank() }?.let { shown.put("subtitle", it.take(200)) }
        milliseconds(answer.opt("positionMs"))?.let { shown.put("positionMs", it) }
        milliseconds(answer.opt("durationMs"))?.let { shown.put("durationMs", it) }
        shown.put("canSeek", answer.optBoolean("canSeek"))
        milliseconds(answer.opt("timerMs"))?.let { shown.put("timerMs", it) }
        return shown.toString()
    }

    /** The cover picture as something the page can show: a JPEG data address or an https one. */
    private fun art(answer: JSONObject): String {
        val shown = JSONObject()
        answer.optString("jpeg").takeIf { it.isNotBlank() && it.length < 400_000 && base64.matches(it) }
            ?.let { shown.put("src", "data:image/jpeg;base64,$it") }
            ?: answer.optString("url").takeIf { it.startsWith("https://") && it.length <= 1000 && it.none(Char::isWhitespace) }
                ?.let { shown.put("src", it) }
        return shown.toString()
    }

    private fun history(answer: JSONObject): String {
        val entries = org.json.JSONArray()
        val given = answer.optJSONArray("entries") ?: org.json.JSONArray()
        for (i in 0 until minOf(given.length(), 300)) {
            val item = given.optJSONObject(i) ?: continue
            val app = item.optString("app").takeIf { packageName.matches(it) } ?: continue
            val title = item.optString("title").takeIf { it.isNotBlank() }?.take(200) ?: continue
            val start = milliseconds(item.opt("start")) ?: (item.opt("start") as? Number)?.toLong() ?: continue
            val end = (item.opt("end") as? Number)?.toLong()?.takeIf { it >= start } ?: continue
            entries.put(JSONObject().put("app", app).put("title", title).put("start", start).put("end", end)
                .apply { item.optString("subtitle").takeIf { it.isNotBlank() }?.let { put("subtitle", it.take(200)) } })
        }
        return entries.toString()
    }

    /** The names each app's "Who's watching?" screen showed, in order: { screen, apps: { app: { names, selected } } }. */
    private fun seenProfiles(answer: JSONObject): String {
        val apps = JSONObject()
        val given = answer.optJSONObject("apps") ?: JSONObject()
        for (app in given.keys().asSequence().take(12)) {
            if (!packageName.matches(app)) continue
            val item = given.optJSONObject(app) ?: continue
            val names = org.json.JSONArray()
            val list = item.optJSONArray("names") ?: continue
            for (i in 0 until minOf(list.length(), 12)) {
                list.optString(i).trim().takeIf { it.isNotEmpty() && it.length <= 60 && '|' !in it }?.let(names::put)
            }
            if (names.length() == 0) continue
            val selected = item.optInt("selected", -1).takeIf { it in 0 until names.length() } ?: -1
            apps.put(app, JSONObject().put("names", names).put("selected", selected))
        }
        return JSONObject().put("screen", answer.optBoolean("screen")).put("apps", apps).toString()
    }

    private fun status(tv: TvSession, name: String): String {
        val status = JSONObject().put("name", name)
        tv.isOn?.let { status.put("on", it) }
        tv.currentApp?.let { status.put("app", it) }
        tv.volume?.let { status.put("volume", it.level).put("volumeMax", it.max).put("muted", it.muted) }
        return status.toString()
    }

    /** Connects to the paired TV if needed and returns its address, which may be a new one. */
    private fun reach(host: String, paired: String): String {
        try {
            run(host, paired) { }
            return host
        } catch (error: IOException) {
            // Nothing there, or another device has the address now.
            drop()
            val found = moved(host, paired) ?: throw error
            run(found, paired) { }
            return found
        }
    }

    /** The paired TV's address if it is no longer [host], which did not answer. Remembers it. */
    @Synchronized
    private fun moved(host: String, paired: String): String? {
        settings.getString(HOST_KEY, null)?.takeIf { it != host }?.let { return it }
        val name = settings.getString(NAME_KEY, null)
        val device = finder.find(paired, name, host) ?: return null
        // Someone chose another TV meanwhile.
        if (settings.getString(CERTIFICATE_KEY, null) != paired) return null
        settings.edit().putString(HOST_KEY, device.ip).apply {
            if (name == null || name == host) putString(NAME_KEY, device.name)
        }.apply()
        return device.ip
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
        private val appTarget = Regex("app:[A-Za-z][\\w]*(\\.[A-Za-z][\\w]*)+")
        private val hexId = Regex("[0-9a-f]{1,16}")
        private val base64 = Regex("[A-Za-z0-9+/=]+")

        /** A whole number of milliseconds from the page or the helper, up to two days. */
        fun milliseconds(value: Any?): Long? {
            val number = (value as? Number)?.toDouble() ?: return null
            if (number.isNaN() || number < 0 || number > MAX_MS || number != Math.floor(number)) return null
            return number.toLong()
        }
        private const val LINK_ANSWER_WAIT_MS = 1200L
        private const val POWER_KEY = 26
        private const val WAKE_UP_KEY = 224
        // The screensaver takes a moment to close before an app can come to the front.
        private const val SCREENSAVER_WAIT_MS = 700L
        private const val WAKE_WAIT_MS = 10_000L
        private const val WAKE_CHECK_MS = 200L
        private const val WAKE_SETTLE_MS = 2_500L
        // A TV still waking can say it is off; another Power then would turn it off again.
        private const val WAKE_AGAIN_MS = 20_000L
        private val disneyTitleLink = Regex("https://www\\.disneyplus\\.com/(play|video|movies|series)/\\S+")
        private const val FRESH_STATUS_WAIT_MS = 400L

        private val movingKeys = setOf("Rewind", "FastForward", "Left", "Right")
        private val leavingKeys = setOf("Home", "Back", "Power")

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
