package io.github.engmohamedhosny.routerpage.session

import io.github.engmohamedhosny.routerpage.signin.Origin
import io.github.engmohamedhosny.routerpage.signin.SavedRouter

/* What one open is of. Pure. */

/** What was asked to open. [routerId] names a saved router; null is a typed address. */
data class RouterTarget(val url: String, val routerId: String? = null)

/** A saved router's first request: once bound to https it goes straight there. */
fun SavedRouter.startUrl(): String {
    val saved = address.trim()
    return if ("://" in saved) saved else "${binding?.scheme?.ifEmpty { null } ?: "http"}://$saved"
}

/** `host` or `host:port`, without the scheme and the usual port. */
fun displayAddress(url: String): String {
    val origin = Origin.of(url) ?: return url.substringAfter("://").substringBefore('/')
    val host = if (':' in origin.host) "[${origin.host}]" else origin.host
    return if (origin.port == Origin.defaultPort(origin.scheme)) host else "$host:${origin.port}"
}

fun hostOf(url: String): String = Origin.of(url)?.host.orEmpty()
