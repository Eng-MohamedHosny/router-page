package io.github.engmohamedhosny.routerpage.proxy

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** What kind of network an address belongs to. Only [PRIVATE] is ever in scope. */
enum class AddressClass { PRIVATE, LOOPBACK, LINK_LOCAL, PUBLIC, RESERVED }

sealed interface ScopeDecision {
    /** Dial [address] (the validated IP, never the name again). */
    data class Allowed(val address: InetAddress) : ScopeDecision

    data class Refused(val reason: String, val error: ProxyError = ProxyError.OUT_OF_SCOPE) : ScopeDecision
}

fun interface HostResolver {
    fun resolve(host: String): List<InetAddress>

    companion object {
        /** The system resolver. The app resolves through the bound network instead (`net.LanDialer`). */
        val SYSTEM = HostResolver { InetAddress.getAllByName(it).toList() }
    }
}

/**
 * The single authority on which targets the app may talk to (plan §3.2): RFC 1918, 100.64/10 and
 * fc00::/7. Link-local, public and (outside test builds) loopback targets are refused. A name is
 * resolved once here and the caller dials the address it gets back.
 */
class Scope(
    private val resolver: HostResolver = HostResolver.SYSTEM,
    /** Loopback is only for debug builds behind an explicit test flag, and for JVM tests. */
    @Volatile var allowLoopback: Boolean = false,
) {
    fun check(host: String): ScopeDecision {
        val name = normalizeHost(host)
        // InetAddress treats an empty name as loopback, so it must never reach the resolver.
        if (name.isEmpty() || name.any { it.isWhitespace() || it in "/\\@?#[]" }) {
            return ScopeDecision.Refused("bad-host")
        }
        val addresses = try {
            resolver.resolve(name)
        } catch (e: DialException) {
            return ScopeDecision.Refused(e.message ?: e.error.code, e.error)
        } catch (e: Exception) {
            return ScopeDecision.Refused("dns-failure", ProxyError.DNS)
        }
        if (addresses.isEmpty()) return ScopeDecision.Refused("no-address", ProxyError.DNS)
        // All answers must be in scope: a mixed public/private answer is the rebinding trick.
        for (address in addresses) {
            val cls = classify(address)
            val ok = cls == AddressClass.PRIVATE || (cls == AddressClass.LOOPBACK && allowLoopback)
            if (!ok) return ScopeDecision.Refused(cls.name.lowercase().replace('_', '-'))
        }
        // IPv4 first: LAN gear often answers only there.
        val chosen = addresses.firstOrNull { it is Inet4Address } ?: addresses.first()
        return ScopeDecision.Allowed(chosen)
    }

    companion object {
        fun classify(address: InetAddress): AddressClass = when (address) {
            is Inet4Address -> classifyV4(address.address, 0)
            is Inet6Address -> classifyV6(address.address)
            else -> AddressClass.RESERVED
        }

        private fun classifyV4(bytes: ByteArray, offset: Int): AddressClass {
            val a = bytes[offset].toInt() and 0xff
            val b = bytes[offset + 1].toInt() and 0xff
            return when {
                a == 10 -> AddressClass.PRIVATE
                a == 172 && b in 16..31 -> AddressClass.PRIVATE
                a == 192 && b == 168 -> AddressClass.PRIVATE
                a == 100 && b in 64..127 -> AddressClass.PRIVATE // 100.64/10
                a == 127 -> AddressClass.LOOPBACK
                a == 169 && b == 254 -> AddressClass.LINK_LOCAL // APIPA
                a == 0 || a >= 224 -> AddressClass.RESERVED
                else -> AddressClass.PUBLIC
            }
        }

        private fun classifyV6(bytes: ByteArray): AddressClass {
            fun zero(from: Int, to: Int) = (from until to).all { bytes[it] == 0.toByte() }
            val first = bytes[0].toInt() and 0xff
            val second = bytes[1].toInt() and 0xff
            return when {
                zero(0, 15) && bytes[15] == 1.toByte() -> AddressClass.LOOPBACK
                zero(0, 16) -> AddressClass.RESERVED
                // IPv4-mapped ::ffff:a.b.c.d is judged as the IPv4 address it carries.
                zero(0, 10) && bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte() -> classifyV4(bytes, 12)
                (first and 0xfe) == 0xfc -> AddressClass.PRIVATE // fc00::/7
                first == 0xfe && (second and 0xc0) == 0x80 -> AddressClass.LINK_LOCAL // fe80::/10
                first == 0xff -> AddressClass.RESERVED
                else -> AddressClass.PUBLIC
            }
        }
    }
}

/** Lower-case, without IPv6 brackets or a trailing dot, so hosts compare reliably. */
fun normalizeHost(host: String): String =
    host.removeSurrounding("[", "]").lowercase().removeSuffix(".")

private val IPV4_LITERAL = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

/** True for IPv4 dotted quads and anything with a colon (IPv6). Such hosts are never sent as SNI. */
fun isIpLiteral(host: String): Boolean {
    val h = normalizeHost(host)
    return IPV4_LITERAL.matches(h) || ':' in h
}

/** The address an IP literal names, without any lookup; null for anything else. */
fun parseIpLiteral(host: String): InetAddress? {
    val h = normalizeHost(host)
    // A string with a colon, or a valid dotted quad, is never looked up.
    val literal = ':' in h || (IPV4_LITERAL.matches(h) && h.split('.').all { it.toInt() <= 255 })
    return if (literal) runCatching { InetAddress.getByName(h) }.getOrNull() else null
}

data class Authority(val host: String, val port: Int) {
    override fun toString(): String = if (':' in host) "[$host]:$port" else "$host:$port"

    companion object {
        /** Parses `host`, `host:port` or `[v6]:port`; null when malformed. */
        fun parse(input: String, defaultPort: Int): Authority? {
            val host: String
            var portText: String? = null
            if (input.startsWith("[")) {
                val end = input.indexOf(']')
                if (end < 0) return null
                host = input.substring(1, end)
                val rest = input.substring(end + 1)
                if (rest.isNotEmpty()) {
                    if (!rest.startsWith(":")) return null
                    portText = rest.substring(1)
                }
            } else {
                val colon = input.lastIndexOf(':')
                if (colon >= 0) {
                    host = input.substring(0, colon)
                    portText = input.substring(colon + 1)
                    if (':' in host) return null // bare IPv6 without brackets
                } else {
                    host = input
                }
            }
            if (host.isEmpty() || host.any { it.isWhitespace() || it in "/\\@?#" }) return null
            val port = if (portText.isNullOrEmpty()) {
                defaultPort
            } else {
                if (portText.length > 5 || !portText.all { it in '0'..'9' }) return null
                portText.toInt()
            }
            if (port !in 1..65535) return null
            return Authority(host, port)
        }
    }
}
