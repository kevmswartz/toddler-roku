package com.eli.rokucontrol.hosted

import android.net.Uri
import androidx.webkit.JavaScriptReplyProxy
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal class RokuBridge(
    private val savedIp: () -> String?,
    private val postToUi: (Runnable) -> Unit,
    private val chooseRoku: () -> Unit
) {
    private val executor = ThreadPoolExecutor(
        1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(8)
    )

    fun receive(data: String?, reply: JavaScriptReplyProxy) {
        if (data == null || data.length > 1024) return
        val request = try {
            JSONObject(data)
        } catch (_: JSONException) {
            return
        }
        val id = request.opt("id") as? String ?: return
        if (id.isBlank() || id.length > 64) return

        if (request.opt("command") == "chooseRoku") {
            chooseRoku()
            send(reply, id)
            return
        }

        val key = request.opt("key") as? String
        val path = when (request.opt("command")) {
            "getStatus" -> "/query/media-player"
            "keypress" -> if (key != null && key in keys) "/keypress/$key" else null
            "launch" -> launchPath(request)
            else -> null
        }
        if (path == null) {
            send(reply, id, error = "Unsupported Roku command or key.")
            return
        }
        val ip = savedIp()
        if (ip == null || !isIpv4(ip)) {
            send(reply, id, error = "Hold Parents, then tap Choose Roku.")
            return
        }

        val queuedAt = System.nanoTime()
        try {
            executor.execute {
                try {
                    if (System.nanoTime() - queuedAt > TimeUnit.SECONDS.toNanos(3)) {
                        throw IOException("Roku request expired in the queue.")
                    }
                    val result = requestRoku(ip, path, post = !path.startsWith("/query/"))
                    postToUi(Runnable { send(reply, id, result = result) })
                } catch (_: SocketTimeoutException) {
                    postToUi(Runnable { send(reply, id, error = "Roku did not respond in time.") })
                } catch (_: IOException) {
                    postToUi(Runnable { send(reply, id, error = "Roku request failed. Check the IP, Wi-Fi and Control by mobile apps setting.") })
                }
            }
        } catch (_: RejectedExecutionException) {
            send(reply, id, error = "The Roku remote is busy. Try again.")
        }
    }

    private fun send(reply: JavaScriptReplyProxy, id: String, result: String = "", error: String? = null) {
        if (executor.isShutdown) return
        val message = JSONObject().put("id", id).put("ok", error == null)
        if (error == null) message.put("result", result) else message.put("error", error)
        reply.postMessage(message.toString())
    }

    private fun launchPath(request: JSONObject): String? {
        val appId = request.opt("appId") as? String ?: return null
        val contentId = request.opt("contentId") as? String ?: ""
        val mediaType = request.opt("mediaType") as? String ?: ""
        if (!appIdPattern.matches(appId) || contentId.length > 200 || !mediaTypePattern.matches(mediaType)) {
            return null
        }
        if (contentId.isEmpty()) return "/launch/$appId"
        val query = "contentId=" + Uri.encode(contentId)
        return "/launch/$appId?$query" + if (mediaType.isEmpty()) "" else "&mediaType=$mediaType"
    }

    fun close() {
        executor.shutdownNow()
    }

    companion object {
        private val ipv4 = Regex("""(?:(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.){3}(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)""")
        private val appIdPattern = Regex("[0-9]{1,10}")
        private val mediaTypePattern = Regex("[A-Za-z]{0,20}")
        private val keys = setOf(
            "Home", "Rev", "Fwd", "Play", "Select", "Left", "Right", "Down", "Up", "Back",
            "InstantReplay", "Info", "Backspace", "Search", "Enter",
            "VolumeDown", "VolumeMute", "VolumeUp", "PowerOff", "ChannelUp", "ChannelDown"
        )

        fun isIpv4(value: String): Boolean = ipv4.matches(value)
    }
}

internal fun requestRoku(
    ip: String,
    path: String,
    post: Boolean = false,
    timeoutMs: Int = 3000
): String {
    val connection = URL("http://$ip:8060$path").openConnection(Proxy.NO_PROXY) as HttpURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = timeoutMs
        connection.readTimeout = timeoutMs
        connection.useCaches = false
        connection.requestMethod = if (post) "POST" else "GET"
        if (post) {
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(0)
            connection.outputStream.close()
        }
        val status = connection.responseCode
        if (status !in 200..299) throw IOException("Roku returned HTTP $status")
        if (post) return ""

        return connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
            val buffer = CharArray(4096)
            val result = StringBuilder()
            while (true) {
                if (Thread.currentThread().isInterrupted) throw IOException("Roku request cancelled.")
                val count = reader.read(buffer)
                if (count == -1) break
                if (result.length + count > 65536) throw IOException("Roku response is too large.")
                result.append(buffer, 0, count)
            }
            result.toString()
        }
    } finally {
        connection.disconnect()
    }
}

