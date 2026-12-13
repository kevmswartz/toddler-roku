package com.eli.toddlertv.helper

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * How the phone app and the TV helper trust each other. The helper shows a code on the TV; the
 * phone signs each request with it, so the code itself never crosses the network.
 *
 * Keep this file the same as android/app/.../HelperLink.kt.
 */
object HelperLink {
    const val PORT = 6480
    const val MAX_LINE = 2048
    /** Longest text a request can carry: a link, a profile name. */
    const val MAX_ARG = 600
    const val MAX_CLOCK_GAP_MS = 60_000L

    // No 0, O, 1, I, L or U, so the code is easy to read off a TV and type.
    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ"
    const val CODE_LENGTH = 10
    private const val HEX = "0123456789abcdef"

    fun newCode(random: SecureRandom = SecureRandom()): String =
        String(CharArray(CODE_LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })

    /** Takes what a person typed, with or without dashes and spaces. Null if it can't be a code. */
    fun normalize(typed: String): String? {
        val code = typed.uppercase().filter { it.isLetterOrDigit() }
        return code.takeIf { it.length == CODE_LENGTH && it.all { char -> char in ALPHABET } }
    }

    fun display(code: String): String = "${code.take(4)}-${code.substring(4, 8)}-${code.substring(8)}"

    fun sign(code: String, command: String, ms: Long, arg: String, time: Long, nonce: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(code.toByteArray(Charsets.US_ASCII), "HmacSHA256"))
        val digest = mac.doFinal("$command|$ms|$arg|$time|$nonce".toByteArray(Charsets.UTF_8))
        return buildString {
            for (byte in digest) {
                val value = byte.toInt() and 0xff
                append(HEX[value shr 4]).append(HEX[value and 0xf])
            }
        }
    }

    /** How phone app 2.3.2 and older sign: without the text field. */
    fun signOlder(code: String, command: String, ms: Long, time: Long, nonce: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(code.toByteArray(Charsets.US_ASCII), "HmacSHA256"))
        val digest = mac.doFinal("$command|$ms|$time|$nonce".toByteArray(Charsets.US_ASCII))
        return buildString {
            for (byte in digest) {
                val value = byte.toInt() and 0xff
                append(HEX[value shr 4]).append(HEX[value and 0xf])
            }
        }
    }

    fun matches(expected: String, given: String): Boolean =
        MessageDigest.isEqual(expected.toByteArray(Charsets.US_ASCII), given.toByteArray(Charsets.US_ASCII))
}
