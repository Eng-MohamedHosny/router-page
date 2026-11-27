package io.github.engmohamedhosny.routerpage.web

private val USER_INFO = Regex("""^([a-zA-Z][a-zA-Z0-9+.-]*://)?[^/?#]*@""")

/**
 * What of a URL may be logged or shown in the status line: no `user:password@`, and no query or
 * fragment (they can carry session ids).
 */
fun redactUrl(url: String): String =
    USER_INFO.replace(url.substringBefore('?').substringBefore('#')) { it.groupValues[1] }
