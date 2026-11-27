package io.github.engmohamedhosny.routerpage.signin

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

/*
 * When may a saved sign-in be used? (trust on first use; plan §7). Pure.
 *
 * https: bound to the exact (host, scheme, port) AND the router's upstream certificate.
 * plain http: there is nothing to identify the router with (Android gives no MAC address), so the
 * user confirms every open, unless they opted into the BSSID binding.
 */

/** What the first verified sign-in learned about the router. */
data class TrustBinding(
    val host: String,
    val scheme: String,
    val port: Int,
    /** SHA-256 (hex) of the router's upstream certificate; https only */
    val certSha256: String? = null,
)

/** The opt-in access point binding of a plain-http router. Only a salted hash is ever stored. */
data class BssidBinding(val salt: String, val hash: String) {

    fun matches(bssid: String?): Boolean {
        val normal = normalize(bssid) ?: return false
        return MessageDigest.isEqual(hash.toByteArray(), hashOf(salt, normal).toByteArray())
    }

    companion object {
        private val MAC = Regex("[0-9a-f]{2}(:[0-9a-f]{2}){5}")

        /** Android's stand-in when the app may not read the BSSID, and the empty address. */
        private val PLACEHOLDERS = setOf("02:00:00:00:00:00", "00:00:00:00:00:00")

        private fun normalize(bssid: String?): String? =
            bssid?.trim()?.lowercase(Locale.ROOT)?.takeIf { MAC.matches(it) && it !in PLACEHOLDERS }

        private fun hashOf(salt: String, bssid: String) = GenericForm.sha256Hex("$salt|$bssid")

        /** Null when [bssid] is not a readable access point address. */
        fun create(bssid: String?, random: SecureRandom = SecureRandom()): BssidBinding? {
            val normal = normalize(bssid) ?: return null
            val salt = ByteArray(16).also(random::nextBytes).toHex()
            return BssidBinding(salt, hashOf(salt, normal))
        }
    }
}

enum class ConfirmReason {
    /** "Sign in to <name>?" */
    ASK,

    /** the router's certificate differs from the saved one */
    CERT_CHANGED,

    /** the access point differs from the bound one */
    NETWORK_CHANGED,

    /** the login page is not the one a verified sign-in used */
    PAGE_CHANGED,

    /** the same for a generic form */
    GENERIC_FORM_CHANGED,
}

enum class ConfirmAnswer {
    ALLOW,

    /** sign in, and trust what is there now from here on */
    ALLOW_AND_UPDATE,
    DENY,
}

data class SignInFacts(
    val binding: TrustBinding?,
    val target: Origin,
    /** the certificate of the router's upstream connection right now (https only) */
    val certSha256: String?,
    val bssidBinding: BssidBinding?,
    /** the access point right now; only read when [bssidBinding] exists */
    val bssid: String?,
    val pageChanged: Boolean,
    val genericPage: Boolean,
    val askBeforeSavedSignIn: Boolean,
    val lastSignInFailed: Boolean,
) {
    val certChanged: Boolean
        get() = target.https && binding?.certSha256 != null && binding.certSha256 != certSha256

    val networkChanged: Boolean
        get() = !target.https && bssidBinding != null && !bssidBinding.matches(bssid)
}

sealed interface Decision {
    data class Skip(val reason: SignInReason) : Decision

    /** the questions to put, in order; every one must be allowed */
    data class Confirm(val reasons: List<ConfirmReason>) : Decision

    data object Go : Decision
}

object SignInPolicy {

    fun decide(f: SignInFacts): Decision {
        val binding = f.binding
        // https without a known certificate: nothing to check the binding against, so fail closed
        if (f.target.https && f.certSha256 == null) return Decision.Skip(SignInReason.CERTIFICATE_UNKNOWN)
        // bound to another scheme or port (the https router suddenly asks over plain http): never
        if (binding != null && (binding.scheme != f.target.scheme || binding.port != f.target.port)) {
            return Decision.Skip(SignInReason.ADDRESS_CHANGED)
        }

        val moved = binding != null && binding.host != f.target.host
        val cautious = f.askBeforeSavedSignIn || f.lastSignInFailed
        val base = when {
            f.certChanged -> ConfirmReason.CERT_CHANGED
            f.networkChanged -> ConfirmReason.NETWORK_CHANGED
            moved || cautious -> ConfirmReason.ASK
            // plain http without an access point binding: confirmed on every open
            !f.target.https && f.bssidBinding == null -> ConfirmReason.ASK
            else -> null
        }
        val reasons = ArrayList<ConfirmReason>()
        // a page question replaces the plain "sign in?", never a changed certificate or network
        if (base != null && (base != ConfirmReason.ASK || !f.pageChanged)) reasons.add(base)
        if (f.pageChanged) {
            reasons.add(if (f.genericPage) ConfirmReason.GENERIC_FORM_CHANGED else ConfirmReason.PAGE_CHANGED)
        }
        return if (reasons.isEmpty()) Decision.Go else Decision.Confirm(reasons)
    }

    /**
     * The binding to store after a VERIFIED success, or null to keep the old one: written on the
     * first success, on "allow and update", and when the same certificate was found at a new address
     * (the certificate is the identity).
     */
    fun bindingAfterSuccess(f: SignInFacts, answer: ConfirmAnswer?): TrustBinding? {
        val old = f.binding
        val movedSameCert = f.target.https && old?.certSha256 != null && old.certSha256 == f.certSha256 &&
            old.host != f.target.host
        if (old != null && answer != ConfirmAnswer.ALLOW_AND_UPDATE && !movedSameCert) return null
        return TrustBinding(f.target.host, f.target.scheme, f.target.port, if (f.target.https) f.certSha256 else null)
    }

    /**
     * Whether a verified success may replace what is remembered about the page: not when the device
     * or network differed and the user allowed it only once.
     */
    fun mayRememberPage(f: SignInFacts, answer: ConfirmAnswer?): Boolean =
        answer == ConfirmAnswer.ALLOW_AND_UPDATE || (!f.certChanged && !f.networkChanged)
}
