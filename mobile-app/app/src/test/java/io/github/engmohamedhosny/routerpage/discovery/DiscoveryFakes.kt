package io.github.engmohamedhosny.routerpage.discovery

import io.github.engmohamedhosny.routerpage.net.IpPrefix
import io.github.engmohamedhosny.routerpage.net.LanDialer
import io.github.engmohamedhosny.routerpage.net.LanNetwork
import io.github.engmohamedhosny.routerpage.net.LanNetworks
import io.github.engmohamedhosny.routerpage.proxy.DialException
import io.github.engmohamedhosny.routerpage.proxy.Dialer
import io.github.engmohamedhosny.routerpage.proxy.HostResolver
import io.github.engmohamedhosny.routerpage.proxy.ProxyError
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

internal fun addr(literal: String): InetAddress = InetAddress.getByName(literal)

internal fun prefix(cidr: String): IpPrefix =
    IpPrefix(addr(cidr.substringBefore('/')), cidr.substringAfter('/').toInt())

/** Richer fake [LanNetwork] for discovery tests: supports gateways and multiple own prefixes. */
internal class FakeDiscoveryNetwork(
    override val name: String,
    override val addresses: List<IpPrefix> = emptyList(),
    override val gateways: List<InetAddress> = emptyList(),
    override val defaultGateways: List<InetAddress> = emptyList(),
    private val defaultV4: Boolean = (defaultGateways + gateways).any { it.address.size == 4 },
    private val defaultV6: Boolean = (defaultGateways + gateways).any { it.address.size == 16 },
    private val dns: Map<String, List<InetAddress>> = emptyMap(),
    var bindFailure: IOException? = null,
) : LanNetwork {
    val boundSockets = CopyOnWriteArrayList<Socket>()
    val dnsLookups = CopyOnWriteArrayList<String>()

    override fun hasDefaultRoute(ipv6: Boolean): Boolean = if (ipv6) defaultV6 else defaultV4

    override fun bind(socket: Socket) {
        bindFailure?.let { throw it }
        boundSockets += socket
    }

    override fun resolve(host: String): List<InetAddress> {
        dnsLookups += host
        return dns[host] ?: throw UnknownHostException(host)
    }
}

internal class FakeDiscoveryLan(
    var networks: List<LanNetwork> = emptyList(),
    override var vpnActive: Boolean = false,
    override var cellularActive: Boolean = false,
) : LanNetworks {
    override fun current(): List<LanNetwork> = networks
}

/**
 * A socket backed by [LanDialer] that remaps `(privateIp, port)` endpoints to local loopback ports
 * (e.g. a `MockRouter` or `ScriptedServer`), or simulates a blackhole / refused port.
 */
internal class RemappingSocket(
    private val route: (InetSocketAddress) -> SocketAction,
    private val onAttempt: (InetSocketAddress) -> Unit = {},
) : Socket() {
    sealed interface SocketAction {
        data class ForwardToLoopback(val port: Int) : SocketAction
        data object Refuse : SocketAction
        data class Stall(val closedLatch: CountDownLatch = CountDownLatch(1)) : SocketAction
    }

    @Volatile private var closedFlag = false
    private val closeLatch = CountDownLatch(1)

    override fun connect(endpoint: SocketAddress, timeout: Int) {
        val target = endpoint as InetSocketAddress
        onAttempt(target)
        when (val action = route(target)) {
            is SocketAction.ForwardToLoopback -> {
                super.connect(InetSocketAddress(addr("127.0.0.1"), action.port), timeout)
            }
            SocketAction.Refuse -> {
                throw java.net.ConnectException("Connection refused: ${target.address.hostAddress}:${target.port}")
            }
            is SocketAction.Stall -> {
                val waitMs = if (timeout > 0) timeout.toLong() else 60_000L
                val closed = try {
                    closeLatch.await(waitMs, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    action.closedLatch.countDown()
                    throw IOException("interrupted")
                }
                if (closed || closedFlag) {
                    action.closedLatch.countDown()
                    throw java.net.SocketException("Socket closed")
                }
                throw SocketTimeoutException("connect timed out")
            }
        }
    }

    override fun close() {
        closedFlag = true
        closeLatch.countDown()
        super.close()
    }
}

/** Creates a real [LanDialer] backed by [lan] whose sockets route through [route]. */
internal fun remappingLanDialer(
    lan: LanNetworks,
    attempts: MutableList<InetSocketAddress> = CopyOnWriteArrayList(),
    route: (InetSocketAddress) -> RemappingSocket.SocketAction,
): LanDialer = LanDialer(lan) {
    RemappingSocket(route = route, onAttempt = { attempts += it })
}

/**
 * Counting [Dialer] + [HostResolver] wrapper for asserting bounded concurrency and attempt counts
 * without touching `LanDialer`.
 */
internal class TrackingDialer(
    private val delegate: Dialer,
    private val resolverDelegate: HostResolver? = delegate as? HostResolver,
) : Dialer, HostResolver {
    val active = AtomicInteger(0)
    val peakActive = AtomicInteger(0)
    val totalConnects = AtomicInteger(0)
    val dialedTargets = CopyOnWriteArrayList<Pair<String, Int>>()

    override fun connect(address: InetAddress, port: Int, timeoutMillis: Int, onSocket: (Socket) -> Unit): Socket {
        totalConnects.incrementAndGet()
        dialedTargets += (address.hostAddress!! to port)
        val cur = active.incrementAndGet()
        peakActive.accumulateAndGet(cur, ::maxOf)
        return try {
            val sock = delegate.connect(address, port, timeoutMillis) { raw ->
                onSocket(raw)
            }
            object : Socket() {
                private val released = java.util.concurrent.atomic.AtomicBoolean(false)
                private fun release() {
                    if (released.compareAndSet(false, true)) active.decrementAndGet()
                }
                override fun getInputStream() = sock.getInputStream()
                override fun getOutputStream() = sock.getOutputStream()
                override fun setSoTimeout(timeout: Int) { sock.soTimeout = timeout }
                override fun getSoTimeout() = sock.soTimeout
                override fun setTcpNoDelay(on: Boolean) { sock.tcpNoDelay = on }
                override fun getTcpNoDelay() = sock.tcpNoDelay
                override fun isClosed() = sock.isClosed
                override fun close() {
                    try {
                        sock.close()
                    } finally {
                        release()
                    }
                }
            }
        } catch (e: Throwable) {
            active.decrementAndGet()
            throw e
        }
    }

    override fun resolve(host: String): List<InetAddress> =
        resolverDelegate?.resolve(host)
            ?: throw DialException(ProxyError.DNS, "no resolver")
}
