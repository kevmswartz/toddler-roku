package com.eli.toddlertv.helper

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The names each app showed on its "Who's watching?" screen, in the order they stand on the TV,
 * and which one was selected. The parents' page offers them to choose from.
 */
internal object SeenProfiles {
    /** One button on a profile screen: what it says, and whether the TV had it selected. */
    data class Tile(val label: String, val selected: Boolean)

    /** Profile names from the buttons of a "Who's watching?" screen, in screen order, and which was selected. */
    fun names(tiles: List<Tile>): Pair<List<String>, Int> {
        val names = ArrayList<String>()
        var selected = -1
        for (tile in tiles) {
            val name = name(tile.label) ?: continue
            val index = names.indexOfFirst { it.equals(name, ignoreCase = true) }
            if (index < 0) {
                if (names.size >= MAX_NAMES) continue
                names += name
                if (tile.selected && selected < 0) selected = names.lastIndex
            } else if (tile.selected && selected < 0) {
                selected = index
            }
        }
        return names to selected
    }

    /** "Access Eli's profile", "Eli, profile, 1 of 4" and the like, as "Eli". Null for other buttons. */
    fun name(label: String): String? {
        if ('|' in label || NOT_NAMES.containsMatchIn(label.trim())) return null
        var text = label.trim().replace(Regex("\\s+"), " ")
        for (pattern in WRAPPERS) text = pattern.find(text)?.groupValues?.get(1)?.trim() ?: text
        text = text.replace(TRAILERS, "").trim()
        if (text.isEmpty() || text.length > MAX_NAME || '|' in text) return null
        if (NOT_NAMES.containsMatchIn(text)) return null
        return text
    }

    fun save(context: Context, app: String, names: List<String>, selected: Int) {
        if (names.isEmpty()) return
        val all = read(context)
        val previous = all.optJSONObject(app)
        val list = JSONArray(names)
        if (previous?.optJSONArray("names")?.toString() == list.toString() && previous.optInt("selected", -1) == selected) return
        all.put(app, JSONObject().put("names", list).put("selected", selected).put("at", System.currentTimeMillis()))
        // Keep the newest few apps.
        while (all.length() > MAX_APPS) {
            val oldest = all.keys().asSequence().minByOrNull { all.optJSONObject(it)?.optLong("at") ?: 0 } ?: break
            all.remove(oldest)
        }
        prefs(context).edit().putString(KEY, all.toString()).apply()
    }

    fun describe(context: Context): JSONObject = JSONObject().put("ok", true).put("apps", read(context))

    private fun read(context: Context): JSONObject = try {
        JSONObject(prefs(context).getString(KEY, null) ?: "{}")
    } catch (_: JSONException) {
        JSONObject()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("seen_profiles", Context.MODE_PRIVATE)

    private const val KEY = "apps"
    private const val MAX_NAMES = 12
    private const val MAX_NAME = 30
    private const val MAX_APPS = 12
    private val WRAPPERS = listOf(
        Regex("^(?:access|select|choose|open|switch to|watch as)\\s+(.+?)(?:'s|’s)?\\s+profile$", RegexOption.IGNORE_CASE),
        Regex("^profile:?\\s+(.+)$", RegexOption.IGNORE_CASE)
    )
    // ", profile", ", selected", ", 1 of 4", ", button" after the name.
    private val TRAILERS = Regex("(\\s*,\\s*(profile|selected|button|tab|\\d+ of \\d+|double tap to \\w+)|\\s+profile)+$", RegexOption.IGNORE_CASE)
    private val NOT_NAMES = Regex(
        "who'?s watching|who is watching|^(choose|select|edit|manage) (a |your )?profiles?|^(add|edit|manage|link)\\b|" +
            "kids profile settings|^(done|back|cancel|close|settings|help|sign out|log out|exit)$|^profiles?$",
        RegexOption.IGNORE_CASE
    )
}
