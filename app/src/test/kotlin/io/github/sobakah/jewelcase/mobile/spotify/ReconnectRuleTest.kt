package io.github.sobakah.jewelcase.mobile.spotify

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** App Remote's connection lost while a Spotify song plays: connected again, not an error. */
class ReconnectRuleTest {
    @Test
    fun aLostConnectionIsTriedAgainAFailedOneIsAnError() {
        val rule = ReconnectRule(windowMs = 60_000)
        // Never connected (Spotify missing, not authorised): an error at once.
        assertFalse(rule.lost(wasConnected = false, now = 0))
        // Connected, then lost: once more.
        rule.connected()
        assertTrue(rule.lost(wasConnected = true, now = 1_000))
        // That attempt fails: now it's an error.
        assertFalse(rule.lost(wasConnected = false, now = 2_000))
    }

    @Test
    fun aConnectionThatDropsEachTimeItComesUpIsAnErrorNotAnEndlessRetry() {
        val rule = ReconnectRule(windowMs = 60_000)
        rule.connected()
        assertTrue(rule.lost(wasConnected = true, now = 1_000))
        // The retry connects, and drops again a moment later: no second retry within a minute.
        rule.connected()
        assertFalse(rule.lost(wasConnected = true, now = 3_000))
        // Up for longer: a loss after the minute is retried again.
        rule.connected()
        assertTrue(rule.lost(wasConnected = true, now = 70_000))
    }

    @Test
    fun aPauseWaitsForTheConnectionWhileItIsMadeAgain() {
        val rule = ReconnectRule()
        assertFalse(rule.reconnecting)
        rule.connected()
        assertTrue(rule.lost(wasConnected = true, now = 1_000))
        // Spotify still plays our song meanwhile: SpotifyRemote keeps the pause for the connection.
        assertTrue(rule.reconnecting)
        rule.connected()
        assertFalse(rule.reconnecting)
        // Let go on purpose: nothing waits.
        assertTrue(rule.lost(wasConnected = true, now = 100_000))
        rule.stopped()
        assertFalse(rule.reconnecting)
    }
}
