package io.github.sobakah.jewelcase.mobile.playback

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayButtonTest {
    @Test
    fun playingOrBufferingShowsPause() {
        assertTrue(PlayButton.showsPause(playWhenReady = true, playbackState = Player.STATE_READY))
        assertTrue(PlayButton.showsPause(playWhenReady = true, playbackState = Player.STATE_BUFFERING))
    }

    @Test
    fun pausedShowsPlay() {
        assertFalse(PlayButton.showsPause(playWhenReady = false, playbackState = Player.STATE_READY))
    }

    @Test
    fun afterTheQueuesEndPlayShowsAlthoughPlayWhenReadyStaysOn() {
        // Seen on the emulator: an album ended, the button still said Pause.
        assertFalse(PlayButton.showsPause(playWhenReady = true, playbackState = Player.STATE_ENDED))
        assertFalse(PlayButton.showsPause(playWhenReady = true, playbackState = Player.STATE_IDLE))
    }
}
