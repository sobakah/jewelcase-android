package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.playback.SpotifyCommand
import io.github.sobakah.jewelcase.mobile.playback.SpotifyCommand.Other
import io.github.sobakah.jewelcase.mobile.playback.SpotifyCommand.Pause
import io.github.sobakah.jewelcase.mobile.playback.SpotifyCommand.Play
import io.github.sobakah.jewelcase.mobile.playback.SpotifyCommand.Resume
import io.github.sobakah.jewelcase.mobile.playback.SpotifyCommand.Seek
import org.junit.Assert.assertEquals
import org.junit.Test

/** What waits for App Remote's connection, and what a pause meanwhile leaves of it. */
class WaitingCommandsTest {
    private val waiting = WaitingCommands<SpotifyCommand> { it }

    @Test
    fun aSongSkippedWhileConnectingIsNotPlayed() {
        waiting.add(Play)
        waiting.add(Seek)
        waiting.add(Other)
        waiting.pause(Pause, reconnecting = false)
        assertEquals(listOf(Other), waiting.take())
        // The next Spotify song waits as usual.
        waiting.add(Play)
        assertEquals(listOf(Play), waiting.take())
        assertEquals(emptyList<SpotifyCommand>(), waiting.take())
    }

    @Test
    fun whileConnectingAgainThePauseWaitsForTheSongStillPlaying() {
        waiting.add(Resume)
        waiting.add(Seek)
        waiting.add(Play)
        waiting.pause(Pause, reconnecting = true)
        assertEquals(listOf(Seek, Pause), waiting.take())
    }
}
