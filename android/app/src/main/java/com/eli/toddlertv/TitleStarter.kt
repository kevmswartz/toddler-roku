package com.eli.toddlertv

import kotlin.math.abs

/** What the TV helper says about playback, as far as [TitleStarter] cares. */
internal data class Playback(
    val app: String = "",
    val state: String = "none",
    val positionMs: Long? = null,
    /** The app the helper's screen reader last pressed a button in, and how long ago. */
    val guidedApp: String = "",
    val guidedMs: Long = Long.MAX_VALUE
)

/** What [TitleStarter] needs from the TV, for one launch. Any call may throw an IOException. */
internal interface StartingTv {
    fun now(): Long
    fun sleep(ms: Long)
    /** False once something else was opened, or a person left the show. */
    fun latest(): Boolean
    /** How many times a person has moved playback. */
    fun moves(): Int
    fun playback(): Playback
    /** Presses [key] if this is still the latest launch and [app] is in front. False if not. */
    fun press(app: String, key: Int): Boolean
    /** Asks the helper's screen reader to guide the app on screen; true when it is on. */
    fun guide(task: String): Boolean
    fun seek(ms: Long)
}

/**
 * Gets a title playing after its link was opened: past the app's profile picker, and from the right
 * place. Nothing here needs Android, so the timing can be tested on a computer.
 */
internal class TitleStarter(private val tv: StartingTv) {
    /**
     * Plex opens its profile picker or the title's page, and neither plays by itself. OK plays: it
     * picks the profile on the picker, starts a new title from the beginning, and resumes a title
     * watched part way. Press it until the helper says Plex is playing. If it resumed part way,
     * Back returns to the page with Resume chosen, and Right then OK is the restart button beside
     * it. (Plex ignores seeking through its media session, so the helper cannot move it.)
     */
    fun plex() {
        // Plex takes no presses from the helper's screen reader (it says yes and does nothing), so
        // this is all remote presses.
        val openedAt = tv.now()
        val position = pressUntilPlaying(PLEX_APP, PLEX_FIRST_WAIT_MS, PLEX_NEXT_WAIT_MS)?.positionMs ?: return
        // Further in than the time since the link was opened: Plex resumed instead of starting.
        if (position < maxOf(PLEX_RESUMED_MS, tv.now() - openedAt + PLEX_RESUMED_MS)) return
        if (!tv.press(PLEX_APP, BACK_KEY)) return
        tv.sleep(PLEX_PAGE_WAIT_MS)
        if (tv.press(PLEX_APP, RIGHT_KEY)) {
            tv.sleep(PLEX_KEY_GAP_MS)
            tv.press(PLEX_APP, SELECT_KEY)
        }
    }

    /**
     * YouTube opened from closed shows its account picker, with the last account chosen; OK picks
     * it and the video then plays. Opened already, it plays straight away and nothing is pressed.
     * YouTube draws its own screen, which the helper's screen reader cannot see.
     */
    fun youTube() {
        pressUntilPlaying(YOUTUBE_APP, YOUTUBE_FIRST_WAIT_MS, YOUTUBE_NEXT_WAIT_MS)
    }

    /**
     * Disney+ opened from closed asks "Who's watching?" first, and plays a title's link once a
     * profile is chosen. The helper's screen reader chooses the named profile, or the one already
     * selected. For a title, OK on the remote is the backup, as for YouTube; for the app alone it
     * is not, since OK on the home screen would start something else.
     */
    fun disney(profile: String, title: Boolean, startMs: Long) {
        val moves = tv.moves()
        val screen = tv.guide("$DISNEY_APP|$profile|")
        if (!title) return
        pressUntilPlaying(DISNEY_APP, if (screen) DISNEY_GUIDED_WAIT_MS else DISNEY_FIRST_WAIT_MS, DISNEY_NEXT_WAIT_MS)
        keepDisneyAt(startMs, moves)
    }

    /**
     * Disney+ resumes a part-watched title where it was left, and can jump there a few seconds after
     * it starts playing from the beginning, after the helper's own move has run. So watch the first
     * half minute of playing and move it back to [startMs] whenever it is further away than the time
     * it has been playing explains. Once a person moves it, by a bookmark or the seek bar, it is
     * where they want it: leave it there.
     */
    private fun keepDisneyAt(startMs: Long, moves: Int) {
        var since: Long? = null // When it was seen playing near [startMs].
        repeat(DISNEY_RESUME_CHECKS) {
            tv.sleep(DISNEY_RESUME_CHECK_MS)
            if (!tv.latest() || tv.moves() != moves) return
            val now = tv.playback()
            if (now.app != DISNEY_APP || now.state != "playing") return@repeat
            val position = now.positionMs ?: return@repeat
            val at = tv.now()
            val played = since?.let { at - it } ?: 0L
            if (abs(position - (startMs + played)) <= DISNEY_RESUMED_MS) {
                if (since == null) since = at
                return@repeat
            }
            // Someone may have moved it while the helper answered.
            if (!tv.latest() || tv.moves() != moves) return
            tv.seek(startMs)
            since = tv.now()
        }
    }

    /**
     * Presses OK in [app] until the helper says it is playing, at most [AUTO_PRESSES] times, and
     * never while it is loading (a press then could pause it). Returns what the helper reported.
     */
    private fun pressUntilPlaying(app: String, firstWait: Long, nextWait: Long): Playback? {
        var checks = LOADING_CHECKS
        for (attempt in 1..AUTO_PRESSES) {
            tv.sleep(if (attempt == 1) firstWait else nextWait)
            val now = tv.playback()
            if (now.app == app && now.state == "playing") return now
            // The helper's screen reader just pressed a button in this app: let it start, however slowly.
            if (now.guidedApp == app && now.guidedMs < GUIDED_RECENT_MS) {
                checks = GUIDED_CHECKS
                break
            }
            if (now.app == app && now.state == "loading") break
            if (!tv.press(app, SELECT_KEY)) return null
        }
        repeat(checks) {
            tv.sleep(LOADING_CHECK_MS)
            if (!tv.latest()) return null
            tv.playback().takeIf { it.app == app && it.state == "playing" }?.let { return it }
        }
        return null
    }

    companion object {
        const val PLEX_APP = "com.plexapp.android"
        const val YOUTUBE_APP = "com.google.android.youtube.tv"
        const val DISNEY_APP = "com.disney.disneyplus"
        const val BACK_KEY = 4
        const val RIGHT_KEY = 22
        const val SELECT_KEY = 23
        private const val AUTO_PRESSES = 3
        // Measured on an onn 4K Pro: Plex's page is ready 6 to 11 seconds after a cold start.
        private const val PLEX_FIRST_WAIT_MS = 9_000L
        private const val PLEX_NEXT_WAIT_MS = 7_000L
        private const val PLEX_KEY_GAP_MS = 600L
        private const val PLEX_PAGE_WAIT_MS = 2_500L
        // Further in than this means Plex resumed, so restart it from the beginning.
        private const val PLEX_RESUMED_MS = 15_000L
        private const val YOUTUBE_FIRST_WAIT_MS = 6_000L
        private const val YOUTUBE_NEXT_WAIT_MS = 5_000L
        private const val DISNEY_FIRST_WAIT_MS = 8_000L
        private const val DISNEY_GUIDED_WAIT_MS = 14_000L
        private const val DISNEY_NEXT_WAIT_MS = 6_000L
        private const val DISNEY_RESUME_CHECKS = 10
        private const val DISNEY_RESUME_CHECK_MS = 3_000L
        // Further from the start time than this, beyond the time played, means Disney+ resumed.
        private const val DISNEY_RESUMED_MS = 20_000L
        private const val GUIDED_RECENT_MS = 60_000L
        // Plex has taken half a minute to start what the screen reader pressed.
        private const val GUIDED_CHECKS = 25
        private const val LOADING_CHECKS = 4
        private const val LOADING_CHECK_MS = 2_000L
    }
}
