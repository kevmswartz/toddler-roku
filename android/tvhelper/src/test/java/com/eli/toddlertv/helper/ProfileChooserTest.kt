package com.eli.toddlertv.helper

import com.eli.toddlertv.helper.ProfileChooser.Step
import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileChooserTest {
    private val launcher = ProfileChooser.LAUNCHER
    private val chooserScreen = "$launcher.profile.chooser.ProfileChooserActivity"
    private val youTube = "com.google.android.youtube.tv"
    private val chooser = ProfileChooser()

    @Test
    fun opensTheShowAgainWhenTheChooserCoversIt() {
        val watch = chooser.watch(0)
        assertEquals(Step.WAIT, chooser.next(watch, 500))
        chooser.sees(launcher, chooserScreen)
        assertEquals(Step.REOPEN, chooser.next(watch, 1_000))
        assertEquals(Step.WAIT, chooser.next(watch, 1_500))
        chooser.sees(youTube, "com.google.android.apps.youtube.tv.activity.MainActivity")
        assertEquals(Step.WAIT, chooser.next(watch, 6_000))
        assertEquals(Step.OVER, chooser.next(watch, 30_000))
    }

    @Test
    fun aChooserAlreadyUpCounts() {
        chooser.sees(launcher, chooserScreen)
        assertEquals(Step.REOPEN, chooser.next(chooser.watch(0), 0))
    }

    @Test
    fun choosesTheSelectedProfileIfTheChooserStaysAndThenOpensTheShow() {
        chooser.sees(launcher, chooserScreen)
        val watch = chooser.watch(0)
        val steps = (0L..29_500L step 500).map { chooser.next(watch, it) }.filter { it != Step.WAIT }
        assertEquals(listOf(Step.REOPEN, Step.REOPEN, Step.CHOOSE, Step.REOPEN), steps.take(4))
        assertEquals(setOf(Step.OVER), steps.drop(4).toSet())
    }

    @Test
    fun leavesHomeAndOtherAppsAlone() {
        val watch = chooser.watch(0)
        chooser.sees(launcher, "$launcher.home.HomeActivity")
        assertEquals(Step.WAIT, chooser.next(watch, 1_000))
        chooser.sees(launcher, chooserScreen)
        chooser.sees("org.xbmc.kodi", "org.xbmc.kodi.Main")
        assertEquals(Step.WAIT, chooser.next(watch, 2_000))
        chooser.sees(launcher, chooserScreen)
        assertEquals(Step.WAIT, chooser.next(watch, 3_000, launcherInFront = false))
    }

    @Test
    fun aNewerShowEndsTheWatchForTheOldOne() {
        val old = chooser.watch(0)
        chooser.watch(1_000)
        chooser.sees(launcher, chooserScreen)
        assertEquals(Step.OVER, chooser.next(old, 2_000))
    }
}
