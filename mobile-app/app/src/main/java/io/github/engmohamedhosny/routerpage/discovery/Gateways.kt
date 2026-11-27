package io.github.engmohamedhosny.routerpage.discovery

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.github.engmohamedhosny.routerpage.net.IpPrefix
import io.github.engmohamedhosny.routerpage.net.LanNetwork
import io.github.engmohamedhosny.routerpage.net.LanNetworks
import io.github.engmohamedhosny.routerpage.proxy.AddressClass
import io.github.engmohamedhosny.routerpage.proxy.Scope
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Reads the tracked non-VPN Wi-Fi/Ethernet networks, VPN state, and cellular state from
 * [LanNetworks], classifies the device's LAN readiness for the UI, and produces de-duplicated
 * private-only router candidates (plan §4).
 */
class Gateways(
    private val networks: LanNetworks,
) {
    /**
     * Source-compatible secondary constructor; [LanNetworks.cellularActive] is now tracked directly
     * by `NetworkTracker`.
     */
    @Deprecated(
        message = "Pass only networks; LanNetworks.cellularActive is tracked directly.",
        replaceWith = ReplaceWith("Gateways(networks)"),
    )
    constructor(
        networks: LanNetworks,
        mobileDataActive: () -> Boolean,
    ) : this(
        object : LanNetworks by networks {
            override val cellularActive: Boolean
                get() = networks.cellularActive || mobileDataActive()
        },
    )

    /** Classifies the current LAN state (no LAN, mobile-data-only, APIPA, or ready; plus VPN flag). */
    fun inspect(): NetworkState = inspect(
        networks = networks.current(),
        vpnActive = networks.vpnActive,
        mobileDataActive = networks.cellularActive,
    )

    /**
     * Private-only, de-duplicated probe candidates across all tracked networks (default-route
     * gateways first, then other gateways, followed by `.1`, `.254`, `.250` of each usable subnet).
     * Returns empty when not [NetworkState.Ready].
     */
    fun candidates(): List<InetAddress> {
        val current = networks.current()
        val state = inspect(current, networks.vpnActive, networks.cellularActive)
        if (state !is NetworkState.Ready) return emptyList()
        return candidatesFor(current)
    }

    companion object {
        private val COMMON_LAST_OCTETS = intArrayOf(1, 254, 250)

        /**
         * Kept for source compatibility; `NetworkTracker` tracks `TRANSPORT_CELLULAR` directly via
         * [LanNetworks.cellularActive].
         */
        @Deprecated("NetworkTracker now exposes LanNetworks.cellularActive directly.")
        fun mobileDataProbe(context: Context): () -> Boolean {
            val appContext = context.applicationContext
            val connectivity = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            return {
                runCatching {
                    val active = connectivity?.activeNetwork
                    val caps = active?.let { connectivity.getNetworkCapabilities(it) }
                    caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
                }.getOrDefault(false)
            }
        }

        fun inspect(
            networks: List<LanNetwork>,
            vpnActive: Boolean,
            mobileDataActive: Boolean = false,
        ): NetworkState {
            if (networks.isEmpty()) {
                return if (mobileDataActive) {
                    NetworkState.MobileDataOnly(vpnPresent = vpnActive)
                } else {
                    NetworkState.NoLan(vpnPresent = vpnActive)
                }
            }

            val summaries = networks.map(::summarize)
            val apipaAddresses = networks
                .flatMap { it.addresses }
                .map { it.address }
                .filter(::isApipa)
                .distinct()
            val hasPrivateAddress = networks.any { net ->
                net.addresses.any { Scope.classify(it.address) == AddressClass.PRIVATE }
            }

            if (apipaAddresses.isNotEmpty() && !hasPrivateAddress) {
                return NetworkState.Apipa(
                    networks = summaries,
                    apipaAddresses = apipaAddresses,
                    vpnPresent = vpnActive,
                )
            }

            return NetworkState.Ready(
                networks = summaries,
                vpnPresent = vpnActive,
                apipaAddresses = apipaAddresses,
            )
        }

        /** Summarizes one [LanNetwork]: its private gateways (default-route first), private subnets, and APIPA flag. */
        fun summarize(network: LanNetwork): LanSummary {
            val privateGateways = orderedGateways(network)
                .filter { Scope.classify(it) == AddressClass.PRIVATE }

            val privateSubnets = network.addresses
                .filter { Scope.classify(it.address) == AddressClass.PRIVATE }
                .mapNotNull(::subnetOf)
                .distinct()

            val hasApipa = network.addresses.any { isApipa(it.address) }

            return LanSummary(
                name = network.name,
                gateways = privateGateways,
                subnets = privateSubnets,
                ownAddresses = network.addresses,
                hasDefaultRouteV4 = network.hasDefaultRoute(ipv6 = false),
                hasDefaultRouteV6 = network.hasDefaultRoute(ipv6 = true),
                hasApipa = hasApipa,
            )
        }

        private fun orderedGateways(network: LanNetwork): List<InetAddress> {
            val defaultSet = network.defaultGateways.toSet()
            val combined = (network.defaultGateways + network.gateways).distinct()
            return combined.sortedWith(
                compareBy<InetAddress>(
                    { if (it in defaultSet) 0 else 1 },
                    { if (it is Inet4Address) 0 else 1 },
                ),
            )
        }

        /** True for IPv4 link-local / APIPA (`169.254.0.0/16`). */
        fun isApipa(address: InetAddress): Boolean =
            address is Inet4Address && Scope.classify(address) == AddressClass.LINK_LOCAL

        /** Computes the masked network address for [prefix], or null if [prefix.length] is invalid. */
        fun subnetOf(prefix: IpPrefix): SubnetInfo? {
            val bytes = prefix.address.address.copyOf()
            val maxBits = bytes.size * 8
            if (prefix.length !in 0..maxBits) return null
            val whole = prefix.length / 8
            val rem = prefix.length % 8
            if (whole < bytes.size) {
                if (rem > 0) {
                    val mask = (0xff shl (8 - rem)) and 0xff
                    bytes[whole] = (bytes[whole].toInt() and mask).toByte()
                    for (i in (whole + 1) until bytes.size) bytes[i] = 0
                } else {
                    for (i in whole until bytes.size) bytes[i] = 0
                }
            }
            val networkAddress = InetAddress.getByAddress(bytes)
            return SubnetInfo(prefix.address, networkAddress, prefix.length)
        }

        /** De-duplicated, private-only probe candidates derived from a [NetworkState] snapshot. */
        fun candidatesFor(state: NetworkState): List<InetAddress> {
            if (state !is NetworkState.Ready) return emptyList()
            val ownAcrossAll = state.networks.flatMap { it.ownAddresses }.map { it.address }.toSet()
            val out = LinkedHashSet<InetAddress>()
            for (summary in state.networks) {
                for (candidate in candidatesForSummary(summary)) {
                    if (candidate !in ownAcrossAll) out.add(candidate)
                }
            }
            return out.toList()
        }

        /** De-duplicated, private-only probe candidates across all [networks], preserving order. */
        fun candidatesFor(networks: List<LanNetwork>): List<InetAddress> {
            val ownAcrossAll = networks.flatMap { it.addresses }.map { it.address }.toSet()
            val out = LinkedHashSet<InetAddress>()
            for (network in networks) {
                for (candidate in candidatesFor(network)) {
                    if (candidate !in ownAcrossAll) out.add(candidate)
                }
            }
            return out.toList()
        }

        private fun candidatesForSummary(summary: LanSummary): List<InetAddress> =
            candidatesFromParts(summary.ownAddresses, summary.gateways)

        /**
         * Candidates for one [network]:
         * 1. Private gateway(s), default-route gateways first, IPv4 before IPv6 within each tier;
         * 2. `.1`, `.254`, `.250` of its `/24` (and for prefixes `< /24` like `/16`, also the
         *    gateway's `/24` and subnet base `.1`; for prefixes `> /24` like `/30`, strictly bounded
         *    to usable host addresses inside the prefix, never emitting addresses outside the subnet
         *    or network/broadcast addresses).
         *
         * Always excludes the device's own addresses and any non-private address.
         */
        fun candidatesFor(network: LanNetwork): List<InetAddress> =
            candidatesFromParts(network.addresses, orderedGateways(network))

        private fun candidatesFromParts(
            addresses: List<IpPrefix>,
            orderedGateways: List<InetAddress>,
        ): List<InetAddress> {
            val ownAddresses = addresses.map { it.address }.toSet()
            val result = LinkedHashSet<InetAddress>()

            fun tryAdd(candidate: InetAddress) {
                if (candidate in ownAddresses) return
                if (Scope.classify(candidate) != AddressClass.PRIVATE) return
                result.add(candidate)
            }

            for (gw in orderedGateways) {
                tryAdd(gw)
            }

            val privateV4Prefixes = addresses.filter {
                it.address is Inet4Address && Scope.classify(it.address) == AddressClass.PRIVATE && it.length in 1..32
            }

            for (prefix in privateV4Prefixes) {
                for (candidate in subnetCandidatesV4(prefix, orderedGateways)) {
                    tryAdd(candidate)
                }
            }

            // If Android reported a private IPv4 gateway without a private IPv4 own address, still
            // include the standard .1/.254/.250 addresses of the gateway's /24.
            if (privateV4Prefixes.isEmpty()) {
                for (gw in orderedGateways.filterIsInstance<Inet4Address>()) {
                    if (Scope.classify(gw) != AddressClass.PRIVATE) continue
                    for (last in COMMON_LAST_OCTETS) {
                        tryAdd(withLastOctet(gw, last))
                    }
                }
            }

            // Include any private IPv6 gateways (already added above); never enumerate IPv6 subnets.
            return result.toList()
        }

        private fun subnetCandidatesV4(
            prefix: IpPrefix,
            gateways: List<InetAddress>,
        ): List<InetAddress> {
            val len = prefix.length
            val ownInt = ipv4ToUnsignedInt(prefix.address as Inet4Address)
            if (len == 32) return emptyList()
            if (len == 31) {
                // RFC 3021 point-to-point link: only two addresses exist, the other is our peer.
                return listOf(unsignedIntToIpv4(ownInt xor 1L))
            }

            val mask = (0xFFFF_FFFFL shl (32 - len)) and 0xFFFF_FFFFL
            val networkInt = ownInt and mask
            val broadcastInt = networkInt or (mask.inv() and 0xFFFF_FFFFL)
            fun isUsableHost(ipInt: Long): Boolean = ipInt > networkInt && ipInt < broadcastInt

            val out = LinkedHashSet<InetAddress>()
            fun addIfUsable(ipInt: Long) {
                if (isUsableHost(ipInt)) out.add(unsignedIntToIpv4(ipInt))
            }

            fun addSlash24Candidates(baseIpInt: Long) {
                val base24 = baseIpInt and 0xFFFF_FF00L
                for (last in COMMON_LAST_OCTETS) {
                    addIfUsable(base24 or last.toLong())
                }
            }

            when {
                len < 24 -> {
                    // Larger subnet (e.g. /16): never scan the whole space; probe the gateway's /24
                    // (if inside the prefix), the device's own /24, and the subnet's first host.
                    for (gw in gateways.filterIsInstance<Inet4Address>()) {
                        if (Scope.classify(gw) == AddressClass.PRIVATE && prefix.contains(gw)) {
                            addSlash24Candidates(ipv4ToUnsignedInt(gw))
                        }
                    }
                    addSlash24Candidates(ownInt)
                    addIfUsable(networkInt + 1L)
                }

                len == 24 -> {
                    addSlash24Candidates(ownInt)
                }

                else -> {
                    // Narrower subnet (/25../30): first host first, then any of .1/.254/.250 that
                    // actually fall inside the subnet, plus the last usable host.
                    addIfUsable(networkInt + 1L)
                    addSlash24Candidates(ownInt)
                    addIfUsable(broadcastInt - 1L)
                }
            }

            return out.toList()
        }

        private fun withLastOctet(address: Inet4Address, lastOctet: Int): InetAddress {
            val bytes = address.address.copyOf()
            bytes[3] = lastOctet.toByte()
            return InetAddress.getByAddress(bytes)
        }

        private fun ipv4ToUnsignedInt(address: Inet4Address): Long {
            val b = address.address
            return ((b[0].toLong() and 0xff) shl 24) or
                ((b[1].toLong() and 0xff) shl 16) or
                ((b[2].toLong() and 0xff) shl 8) or
                (b[3].toLong() and 0xff)
        }

        private fun unsignedIntToIpv4(value: Long): InetAddress = InetAddress.getByAddress(
            byteArrayOf(
                ((value ushr 24) and 0xff).toByte(),
                ((value ushr 16) and 0xff).toByte(),
                ((value ushr 8) and 0xff).toByte(),
                (value and 0xff).toByte(),
            ),
        )

        /** Formats an address as a valid HTTP `Host` header value (brackets around IPv6). */
        internal fun formatHostHeader(address: InetAddress, port: Int, isHttps: Boolean): String {
            val literal = address.hostAddress ?: address.toString()
            val bracketed = if (address is Inet6Address) "[$literal]" else literal
            val defaultPort = if (isHttps) 443 else 80
            return if (port == defaultPort) bracketed else "$bracketed:$port"
        }
    }
}
