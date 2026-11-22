package io.github.sobakah.jewelcase.mobile.spotify

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Authorization Code with PKCE (RFC 7636): the secret the app keeps while the browser is open. */
object Pkce {
    private val random = SecureRandom()
    private val base64Url = Base64.getUrlEncoder().withoutPadding()

    /** 64 random bytes as base64url: 86 characters, within RFC 7636's 43 to 128. */
    fun newVerifier(): String = base64Url.encodeToString(ByteArray(64).also(random::nextBytes))

    /** S256: base64url(SHA-256(verifier)). */
    fun challenge(verifier: String): String =
        base64Url.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    /** The `state` that ties the answer to the request. */
    fun newState(): String = base64Url.encodeToString(ByteArray(16).also(random::nextBytes))
}
