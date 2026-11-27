package io.github.engmohamedhosny.routerpage.web

import io.github.engmohamedhosny.routerpage.signin.ConfirmReason
import io.github.engmohamedhosny.routerpage.signin.ConfirmRequest
import io.github.engmohamedhosny.routerpage.signin.SignInEvent
import io.github.engmohamedhosny.routerpage.signin.SignInOutcome

/** The question of one [ConfirmRequest]. [offerUpdate]: also "trust what is there now". */
data class ConfirmText(val title: String, val body: String, val offerUpdate: Boolean)

/** The English wording of the sign-in engine's events (the desktop's). Pure. */
object SignInText {

    fun confirm(request: ConfirmRequest): ConfirmText {
        val who = if (request.user.isEmpty()) "" else "as ${request.user} "
        val (title, body) = when (request.reason) {
            ConfirmReason.ASK ->
                "Sign in to ${request.name}?" to
                    "Router Page will sign in ${who}at ${request.host} with your saved password."

            ConfirmReason.CERT_CHANGED ->
                "${request.name}'s certificate changed" to
                    "The router at ${request.host} shows a different certificate than when you saved it. " +
                    "This happens after a reset or a firmware update, but it can also mean another device " +
                    "is pretending to be your router."

            ConfirmReason.NETWORK_CHANGED ->
                "${request.name}: a different Wi-Fi access point" to
                    "This is not the access point you saved ${request.host} on. Another network can have " +
                    "a device at the same address."

            ConfirmReason.PAGE_CHANGED ->
                "${request.name}'s sign-in page changed" to
                    "The sign-in page at ${request.host} is not the one Router Page used before. Sign in ${who}anyway?"

            ConfirmReason.GENERIC_FORM_CHANGED ->
                "${request.name}'s sign-in page changed" to
                    "Router Page found a sign-in form on ${request.host} (${request.path ?: "/"}). Sign in " +
                    "automatically ${if (request.user.isEmpty()) "with your saved password" else "as ${request.user}"} from now on?"
        }
        val warning = if (request.unencrypted) "\n\nThe password is sent without encryption." else ""
        return ConfirmText(
            title,
            body + warning,
            offerUpdate = request.reason == ConfirmReason.CERT_CHANGED || request.reason == ConfirmReason.NETWORK_CHANGED,
        )
    }

    /** What to tell the user, or null for the silent events. */
    fun message(event: SignInEvent): String? = when (event) {
        is SignInEvent.AskConfirmation -> null
        is SignInEvent.SigningIn -> if (event.user.isEmpty()) "Signing in…" else "Signing in as ${event.user}…"
        is SignInEvent.SignedInAutomatically ->
            if (event.user.isEmpty()) "Signed in automatically" else "Signed in as ${event.user} automatically"

        SignInEvent.NotSupported -> "Auto sign-in isn't supported for this router yet"
        SignInEvent.Captcha -> "This router asks for a code — sign in manually"
        SignInEvent.Busy -> "Signed in elsewhere — sign out there or wait"
        SignInEvent.PasswordNeeded -> "Type the saved password again (Edit)"
        is SignInEvent.Finished -> when (event.outcome) {
            is SignInOutcome.Failed -> "Saved sign-in failed — sign in manually"
            is SignInOutcome.Uncertain -> "Couldn't confirm sign-in — check the page"
            else -> null
        }
    }

    /** `success`, `failed`, `uncertain`, `skipped` or `declined`: safe to log in any build. */
    fun word(outcome: SignInOutcome): String = outcome.toString().substringBefore(' ')
}
