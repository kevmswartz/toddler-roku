package com.eli.toddlertv.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KodiStartTest {
    /** Kodi with PlexKodiConnect, behaving as its log from the TV shows. */
    private class FakeKodi(
        /** When Kodi says it woke, or null when it was not asleep. */
        val wakes: Long? = null,
        override val sleptAt: Long = 0,
        val runsFrom: Long = 0,
        val brokenTries: Int = 0,
        val newerAt: Long = Long.MAX_VALUE
    ) : KodiDoor {
        var clock = 1_000L
        val opened = ArrayList<Long>()
        var crashed = false
        var closed = 0
        private var pending = false
        private var failureAt = Long.MAX_VALUE
        private var playsFrom = Long.MAX_VALUE
        private var playsUntil = Long.MAX_VALUE
        override var startedAt = 0L

        override fun now() = clock
        override fun sleep(ms: Long) { clock += ms }
        override fun wanted() = clock < newerAt
        override fun signedIn() = if (clock < runsFrom) null else true
        override val wokeAt get() = wakes?.takeIf { it <= clock } ?: 0L
        override fun started() { startedAt = clock }
        override fun playing() = clock in playsFrom until playsUntil
        override fun busy() = pending && clock < minOf(playsFrom, failureAt)
        override fun failureShown() = clock >= failureAt
        override fun closeFailure() {
            closed++
            failureAt = Long.MAX_VALUE
            pending = false
        }

        override fun open() {
            if (busy()) crashed = true
            pending = true
            opened += clock
            val woke = wakes ?: -100_000L
            val offline = woke + 10_100
            playsFrom = Long.MAX_VALUE
            playsUntil = Long.MAX_VALUE
            failureAt = Long.MAX_VALUE
            when {
                opened.size <= brokenTries -> failureAt = clock + 2_000
                // Asked for while PlexKodiConnect waits: fails when the wait is over.
                clock in woke until offline + 200 -> failureAt = offline
                // Begun just before waking: plays, then is stopped.
                clock < woke -> {
                    playsFrom = clock + 2_000
                    playsUntil = offline
                    failureAt = offline
                }
                else -> playsFrom = clock + 2_500
            }
        }
    }

    @Test
    fun playsAtOnceWhenKodiWasAwake() {
        val kodi = FakeKodi()
        assertTrue(KodiStart(kodi).play())
        assertEquals(listOf(1_000L), kodi.opened)
    }

    @Test
    fun waitsForPlexToComeBackAfterTheTvSlept() {
        // Kodi answers at once but says it woke five seconds later, as on 21 December at 17:05.
        val kodi = FakeKodi(wakes = 6_400, sleptAt = 500)
        assertTrue(KodiStart(kodi).play())
        assertEquals(1, kodi.opened.size)
        assertTrue(kodi.opened[0] >= 6_400 + 11_400)
        assertEquals(0, kodi.closed)
    }

    @Test
    fun doesNotWaitForAWakeUpThatAlreadyPassed() {
        val kodi = FakeKodi(wakes = 600, sleptAt = 500).apply { clock = 60_000 }
        assertTrue(KodiStart(kodi).play())
        assertEquals(listOf(60_000L), kodi.opened)
    }

    @Test
    fun startingFromClosedNeedsNoWakeUp() {
        val kodi = FakeKodi(sleptAt = 500, runsFrom = 9_000)
        assertTrue(KodiStart(kodi).play())
        assertTrue(kodi.opened.single() < 10_000)
    }

    @Test
    fun givesUpWaitingForAWakeUpThatNeverComes() {
        val kodi = FakeKodi(sleptAt = 500)
        assertTrue(KodiStart(kodi).play())
        assertTrue(kodi.opened.single() < 13_000)
    }

    @Test
    fun asksAgainWhenWakingStopsTheTitle() {
        // The helper did not know the TV had slept.
        for (wakes in listOf(900L, 3_000L, 6_000L)) {
            val kodi = FakeKodi(wakes = wakes)
            assertTrue(KodiStart(kodi).play())
            assertTrue("woke at $wakes", kodi.playing())
            assertFalse(kodi.crashed)
        }
    }

    @Test
    fun closesTheFailureAndTriesAgainWithoutOverlapping() {
        val kodi = FakeKodi(brokenTries = 2)
        assertTrue(KodiStart(kodi).play())
        assertEquals(3, kodi.opened.size)
        assertEquals(2, kodi.closed)
        assertFalse(kodi.crashed)
    }

    @Test
    fun stopsAfterThreeTriesAndLeavesNoMessageUp() {
        val kodi = FakeKodi(brokenTries = 99)
        assertFalse(KodiStart(kodi).play())
        assertEquals(3, kodi.opened.size)
        assertFalse(kodi.failureShown())
    }

    @Test
    fun givesWayToSomethingNewer() {
        val kodi = FakeKodi(wakes = 6_400, sleptAt = 500, newerAt = 8_000)
        assertFalse(KodiStart(kodi).play())
        assertTrue(kodi.opened.isEmpty())
    }
}
