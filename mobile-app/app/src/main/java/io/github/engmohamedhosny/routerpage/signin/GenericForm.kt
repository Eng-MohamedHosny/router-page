package io.github.engmohamedhosny.routerpage.signin

import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/*
 * The pure half of the generic sign-in, ported from `browser/src/main/signin/generic.ts` (the half
 * that runs in the page is in models.json): what identifies a sign-in form, and what two looks at
 * the page mean after a submit. The page's answers are untrusted: every field is checked and capped.
 */

internal data class FieldAttrs(val name: String, val id: String, val placeholder: String, val autocomplete: String) {
    fun toMap() = mapOf("name" to name, "id" to id, "placeholder" to placeholder, "autocomplete" to autocomplete)
}

internal data class SubmitButton(val id: String, val text: String)

/** The form as the page describes it. */
internal data class FormDescription(
    val framePath: String,
    val action: String,
    val username: FieldAttrs?,
    val password: FieldAttrs,
    val visibleInputs: Long,
    val submit: SubmitButton?,
) {
    /** What the page's submit function compares with what it sees: must match its `canonical()`. */
    fun canonical(): String = Json.canonical(
        mapOf(
            "framePath" to framePath,
            "action" to action,
            "username" to username?.toMap(),
            "password" to password.toMap(),
            "visibleInputs" to visibleInputs,
            "submit" to submit?.let { mapOf("id" to it.id, "text" to it.text) },
        ),
    )
}

internal sealed interface FormProbe {
    data class Found(val form: FormDescription, val chain: String) : FormProbe

    data object Captcha : FormProbe

    data object NotFound : FormProbe
}

internal data class FrameText(val at: String, val text: String)

/** One look at all same-origin frames. */
internal data class PageLook(
    val loading: Boolean,
    /** index chain -> that document's performance.timeOrigin: a new value is a new document */
    val docs: Map<String, Double>,
    val elements: Double,
    val errors: List<FrameText>,
    val passwords: List<FieldAttrs>,
)

internal data class LookDiff(
    val loading: Boolean,
    val newError: Boolean,
    val password: Boolean,
    val formReloaded: Boolean,
    val progressed: Boolean,
    val errorPage: Boolean,
)

internal object GenericForm {
    private const val MAX_TEXT = 200
    private const val MAX_INPUT = 2000

    private fun text(value: Any?): String? = (value as? String)?.takeIf { it.length <= MAX_INPUT }

    private fun attrs(value: Any?): FieldAttrs? {
        val map = value as? Map<*, *> ?: return null
        return FieldAttrs(
            text(map["name"]) ?: return null,
            text(map["id"]) ?: return null,
            text(map["placeholder"]) ?: return null,
            text(map["autocomplete"]) ?: return null,
        )
    }

    fun readProbe(value: Any?): FormProbe {
        val map = value as? Map<*, *> ?: return FormProbe.NotFound
        if (map["verdict"] == "captcha") return FormProbe.Captcha
        val form = map["form"] as? Map<*, *>
        val chain = text(map["chain"])
        if (map["verdict"] != "ok" || form == null || chain == null) return FormProbe.NotFound
        val password = attrs(form["password"]) ?: return FormProbe.NotFound
        val username = if (form.containsKey("username") && form["username"] == null) {
            null
        } else {
            attrs(form["username"]) ?: return FormProbe.NotFound
        }
        val submit = if (form.containsKey("submit") && form["submit"] == null) {
            null
        } else {
            val raw = form["submit"] as? Map<*, *> ?: return FormProbe.NotFound
            SubmitButton(text(raw["id"]) ?: return FormProbe.NotFound, text(raw["text"]) ?: return FormProbe.NotFound)
        }
        val framePath = text(form["framePath"]) ?: return FormProbe.NotFound
        val action = text(form["action"]) ?: return FormProbe.NotFound
        val inputs = (form["visibleInputs"] as? Number)?.toLong() ?: return FormProbe.NotFound
        return FormProbe.Found(FormDescription(framePath, action, username, password, inputs, submit), chain)
    }

    fun readLook(value: Any?): PageLook? {
        val map = value as? Map<*, *> ?: return null
        val docs = map["docs"] as? Map<*, *> ?: return null
        val elements = (map["elements"] as? Number)?.toDouble() ?: return null
        val errors = map["errors"] as? List<*> ?: return null
        val passwords = map["passwords"] as? List<*> ?: return null
        return PageLook(
            loading = map["loading"] == true,
            docs = docs.entries.mapNotNull { (k, v) -> if (k is String && v is Number) k to v.toDouble() else null }.toMap(),
            elements = elements,
            errors = errors.mapNotNull {
                val error = it as? Map<*, *> ?: return@mapNotNull null
                FrameText(text(error["at"]) ?: return@mapNotNull null, text(error["text"]) ?: return@mapNotNull null)
            },
            passwords = passwords.mapNotNull(::attrs),
        )
    }

    /** The path without query, fragment or `;` parameters (session ids live there). */
    fun normalizePath(path: String): String {
        if (path.startsWith("blank:")) return path.take(MAX_TEXT)
        return path.substringBefore('?').substringBefore('#')
            .split('/')
            .joinToString("/") { it.substringBefore(';') }
            .replace(Regex("/{2,}"), "/")
            .take(MAX_TEXT)
            .ifEmpty { "/" }
    }

    private fun normalizeText(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFC).replace(Regex("[\\s\\u00a0]+"), " ").trim().lowercase(Locale.ROOT)

    private fun cap(field: FieldAttrs) = mapOf(
        "name" to field.name.take(MAX_TEXT),
        "id" to field.id.take(MAX_TEXT),
        "placeholder" to normalizeText(field.placeholder).take(MAX_TEXT),
        "autocomplete" to field.autocomplete.take(MAX_TEXT).lowercase(Locale.ROOT),
    )

    /** What identifies this sign-in form from one open to the next, as canonical text. */
    fun fingerprint(form: FormDescription): String = Json.canonical(
        mapOf(
            "frame" to normalizePath(form.framePath),
            "action" to if (form.action.isEmpty()) "" else normalizePath(form.action),
            "username" to form.username?.let(::cap),
            "password" to cap(form.password),
            "inputs" to form.visibleInputs,
            "submit" to form.submit?.let {
                mapOf("id" to it.id.take(MAX_TEXT), "textHash" to sha256Hex(normalizeText(it.text)).take(16))
            },
        ),
    )

    fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).toHex()

    /** A text in [now] more often than in [before]. */
    private fun hasNew(before: List<String>, now: List<String>): Boolean {
        val left = HashMap<String, Int>()
        for (t in before) left[t] = (left[t] ?: 0) + 1
        return now.any {
            val n = left[it] ?: 0
            left[it] = n - 1
            n <= 0
        }
    }

    fun compare(before: PageLook, now: PageLook, form: FormDescription, chain: String): LookDiff {
        // Error text speaks about the sign-in only while its password box is still there, and only
        // from the form's own frame. Once the box is gone it is ignored ("0 errors" on a status page).
        val password = form.password in now.passwords
        fun texts(look: PageLook, at: String? = null) = look.errors.filter { at == null || it.at == at }.map { it.text }
        val newError = password && hasNew(texts(before, chain), texts(now, chain))
        val errorPage = !password && now.elements < before.elements && hasNew(texts(before), texts(now))
        fun replaced(key: String) = before.docs[key] != now.docs[key]
        val reloaded = (before.docs.keys + now.docs.keys).any(::replaced)
        val substantial = abs(now.elements - before.elements) >= max(10.0, ceil(before.elements * 0.3))
        return LookDiff(
            loading = now.loading,
            newError = newError,
            password = password,
            formReloaded = replaced("0") || replaced(chain),
            progressed = reloaded || substantial,
            errorPage = errorPage,
        )
    }
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }

internal fun String.hexToBytes(): ByteArray {
    require(length % 2 == 0) { "odd hex" }
    return ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
