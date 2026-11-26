package io.github.sobakah.jewelcase.mobile.spotify

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** App Remote's connection lost while a Spotify song plays: connected again once, not an error. */
class ReconnectRuleTest {
    @Test
    fun aLostConnectionIsTriedOnceAgainAFailedOneIsAnError() {
        val rule = ReconnectRule()
        // Never connected (Spotify missing, not authorised): an error at once.
        assertFalse(rule.lost(wasConnected = false))
        // Connected, then lost: once more.
        rule.connected()
        assertTrue(rule.lost(wasConnected = true))
        // That attempt fails: now it's an error.
        assertFalse(rule.lost(wasConnected = false))
        assertFalse(rule.lost(wasConnected = true))
        // Up again: the next loss is retried again.
        rule.connected()
        assertTrue(rule.lost(wasConnected = true))
    }
}
