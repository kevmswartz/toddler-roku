package com.eli.toddlertv

import com.eli.toddlertv.TitleStarter.Companion.BACK_KEY
import com.eli.toddlertv.TitleStarter.Companion.DISNEY_APP
import com.eli.toddlertv.TitleStarter.Companion.PLEX_APP
import com.eli.toddlertv.TitleStarter.Companion.RIGHT_KEY
import com.eli.toddlertv.TitleStarter.Companion.SELECT_KEY
import com.eli.toddlertv.TitleStarter.Companion.YOUTUBE_APP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleStarterTest {
    /** A TV with one app open, on a clock that only moves when something waits. */
    private class FakeTv(val app: String) : StartingTv {
        var clock = 0L
        var movedByPerson = 0
        var newerAt = Long.MAX_VALUE
        var screenReader = false
        var guided = false
        val pressed = ArrayList<Int>()
        val seeks = ArrayList<Long>()
        private var playing = false
        private var base = 0L
        private var baseAt = 0L
        private val events = sortedMapOf<Long, () -> Unit>()

        fun at(ms: Long, action: () -> Unit) { events[ms] = action }
        fun play(from: Long = 0) { playing = true; base = from; baseAt = clock }
        fun position() = base + clock - baseAt
        /** What the app does on each OK. */
        var onOk: () -> Unit = {}
        var loading = false

        override fun now() = clock
        override fun sleep(ms: Long) {
            val until = clock + ms
            while (events.isNotEmpty() && events.firstKey() <= until) {
                clock = events.firstKey()
                events.remove(clock)!!.invoke()
            }
            clock = until
        }
        override fun latest() = clock < newerAt
        override fun moves() = movedByPerson
        override fun playback() = Playback(
            app, if (playing) "playing" else if (loading) "loading" else "stopped", if (playing) position() else null,
            if (guided) app else "", if (guided) 1_000 else Long.MAX_VALUE
        )
        override fun press(app: String, key: Int): Boolean {
            if (!latest()) return false
            pressed += key
            if (key == SELECT_KEY) onOk()
            return true
        }
        override fun guide(task: String) = screenReader
        override fun seek(ms: Long) { seeks += ms; play(ms) }
    }

    @Test
    fun youTubeAlreadyOpenIsLeftAlone() {
        val tv = FakeTv(YOUTUBE_APP).apply { at(2_000) { play() } }
        TitleStarter(tv).youTube()
        assertTrue(tv.pressed.isEmpty())
    }

    @Test
    fun okGetsPastYouTubesAccountPicker() {
        val tv = FakeTv(YOUTUBE_APP).apply { onOk = { play() } }
        TitleStarter(tv).youTube()
        assertEquals(listOf(SELECT_KEY), tv.pressed)
    }

    @Test
    fun neverPressesWhileTheVideoLoads() {
        val tv = FakeTv(YOUTUBE_APP).apply { loading = true; at(9_000) { play() } }
        TitleStarter(tv).youTube()
        assertTrue(tv.pressed.isEmpty())
    }

    @Test
    fun pressesAtMostThreeTimesAndNotAfterSomethingNewer() {
        val stuck = FakeTv(YOUTUBE_APP)
        TitleStarter(stuck).youTube()
        assertEquals(3, stuck.pressed.size)
        val left = FakeTv(YOUTUBE_APP).apply { newerAt = 8_000 }
        TitleStarter(left).youTube()
        assertEquals(1, left.pressed.size)
    }

    @Test
    fun plexThatResumedIsStartedOver() {
        val resumed = FakeTv(PLEX_APP).apply { onOk = { play(from = 1_200_000) } }
        TitleStarter(resumed).plex()
        assertEquals(listOf(SELECT_KEY, BACK_KEY, RIGHT_KEY, SELECT_KEY), resumed.pressed)
        val fresh = FakeTv(PLEX_APP).apply { onOk = { play() } }
        TitleStarter(fresh).plex()
        assertEquals(listOf(SELECT_KEY), fresh.pressed)
    }

    @Test
    fun disneyIsMovedBackWhenItResumesLate() {
        val tv = FakeTv(DISNEY_APP).apply {
            screenReader = true
            at(5_000) { play() }
            at(19_000) { play(from = 1_800_000) } // Jumps to where it was left.
        }
        TitleStarter(tv).disney("Eli", true, 0)
        assertEquals(listOf(0L), tv.seeks)
        assertTrue(tv.pressed.isEmpty())
    }

    @Test
    fun aBookmarkInTheFirstHalfMinuteStays() {
        // Once held for a while, right after the show starts, and before the holding begins.
        for (tappedAt in listOf(22_000L, 15_000L, 8_000L)) {
            val tv = FakeTv(DISNEY_APP).apply {
                screenReader = true
                at(5_000) { play() }
                at(tappedAt) { movedByPerson++; play(from = 2_400_000) }
            }
            TitleStarter(tv).disney("", true, 0)
            assertTrue("tapped at $tappedAt", tv.seeks.isEmpty())
            assertTrue(tv.position() >= 2_400_000)
        }
    }

    @Test
    fun disneyAloneIsNotPressed() {
        val tv = FakeTv(DISNEY_APP)
        TitleStarter(tv).disney("", false, 0)
        assertTrue(tv.pressed.isEmpty())
        assertEquals(0, tv.clock)
    }

    @Test
    fun waitsForWhatTheScreenReaderPressed() {
        val tv = FakeTv(DISNEY_APP).apply { screenReader = true; guided = true; at(40_000) { play() } }
        TitleStarter(tv).disney("Eli", true, 0)
        assertTrue(tv.pressed.isEmpty())
    }
}
