package io.github.sobakah.jewelcase.mobile.playback

import androidx.media3.common.Player

/** What the play/pause button shows. */
object PlayButton {
    /**
     * Pause while it plays or is about to; Play otherwise. After the queue's end Media3 keeps
     * "play when ready" on, but nothing plays: that shows Play (and Play starts over).
     */
    fun showsPause(playWhenReady: Boolean, playbackState: Int): Boolean =
        playWhenReady && playbackState != Player.STATE_ENDED && playbackState != Player.STATE_IDLE
}
