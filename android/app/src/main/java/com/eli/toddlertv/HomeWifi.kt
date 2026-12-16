package com.eli.toddlertv

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.Socket

/**
 * Keeps connections to the TV on the Wi-Fi. When the Wi-Fi has no internet, Android moves apps to
 * mobile data, which cannot reach the TV.
 */
internal class HomeWifi(context: Context) : Closeable {
    private val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    @Volatile private var wifi: Network? = null
    private val prepare: (Socket, String) -> Unit = ::useWifi

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { wifi = network }
        override fun onLost(network: Network) { if (wifi == network) wifi = null }
    }

    init {
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        // Asking for it, not just watching, also stops Android from dropping it.
        manager.requestNetwork(request, callback)
        TvSockets.prepare = prepare
    }

    private fun useWifi(socket: Socket, host: String) {
        val network = wifi ?: return
        // Only for an address on this Wi-Fi itself: a TV reached some other way, such as through a
        // VPN, keeps Android's own choice.
        val address = InetAddress.getByName(host)
        val here = manager.getLinkProperties(network)?.routes.orEmpty().any {
            !it.isDefaultRoute && it.gateway?.isAnyLocalAddress != false && it.matches(address)
        }
        if (!here) return
        try {
            network.bindSocket(socket)
        } catch (_: IOException) {
            // The Wi-Fi just went away, or a VPN does not allow it. Connect the usual way.
        }
    }

    override fun close() {
        manager.unregisterNetworkCallback(callback)
        // A newer screen may have taken over already.
        if (TvSockets.prepare === prepare) TvSockets.prepare = { _, _ -> }
    }
}
