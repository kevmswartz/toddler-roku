package com.eli.toddlertv.helper

import android.content.Context

/** The code the TV shows and the phone app signs with. Made once, until the owner asks for a new one. */
internal object HelperCode {
    private const val KEY = "code"

    @Synchronized
    fun get(context: Context): String {
        val settings = context.getSharedPreferences("helper", Context.MODE_PRIVATE)
        settings.getString(KEY, null)?.let { saved -> HelperLink.normalize(saved)?.let { return it } }
        return renew(context)
    }

    @Synchronized
    fun renew(context: Context): String {
        val code = HelperLink.newCode()
        context.getSharedPreferences("helper", Context.MODE_PRIVATE).edit().putString(KEY, code).commit()
        return code
    }
}
