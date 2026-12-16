package com.eli.toddlertv

import java.net.InetSocketAddress
import java.net.Socket

/** Opens every connection to the TV. Has no Android imports, so [TvProtocol.kt] stays testable. */
internal object TvSockets {
    /** Gets each new socket and the address it is for, before it connects. See [HomeWifi]. */
    @Volatile var prepare: (Socket, String) -> Unit = { _, _ -> }

    fun connect(host: String, port: Int, timeoutMs: Int): Socket {
        val socket = Socket()
        try {
            prepare(socket, host)
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            return socket
        } catch (error: Exception) {
            socket.close()
            throw error
        }
    }
}
