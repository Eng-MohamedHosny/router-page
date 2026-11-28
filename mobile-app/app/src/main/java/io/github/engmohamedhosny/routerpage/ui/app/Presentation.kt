package io.github.engmohamedhosny.routerpage.ui.app

import io.github.engmohamedhosny.routerpage.discovery.CertParser
import io.github.engmohamedhosny.routerpage.discovery.DiscoveryResult
import io.github.engmohamedhosny.routerpage.discovery.RouterScheme
import io.github.engmohamedhosny.routerpage.discovery.TlsSummary
import io.github.engmohamedhosny.routerpage.proxy.UpstreamTlsInfo
import io.github.engmohamedhosny.routerpage.session.ShortBodyInfo
import io.github.engmohamedhosny.routerpage.signin.SavedRouter
import io.github.engmohamedhosny.routerpage.ui.components.RouterImage
import io.github.engmohamedhosny.routerpage.ui.components.RouterStatus
import io.github.engmohamedhosny.routerpage.ui.screens.common.RouterArtId
import io.github.engmohamedhosny.routerpage.ui.screens.onboarding.DiscoveredRouterOption
import io.github.engmohamedhosny.routerpage.ui.screens.routers.RouterCardUi
import io.github.engmohamedhosny.routerpage.ui.screens.settings.SavedSignInItem
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.DiagnosticsRow
import io.github.engmohamedhosny.routerpage.ui.screens.sheets.DiagnosticsValueTone
import io.github.engmohamedhosny.routerpage.ui.screens.start.StartRouter
import io.github.engmohamedhosny.routerpage.web.RouterError
import java.net.Inet4Address

/* Saved routers, discovery and diagnostics as the screens' state classes. Pure. */

fun matches(router: SavedRouter, query: String): Boolean {
    val text = query.trim()
    return text.isEmpty() ||
        router.name.contains(text, ignoreCase = true) ||
        router.address.contains(text, ignoreCase = true)
}

fun routerCards(
    routers: List<SavedRouter>,
    query: String,
    statuses: Map<String, RouterStatus>,
    icon: (String) -> RouterImage,
): List<RouterCardUi> = routers.filter { matches(it, query) }.map {
    RouterCardUi(
        id = it.id,
        name = it.name,
        ip = Addresses.display(Addresses.savedUrl(it)),
        image = icon(it.id),
        status = statuses[it.id] ?: RouterStatus.Checking,
        signInUser = if (it.hasPassword) it.user else null,
    )
}

fun startRouters(
    routers: List<SavedRouter>,
    statuses: Map<String, RouterStatus>,
    icon: (String) -> RouterImage,
): List<StartRouter> = routers.map {
    StartRouter(
        id = it.id,
        name = it.name,
        ip = Addresses.display(Addresses.savedUrl(it)),
        image = icon(it.id),
        online = statuses[it.id] == RouterStatus.Online,
    )
}

fun RouterImage.art(): RouterArtId = when (this) {
    RouterImage.White2c -> RouterArtId.White2c
    RouterImage.SetA3 -> RouterArtId.SetA3
    RouterImage.Black3c -> RouterArtId.Black3c
    RouterImage.SetA6 -> RouterArtId.SetA6
    RouterImage.Graphite3 -> RouterArtId.Graphite3
    RouterImage.Slate2 -> RouterArtId.Slate2
    RouterImage.SetB1 -> RouterArtId.SetB1
}

fun RouterArtId.image(): RouterImage =
    RouterImage.entries.firstOrNull { it.art() == this } ?: RouterImage.White2c

fun savedSignIns(routers: List<SavedRouter>, icon: (String) -> RouterImage): List<SavedSignInItem> =
    routers.filter { it.hasPassword }.map {
        SavedSignInItem(
            id = it.id,
            routerName = it.name,
            ip = Addresses.display(Addresses.savedUrl(it)),
            username = it.user,
            art = icon(it.id).art(),
        )
    }

/** The address a found router is opened at: its host, with the port only when it is not the usual one. */
fun foundAddress(result: DiscoveryResult): String {
    val host = if (result.address is Inet4Address) result.hostAddress else "[${result.hostAddress}]"
    val https = result.preferredScheme == RouterScheme.HTTPS
    val usual = if (https) 443 else 80
    return if (result.preferredPort == usual) host else "$host:${result.preferredPort}"
}

fun foundUrl(result: DiscoveryResult): String = "${result.preferredScheme.scheme}://${foundAddress(result)}"

fun discoveredOptions(
    found: List<DiscoveryResult>,
    gateways: Set<String>,
    fallbackName: String,
): List<DiscoveredRouterOption> = found
    .sortedByDescending { it.hostAddress in gateways }
    .map {
        DiscoveredRouterOption(
            ip = foundAddress(it),
            name = it.modelGuess ?: it.title?.takeIf(String::isNotBlank) ?: fallbackName,
            badge = when {
                it.hostAddress in gateways -> "Gateway"
                it.preferredScheme == RouterScheme.HTTPS -> "HTTPS"
                else -> "HTTP"
            },
        )
    }

/** What the proxy negotiated with the router, for the badge and Diagnostics. */
fun tlsSummary(info: UpstreamTlsInfo, nowMillis: Long = System.currentTimeMillis()): TlsSummary = TlsSummary(
    version = info.version,
    cipherSuite = info.cipherSuite,
    secureRenegotiation = info.secureRenegotiation,
    cert = info.certificateDer?.let { CertParser.parse(it, nowMillis) },
)

private val SAFE_DIAGNOSTIC_ERROR_CODE = Regex("""^[a-z][a-z0-9._-]{0,47}$""")

/** What the diagnostics sheet and its copy button know. */
data class DiagnosticsInfo(
    val https: Boolean,
    val tls: TlsSummary?,
    val signInOutcome: String?,
    val networkName: String?,
    val gateway: String?,
    val vpn: Boolean,
    val webViewVersion: String?,
    val shortBody: ShortBodyInfo? = null,
    val error: RouterError? = null,
)

fun diagnosticsRows(info: DiagnosticsInfo): List<DiagnosticsRow> = buildList {
    val tls = info.tls
    val version = shortTlsVersion(tls?.version)
    if (!info.https) {
        add(DiagnosticsRow("TLS version", "None (plain HTTP)", DiagnosticsValueTone.Warn))
    } else {
        add(
            DiagnosticsRow(
                "TLS version",
                version?.let { "TLS $it" } ?: "Not read",
                if (version == null || isLegacyTls(version)) DiagnosticsValueTone.Warn else DiagnosticsValueTone.Ok,
            ),
        )
        if (tls != null) {
            add(DiagnosticsRow("Cipher", tls.cipherSuite.removePrefix("TLS_")))
            val cert = tls.cert
            if (cert != null) {
                val problems = listOfNotNull(
                    "expired".takeIf { cert.isExpired },
                    "not yet valid".takeIf { cert.isNotYetValid },
                    "self-signed".takeIf { cert.isSelfSigned },
                )
                add(
                    DiagnosticsRow(
                        "Certificate",
                        problems.joinToString().ifEmpty { "Not verified" }.replaceFirstChar(Char::uppercase),
                        if (cert.isExpired) DiagnosticsValueTone.Bad else DiagnosticsValueTone.Warn,
                    ),
                )
                add(DiagnosticsRow("Issued to", cert.subject))
            }
            add(
                DiagnosticsRow(
                    "Secure renegotiation",
                    if (tls.secureRenegotiation) "Yes" else "No",
                    if (tls.secureRenegotiation) DiagnosticsValueTone.Ok else DiagnosticsValueTone.Warn,
                ),
            )
        }
    }
    info.signInOutcome?.let { add(DiagnosticsRow("Sign-in", it)) }
    info.shortBody?.let {
        add(DiagnosticsRow("Short body", "expected ${it.expected}, got ${it.got}", DiagnosticsValueTone.Warn))
    }
    info.error?.let { err ->
        val safeCode = err.code.trim().lowercase().takeIf { SAFE_DIAGNOSTIC_ERROR_CODE.matches(it) } ?: "unknown"
        val safeNetError = RouterError.normalizeNetError(err.netError)
        val value = if (safeNetError != null) "$safeCode ($safeNetError)" else safeCode
        add(DiagnosticsRow("Error", value, DiagnosticsValueTone.Bad))
    }
    add(DiagnosticsRow("Network", (info.networkName ?: "No Wi-Fi or Ethernet") + if (info.vpn) " · VPN on" else ""))
    info.gateway?.let { add(DiagnosticsRow("Gateway", it)) }
}

/**
 * The text of "Copy diagnostics". Sanitized: no router address, gateway, certificate name, user
 * name or page address.
 */
fun sanitizedDiagnostics(info: DiagnosticsInfo, appVersion: String, androidVersion: String): String = buildString {
    appendLine("Router Page $appVersion · Android $androidVersion · WebView ${info.webViewVersion ?: "unknown"}")
    for (row in diagnosticsRows(info)) {
        if (row.label == "Issued to" || row.label == "Gateway") continue
        appendLine("${row.label}: ${row.value}")
    }
}.trim()

fun fileSize(bytes: Long): String = when {
    bytes < 0 -> "Unknown size"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${(bytes + 512) / 1024} KB"
    else -> "${bytes / (1024 * 1024)}.${bytes % (1024 * 1024) * 10 / (1024 * 1024)} MB"
}
