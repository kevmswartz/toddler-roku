package com.eli.rokucontrol.hosted

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal object RokuDiscovery {
    data class Device(val ip: String, val name: String?)

    private val multicast = InetSocketAddress("239.255.255.250", 1900)
    private val search = (
        "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: 239.255.255.250:1900\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: 1\r\n" +
            "ST: roku:ecp\r\n\r\n"
        ).toByteArray(Charsets.US_ASCII)

    fun findDevices(): List<Device> {
        val addresses = discoverAddresses()
        if (addresses.isEmpty()) return emptyList()

        val queries = Executors.newFixedThreadPool(minOf(4, addresses.size))
        val devices = try {
            val lookups = addresses.map { ip -> Callable { lookupName(ip) } }
            queries.invokeAll(lookups, 2, TimeUnit.SECONDS).mapIndexed { index, lookup ->
                Device(addresses[index], if (lookup.isCancelled) null else lookup.get())
            }
        } finally {
            queries.shutdownNow()
        }
        return devices.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it: Device -> it.name.orEmpty() }
            .thenBy { it.ip })
    }

    internal fun discoverAddresses(destination: InetSocketAddress = multicast): List<String> {
        val addresses = linkedSetOf<String>()
        MulticastSocket().use { socket ->
            socket.timeToLive = 1
            socket.soTimeout = 250
            val request = DatagramPacket(search, search.size, destination)
            val packet = DatagramPacket(ByteArray(2048), 2048)
            socket.send(request)
            val startedAt = System.nanoTime()
            var retried = false
            while (System.nanoTime() - startedAt < TimeUnit.MILLISECONDS.toNanos(2400) &&
                addresses.size < 16) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                if (!retried && System.nanoTime() - startedAt >= TimeUnit.MILLISECONDS.toNanos(500)) {
                    socket.send(request)
                    retried = true
                }
                try {
                    packet.length = packet.data.size
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val sender = packet.address as? Inet4Address ?: continue
                val response = String(packet.data, packet.offset, packet.length, Charsets.US_ASCII)
                readAddress(response, sender.hostAddress ?: continue)?.let(addresses::add)
            }
        }
        return addresses.toList()
    }

    private fun readAddress(response: String, ip: String): String? {
        val lines = response.lineSequence().iterator()
        val status = lines.next().trim().split(Regex("\\s+"), limit = 3)
        if (status.size < 2 || status[0] !in listOf("HTTP/1.1", "HTTP/1.0") || status[1] != "200") {
            return null
        }

        val headers = lines.asSequence().takeWhile { it.isNotBlank() }.mapNotNull { line ->
            val separator = line.indexOf(':')
            if (separator < 1) null else line.substring(0, separator).trim().lowercase() to
                line.substring(separator + 1).trim()
        }.toMap()
        if (!headers["st"].equals("roku:ecp", ignoreCase = true)) return null
        val location = headers["location"] ?: return null
        val uri = runCatching { URI(location) }.getOrNull() ?: return null
        return ip.takeIf {
            uri.scheme.equals("http", ignoreCase = true) && uri.host == ip && uri.port == 8060 &&
                uri.userInfo == null && uri.query == null && uri.fragment == null &&
                uri.path in listOf("", "/")
        }
    }

    private fun lookupName(ip: String): String? = runCatching {
        val xml = requestRoku(ip, "/query/device-info", timeoutMs = 650)
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        var fallback: String? = null
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG || parser.depth != 2) continue
            when (parser.name) {
                "friendly-device-name", "user-device-name" -> {
                    val name = parser.nextText().trim()
                    if (name.isNotEmpty()) return@runCatching name.take(80)
                }
                "model-name" -> fallback = parser.nextText().trim().take(80).ifBlank { null }
            }
        }
        fallback
    }.getOrNull()
}
