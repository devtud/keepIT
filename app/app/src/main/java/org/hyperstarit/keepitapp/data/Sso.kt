package org.hyperstarit.keepitapp.data

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import org.hyperstarit.keepitapp.BuildConfig

/** What the browser brought back at `keepit://sso`: a one-time [code], or the [error] that ended the sign-in. */
data class SsoLink(val code: String?, val error: String?)

/** A single sign-on under way in the browser: the server it is for, and the secret that will finish it. */
data class PendingSso(val serverUrl: String, val verifier: String)

/** Where the sign-in is once the browser has handed back: trading the code ([busy]), or failed with [error]. */
data class SsoProgress(val busy: Boolean = false, val error: String? = null)

/**
 * Single sign-on, which happens in the browser: the user signs in with their provider there, and the
 * server sends the browser to `keepit://sso`, which opens this app again. A test build, installed
 * beside the released app, has a link of its own ([SCHEME]) and tells the server so.
 *
 * Any app on the phone can claim that link, so it carries a code and no session. The code is worth
 * nothing without the **verifier**, a secret made here that never leaves the app; the browser was only
 * given its hash, the **challenge** (PKCE). Free of Android types for the JVM tests.
 */
object Sso {
    /** The scheme of the link back, as in the manifest (`ssoScheme` in app/build.gradle.kts). */
    val SCHEME: String = if (BuildConfig.DEV) "keepit-dev" else "keepit"

    private val base64Url = Base64.getUrlEncoder().withoutPadding()

    /** A new secret: 32 random bytes, 43 characters. */
    fun newVerifier(): String = base64Url.encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))

    /** The hash of [verifier] the server is shown first. */
    fun challengeOf(verifier: String): String =
        base64Url.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    /** The page to open in the browser; [serverUrl] ends in a slash, as [ApiClient.normalizeServerUrl] leaves it. */
    fun startUrl(serverUrl: String, verifier: String, dev: Boolean = BuildConfig.DEV): String =
        "${serverUrl}api/auth/oidc/login?challenge=${challengeOf(verifier)}" + if (dev) "&app=dev" else ""

    /** The sentence for an error code from the server (`OidcErrors.cs`), the same as the web's `ssoError.ts`. */
    fun errorMessage(code: String?): String = when (code) {
        "denied" -> "The sign-in was cancelled, or your account isn’t allowed to use keepIT."
        "unavailable" -> "The sign-in service can’t be reached right now. Please try again later."
        "no_email" -> "Your sign-in service didn’t confirm an email address for you, and keepIT needs one."
        "email_taken" -> "There is already a keepIT account with your email that signs in with a password."
        "signup_closed" -> "You don’t have a keepIT account yet, and this server isn’t taking new ones."
        else -> "Signing in didn’t work. Please try again."
    }
}
