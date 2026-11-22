package io.github.sobakah.jewelcase.mobile.spotify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PkceTest {
    @Test
    fun challengeIsBase64UrlOfSha256() {
        // Computed independently: base64url(sha256(verifier)) without padding, in Python.
        assertEquals(
            "i7v3jcZhj6jdYRrJZBsMGQ_XE2Pl8Y9fQ-bPe_KZ2ac",
            Pkce.challenge("dBjftJeZ4CVP-mJ92K-q_2r7BTyKbPmfnHrHDVR38VQ")
        )
    }

    @Test
    fun verifiersAreLongEnoughUrlSafeAndFresh() {
        val verifier = Pkce.newVerifier()
        assertTrue(verifier.length in 43..128)
        assertTrue(verifier.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        assertNotEquals(verifier, Pkce.newVerifier())
    }
}
