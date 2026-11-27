package io.github.engmohamedhosny.routerpage.proxy

/**
 * Why the proxy refused or failed a request. Every response the proxy makes up for such a case
 * carries [HEADER] with [code], so the UI can show a matching error page
 * (`docs/mobile/m1a-notes.md`).
 */
enum class ProxyError(val code: String, val status: Int, val reason: String, val message: String) {
    OUT_OF_SCOPE("out-of-scope", 403, "Forbidden", "Only local network addresses are allowed."),
    DNS("dns", 502, "Bad Gateway", "The router's name could not be resolved."),
    UNREACHABLE("unreachable", 502, "Bad Gateway", "The router did not answer."),
    TIMEOUT("timeout", 504, "Gateway Timeout", "The router took too long to answer."),
    TLS_HANDSHAKE("tls-handshake", 502, "Bad Gateway", "The secure connection to the router could not be set up."),
    VPN_LOCKDOWN("vpn-lockdown", 502, "Bad Gateway", "A VPN is blocking local network access."),
    NO_LAN_NETWORK("no-lan-network", 502, "Bad Gateway", "There is no Wi-Fi or Ethernet network."),
    PIN_MISMATCH("pin-mismatch", 502, "Bad Gateway", "The router's certificate changed during sign-in."),
    BAD_RESPONSE("bad-response", 502, "Bad Gateway", "The router sent an invalid response."),
    ;

    companion object {
        const val HEADER = "X-RouterPage-Error"

        fun fromCode(code: String?): ProxyError? = entries.firstOrNull { it.code == code }
    }
}
