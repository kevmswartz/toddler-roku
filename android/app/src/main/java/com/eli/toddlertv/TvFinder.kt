package com.eli.toddlertv

import java.io.IOException

/**
 * Finds the paired TV again after the router gave it a new address, by the certificate it was
 * paired with. [fingerprintAt] asks a TV for its certificate; null when it does not let us in.
 */
internal class TvFinder(
    private val search: () -> List<TvDiscovery.Device>,
    private val fingerprintAt: (String) -> String?,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    private var failedAt: Long? = null

    /** Takes a few seconds. After finding nothing it waits a while, so a TV that is off does not slow every press. */
    @Synchronized
    fun find(paired: String, name: String?, oldIp: String): TvDiscovery.Device? {
        failedAt?.let { if (clock() - it < SEARCH_AGAIN_MS) return null }
        val devices = try {
            search()
        } catch (_: IOException) {
            emptyList()
        }
        val found = devices.filter { it.ip != oldIp }
            .sortedBy { it.name != name } // The same name is most likely the one.
            .firstOrNull { fingerprintAt(it.ip) == paired }
        failedAt = if (found == null) clock() else null
        return found
    }

    companion object {
        const val SEARCH_AGAIN_MS = 30_000L
    }
}
