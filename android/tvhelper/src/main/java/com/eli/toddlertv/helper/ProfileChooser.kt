package com.eli.toddlertv.helper

/**
 * Knows when Google TV's own profile chooser is on screen, and what to do about it after a show was
 * opened. Pressing Home shows a different screen of the same app, which is left alone.
 */
internal class ProfileChooser {
    enum class Step { WAIT, REOPEN, CHOOSE, OVER }

    class Watch(val number: Int, val until: Long) {
        var acts = 0
        var actedAt = 0L
    }

    private var showing = false
    private var number = 0

    /** A screen came to the front: [screen] of [app]. Not every such event is one, so keep to activities. */
    fun sees(app: String?, screen: String?) {
        if (app == null || screen == null) return
        if (app == LAUNCHER) {
            if (screen.endsWith("Activity")) showing = screen.endsWith("ProfileChooserActivity")
        } else if (screen.endsWith("Activity") || screen.startsWith("$app.")) showing = false
    }

    /** Something was opened at [now]. Ends any earlier watch. */
    fun watch(now: Long) = Watch(++number, now + WATCH_MS)

    /** [launcherInFront]: whether the screen reader sees the chooser's app there right now. */
    fun next(watch: Watch, now: Long, launcherInFront: Boolean = true): Step {
        if (watch.number != number || now >= watch.until) return Step.OVER
        if (watch.acts > 0 && now - watch.actedAt < AGAIN_MS) return Step.WAIT
        // Choosing leaves the TV on its home screen, so open the show once more after it.
        val chose = watch.acts == CHOOSE_AT + 1
        if (!chose && !(showing && launcherInFront)) return Step.WAIT
        watch.actedAt = now
        return when (watch.acts++) {
            CHOOSE_AT -> Step.CHOOSE
            in 0..CHOOSE_AT + 1 -> Step.REOPEN
            else -> Step.OVER
        }
    }

    companion object {
        const val LAUNCHER = "com.google.android.apps.tv.launcherx"
        const val CHECK_MS = 500L
        const val WATCH_MS = 30_000L
        private const val CHOOSE_AT = 2
        // Time for what was opened to come to the front.
        const val AGAIN_MS = 3_000L
    }
}
