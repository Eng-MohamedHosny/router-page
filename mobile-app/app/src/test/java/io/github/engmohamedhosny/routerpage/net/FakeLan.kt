package io.github.engmohamedhosny.routerpage.net

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList

fun ip(literal: String): InetAddress = InetAddress.getByName(literal)

class FakeNetwork(
    override val name: String,
    prefix: String? = null,
    private val defaultV4: Boolean = false,
    private val defaultV6: Boolean = false,
    private val names: Map<String, String> = emptyMap(),
    var bindFailure: IOException? = null,
    override val gateways: List<InetAddress> = emptyList(),
    override val defaultGateways: List<InetAddress> = emptyList(),
) : LanNetwork {
    override val addresses: List<IpPrefix> =
        listOfNotNull(prefix?.let { IpPrefix(ip(it.substringBefore('/')), it.substringAfter('/').toInt()) })

    val bound = CopyOnWriteArrayList<Socket>()
    val lookups = CopyOnWriteArrayList<String>()

    override fun hasDefaultRoute(ipv6: Boolean) = if (ipv6) defaultV6 else defaultV4

    override fun bind(socket: Socket) {
        bindFailure?.let { throw it }
        bound += socket
    }

    override fun resolve(host: String): List<InetAddress> {
        lookups += host
        return listOf(ip(names[host] ?: throw UnknownHostException(host)))
    }
}

class FakeLan(
    var networks: List<LanNetwork> = emptyList(),
    override var vpnActive: Boolean = false,
    override var cellularActive: Boolean = false,
) : LanNetworks {
    override fun current() = networks
}

/** Pretends the LAN: any target is really the same port on loopback. */
class LoopbackSocket(private val failure: IOException? = null) : Socket() {
    var asked: InetSocketAddress? = null

    override fun connect(endpoint: SocketAddress, timeout: Int) {
        asked = endpoint as InetSocketAddress
        failure?.let { throw it }
        super.connect(InetSocketAddress(ip("127.0.0.1"), asked!!.port), timeout)
    }
}
