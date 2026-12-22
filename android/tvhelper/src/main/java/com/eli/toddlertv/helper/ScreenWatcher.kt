package com.eli.toddlertv.helper

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * The helper's screen reader (an accessibility service, switched on over adb). It knows which app
 * is on screen, answers "Are you still watching?" and, after the phone opens a title, chooses the
 * profile and presses the right button by name instead of guessing with remote presses. Apps that
 * draw their own screen (YouTube) show it nothing, so the phone keeps its remote presses as backup.
 */
class ScreenWatcher : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private val scanSoon = Runnable { scan() }
    private var answeredAt = 0L
    private var recordedAt = 0L
    private val countdown by lazy { Countdown(this) }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        // The countdown is not an app on screen, and its ticking is no reason to read the screen.
        if (event.packageName == packageName && event.className != HelperActivity::class.java.name) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            event.packageName?.toString()?.takeIf { isApp(it) }?.let { foreground = it }
            chooser.sees(event.packageName?.toString(), event.className?.toString())
        }
        main.removeCallbacks(scanSoon)
        main.postDelayed(scanSoon, SCAN_DELAY_MS)
    }

    override fun onInterrupt() {}

    private val apps = HashMap<String, Boolean>()

    // Only apps a person opens count as on screen, not overlays such as the TV's own picture settings.
    private fun isApp(name: String): Boolean = apps.getOrPut(name) {
        name !in NOT_APPS && (packageManager.getLeanbackLaunchIntentForPackage(name) != null ||
            packageManager.getLaunchIntentForPackage(name) != null)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        countdown.stop()
        super.onDestroy()
    }

    private fun scan() {
        val root = rootInActiveWindow ?: return
        val nodes = collect(root)
        val now = SystemClock.elapsedRealtime()

        if (now - answeredAt > ANSWER_AGAIN_MS && nodes.any { STILL_WATCHING.containsMatchIn(label(it)) }) {
            nodes.firstOrNull { label(it).lowercase() in KEEP_WATCHING }?.let { if (click(it)) answeredAt = now }
        }

        val app = root.packageName?.toString()
        val asksWho = app != null && isApp(app) && nodes.any { WHO_IS_WATCHING.containsMatchIn(label(it)) }
        if (asksWho && now - recordedAt > RECORD_AGAIN_MS) {
            recordedAt = now
            record(app!!, nodes)
        }

        val task = guide ?: return
        if (now > task.until) {
            guide = null
            return
        }
        if (root.packageName?.toString() != task.app) return
        if (now - task.profileAt > PRESS_AGAIN_MS && asksWho) {
            // Apps label profiles "Eli", "Access Eli's profile" and so on. With no name, choose the
            // profile already selected, as OK on the remote would.
            val chosen = if (task.profile.isBlank()) {
                nodes.firstOrNull { it.isFocused }
            } else {
                val name = Regex("(^|\\W)${Regex.escape(task.profile)}($|\\W)", RegexOption.IGNORE_CASE)
                nodes.firstOrNull { node -> label(node).let { name.containsMatchIn(it) && !NOT_A_PROFILE.containsMatchIn(it) } }
            }
            if (chosen != null && click(chosen)) {
                task.profileAt = now
                pressed(task.app, "profile ${label(chosen).ifBlank { "selected" }}")
            }
        }
        // Pop-ups such as Disney+'s film adverts open with "Watch Trailer" selected: close them.
        if (now - task.dismissAt > PRESS_AGAIN_MS) {
            nodes.firstOrNull { DISMISS.matches(label(it)) }?.let {
                if (click(it)) {
                    task.dismissAt = now
                    pressed(task.app, "dismiss ${label(it)}")
                }
            }
        }
    }

    /** On Google TV's own profile chooser: the selected profile, as OK on the remote would. */
    private fun chooseSelected() {
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != ProfileChooser.LAUNCHER) return
        collect(root).firstOrNull { it.isFocused }?.let(::click)
    }

    /** Notes the profile names on a "Who's watching?" screen, top row first, left to right. */
    private fun record(app: String, nodes: List<AccessibilityNodeInfo>) {
        val bounds = android.graphics.Rect()
        val tiles = nodes.filter { it.isClickable || it.isFocusable }.mapNotNull { node ->
            val text = label(node).ifBlank { textInside(node) }
            if (text.isBlank()) return@mapNotNull null
            node.getBoundsInScreen(bounds)
            Triple(bounds.top / ROW_PX, bounds.left, SeenProfiles.Tile(text, node.isFocused || node.isSelected || focusInside(node)))
        }.sortedWith(compareBy({ it.first }, { it.second })).map { it.third }
        val (names, selected) = SeenProfiles.names(tiles)
        SeenProfiles.save(this, app, names, selected)
    }

    // A tile's name is often on a child text rather than the tile itself.
    private fun textInside(node: AccessibilityNodeInfo, depth: Int = 0): String {
        if (depth > 3) return ""
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val text = label(child).ifBlank { textInside(child, depth + 1) }
            if (text.isNotBlank()) return text
        }
        return ""
    }

    private fun focusInside(node: AccessibilityNodeInfo, depth: Int = 0): Boolean {
        if (depth > 3) return false
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (child.isFocused || child.isSelected || focusInside(child, depth + 1)) return true
        }
        return false
    }

    /** Moves a seek bar the app shows on screen, for apps that ignore seeking from the helper. */
    private fun seekOnScreen(app: String, ms: Long, durationMs: Long?): Boolean {
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != app) return false
        val bar = collect(root).firstOrNull { it.rangeInfo != null && it.rangeInfo.max > it.rangeInfo.min } ?: return false
        val range = bar.rangeInfo
        val span = range.max - range.min
        val value = when {
            durationMs == null || durationMs <= 0 -> return false
            kotlin.math.abs(span - durationMs) < durationMs * 0.05f -> range.min + ms.toFloat()
            kotlin.math.abs(span - durationMs / 1000f) < durationMs / 1000f * 0.05f -> range.min + ms / 1000f
            else -> range.min + span * ms / durationMs.toFloat()
        }
        val arguments = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value) }
        return bar.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, arguments)
    }

    private fun collect(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val found = ArrayList<AccessibilityNodeInfo>()
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        while (queue.isNotEmpty() && found.size < MAX_NODES) {
            val node = queue.removeFirst()
            found += node
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
        }
        return found
    }

    private fun id(node: AccessibilityNodeInfo): String = node.viewIdResourceName.orEmpty()

    private fun label(node: AccessibilityNodeInfo): String =
        (node.contentDescription ?: node.text)?.toString()?.trim().orEmpty()

    /** Clicks [node], or the nearest parent that can be clicked. */
    private fun click(node: AccessibilityNodeInfo): Boolean {
        var target: AccessibilityNodeInfo? = node
        repeat(4) {
            val current = target ?: return false
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            target = current.parent
        }
        return false
    }

    private class Guide(val app: String, val profile: String, val until: Long) {
        var profileAt = 0L
        var dismissAt = 0L
    }

    companion object {
        @Volatile private var instance: ScreenWatcher? = null
        @Volatile private var guide: Guide? = null
        @Volatile var foreground: String? = null
            private set

        val running: Boolean get() = instance != null

        /**
         * Counts [ms] down over whatever is on screen, then runs [atEnd]; 0 takes the countdown away.
         * False when the screen reader is off. Call these on the main thread.
         */
        fun timer(ms: Long, atEnd: () -> Unit): Boolean {
            val watcher = instance ?: return false
            if (ms > 0) watcher.countdown.start(ms, atEnd) else watcher.countdown.stop()
            return true
        }

        /** Time left on the countdown, or null when there is none. */
        fun timerLeft(): Long? = instance?.countdown?.left()

        fun goHome() {
            instance?.performGlobalAction(GLOBAL_ACTION_HOME)
        }

        private val chooser = ProfileChooser()

        /**
         * A moment after the TV wakes, Google TV puts its own "Choose a profile" over whatever was
         * just opened. For the next half minute, open [target] again when that happens: it comes
         * back to the front, with nothing chosen. If the chooser stays, choose the selected profile.
         */
        fun keepInFront(context: Context, target: String) {
            val watcher = instance ?: return
            watcher.main.post {
                val watch = chooser.watch(SystemClock.elapsedRealtime())
                watcher.main.post(object : Runnable {
                    override fun run() {
                        val front = watcher.rootInActiveWindow?.packageName?.toString() ?: ProfileChooser.LAUNCHER
                        when (chooser.next(watch, SystemClock.elapsedRealtime(), front == ProfileChooser.LAUNCHER)) {
                            ProfileChooser.Step.OVER -> return
                            ProfileChooser.Step.WAIT -> {}
                            ProfileChooser.Step.REOPEN -> Opener.open(context, target)
                            ProfileChooser.Step.CHOOSE -> watcher.chooseSelected()
                        }
                        watcher.main.postDelayed(this, ProfileChooser.CHECK_MS)
                    }
                })
            }
        }

        @Volatile private var pressedApp: String? = null
        @Volatile private var pressedAt = 0L
        @Volatile var pressedWhat = ""
            private set

        private fun pressed(app: String, what: String) {
            pressedWhat = what.take(80)
            pressedApp = app
            pressedAt = SystemClock.elapsedRealtime()
        }

        /** The app the screen reader last pressed a button in, and how long ago, if within a minute and a half. */
        fun lastPress(): Pair<String, Long>? {
            val app = pressedApp ?: return null
            val ago = SystemClock.elapsedRealtime() - pressedAt
            return if (ago < 90_000) app to ago else null
        }

        private const val SCAN_DELAY_MS = 300L
        private const val GUIDE_MS = 45_000L
        private const val GUIDE_SCAN_MS = 1_000L
        private const val PRESS_AGAIN_MS = 3_000L
        private const val ANSWER_AGAIN_MS = 10_000L
        private const val MAX_NODES = 600
        private const val RECORD_AGAIN_MS = 2_000L
        // Tiles whose tops are this close count as one row.
        private const val ROW_PX = 60
        private val NOT_APPS = setOf("com.android.systemui", "android")
        private val WHO_IS_WATCHING = Regex("who'?s watching|who is watching|choose (a |your )?profile|select (a |your )?profile", RegexOption.IGNORE_CASE)
        private val NOT_A_PROFILE = Regex("\\b(edit|add|link|kids profile settings)\\b", RegexOption.IGNORE_CASE)
        private val DISMISS = Regex("dismiss|not now|no thanks|no, thanks|maybe later|close", RegexOption.IGNORE_CASE)
        private val STILL_WATCHING = Regex("still watching|continue watching\\?|still there\\?", RegexOption.IGNORE_CASE)
        private val KEEP_WATCHING = setOf("continue watching", "keep watching", "yes", "continue", "i'm still here", "i’m still here")

        /** Apps whose seek bar the screen reader has been seen to move. */
        private val SEEK_ON_SCREEN = setOf<String>()

        /** [arg] is "app|profile|": on a "Who's watching?" screen in that app, choose the profile (or the one selected). */
        fun guide(arg: String) {
            val parts = arg.split('|')
            val app = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return
            guide = Guide(app, parts.getOrNull(1).orEmpty().trim(), SystemClock.elapsedRealtime() + GUIDE_MS)
            val watcher = instance ?: return
            // Screens do not always announce themselves; look every second while guiding.
            watcher.main.post(object : Runnable {
                override fun run() {
                    val task = guide ?: return
                    watcher.scan()
                    if (SystemClock.elapsedRealtime() < task.until) watcher.main.postDelayed(this, GUIDE_SCAN_MS)
                }
            })
        }

        fun canSeek(app: String): Boolean = running && app in SEEK_ON_SCREEN

        fun seek(app: String, ms: Long, durationMs: Long?): Boolean =
            app in SEEK_ON_SCREEN && instance?.seekOnScreen(app, ms, durationMs) == true
    }
}
