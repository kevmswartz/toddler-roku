package com.eli.toddlertv.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HelperLinkTest {
    @Test
    fun codesAreEasyToTypeBack() {
        val code = HelperLink.newCode()
        assertEquals(HelperLink.CODE_LENGTH, code.length)
        assertEquals(code, HelperLink.normalize(HelperLink.display(code).lowercase()))
        assertNull(HelperLink.normalize("ABCD-EFGH"))
        assertNull(HelperLink.normalize("0000-0000-00"))
    }

    @Test
    fun signaturesDependOnEverything() {
        val signature = HelperLink.sign("ABCDEFGHJK", "seek", 5000, "", 1L, "00112233445566778899")
        assertEquals(64, signature.length)
        assertTrue(HelperLink.matches(signature, HelperLink.sign("ABCDEFGHJK", "seek", 5000, "", 1L, "00112233445566778899")))
        assertFalse(HelperLink.matches(signature, HelperLink.sign("ABCDEFGHJK", "seek", 5001, "", 1L, "00112233445566778899")))
        assertFalse(HelperLink.matches(signature, HelperLink.sign("ABCDEFGHJM", "seek", 5000, "", 1L, "00112233445566778899")))
        assertFalse(HelperLink.matches(signature, HelperLink.sign("ABCDEFGHJK", "seek", 5000, "x", 1L, "00112233445566778899")))
    }
}
