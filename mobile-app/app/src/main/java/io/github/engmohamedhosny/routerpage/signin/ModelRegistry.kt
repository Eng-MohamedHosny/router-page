package io.github.engmohamedhosny.routerpage.signin

import java.io.InputStream

/** One router model's scripts for one origin. None of them ever contains a credential. */
class SignInModel(
    val id: String,
    /** The any-router model: it runs last and its submit function takes the probed form. */
    val generic: Boolean,
    val probeScript: String,
    val observeScript: String?,
    val verifyStateScript: String?,
    val loginFormShownScript: String,
    val verifyTimeoutMs: Long,
)

/**
 * `assets/signin/models.json`, generated from the desktop models by `tools/copy-assets.mjs`. The
 * registry order is kept: it is the probe order, and the generic model is last.
 */
class ModelRegistry private constructor(
    private val placeholder: String,
    private val templates: List<SignInModel>,
    /** model id -> the constant `function (origin, user, password[, expected])` of the helper */
    val submitFunctions: Map<String, String>,
) {
    val ids: List<String> get() = templates.map { it.id }

    /**
     * The models with [origin] in place of the placeholder (which includes its quotes), written as
     * a script string literal, so no origin can break out of it.
     */
    fun forOrigin(origin: String): List<SignInModel> {
        val literal = Json.scriptLiteral(origin)
        fun fill(script: String?) = script?.replace(placeholder, literal)
        return templates.map {
            SignInModel(
                it.id, it.generic, fill(it.probeScript)!!, fill(it.observeScript), fill(it.verifyStateScript),
                it.loginFormShownScript, it.verifyTimeoutMs,
            )
        }
    }

    companion object {
        private const val DEFAULT_VERIFY_MS = 10_000L
        private val ID = Regex("[a-z0-9-]+")

        /** @throws IllegalArgumentException when the file is not what the generator writes. */
        fun load(input: InputStream): ModelRegistry {
            val root = Json.parse(input.use { it.readBytes() }.toString(Charsets.UTF_8))
            require(root is Map<*, *>) { "models: not an object" }
            val placeholder = root["originPlaceholder"] as? String
            require(placeholder != null && placeholder.length > 2 && placeholder.startsWith('"') && placeholder.endsWith('"')) {
                "models: no quoted origin placeholder"
            }
            val entries = root["models"] as? List<*>
            require(!entries.isNullOrEmpty()) { "models: empty" }

            val submits = LinkedHashMap<String, String>()
            val templates = entries.map { entry ->
                require(entry is Map<*, *>) { "models: not a model" }
                val id = entry["id"] as? String
                require(id != null && ID.matches(id) && id !in submits) { "models: bad or repeated id" }
                val generic = entry["generic"] == true
                val probe = entry["probeScript"] as? String
                val observe = entry["observeScript"] as? String
                val verifyState = entry["verifyStateScript"] as? String
                val submit = entry["submitFunction"] as? String
                val loginFormShown = entry["loginFormShownScript"] as? String
                require(probe != null && placeholder in probe) { "models: $id has no probe for an origin" }
                require(observe == null || placeholder in observe) { "models: $id observe script has no origin" }
                require(verifyState == null || placeholder in verifyState) { "models: $id verify script has no origin" }
                require(!generic || observe != null) { "models: generic $id cannot be verified" }
                require(submit != null && (submit.startsWith("function") || submit.startsWith("async function"))) {
                    "models: $id has no submit function"
                }
                require(placeholder !in submit && loginFormShown != null) { "models: $id is incomplete" }
                submits[id] = submit
                val verifyMs = (entry["verifyTimeoutMs"] as? Number)?.toLong() ?: DEFAULT_VERIFY_MS
                SignInModel(id, generic, probe, observe, verifyState, loginFormShown, verifyMs)
            }
            val firstGeneric = templates.indexOfFirst { it.generic }
            require(firstGeneric < 0 || templates.drop(firstGeneric).all { it.generic }) { "models: generic is not last" }
            return ModelRegistry(placeholder, templates, submits)
        }
    }
}
