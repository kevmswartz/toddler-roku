package com.eli.toddlertv.helper

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Answers the phone app on the local network, one short request at a time: one line of JSON in,
 * one line out. Every request must be signed with the code the TV shows.
 */
internal class HelperServer(
    private val context: Context,
    private val media: Media,
    private val history: History
) : Closeable {
    @Volatile private var closed = false
    @Volatile private var socket: ServerSocket? = null
    private val seen = LinkedHashMap<String, Long>()
    private val main = Handler(Looper.getMainLooper())
    private val kodi = Kodi(context)

    fun start() {
        kodi.start()
        // Every few seconds, note what is playing for the watch log.
        thread(name = "helper-history", isDaemon = true) {
            while (!closed) {
                try {
                    onMain { media.nowPlaying() }?.let { (app, title, subtitle) -> history.saw(app, title, subtitle) }
                } catch (_: Exception) {
                }
                Thread.sleep(History.TICK_MS)
            }
            history.save()
        }
        thread(name = "helper-server", isDaemon = true) {
            while (!closed) {
                val listening = try {
                    ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(HelperLink.PORT))
                    }
                } catch (_: IOException) {
                    Thread.sleep(5_000) // The port is still held from a moment ago; try again.
                    continue
                }
                socket = listening
                if (closed) listening.close()
                serve(listening)
            }
        }
    }

    private fun serve(listening: ServerSocket) {
        while (!closed) {
            val client = try {
                listening.accept()
            } catch (_: IOException) {
                if (closed) return
                continue
            }
            // One at a time on purpose: a wrong code costs a second, so guessing is hopeless.
            try {
                client.use(::answer)
            } catch (_: IOException) {
            } catch (_: RuntimeException) {
            }
        }
    }

    private fun answer(client: Socket) {
        client.soTimeout = 3_000
        val line = readLine(BufferedInputStream(client.getInputStream())) ?: return
        val reply = try {
            handle(JSONObject(line))
        } catch (_: JSONException) {
            refuse("bad", "The helper could not read that request.")
        } catch (_: Exception) {
            refuse("busy", "The TV was too slow to answer. Try again.")
        }
        val output = client.getOutputStream()
        output.write((reply.toString() + "\n").toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private fun handle(request: JSONObject): JSONObject {
        val command = request.optString("cmd")
        val ms = request.optLong("ms", 0)
        val time = request.optLong("time", 0)
        val nonce = request.optString("nonce")
        val signature = request.optString("sig")
        val arg = request.optString("arg", "")
        if (!nonceShape.matches(nonce) || ms !in 0..MAX_MS || arg.length > HelperLink.MAX_ARG) {
            return refuse("bad", "The helper could not read that request.")
        }

        val now = System.currentTimeMillis()
        if (abs(now - time) > HelperLink.MAX_CLOCK_GAP_MS) {
            return refuse("clock", "The phone and TV clocks disagree. Set both to set the time automatically.")
        }
        val code = HelperCode.get(context)
        val expected = HelperLink.sign(code, command, ms, arg, time, nonce)
        // Phone app 2.3.2 and older sign without the text field, and never send one.
        val older = arg.isEmpty() && HelperLink.matches(HelperLink.signOlder(code, command, ms, time, nonce), signature)
        if (!HelperLink.matches(expected, signature) && !older) {
            Thread.sleep(1_000)
            return refuse("code", "The helper code does not match. Hold Parents and tap Connect TV helper.")
        }
        seen.entries.removeAll { now - it.value > 2 * HelperLink.MAX_CLOCK_GAP_MS }
        if (seen.put(nonce, now) != null) return refuse("bad", "The helper already answered that request.")

        // Kodi's media session never says where it is, so ask Kodi itself while it is the one playing.
        val inKodi = command in kodiCommands && onMain { media.current()?.packageName } == Kodi.PACKAGE
        return when (command) {
            "now" -> onMain { media.describe(media.current()).put("timerMs", ScreenWatcher.timerLeft()) }
                .also { if (inKodi) fromKodi(it) }
            "art" -> if (inKodi) kodi.art(kodi.playing()?.poster) else media.art(onMain { media.current() })
            "history" -> history.describe()
            "profiles" -> SeenProfiles.describe(context).put("screen", ScreenWatcher.running)
            "seek" -> if (if (inKodi) kodi.seek(ms) else onMain { media.seek(ms) }) done()
                else refuse("seek", "This app does not let the remote move playback.")
            "playPlex" -> when {
                !kodi.installed -> refuse("nokodi", "Kodi is not on the TV.")
                kodi.playPlex(arg, ms) -> done()
                else -> refuse("bad", "That is not a Plex link.")
            }
            "open" -> if (Opener.open(context, arg)) {
                ScreenWatcher.keepInFront(context, arg)
                done()
            } else refuse("open", "The TV would not open that.")
            "opened" -> {
                // The phone just opened this link: open it again if the TV's profile chooser covers it.
                ScreenWatcher.keepInFront(context, arg)
                done()
            }
            "guide" -> {
                // After the phone opens a title: get past profile pickers and press play, by name.
                ScreenWatcher.guide(arg)
                done().put("screen", ScreenWatcher.running)
            }
            "play" -> if (if (inKodi) kodi.play(true) else onMain { media.play() }) done() else refuse("none", "Nothing is playing.")
            "pause" -> if (if (inKodi) kodi.play(false) else onMain { media.pause() }) done() else refuse("none", "Nothing is playing.")
            "timer" -> when {
                ms > MAX_TIMER_MS -> refuse("bad", "A timer can be up to three hours.")
                onMain { ScreenWatcher.timer(ms) { if (arg == "pause") stopPlayback() } } -> done()
                else -> refuse("screen", "Switch on the TV helper's screen reader to show a timer on the TV. Open Toddler TV Helper on the TV to see how.")
            }
            "startAt" -> {
                media.startAt(ms)
                done()
            }
            else -> refuse("bad", "The helper does not know that request. Update the helper on the TV.")
        }
    }

    /** Time is up: pause, or go to the TV's home screen if the app ignores that, as Plex does. */
    private fun stopPlayback() {
        thread(name = "timer-end", isDaemon = true) {
            try {
                if (!onMain { media.isPlaying() }) return@thread
                if (onMain { media.current()?.packageName } == Kodi.PACKAGE) kodi.play(false) else onMain { media.pause() }
                Thread.sleep(PAUSE_WAIT_MS)
            } catch (_: Exception) {
                // No answer to the pause; see below whether it still plays.
            }
            try {
                onMain { if (media.isPlaying()) ScreenWatcher.goHome() }
            } catch (_: Exception) {
            }
        }
    }

    /** Fills in where Kodi is, how long the title is, and its picture. Kodi off: leaves [answer] be. */
    private fun fromKodi(answer: JSONObject) {
        val playing = try {
            kodi.playing()
        } catch (_: IOException) {
            null
        } ?: return
        answer.put("state", playing.state).put("positionMs", playing.positionMs).put("canSeek", playing.canSeek)
        if (playing.durationMs > 0) answer.put("durationMs", playing.durationMs)
        playing.title?.let { answer.put("title", it) }
        playing.subtitle?.let { answer.put("subtitle", it) }
        if (playing.poster != null) answer.put("artId", playing.poster.hashCode().toUInt().toString(16)) else answer.remove("artId")
    }

    // Media controllers are happiest on the main thread, so run each call there and wait for it.
    private fun <T> onMain(action: () -> T): T {
        val result = FutureTask(Callable { action() })
        main.post(result)
        return result.get(2, TimeUnit.SECONDS)
    }

    private fun done() = JSONObject().put("ok", true)

    private fun refuse(reason: String, message: String) =
        JSONObject().put("ok", false).put("reason", reason).put("error", message)

    private fun readLine(input: InputStream): String? {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val next = input.read()
            if (next == -1) return null
            if (next == '\n'.code) return bytes.toString("UTF-8")
            if (bytes.size() >= HelperLink.MAX_LINE) return null
            bytes.write(next)
        }
    }

    override fun close() {
        closed = true
        kodi.close()
        try {
            socket?.close()
        } catch (_: IOException) {
        }
    }

    private companion object {
        val nonceShape = Regex("[0-9a-f]{16,64}")
        val kodiCommands = setOf("now", "art", "seek", "play", "pause")
        const val MAX_MS = 48L * 60 * 60 * 1000
        const val MAX_TIMER_MS = 3L * 60 * 60 * 1000
        const val PAUSE_WAIT_MS = 2_500L
    }
}
