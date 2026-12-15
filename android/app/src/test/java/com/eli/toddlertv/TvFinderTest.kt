package com.eli.toddlertv

import com.eli.toddlertv.TvDiscovery.Device
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class TvFinderTest {
    private val bedroom = Device("192.168.1.20", "Bedroom")
    private val living = Device("192.168.1.30", "Living room")

    @Test
    fun findsThePairedTvAtItsNewAddress() {
        val asked = ArrayList<String>()
        val finder = TvFinder({ listOf(bedroom, living) }, { ip -> asked += ip; if (ip == living.ip) "paired" else "other" })
        assertEquals(living, finder.find("paired", "Living room", "192.168.1.9"))
        assertEquals(listOf(living.ip), asked)
        // A TV renamed since pairing is still known by its certificate.
        assertEquals(living, finder.find("paired", "Old name", "192.168.1.9"))
    }

    @Test
    fun neverTakesADifferentTv() {
        val finder = TvFinder({ listOf(bedroom, living) }, { ip -> if (ip == bedroom.ip) "other" else null })
        assertNull(finder.find("paired", "Bedroom", "192.168.1.9"))
    }

    @Test
    fun waitsBeforeSearchingAgainAfterFindingNothing() {
        var now = 0L
        var searches = 0
        val finder = TvFinder({ searches++; throw IOException() }, { "paired" }, { now })
        assertNull(finder.find("paired", null, "192.168.1.9"))
        now += TvFinder.SEARCH_AGAIN_MS - 1
        assertNull(finder.find("paired", null, "192.168.1.9"))
        assertEquals(1, searches)
        now += 1
        assertNull(finder.find("paired", null, "192.168.1.9"))
        assertEquals(2, searches)
    }
}
