package com.eli.toddlertv.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class CountdownTest {
    @Test
    fun showsTheTimeLeft() {
        assertEquals("10:00", Countdown.clock(600_000))
        assertEquals("10:00", Countdown.clock(599_001))
        assertEquals("9:59", Countdown.clock(599_000))
        assertEquals("0:01", Countdown.clock(1))
        assertEquals("1:05:00", Countdown.clock(3_900_000))
    }
}
