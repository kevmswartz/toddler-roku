package com.eli.toddlertv

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.Certificate
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

// Google TV's "Android TV Remote" protocol, version 2: the one the Google TV phone app uses.
// Messages are protobuf, each prefixed with its length, over TLS with a certificate on both ends.
// Nothing here needs Android, so it can be tested on a computer against a real TV.

internal const val PAIRING_PORT = 6467
internal const val REMOTE_PORT = 6466

/** Just enough protobuf: numbers and length-delimited fields. */
internal object Proto {
    private fun varint(out: ByteArrayOutputStream, value: Long) {
        var rest = value
        while (rest and 0x7f.inv().toLong() != 0L) {
            out.write((rest.toInt() and 0x7f) or 0x80)
            rest = rest ushr 7
        }
        out.write(rest.toInt())
    }

    fun number(field: Int, value: Int): ByteArray = ByteArrayOutputStream().also {
        varint(it, (field shl 3).toLong())
        varint(it, value.toLong())
    }.toByteArray()

    fun bytes(field: Int, value: ByteArray): ByteArray = ByteArrayOutputStream().also {
        varint(it, ((field shl 3) or 2).toLong())
        varint(it, value.size.toLong())
        it.write(value)
    }.toByteArray()

    fun text(field: Int, value: String) = bytes(field, value.toByteArray(Charsets.UTF_8))

    /** Field number to Long (numbers) or ByteArray (everything else). */
    fun parse(data: ByteArray): Map<Int, Any> {
        var at = 0
        fun read(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                if (at >= data.size || shift > 63) throw IOException("Bad message from the TV.")
                val byte = data[at++].toInt()
                result = result or ((byte and 0x7f).toLong() shl shift)
                if (byte and 0x80 == 0) return result
                shift += 7
            }
        }
        val fields = mutableMapOf<Int, Any>()
        while (at < data.size) {
            val key = read().toInt()
            when (key and 7) {
                0 -> fields[key ushr 3] = read()
                2 -> {
                    val length = read().toInt()
                    if (length < 0 || length > data.size - at) throw IOException("Bad message from the TV.")
                    fields[key ushr 3] = data.copyOfRange(at, at + length)
                    at += length
                }
                else -> throw IOException("Bad message from the TV.")
            }
        }
        return fields
    }

    fun child(fields: Map<Int, Any>, field: Int): Map<Int, Any> =
        parse(fields[field] as? ByteArray ?: ByteArray(0))
}

private class Link(context: SSLContext, host: String, port: Int) : Closeable {
    val socket: SSLSocket
    private val input: DataInputStream

    init {
        val plain = Socket()
        try {
            plain.connect(InetSocketAddress(host, port), 4000)
            plain.soTimeout = 8000
            socket = context.socketFactory.createSocket(plain, host, port, true) as SSLSocket
            socket.startHandshake()
        } catch (error: Exception) {
            plain.close()
            throw error
        }
        input = DataInputStream(socket.inputStream)
    }

    val serverCertificate: Certificate get() = socket.session.peerCertificates[0]

    @Synchronized
    fun send(message: ByteArray) {
        val framed = ByteArrayOutputStream()
        var length = message.size
        while (length >= 0x80) {
            framed.write((length and 0x7f) or 0x80)
            length = length ushr 7
        }
        framed.write(length)
        framed.write(message)
        socket.outputStream.write(framed.toByteArray())
        socket.outputStream.flush()
    }

    fun receive(): ByteArray {
        var length = 0
        var shift = 0
        while (true) {
            val byte = input.readUnsignedByte()
            length = length or ((byte and 0x7f) shl shift)
            if (byte and 0x80 == 0) break
            shift += 7
            if (shift > 21) throw IOException("Bad message from the TV.")
        }
        if (length > 65536) throw IOException("Message from the TV is too large.")
        return ByteArray(length).also { input.readFully(it) }
    }

    override fun close() = socket.close()
}

/**
 * One pairing attempt. Creating it makes the TV show a six-character code;
 * [finish] sends the proof that whoever holds this device can see that code.
 */
internal class TvPairing(context: SSLContext, host: String, private val own: Certificate) : Closeable {
    private val link = Link(context, host, PAIRING_PORT)

    init {
        try {
            val hex = Proto.number(1, 3) + Proto.number(2, 6)
            exchange(10, Proto.text(1, "atvremote") + Proto.text(2, "Toddler Remote"))
            exchange(20, Proto.bytes(1, hex) + Proto.number(3, 1))
            exchange(30, Proto.bytes(1, hex) + Proto.number(2, 1))
        } catch (error: Exception) {
            link.close()
            throw error
        }
    }

    private fun exchange(field: Int, body: ByteArray) {
        link.send(Proto.number(1, 2) + Proto.number(2, 200) + Proto.bytes(field, body))
        val reply = Proto.parse(link.receive())
        if (reply[2] != 200L) throw IOException("The TV refused to pair.")
    }

    /** Returns the TV's certificate, to recognise it next time. Throws if the code is wrong. */
    fun finish(code: String): Certificate {
        val server = link.serverCertificate
        val secret = pairingSecret(own.publicKey as RSAPublicKey, server.publicKey as RSAPublicKey, code)
            ?: throw WrongCodeException()
        exchange(40, Proto.bytes(1, secret))
        return server
    }

    override fun close() = link.close()

    companion object {
        /** Null when the code cannot be right: its first two characters are a check on the rest. */
        fun pairingSecret(client: RSAPublicKey, server: RSAPublicKey, code: String): ByteArray? {
            if (!code.matches(Regex("[0-9A-Fa-f]{6}"))) return null
            val digest = MessageDigest.getInstance("SHA-256")
            for (key in listOf(client, server)) {
                for (number in listOf(key.modulus, key.publicExponent)) {
                    // Without the sign byte Java adds in front.
                    digest.update(number.toByteArray().dropWhile { it == 0.toByte() }.toByteArray())
                }
            }
            digest.update(code.substring(2).chunked(2).map { it.toInt(16).toByte() }.toByteArray())
            val secret = digest.digest()
            return secret.takeIf { (it[0].toInt() and 0xff) == code.substring(0, 2).toInt(16) }
        }
    }
}

internal data class TvVolume(val level: Int, val max: Int, val muted: Boolean)

/** An error message from the TV: [link] is set when it refused an app link. */
internal data class TvComplaint(val at: Long, val link: String?, val messageField: Int?)

internal class WrongCodeException : IOException("That code does not match.")

/**
 * A connection for sending buttons and links. A reader thread answers the TV's pings,
 * without which the TV hangs up within seconds.
 */
/** The TV hung up on this phone's certificate: it does not know this phone, or has forgotten it. */
internal class NotPairedException : javax.net.ssl.SSLException("The TV does not know this phone.")

internal class TvSession(context: SSLContext, host: String) : Closeable {
    private val link = Link(context, host, REMOTE_PORT)
    private val started = CountDownLatch(1)

    @Volatile var alive = true
        private set
    @Volatile private var refusal: IOException? = null
    val serverCertificate: Certificate = link.serverCertificate

    // What the TV has told us about itself. Null until it says.
    @Volatile var isOn: Boolean? = null
        private set
    /** Package of the app on screen. The TV sends it only now and then, so it can be stale or missing. */
    @Volatile var currentApp: String? = null
        private set
    @Volatile var volume: TvVolume? = null
        private set
    /** The TV's last complaint, such as a link it would not open, and when it came. */
    @Volatile var lastError: TvComplaint? = null
        private set

    init {
        Thread({ read() }, "tv-session").apply { isDaemon = true }.start()
        val answered = started.await(6, TimeUnit.SECONDS)
        if (!answered || !alive) {
            close()
            // An unpaired device gets hung up on here, at once. Silence is a TV that is busy or gone.
            if (answered || refusal is javax.net.ssl.SSLException) throw NotPairedException()
            throw IOException("The TV did not accept the connection.")
        }
    }

    private fun read() {
        try {
            // The TV pings every few seconds, so this much silence means it is gone.
            link.socket.soTimeout = 16000
            while (alive) handle(Proto.parse(link.receive()))
        } catch (error: IOException) {
            // Closed, asleep or out of range. The next command connects again.
            if (started.count > 0) refusal = error
        } finally {
            close()
            started.countDown()
        }
    }

    private fun handle(message: Map<Int, Any>) {
        when {
            1 in message -> {
                val device = Proto.number(3, 1) + Proto.text(4, "1") +
                    Proto.text(5, "atvremote") + Proto.text(6, "1.0.0")
                link.send(Proto.bytes(1, Proto.number(1, FEATURES) + Proto.bytes(2, device)))
            }
            2 in message -> link.send(Proto.bytes(2, Proto.number(1, FEATURES)))
            8 in message -> {
                val ping = (Proto.child(message, 8)[1] as? Long ?: 0L).toInt()
                link.send(Proto.bytes(9, Proto.number(1, ping)))
            }
            3 in message -> lastError = complaint(message[3] as? ByteArray)
            // Status details are extras: a part we cannot read must not drop the connection.
            20 in message -> runCatching {
                val app = Proto.child(Proto.child(message, 20), 1)[12] as? ByteArray
                app?.toString(Charsets.UTF_8)?.takeIf { it.isNotBlank() }?.let { currentApp = it }
            }
            40 in message -> {
                isOn = runCatching { Proto.child(message, 40)[1] == 1L }.getOrNull()
                started.countDown()
            }
            50 in message -> runCatching {
                val level = Proto.child(message, 50)
                volume = TvVolume(
                    level = (level[7] as? Long ?: 0L).toInt(),
                    max = (level[6] as? Long ?: 0L).toInt(),
                    muted = level[8] == 1L
                )
            }
        }
    }

    private fun complaint(error: ByteArray?): TvComplaint {
        // The TV sends back the message it did not like. Name it if it was a link.
        val rejected = runCatching { Proto.child(Proto.parse(error ?: ByteArray(0)), 2) }.getOrDefault(emptyMap())
        val link = runCatching { (Proto.child(rejected, 90)[1] as? ByteArray)?.toString(Charsets.UTF_8) }.getOrNull()
        return TvComplaint(System.nanoTime(), link, rejected.keys.firstOrNull())
    }

    fun press(keyCode: Int) = link.send(Proto.bytes(10, Proto.number(1, keyCode) + Proto.number(2, SHORT_PRESS)))

    /** Opens a web link with whichever app on the TV claims it. */
    fun open(url: String) = link.send(Proto.bytes(90, Proto.text(1, url)))

    override fun close() {
        alive = false
        try {
            link.close()
        } catch (_: IOException) {
        }
    }

    private companion object {
        // Ping, keys, text, power, volume and app links.
        const val FEATURES = 622
        const val SHORT_PRESS = 3
    }
}
