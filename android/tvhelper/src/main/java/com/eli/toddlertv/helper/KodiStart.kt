package com.eli.toddlertv.helper

/** What [KodiStart] needs from Kodi. Times are milliseconds on one clock that never goes back. */
internal interface KodiDoor {
    fun now(): Long
    fun sleep(ms: Long)
    /** False once something newer was asked for. */
    fun wanted(): Boolean
    /** Whether PlexKodiConnect is signed in; null when Kodi is not running yet. */
    fun signedIn(): Boolean?
    /** When the TV's screen last went off, and when Kodi last started or said it woke; 0 for never. */
    val sleptAt: Long
    val startedAt: Long
    val wokeAt: Long
    fun started()
    fun playing(): Boolean
    /** Kodi is still working on a request to play. A second one now crashes it. */
    fun busy(): Boolean
    /** Kodi's "Playback failed" message, which waits for someone to press OK. */
    fun failureShown(): Boolean
    fun closeFailure()
    fun open()
}

/**
 * Starts a title in Kodi and makes sure it plays.
 *
 * Ten seconds after Kodi wakes from the TV's sleep, PlexKodiConnect marks the Plex server offline
 * and checks it again a moment later. It handles nothing in those ten seconds, so a title asked for
 * then always fails, and one that began just before is stopped (PlexKodiConnect 3.12.6,
 * kodimonitor.py). Its "signed in" flag stays on all the while. So wait for that to pass first, and
 * ask again when a title does not play.
 */
internal class KodiStart(private val kodi: KodiDoor) {
    /** Waits until Kodi can play something. False if it never can, or something newer was asked for. */
    fun ready(): Boolean {
        val began = kodi.now()
        var answeredAt = 0L
        while (kodi.wanted() && kodi.now() - began < READY_MS) {
            val signedIn = kodi.signedIn()
            val now = kodi.now()
            // Started from closed: there is no waking up to wait for.
            if (signedIn == null) kodi.started()
            if (signedIn == true) {
                if (answeredAt == 0L) answeredAt = now
                val waking = kodi.sleptAt > maxOf(kodi.wokeAt, kodi.startedAt)
                if (waking) {
                    // Kodi answers a few seconds before it says it woke. It may also have done so unheard.
                    if (now - answeredAt >= WAKE_WAIT_MS) kodi.started()
                } else if (!settling(now)) return kodi.wanted()
            }
            kodi.sleep(CHECK_MS)
        }
        return false
    }

    /** Plays the title. True once it plays; false if it will not, or something newer was asked for. */
    fun play(): Boolean {
        repeat(TRIES) {
            if (!ready() || !clear()) return false
            kodi.open()
            when (outcome(kodi.now())) {
                Outcome.PLAYS -> return true
                Outcome.STUCK -> return false
                Outcome.FAILED -> {}
            }
        }
        clear()
        return false
    }

    private enum class Outcome { PLAYS, FAILED, STUCK }

    private fun outcome(openedAt: Long): Outcome {
        var seen = false
        while (kodi.wanted()) {
            kodi.sleep(CHECK_MS)
            val now = kodi.now()
            if (kodi.failureShown()) return Outcome.FAILED
            // Woke after all, just before or after this was opened: it is about to be stopped.
            val doomed = kodi.wokeAt > 0 && openedAt < kodi.wokeAt + SETTLE_MS
            if (kodi.playing()) {
                seen = true
                // Something that was already playing goes on for a moment.
                if (now - openedAt >= PLAYS_MS && !kodi.busy() && !(doomed && settling(now))) return Outcome.PLAYS
            } else if (seen && doomed && !settling(now)) {
                return Outcome.FAILED
            } else if (now - openedAt >= START_MS && !kodi.busy() && !settling(now)) {
                return Outcome.FAILED
            }
            if (now - openedAt >= STUCK_MS) return Outcome.STUCK
        }
        return Outcome.STUCK
    }

    private fun settling(now: Long) = kodi.wokeAt > 0 && now - kodi.wokeAt < SETTLE_MS

    /** Closes a failure message and waits for Kodi to finish what it is doing. */
    private fun clear(): Boolean {
        val began = kodi.now()
        while (kodi.wanted() && kodi.now() - began < STUCK_MS) {
            if (kodi.failureShown()) kodi.closeFailure() else if (!kodi.busy()) return true
            kodi.sleep(CHECK_MS)
        }
        return false
    }

    companion object {
        const val CHECK_MS = 500L
        const val READY_MS = 75_000L
        // Kodi has taken 8 seconds after coming to the front to say it woke.
        const val WAKE_WAIT_MS = 10_000L
        // PlexKodiConnect waits 10 seconds, and was back online at most 11.4 seconds after waking.
        const val SETTLE_MS = 12_000L
        const val PLAYS_MS = 3_000L
        // PlexKodiConnect turns the first try down and starts again itself, up to 6 seconds later.
        const val START_MS = 15_000L
        const val STUCK_MS = 45_000L
        const val TRIES = 3
    }
}
