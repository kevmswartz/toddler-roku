package com.eli.toddlertv.helper

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Opens a link or an app from the TV itself. Unlike a link sent over the remote protocol, this can
 * start an app by name and ask it to start playing. Android lets the helper do this from the
 * background only while its screen reader is on.
 */
internal object Opener {
    private val appName = Regex("[A-Za-z][\\w]*(\\.[A-Za-z][\\w]*)+")
    private val youTubeLink = Regex("vnd\\.youtube://[\\w-]{11}")
    private val plexLink = Regex("plex://libraries/[0-9a-f]{20,64}/unmatched/(tv/)?%2Flibrary%2Fmetadata%2F\\d{1,10}")

    /** [target] is a link, or app:<package name>. */
    fun open(context: Context, target: String): Boolean {
        val intent = when {
            target.startsWith("app:") -> {
                val name = target.removePrefix("app:").takeIf { appName.matches(it) } ?: return false
                context.packageManager.getLeanbackLaunchIntentForPackage(name)
                    ?: context.packageManager.getLaunchIntentForPackage(name)
                    ?: return false
            }
            isLink(target) -> Intent(Intent.ACTION_VIEW, Uri.parse(target))
                // Google TV's own "play this" hint; apps that know it start playing at once.
                .putExtra("android.intent.extra.START_PLAYBACK", true)
            else -> return false
        }
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun isLink(value: String): Boolean =
        value.length <= 500 && value.none { it.isWhitespace() } &&
            (value.startsWith("https://") || youTubeLink.matches(value) || plexLink.matches(value))
}
