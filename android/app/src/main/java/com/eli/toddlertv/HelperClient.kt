package com.eli.toddlertv

import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom

/** Asks Toddler TV Helper, running on the TV, about playback. See android/tvhelper. */
internal object HelperClient {
    private val random = SecureRandom()

    class HelperException(message: String, val reason: String) : IOException(message)

    fun call(host: String, code: String, command: String, ms: Long = 0, arg: String = ""): JSONObject {
        val nonce = ByteArray(16).also(random::nextBytes).joinToString("") { byte ->
            val value = byte.toInt() and 0xff
            "${HEX[value shr 4]}${HEX[value and 0xf]}"
        }
        val time = System.currentTimeMillis()
        val request = JSONObject()
            .put("cmd", command).put("ms", ms).put("arg", arg).put("time", time).put("nonce", nonce)
            .put("sig", HelperLink.sign(code, command, ms, arg, time, nonce))
        val line = try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, HelperLink.PORT), 1_500)
                socket.soTimeout = 6_000
                socket.getOutputStream().apply {
                    write((request.toString() + "\n").toByteArray(Charsets.UTF_8))
                    flush()
                }
                readLine(BufferedInputStream(socket.getInputStream()))
            }
        } catch (_: ConnectException) {
            throw HelperException("The TV helper is not running. Open Toddler TV Helper on the TV.", "missing")
        } catch (_: SocketTimeoutException) {
            throw HelperException("The TV helper did not answer. Check that the TV is on.", "missing")
        } ?: throw HelperException("The TV helper closed the connection.", "missing")
        val reply = try {
            JSONObject(line)
        } catch (_: JSONException) {
            throw HelperException("The TV helper sent an answer the app could not read.", "bad")
        }
        if (!reply.optBoolean("ok")) {
            throw HelperException(reply.optString("error").take(200).ifBlank { "The TV helper said no." },
                reply.optString("reason").take(20))
        }
        return reply
    }

    private fun readLine(input: java.io.InputStream): String? {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val next = input.read()
            if (next == -1) return null
            if (next == '\n'.code) return bytes.toString("UTF-8")
            // Cover art makes the longest answers.
            if (bytes.size() >= MAX_ANSWER) return null
            bytes.write(next)
        }
    }

    private const val HEX = "0123456789abcdef"
    private const val MAX_ANSWER = 512 * 1024
}
