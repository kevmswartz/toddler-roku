package com.eli.toddlertv.helper

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView

/**
 * A countdown drawn over whatever the TV shows. Android lets an accessibility service do this
 * without any other permission. It never takes the remote's presses. Main thread only.
 */
internal class Countdown(private val service: AccessibilityService) {
    private val handler = Handler(Looper.getMainLooper())
    private val windows = service.getSystemService(WindowManager::class.java)
    private var view: TextView? = null
    private var endsAt = 0L
    private var atEnd: (() -> Unit)? = null

    private val tick = object : Runnable {
        override fun run() {
            val left = endsAt - SystemClock.elapsedRealtime()
            if (left <= 0) return finish()
            view?.let {
                it.text = clock(left)
                paint(it, if (left <= LAST_MINUTE_MS) LAST_MINUTE else NORMAL)
            }
            // Next when the shown second changes.
            handler.postDelayed(this, (left - 1) % 1_000 + 1)
        }
    }

    fun start(ms: Long, atEnd: () -> Unit) {
        stop()
        endsAt = SystemClock.elapsedRealtime() + ms
        this.atEnd = atEnd
        show(34f, Gravity.TOP or Gravity.END)
        tick.run()
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        atEnd = null
        endsAt = 0L
        hide()
    }

    fun left(): Long? = (endsAt - SystemClock.elapsedRealtime()).takeIf { it > 0 }

    private fun finish() {
        val action = atEnd
        stop()
        show(64f, Gravity.CENTER)
        view?.let {
            it.text = "Time's up!"
            paint(it, LAST_MINUTE)
        }
        handler.postDelayed(::hide, TIME_UP_MS)
        action?.invoke()
    }

    private fun show(size: Float, place: Int) {
        val density = service.resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).toInt()
        val text = TextView(service).apply {
            textSize = size
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(px(22), px(8), px(22), px(8))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val layout = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = place
            // Some TVs cut off the edges of the picture.
            if (place != Gravity.CENTER) {
                x = px(48)
                y = px(27)
            }
        }
        windows.addView(text, layout)
        view = text
    }

    private fun paint(view: TextView, color: Int) {
        val shape = view.background as? GradientDrawable ?: GradientDrawable().also {
            it.cornerRadius = 24 * service.resources.displayMetrics.density
            view.background = it
        }
        shape.setColor(color)
    }

    private fun hide() {
        view?.let { runCatching { windows.removeView(it) } }
        view = null
    }

    companion object {
        private const val LAST_MINUTE_MS = 60_000L
        private const val TIME_UP_MS = 15_000L
        private const val NORMAL = 0xB31C1428.toInt()
        private const val LAST_MINUTE = 0xE6C2410C.toInt()

        /** "10:00", "0:59", "1:05:00". Rounds up, so it shows 0:01 until the very end. */
        fun clock(ms: Long): String {
            val seconds = (ms + 999) / 1_000
            val rest = "%02d".format(seconds % 60)
            return if (seconds >= 3600) "%d:%02d:%s".format(seconds / 3600, seconds / 60 % 60, rest) else "${seconds / 60}:$rest"
        }
    }
}
