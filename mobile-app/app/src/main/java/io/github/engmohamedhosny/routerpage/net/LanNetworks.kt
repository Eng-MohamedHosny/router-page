package io.github.engmohamedhosny.routerpage.net

import java.net.InetAddress
import java.net.Socket

/** An address and prefix length, e.g. the phone's own `192.168.1.23/24`. */
data class IpPrefix(val address: InetAddress, val length: Int) {
    fun contains(other: InetAddress): Boolean {
        val mine = address.address
        val theirs = other.address
        if (mine.size != theirs.size || length !in 1..mine.size * 8) return false
        val whole = length / 8
        for (i in 0 until whole) if (mine[i] != theirs[i]) return false
        val rest = length % 8
        if (rest == 0) return true
        val mask = (0xff shl (8 - rest)) and 0xff
        return (mine[whole].toInt() and mask) == (theirs[whole].toInt() and mask)
    }
}

/** One Wi-Fi or Ethernet network (never a VPN), with what the proxy and discovery need from it. */
interface LanNetwork {
    /** The interface name, for logs. */
    val name: String

    /** The phone's own addresses on this network. APIPA (169.254) shows up here. */
    val addresses: List<IpPrefix>

    /** Router candidates: the gateways of this network's routes (default-route gateways first). */
    val gateways: List<InetAddress>

    /** Gateways of this network's default routes, in route order and de-duplicated. */
    val defaultGateways: List<InetAddress>
        get() = emptyList()

    fun hasDefaultRoute(ipv6: Boolean): Boolean

    /** Pins an unconnected socket to this network. */
    fun bind(socket: Socket)

    /** Resolves a name with this network's DNS servers. */
    fun resolve(host: String): List<InetAddress>
}

interface LanNetworks {
    /** The usable networks right now. */
    fun current(): List<LanNetwork>

    /** Whether any VPN network is up, which is what makes a refused bind a lockdown. */
    val vpnActive: Boolean

    /** Whether any cellular (mobile data) network is up. */
    val cellularActive: Boolean
        get() = false
}
