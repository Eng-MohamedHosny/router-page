package io.github.engmohamedhosny.routerpage

import android.util.Log

/**
 * One log tag for the whole app. Nothing here may ever receive a password or the proxy credential.
 *
 * Release redaction policy:
 * - In release builds (`!BuildConfig.DEBUG`), NEVER log hosts/IPs, URLs, paths, cipher names,
 *   realms, or page titles — only coarse event codes.
 * - In debug builds (`BuildConfig.DEBUG`), detailed diagnostic text is preserved (with URLs still
 *   passed through `redactUrl` so userinfo/query/fragment are never logged).
 */
object RpLog {
    const val TAG = "RouterPage"

    private val COARSE_EVENT_CODE = Regex("""^[a-z][a-z0-9._-]{1,47}$""")

    /**
     * Structured event logging.
     * - Debug builds log `"$code: ${detail()}"` (or `"$code"` when [detail] is null).
     * - Release builds never invoke [detail] and log only the coarse [code].
     */
    fun event(code: String, detail: (() -> String)? = null) {
        val line = formatEvent(code, detail, BuildConfig.DEBUG) ?: return
        Log.i(TAG, line)
    }

    /**
     * Legacy / cross-module entry point (e.g. `App.kt` passing `RpLog::i` to `ProxyServer`).
     * - Debug builds log [message] verbatim.
     * - Release builds reduce [message] to a fixed allowlisted coarse event code via
     *   [formatInfo] (or drop unrecognized freeform strings) so hosts, IPs, URLs, paths, cipher
     *   names, realms, and page titles can never leak into logcat.
     */
    fun i(message: String) {
        val line = formatInfo(message, BuildConfig.DEBUG) ?: return
        Log.i(TAG, line)
    }

    fun debug(message: () -> String) {
        if (BuildConfig.DEBUG) Log.d(TAG, message())
    }

    internal fun formatEvent(code: String, detail: (() -> String)?, isDebug: Boolean): String? {
        val safeCode = if (COARSE_EVENT_CODE.matches(code)) code else "app.event"
        if (!isDebug) return safeCode
        val extra = detail?.invoke()
        return if (extra.isNullOrEmpty()) safeCode else "$safeCode: $extra"
    }

    internal fun formatInfo(message: String, isDebug: Boolean): String? {
        if (isDebug) return message
        return redactForRelease(message)
    }

    /**
     * Reduces freeform info messages from modules like `App`, `ProxyServer`, or `CredentialChannel`
     * to a coarse event code in release builds. Any unrecognized freeform string is suppressed
     * (returns `null`) so sensitive details cannot leak by default.
     */
    internal fun redactForRelease(message: String): String? = when {
        message.startsWith("proxy listening") -> "proxy.listening"
        message.startsWith("PROXY_OVERRIDE not supported") -> "proxy.unsupported"
        message.startsWith("proxy override in place") -> "proxy.override_ready"
        message.startsWith("407 for CONNECT") -> "proxy.407.connect"
        message.startsWith("407 for forward") -> "proxy.407.forward"
        message.startsWith("CONNECT ") && "refused" in message -> "proxy.connect.refused"
        message.startsWith("CONNECT ") && "webview handshake" in message -> "proxy.connect.downstream_end"
        message.startsWith("CONNECT ") && "upstream failed" in message -> "proxy.connect.upstream_failed"
        message.startsWith("CONNECT ") && "upstream " in message -> "proxy.connect.upstream_ok"
        message.startsWith("CONNECT ") && "raw pipe" in message -> "proxy.connect.raw"
        message.startsWith("CONNECT ") -> "proxy.connect"
        message.startsWith("forward ") && "refused" in message -> "proxy.forward.refused"
        message.startsWith("forward ") && "connect failed" in message -> "proxy.forward.connect_failed"
        message.startsWith("forward ") && "short body" in message -> "proxy.forward.short_body"
        message.startsWith("forward ") && " -> " in message -> "proxy.forward.response"
        message.startsWith("forward ") -> "proxy.forward"
        message.startsWith("connection ended") -> "proxy.conn.ended"
        message.startsWith("connection failed") -> "proxy.conn.failed"
        message.startsWith("channel: not supported") -> "channel.unsupported"
        message.startsWith("channel: helper registered") -> "channel.registered"
        message.startsWith("channel: ready") -> "channel.ready"
        message.startsWith("channel:") -> "channel.event"
        else -> null
    }
}
