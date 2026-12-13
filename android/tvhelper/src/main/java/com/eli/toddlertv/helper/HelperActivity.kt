package com.eli.toddlertv.helper

import android.app.Activity
import android.content.ComponentName
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** The one screen on the TV: whether the helper is set up, and the code for the phone app. */
class HelperActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var code: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val padding = (48 * resources.displayMetrics.density).toInt()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padding, padding, padding, padding)
            setBackgroundColor(0xFF1C1428.toInt())
        }
        page.addView(text(32f).apply { setText(R.string.app_name) })
        status = text(20f)
        page.addView(status)
        code = text(28f)
        page.addView(code)
        page.addView(Button(this).apply {
            text = "Make a new code"
            setOnClickListener {
                HelperCode.renew(this@HelperActivity)
                refresh()
            }
        }, LinearLayout.LayoutParams(-2, -2))
        setContentView(page)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val watcher = ComponentName(this, MediaWatcher::class.java)
        val allowed = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.split(':')?.any { ComponentName.unflattenFromString(it) == watcher } == true
        if (allowed) {
            // Android may have stopped the service; ask for it back.
            NotificationListenerService.requestRebind(watcher)
            status.text = "Ready. The phone app can see what is playing and move it."
        } else {
            status.text = "One more step. With adb connected to this TV, run this once from a computer:\n\n" +
                "adb shell cmd notification allow_listener ${watcher.flattenToString()}"
        }
        if (allowed) {
            val screen = ComponentName(this, ScreenWatcher::class.java).flattenToString()
            status.text = if (ScreenWatcher.running) {
                "Ready. The phone app can see what is playing and move it. The screen reader is on, so it " +
                    "can choose profiles and press play by name."
            } else {
                "Ready. For choosing profiles and pressing play by name, also switch on the screen reader " +
                    "from a computer with adb:\n\nadb shell settings put secure enabled_accessibility_services $screen\n" +
                    "adb shell settings put secure accessibility_enabled 1"
            }
        }
        code.text = "Code for the phone app: ${HelperLink.display(HelperCode.get(this))}"
    }

    private fun text(size: Float) = TextView(this).apply {
        textSize = size
        setTextColor(0xFFFFFFFF.toInt())
        setPadding(0, 0, 0, (16 * resources.displayMetrics.density).toInt())
    }
}
