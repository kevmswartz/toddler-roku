package com.eli.toddlertv

import android.content.SharedPreferences
import android.util.Base64
import androidx.webkit.JavaScriptReplyProxy
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.security.cert.Certificate
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Turns messages from the web page into presses and links for the paired TV. */
internal class TvBridge(
    private val settings: SharedPreferences,
    private val postToUi: (Runnable) -> Unit,
    private val chooseTv: () -> Unit
) {
    private val executor = ThreadPoolExecutor(
        1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(8)
    )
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
                    val result = status(tv, settings.getString(NAME_KEY, null) ?: host)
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
        private const val LINK_ANSWER_WAIT_MS = 1200L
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
            "plex://server://[0-9a-f]{20,64}/com\\.plexapp\\.plugins\\.library/library/metadata/\\d{1,10}" +
                "\\?viewOffset=\\d{1,10}&autoPlay=1"
        )

        fun isLink(value: String): Boolean =
            value.length <= 500 && value.none { it.isWhitespace() } &&
                (value.startsWith("https://") || youTubeLink.matches(value) || plexLink.matches(value))
    }
}
