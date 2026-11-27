package io.github.engmohamedhosny.routerpage.downloads

/**
 * Minimal self-contained JSON reader/writer for `downloads/` MessagePort frames. Avoids `org.json`
 * (a stub in JVM unit tests) and avoids coupling `downloads/` to `signin/`'s internal classes.
 */
internal object DownloadJson {
    private const val MAX_DEPTH = 16
    private const val MAX_LENGTH = 2 * 1024 * 1024 // well above one base64-encoded 256 KB chunk

    fun parseObjectOrNull(text: String?): Map<String, Any?>? {
        if (text == null || text.length > MAX_LENGTH) return null
        return try {
            val reader = Reader(text)
            val value = reader.value(0)
            reader.end()
            @Suppress("UNCHECKED_CAST")
            value as? Map<String, Any?>
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun writeObject(entries: Map<String, Any?>): String =
        StringBuilder().also { append(it, entries) }.toString()

    private fun append(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is String -> appendString(out, value)
            is Boolean -> out.append(value)
            is Int, is Long -> out.append(value)
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) out.append(',')
                    first = false
                    appendString(out, k as String)
                    out.append(':')
                    append(out, v)
                }
                out.append('}')
            }
            else -> throw IllegalArgumentException("unsupported JSON value: ${value.javaClass.simpleName}")
        }
    }

    private fun appendString(out: StringBuilder, value: String) {
        out.append('"')
        for (c in value) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\b' -> out.append("\\b")
                c == '\u000c' -> out.append("\\f")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> out.append(c)
            }
        }
        out.append('"')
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
                require(peek() == '"') { "expected key" }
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
