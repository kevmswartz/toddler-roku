package com.eli.toddlertv.helper

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.abs

/** Reads and moves whatever is playing on the TV, through the media sessions apps publish. */
internal class Media(context: Context) {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val component = ComponentName(context, MediaWatcher::class.java)
    private val startRequests = AtomicInteger()

    private fun sessions(): List<MediaController> = try {
        manager.getActiveSessions(component)
    } catch (_: SecurityException) {
        emptyList() // Notification access was taken away.
    }

    /** What the TV is playing now, or what it played last if nothing is. */
    fun current(): MediaController? {
        val list = sessions()
        return list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_BUFFERING }
            ?: list.firstOrNull()
    }

    fun describe(controller: MediaController?): JSONObject {
        val answer = JSONObject().put("ok", true)
        // So the phone does not press as well while the app starts what the screen reader pressed.
        ScreenWatcher.lastPress()?.let { (app, ago) ->
            answer.put("guidedApp", app).put("guidedMs", ago).put("guidedWhat", ScreenWatcher.pressedWhat)
        }
        if (controller == null) {
            ScreenWatcher.foreground?.let { answer.put("foreground", it) }
            return answer.put("state", "none")
        }
        val playback = controller.playbackState
        val metadata = controller.metadata
        answer.put("app", controller.packageName).put("state", stateName(playback?.state))
        // Which app is on screen, from the screen reader: the TV remote protocol often cannot say.
        ScreenWatcher.foreground?.let { answer.put("foreground", it) }
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata?.description?.title?.toString()
        val subtitle = metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
        title?.takeIf { it.isNotBlank() }?.let { answer.put("title", it.take(200)) }
        subtitle?.takeIf { it.isNotBlank() }?.let { answer.put("subtitle", it.take(200)) }
        duration(controller)?.let { answer.put("durationMs", it) }
        position(controller)?.let { answer.put("positionMs", it) }
        answer.put("canSeek", canSeek(controller) || ScreenWatcher.canSeek(controller.packageName))
        // Some apps name the title they play; the phone can make a shortcut from it.
        metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)?.takeIf { it.isNotBlank() }?.let { answer.put("mediaId", it.take(300)) }
        metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_URI)?.takeIf { it.isNotBlank() }?.let { answer.put("mediaUri", it.take(300)) }
        if (artOf(controller) != null || artUrl(controller) != null) answer.put("artId", identity(controller).hashCode().toUInt().toString(16))
        return answer
    }

    /** The title playing now, for the watch log: app, title and subtitle. */
    fun nowPlaying(): Triple<String, String, String?>? {
        val playing = sessions().firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: return null
        val metadata = playing.metadata
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: metadata?.description?.title?.toString()
        if (title.isNullOrBlank()) return null
        val subtitle = metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
        return Triple(playing.packageName, title.take(200), subtitle?.take(200))
    }

    /** The cover picture of [controller]'s title, small enough to send to the phone. */
    fun art(controller: MediaController?): JSONObject {
        val answer = JSONObject().put("ok", true)
        controller ?: return answer
        artOf(controller)?.let { bitmap ->
            val scale = minOf(1f, ART_WIDTH.toFloat() / bitmap.width)
            val small = if (scale < 1f) {
                Bitmap.createScaledBitmap(bitmap, ART_WIDTH, maxOf(1, (bitmap.height * scale).toInt()), true)
            } else bitmap
            val jpeg = ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG, 75, jpeg)
            return answer.put("jpeg", Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP))
        }
        artUrl(controller)?.let { answer.put("url", it) }
        return answer
    }

    private fun artOf(controller: MediaController): Bitmap? {
        val metadata = controller.metadata ?: return null
        return metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            ?: metadata.description?.iconBitmap
    }

    private fun artUrl(controller: MediaController): String? {
        val metadata = controller.metadata ?: return null
        return listOf(MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
            .firstNotNullOfOrNull { metadata.getString(it) }
            ?.takeIf { it.startsWith("https://") && it.length <= 1000 }
    }

    fun seek(ms: Long): Boolean {
        val controller = current() ?: return false
        if (!canSeek(controller)) return ScreenWatcher.seek(controller.packageName, ms, duration(controller))
        controller.transportControls.seekTo(ms)
        return true
    }

    fun isPlaying(): Boolean = sessions().any {
        it.playbackState?.state == PlaybackState.STATE_PLAYING || it.playbackState?.state == PlaybackState.STATE_BUFFERING
    }

    fun play(): Boolean = current()?.transportControls?.play() != null
    fun pause(): Boolean = current()?.transportControls?.pause() != null

    /**
     * The phone has just asked the TV to open a title. Wait for it to start playing, then move it to
     * [ms]. Gives up after three minutes (Plex waits for someone to press play), or when a newer request comes.
     */
    fun startAt(ms: Long) {
        val request = startRequests.incrementAndGet()
        // Only something already playing counts as old: a paused title that is resumed is the one asked for.
        val before = sessions().firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }?.let(::identity)
        thread(name = "start-at", isDaemon = true) {
            val deadline = SystemClock.elapsedRealtime() + START_WAIT_MS
            while (startRequests.get() == request && SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(500)
                val playing = sessions().firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                    ?: continue
                val position = position(playing)
                // The title that was already on screen is not the one we asked for, unless it began again.
                val isNew = identity(playing) != before || (position != null && position < 10_000)
                if (!isNew) continue
                // Apps such as Plex resume where they were left, so move back as well as forward.
                if (canSeek(playing) && (position == null || abs(position - ms) > 3_000)) {
                    playing.transportControls.seekTo(ms)
                }
                return@thread
            }
        }
    }

    private fun identity(controller: MediaController): String =
        controller.packageName + "|" + (controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "")

    // Plex says it can seek but ignores seeking (and pausing) from other apps: checked on Plex 2026.24.
    private fun canSeek(controller: MediaController): Boolean =
        controller.packageName !in IGNORES_CONTROLS &&
            (controller.playbackState?.actions ?: 0L) and PlaybackState.ACTION_SEEK_TO != 0L

    private fun duration(controller: MediaController): Long? =
        controller.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 }

    /** Apps report where they were at some moment; add the time played since then. */
    private fun position(controller: MediaController): Long? {
        val playback = controller.playbackState ?: return null
        if (playback.position < 0) return null
        var position = playback.position
        if (playback.state == PlaybackState.STATE_PLAYING && playback.lastPositionUpdateTime > 0) {
            val since = SystemClock.elapsedRealtime() - playback.lastPositionUpdateTime
            position += (since * playback.playbackSpeed).toLong()
        }
        val duration = duration(controller)
        return if (duration != null) position.coerceIn(0, duration) else position.coerceAtLeast(0)
    }

    private fun stateName(state: Int?): String = when (state) {
        PlaybackState.STATE_PLAYING -> "playing"
        PlaybackState.STATE_PAUSED -> "paused"
        PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING -> "loading"
        PlaybackState.STATE_FAST_FORWARDING, PlaybackState.STATE_REWINDING -> "seeking"
        else -> "stopped"
    }

    private companion object {
        const val START_WAIT_MS = 180_000L
        val IGNORES_CONTROLS = setOf("com.plexapp.android")
        const val ART_WIDTH = 480
    }
}
