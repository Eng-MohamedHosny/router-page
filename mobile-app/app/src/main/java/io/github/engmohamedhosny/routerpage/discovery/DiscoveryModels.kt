package io.github.engmohamedhosny.routerpage.discovery

import io.github.engmohamedhosny.routerpage.net.IpPrefix
import java.net.InetAddress

/** One IP subnet derived from a [io.github.engmohamedhosny.routerpage.net.LanNetwork]'s own address. */
data class SubnetInfo(
    val ownAddress: InetAddress,
    val networkAddress: InetAddress,
    val prefixLength: Int,
) {
    /** Standard CIDR notation, e.g. `192.168.1.0/24`. */
    val cidr: String get() = "${networkAddress.hostAddress}/$prefixLength"
}

/** What discovery reads from a single tracked Wi-Fi or Ethernet network. */
data class LanSummary(
    val name: String,
    /** Private gateways reported for this network, IPv4 first, de-duplicated. */
    val gateways: List<InetAddress>,
    /** Subnets derived from this network's private own addresses. */
    val subnets: List<SubnetInfo>,
    /** All own addresses reported by the network (including link-local / APIPA). */
    val ownAddresses: List<IpPrefix>,
    val hasDefaultRouteV4: Boolean,
    val hasDefaultRouteV6: Boolean,
    val hasApipa: Boolean,
)

/**
 * Typed snapshot of the device's LAN readiness for the start screen (plan §4).
 *
 * [vpnPresent] is carried on every state because a split-tunnel VPN may be active while Wi-Fi is
 * still usable; an Always-On VPN lockdown surfaces separately as [DiscoveryEvent.VpnLockdown] or
 * [UnreachableReason.VPN_LOCKDOWN] when socket binding is refused.
 */
sealed interface NetworkState {
    val vpnPresent: Boolean

    /** No Wi-Fi or Ethernet network is up, and mobile data is not active. */
    data class NoLan(
        override val vpnPresent: Boolean,
    ) : NetworkState

    /** No Wi-Fi or Ethernet network is up, while mobile data is active. */
    data class MobileDataOnly(
        override val vpnPresent: Boolean,
    ) : NetworkState

    /**
     * Wi-Fi/Ethernet is connected, but only received an APIPA (`169.254.x.x`) IPv4 address and no
     * usable private LAN address.
     */
    data class Apipa(
        val networks: List<LanSummary>,
        val apipaAddresses: List<InetAddress>,
        override val vpnPresent: Boolean,
    ) : NetworkState

    /** At least one tracked Wi-Fi/Ethernet network is available for discovery. */
    data class Ready(
        val networks: List<LanSummary>,
        override val vpnPresent: Boolean,
        /** Non-empty when a secondary interface is in APIPA while another interface is usable. */
        val apipaAddresses: List<InetAddress> = emptyList(),
    ) : NetworkState
}

enum class RouterScheme(val scheme: String) {
    HTTPS("https"),
    HTTP("http"),
}

/** Summary of the router's leaf X.509 certificate for the discovery badge and diagnostics. */
data class CertSummary(
    val subject: String,
    val issuer: String,
    val notBeforeMillis: Long,
    val notAfterMillis: Long,
    val sha256Hex: String,
    val isExpired: Boolean,
    val isNotYetValid: Boolean,
    val isSelfSigned: Boolean,
)

/** What the single rung-1 legacy TLS handshake observed on the router. */
data class TlsSummary(
    /** Negotiated protocol label, e.g. `"TLS 1.0"`, `"TLS 1.1"`, `"TLS 1.2"`. */
    val version: String,
    /** Negotiated cipher suite name, e.g. `"TLS_RSA_WITH_AES_256_CBC_SHA"`. */
    val cipherSuite: String,
    val secureRenegotiation: Boolean,
    val cert: CertSummary?,
)

/** One answering router found during discovery. */
data class DiscoveryResult(
    val address: InetAddress,
    /** Open TCP ports in probe priority order (e.g. `[443, 80]`). */
    val openPorts: List<Int>,
    /** `HTTPS` if an HTTPS port answered, else `HTTP`. */
    val preferredScheme: RouterScheme,
    val preferredPort: Int,
    val tls: TlsSummary?,
    val title: String?,
    val serverHeader: String?,
    /** Best-effort human label / model guess (e.g. `"Huawei HG531"`, `"Zyxel VMG3625"`). */
    val modelGuess: String?,
    /** Fastest TCP connect round-trip time in milliseconds. */
    val roundTripMillis: Long,
) {
    val hostAddress: String get() = address.hostAddress ?: address.toString()
}

/** Streamed events from [Prober.discover]. */
sealed interface DiscoveryEvent {
    data class State(val networkState: NetworkState) : DiscoveryEvent
    data class Found(val result: DiscoveryResult) : DiscoveryEvent
    data class VpnLockdown(val detail: String?) : DiscoveryEvent
}

/** One port to probe, paired with whether it speaks TLS. */
data class ProbePort(val port: Int, val isHttps: Boolean)

/** Tuning knobs for [Prober.probe] and [Prober.discover]. */
data class ProbeOptions(
    /** When true, also probe `:8443` (HTTPS) and `:8080` (HTTP) in addition to `:443` and `:80`. */
    val includeAlternatePorts: Boolean = false,
    val connectTimeoutMillis: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    val readTimeoutMillis: Int = DEFAULT_READ_TIMEOUT_MS,
    val maxConcurrentSockets: Int = DEFAULT_MAX_CONCURRENCY,
    val maxResponseBytes: Int = DEFAULT_MAX_RESPONSE_BYTES,
) {
    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS = 1_500
        const val DEFAULT_READ_TIMEOUT_MS = 1_500
        const val DEFAULT_MAX_CONCURRENCY = 8
        const val DEFAULT_MAX_RESPONSE_BYTES = 16 * 1024

        val STANDARD_PORTS = listOf(
            ProbePort(443, isHttps = true),
            ProbePort(80, isHttps = false),
        )
        val ALTERNATE_PORTS = listOf(
            ProbePort(8443, isHttps = true),
            ProbePort(8080, isHttps = false),
        )
    }
}

/** Why a single saved router address did not answer [Prober.checkConnection]. */
enum class UnreachableReason {
    TIMEOUT,
    REFUSED,
    UNREACHABLE,
    NO_LAN_NETWORK,
    VPN_LOCKDOWN,
    OUT_OF_SCOPE,
    DNS_FAILURE,
    INVALID_ADDRESS,
}

/** Outcome of "Check connection" for one saved router address. */
sealed interface ConnectionCheckResult {
    data class Answered(
        val address: InetAddress,
        val roundTripMillis: Long,
        val openPorts: List<Int>,
        val preferredScheme: RouterScheme,
        val preferredPort: Int,
    ) : ConnectionCheckResult {
        val summary: String get() = "answered in $roundTripMillis ms"
    }

    data class NotAnswering(
        val reason: UnreachableReason,
        val detail: String? = null,
    ) : ConnectionCheckResult
}
