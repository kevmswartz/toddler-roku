package com.eli.toddlertv.helper

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The watch log: what played on the TV and for how long, kept on the TV only. A title that keeps
 * playing, or comes back within a minute, extends its entry.
 */
internal class History(context: Context) {
    private val settings = context.getSharedPreferences("history", Context.MODE_PRIVATE)
    private val entries = ArrayList<Entry>()
    private var savedAt = 0L

    private data class Entry(val app: String, val title: String, val subtitle: String?, val start: Long, var end: Long)

    init {
        try {
            val saved = JSONArray(settings.getString(KEY, "[]"))
            for (i in 0 until saved.length()) {
                val item = saved.getJSONObject(i)
                entries += Entry(
                    item.getString("app"), item.getString("title"), item.optString("subtitle").ifBlank { null },
                    item.getLong("start"), item.getLong("end")
                )
            }
        } catch (_: JSONException) {
            entries.clear()
        }
    }

    @Synchronized
    fun saw(app: String, title: String, subtitle: String?, now: Long = System.currentTimeMillis()) {
        val last = entries.lastOrNull()
        if (last != null && last.app == app && last.title == title && now - last.end <= GAP_MS) {
            last.end = now
        } else {
            entries += Entry(app, title, subtitle, now, now)
            while (entries.size > MAX_ENTRIES) entries.removeAt(0)
            save()
        }
        if (now - savedAt > SAVE_EVERY_MS) save()
    }

    @Synchronized
    fun save() {
        val list = JSONArray()
        entries.forEach { list.put(it.toJson()) }
        settings.edit().putString(KEY, list.toString()).apply()
        savedAt = System.currentTimeMillis()
    }

    /** Newest first. */
    @Synchronized
    fun describe(): JSONObject {
        val list = JSONArray()
        entries.asReversed().forEach { list.put(it.toJson()) }
        return JSONObject().put("ok", true).put("entries", list)
    }

    private fun Entry.toJson(): JSONObject = JSONObject()
        .put("app", app).put("title", title).put("start", start).put("end", end)
        .apply { subtitle?.let { put("subtitle", it) } }

    companion object {
        const val TICK_MS = 5_000L
        private const val GAP_MS = 60_000L
        private const val SAVE_EVERY_MS = 60_000L
        private const val MAX_ENTRIES = 300
        private const val KEY = "entries"
    }
}
