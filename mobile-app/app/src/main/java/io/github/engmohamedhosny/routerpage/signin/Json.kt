package io.github.engmohamedhosny.routerpage.signin

/**
 * A small JSON reader and writer. `org.json` is a stub in JVM unit tests, and the writer has to
 * match the page's `JSON.stringify` exactly (the generic submit function compares canonical forms).
 *
 * Values are `Map<String, Any?>`, `List<Any?>`, `String`, `Long`, `Double`, `Boolean` or null.
 * Parsed text may come from a router page, so it is untrusted: nesting and length are bounded.
 */
internal object Json {
    private const val MAX_DEPTH = 64
    private const val MAX_LENGTH = 4 * 1024 * 1024

    /** @throws IllegalArgumentException for anything that is not one complete JSON value. */
    fun parse(text: String): Any? {
        require(text.length <= MAX_LENGTH) { "JSON too long" }
        val reader = Reader(text)
        val value = reader.value(0)
        reader.end()
        return value
    }

    /** The value, or null when [text] is null or not JSON (a JSON `null` reads the same). */
    fun parseOrNull(text: String?): Any? =
        if (text == null) null else try {
            parse(text)
        } catch (_: IllegalArgumentException) {
            null
        }

    fun write(value: Any?): String = StringBuilder().also { append(it, value, sortKeys = false) }.toString()

    /** The same text for equal values whatever the key order: the page's own `canonical()`. */
    fun canonical(value: Any?): String = StringBuilder().also { append(it, value, sortKeys = true) }.toString()

    /** [value] as a quoted string, exactly as `JSON.stringify` writes it. */
    fun appendString(out: StringBuilder, value: CharSequence) {
        out.append('"')
        var i = 0
        while (i < value.length) {
            val c = value[i]
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\b' -> out.append("\\b")
                c == '\u000c' -> out.append("\\f")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> appendEscape(out, c)
                c.isHighSurrogate() && i + 1 < value.length && value[i + 1].isLowSurrogate() -> {
                    out.append(c).append(value[i + 1])
                    i++
                }
                c.isSurrogate() -> appendEscape(out, c)
                else -> out.append(c)
            }
            i++
        }
        out.append('"')
    }

    /**
     * [value] as a string literal that is safe to paste into script source: JSON, plus the line
     * separators old engines reject inside literals and the angle brackets of `</script>`.
     */
    fun scriptLiteral(value: String): String {
        val out = StringBuilder()
        appendString(out, value)
        return out.toString()
            .replace(" ", "\\u2028")
            .replace(" ", "\\u2029")
            .replace("<", "\\u003c")
            .replace(">", "\\u003e")
    }

    private fun appendEscape(out: StringBuilder, c: Char) {
        out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
    }

    private fun append(out: StringBuilder, value: Any?, sortKeys: Boolean) {
        when (value) {
            null -> out.append("null")
            is String -> appendString(out, value)
            is Boolean -> out.append(value)
            is Int, is Long -> out.append(value)
            is Double -> appendDouble(out, value)
            is Map<*, *> -> {
                val keys = value.keys.map { it as String }.let { if (sortKeys) it.sorted() else it }
                out.append('{')
                keys.forEachIndexed { index, key ->
                    if (index > 0) out.append(',')
                    appendString(out, key)
                    out.append(':')
                    append(out, value[key], sortKeys)
                }
                out.append('}')
            }
            is List<*> -> {
                out.append('[')
                value.forEachIndexed { index, item ->
                    if (index > 0) out.append(',')
                    append(out, item, sortKeys)
                }
                out.append(']')
            }
            else -> throw IllegalArgumentException("not a JSON value: ${value.javaClass.simpleName}")
        }
    }

    private fun appendDouble(out: StringBuilder, value: Double) {
        when {
            !value.isFinite() -> out.append("null")
            value == Math.rint(value) && Math.abs(value) < 1e15 -> out.append(value.toLong())
            else -> out.append(value)
        }
    }

    private class Reader(private val text: String) {
        private var at = 0

        fun end() {
            space()
            require(at == text.length) { "trailing text" }
        }

        fun value(depth: Int): Any? {
            require(depth <= MAX_DEPTH) { "nested too deeply" }
            space()
            require(at < text.length) { "unexpected end" }
            return when (text[at]) {
                '{' -> obj(depth)
                '[' -> array(depth)
                '"' -> string()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> number()
            }
        }

        private fun obj(depth: Int): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            at++
            if (peek() == '}') {
                at++
                return out
            }
            while (true) {
                require(peek() == '"') { "expected a key" }
                val key = string()
                expect(':')
                out[key] = value(depth + 1)
                if (peek() == ',') {
                    at++
                } else {
                    expect('}')
                    return out
                }
            }
        }

        private fun array(depth: Int): List<Any?> {
            val out = ArrayList<Any?>()
            at++
            if (peek() == ']') {
                at++
                return out
            }
            while (true) {
                out.add(value(depth + 1))
                if (peek() == ',') {
                    at++
                } else {
                    expect(']')
                    return out
                }
            }
        }

        private fun string(): String {
            val out = StringBuilder()
            at++
            while (true) {
                require(at < text.length) { "unterminated string" }
                val c = text[at++]
                if (c == '"') return out.toString()
                if (c != '\\') {
                    out.append(c)
                    continue
                }
                require(at < text.length) { "unterminated escape" }
                when (val e = text[at++]) {
                    '"', '\\', '/' -> out.append(e)
                    'b' -> out.append('\b')
                    'f' -> out.append('\u000c')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    't' -> out.append('\t')
                    'u' -> {
                        require(at + 4 <= text.length) { "short unicode escape" }
                        out.append(text.substring(at, at + 4).toInt(16).toChar())
                        at += 4
                    }
                    else -> throw IllegalArgumentException("bad escape")
                }
            }
        }

        private fun number(): Any {
            val start = at
            while (at < text.length && text[at] in "+-.eE0123456789") at++
            val token = text.substring(start, at)
            return token.toLongOrNull() ?: requireNotNull(token.toDoubleOrNull()) { "not a number" }
        }

        private fun word(word: String, value: Any?): Any? {
            require(text.startsWith(word, at)) { "unexpected word" }
            at += word.length
            return value
        }

        private fun peek(): Char {
            space()
            require(at < text.length) { "unexpected end" }
            return text[at]
        }

        private fun expect(c: Char) {
            require(peek() == c) { "expected $c" }
            at++
        }

        private fun space() {
            while (at < text.length && text[at] in " \t\r\n") at++
        }
    }
}
