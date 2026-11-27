package io.github.engmohamedhosny.routerpage.proxy

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** A connection to the LAN could not be made; [error] says why in the UI's terms. */
class DialException(val error: ProxyError, message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * How the proxy reaches the LAN: every upstream socket comes from here. The app uses
 * `net.LanDialer`, which binds to the Wi-Fi/Ethernet network (plan §3.5).
 */
interface Dialer {
    /**
     * A connected TCP socket to [address].
     *
     * @param onSocket sees the socket before the blocking connect, so a watchdog can close it.
     */
    @Throws(DialException::class)
    fun connect(address: InetAddress, port: Int, timeoutMillis: Int, onSocket: (Socket) -> Unit = {}): Socket
}

/** An unbound socket: the system picks the route. For JVM tests and loopback. */
object DirectDialer : Dialer {
    override fun connect(address: InetAddress, port: Int, timeoutMillis: Int, onSocket: (Socket) -> Unit): Socket {
        val socket = Socket()
        try {
            onSocket(socket)
            socket.connect(InetSocketAddress(address, port), timeoutMillis)
        } catch (e: IOException) {
            socket.closeQuietly()
            throw DialException(ProxyError.UNREACHABLE, "cannot connect: ${e.message}", e)
        }
        return socket
    }
}
