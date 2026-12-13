package com.eli.toddlertv

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Assert.assertNull
import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import java.math.BigInteger
import java.security.spec.RSAPublicKeySpec
import java.security.KeyFactory

class TvProtocolTest {
    @Test
    fun writesAndReadsMessages() {
        val bytes = Proto.number(1, 622) + Proto.bytes(2, Proto.text(5, "hi"))
        val fields = Proto.parse(bytes)
        assertEquals(622L, fields[1])
        assertArrayEquals("hi".toByteArray(), Proto.child(fields, 2)[5] as ByteArray)
    }

    @Test
    fun rejectsCodesThatCannotBeRight() {
        fun key(modulus: String) = KeyFactory.getInstance("RSA")
            .generatePublic(RSAPublicKeySpec(BigInteger(modulus, 16), BigInteger("65537"))) as RSAPublicKey
        val client = key("c".repeat(512))
        val server = key("d".repeat(512))
        assertNull(TvPairing.pairingSecret(client, server, "nothex"))
        val matches = (0..255).mapNotNull {
            TvPairing.pairingSecret(client, server, "%02x0000".format(it))
        }
        assertEquals(1, matches.size)
        // Worked out with a separate script whose pairing a real TV accepted.
        val secret = TvPairing.pairingSecret(client, server, "e11234")!!
        assertEquals(
            "e13bdf7fb453c63e14d3a9691f4994b047e068e72220e1eba857ea4afe728488",
            secret.joinToString("") { "%02x".format(it) }
        )
    }

    // Set TV_HOST and TV_P12 (an already paired certificate, password "test") to check a real TV.
    private fun contextFor(store: String): SSLContext {
        val keys = KeyStore.getInstance("PKCS12")
        File(store).inputStream().use { keys.load(it, "test".toCharArray()) }
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        managers.init(keys, "test".toCharArray())
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, type: String) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>, type: String) {}
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        return SSLContext.getInstance("TLS").apply { init(managers.keyManagers, arrayOf(trustAll), SecureRandom()) }
    }

    // A phone the TV has forgotten must hear that, not "check the Wi-Fi". Presses nothing.
    @Test
    fun aRealTvRefusesAPhoneItDoesNotKnow() {
        val host = System.getenv("TV_HOST")
        val store = System.getenv("TV_UNPAIRED_P12")
        assumeNotNull(host, store)
        try {
            TvSession(contextFor(store!!), host!!).close()
            fail("The TV let in a certificate it does not know.")
        } catch (_: NotPairedException) {
        }
    }

    @Test
    fun talksToARealTv() {
        val host = System.getenv("TV_HOST")
        val store = System.getenv("TV_P12")
        assumeNotNull(host, store)

        TvSession(contextFor(store!!), host!!).use { tv ->
            val link = System.getenv("TV_LINK")
            if (link != null) tv.open(link) else tv.press(3)
            // Longer than the TV waits for a ping reply.
            Thread.sleep(12000)
            println("alive=${tv.alive}")
            assertEquals(true, tv.alive)
            tv.press(3)
            Thread.sleep(500)
        }
    }
}
