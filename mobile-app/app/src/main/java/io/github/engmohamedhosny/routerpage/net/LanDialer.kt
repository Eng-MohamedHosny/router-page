package io.github.engmohamedhosny.routerpage.net

import io.github.engmohamedhosny.routerpage.proxy.DialException
import io.github.engmohamedhosny.routerpage.proxy.Dialer
import io.github.engmohamedhosny.routerpage.proxy.DirectDialer
import io.github.engmohamedhosny.routerpage.proxy.HostResolver
import io.github.engmohamedhosny.routerpage.proxy.ProxyError
import io.github.engmohamedhosny.routerpage.proxy.closeQuietly
import io.github.engmohamedhosny.routerpage.proxy.parseIpLiteral
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.UnknownHostException

/**
 * Every upstream socket and name lookup goes through the Wi-Fi/Ethernet network that reaches the
 * target (plan §3.5), so a router without internet still works while mobile data is up. The
 * process itself is never bound.
 */
class LanDialer(
    private val networks: LanNetworks,
    private val newSocket: () -> Socket = ::Socket,
) : Dialer, HostResolver {

    override fun connect(address: InetAddress, port: Int, timeoutMillis: Int, onSocket: (Socket) -> Unit): Socket {
        // Loopback is only in scope in test builds, and no LAN network reaches it.
        if (address.isLoopbackAddress) return DirectDialer.connect(address, port, timeoutMillis, onSocket)
        val network = selectNetwork(address, networks.current())
            ?: throw DialException(ProxyError.NO_LAN_NETWORK, "no Wi-Fi or Ethernet network reaches ${address.hostAddress}")
        val socket = newSocket()
        try {
            onSocket(socket)
            bind(network, socket)
            try {
                socket.connect(InetSocketAddress(address, port), timeoutMillis)
            } catch (e: IOException) {
                if (networks.vpnActive && isPermissionDenied(e)) throw lockdown(e)
                throw DialException(ProxyError.UNREACHABLE, "cannot connect on ${network.name}: ${e.message}", e)
            }
        } catch (e: Throwable) {
            socket.closeQuietly()
            throw e
        }
        return socket
    }

    /** Names are looked up on the LAN networks, the ones with a default route first. */
    override fun resolve(host: String): List<InetAddress> {
        parseIpLiteral(host)?.let { return listOf(it) }
        val candidates = networks.current().sortedByDescending { it.hasDefaultRoute(false) || it.hasDefaultRoute(true) }
        if (candidates.isEmpty()) throw DialException(ProxyError.NO_LAN_NETWORK, "no Wi-Fi or Ethernet network")
        var failure: Exception? = null
        for (network in candidates) {
            try {
                val addresses = network.resolve(host)
                if (addresses.isNotEmpty()) return addresses
            } catch (e: IOException) {
                failure = e
            } catch (e: SecurityException) {
                failure = e
            }
        }
        // A VPN lockdown also breaks lookups: tell it apart from a name that does not exist.
        if (networks.vpnActive) {
            newSocket().let { probe ->
                try {
                    bind(candidates.first(), probe)
                } finally {
                    probe.closeQuietly()
                }
            }
        }
        throw failure ?: UnknownHostException(host)
    }

    private fun bind(network: LanNetwork, socket: Socket) {
        try {
            network.bind(socket)
        } catch (e: Exception) {
            // With a VPN up, a refused bind is its lockdown; without one the network just went away.
            if (networks.vpnActive) throw lockdown(e)
            throw DialException(ProxyError.UNREACHABLE, "cannot bind to ${network.name}: ${e.message}", e)
        }
    }

    private fun lockdown(cause: Exception) =
        DialException(ProxyError.VPN_LOCKDOWN, "a VPN blocks local network access: ${cause.message}", cause)

    private fun isPermissionDenied(e: Throwable): Boolean = generateSequence(e) { it.cause }.any {
        val message = it.message.orEmpty()
        "EPERM" in message || "Operation not permitted" in message
    }
}
