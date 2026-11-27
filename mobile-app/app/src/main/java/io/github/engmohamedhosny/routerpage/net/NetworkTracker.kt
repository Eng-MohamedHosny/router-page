package io.github.engmohamedhosny.routerpage.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Socket

/**
 * Follows the Wi-Fi/Ethernet networks and whether a VPN is up (plan §3.5), with
 * `ACCESS_NETWORK_STATE` only. One per process: start it once and keep it.
 *
 * The callbacks are the only Android-specific part; the bookkeeping is [LanStore].
 */
class NetworkTracker private constructor(
    private val connectivity: ConnectivityManager,
    private val store: LanStore,
    private val log: (String) -> Unit,
) : LanNetworks by store {

    constructor(context: Context, log: (String) -> Unit = {}) : this(
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager,
        LanStore(),
        log,
    )

    private val lanCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            // Before Android 8 an existing network may only ever be announced, so ask for the rest.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                connectivity.getLinkProperties(network)?.let { publish(network, it) }
            }
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
            publish(network, linkProperties)

        override fun onLost(network: Network) {
            store.remove(network)
            log("network lost: $network")
        }
    }

    private val vpnCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = store.vpnUp(network)

        override fun onLost(network: Network) = store.vpnDown(network)
    }

    private val cellularCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = store.cellularUp(network)

        override fun onLost(network: Network) = store.cellularDown(network)
    }

    private var started = false

    @Synchronized
    fun start() {
        if (started) return
        started = true
        store.expectReports(FIRST_REPORT_MILLIS)
        // VPN first: a bind that fails right away must already know about it.
        val vpn = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            .build()
        connectivity.registerNetworkCallback(vpn, vpnCallback)
        // Cellular data (INTERNET capability avoids IMS/VoLTE/MMS signalling networks; VALIDATED
        // is removed so an unvalidated SIM data network still registers as mobile data).
        val cellular = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            .build()
        connectivity.registerNetworkCallback(cellular, cellularCallback)
        // Either transport. A router that offers no internet access must still count; NOT_VPN
        // stays in the request, so a VPN never does.
        val lan = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            .build()
        connectivity.registerNetworkCallback(lan, lanCallback)
    }

    @Synchronized
    fun stop() {
        if (!started) return
        started = false
        connectivity.unregisterNetworkCallback(lanCallback)
        connectivity.unregisterNetworkCallback(vpnCallback)
        connectivity.unregisterNetworkCallback(cellularCallback)
    }

    private fun publish(network: Network, properties: LinkProperties) {
        val added = AndroidLanNetwork(network, properties)
        store.put(network, added)
        log("network ${added.name}: ${added.addresses.size} address(es), ${added.gateways.size} gateway(s)")
    }

    private class AndroidLanNetwork(private val network: Network, properties: LinkProperties) : LanNetwork {
        override val name: String = properties.interfaceName ?: network.toString()

        override val addresses: List<IpPrefix> =
            properties.linkAddresses.map { IpPrefix(it.address, it.prefixLength) }

        override val defaultGateways: List<InetAddress> =
            properties.routes
                .filter { it.isDefaultRoute }
                .mapNotNull { it.gateway }
                .filterNot { it.isAnyLocalAddress }
                .distinct()

        override val gateways: List<InetAddress> = (
            defaultGateways + properties.routes
                .filterNot { it.isDefaultRoute }
                .mapNotNull { it.gateway }
                .filterNot { it.isAnyLocalAddress }
            ).distinct()

        private val defaultFamilies: Set<Boolean> =
            properties.routes.filter { it.isDefaultRoute }.map { it.destination.address is Inet6Address }.toSet()

        override fun hasDefaultRoute(ipv6: Boolean): Boolean = ipv6 in defaultFamilies

        override fun bind(socket: Socket) = network.bindSocket(socket)

        override fun resolve(host: String): List<InetAddress> = network.getAllByName(host).toList()
    }

    private companion object {
        const val FIRST_REPORT_MILLIS = 1_500L
    }
}
