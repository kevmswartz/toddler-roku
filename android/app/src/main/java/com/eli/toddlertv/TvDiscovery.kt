package com.eli.toddlertv

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.io.IOException
import java.net.Inet4Address
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Google TVs announce their remote service on the local network.
internal object TvDiscovery {
    data class Device(val ip: String, val name: String)

    private const val SERVICE = "_androidtvremote2._tcp."

    /** Takes a few seconds; call it off the main thread. */
    @Suppress("DEPRECATION") // The replacements need Android 14.
    fun findDevices(context: Context): List<Device> {
        val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        val found = ConcurrentLinkedQueue<NsdServiceInfo>()
        var failed = false
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { failed = true }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) { found.add(serviceInfo) }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
        }
        nsd.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, listener)
        try {
            Thread.sleep(3000)
        } finally {
            if (!failed) nsd.stopServiceDiscovery(listener)
        }
        if (failed) throw IOException("Could not search the network.")

        // Older Android can only look up one address at a time.
        val devices = found.distinctBy { it.serviceName }.take(16).mapNotNull { service ->
            val done = CountDownLatch(1)
            var device: Device? = null
            nsd.resolveService(service, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = done.countDown()
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    val address = serviceInfo.host as? Inet4Address
                    address?.hostAddress?.let { device = Device(it, serviceInfo.serviceName) }
                    done.countDown()
                }
            })
            done.await(2, TimeUnit.SECONDS)
            device
        }
        return devices.sortedBy { it.name.lowercase() }
    }
}
