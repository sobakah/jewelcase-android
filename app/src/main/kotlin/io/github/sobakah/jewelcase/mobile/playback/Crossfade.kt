package io.github.sobakah.jewelcase.mobile.playback

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Crossfade between library songs (Jewelcase's, CONCEPT.md §6: 0–12 s, off by default): near a
 * song's end the next one starts on a second player and the two fade with an equal-power curve.
 * Not for Spotify songs (the Spotify app plays them), the same song again (Repeat One), songs
 * too short for it, and, unless chosen (*Crossfade Within Albums*), not within an album playing
 * in order: that stays gapless. Jewelcase's "smart" fade needs its song analysis, which the phone
 * doesn't have: the last seconds fade. Jewelcase's rules are in `app/src/player.rs`.
 */
object Crossfade {
    const val MAX_SECONDS = 12

    /** A song shorter than this many fades doesn't fade (its fade would be most of it). */
    private const val SHORTEST = 3

    /**
     * How long the change from one library song to the next fades (ms), 0 for gapless. A length
     * of 0 is unknown and doesn't count as short.
     */
    fun fadeMs(
        seconds: Int,
        currentMs: Long,
        nextMs: Long,
        sameSong: Boolean,
        albumInOrder: Boolean,
        withinAlbums: Boolean
    ): Long {
        val fade = seconds.coerceIn(0, MAX_SECONDS) * 1000L
        val short = { ms: Long -> ms in 1 until fade * SHORTEST }
        return when {
            fade == 0L || sameSong -> 0
            albumInOrder && !withinAlbums -> 0
            short(currentMs) || short(nextMs) -> 0
            else -> fade
        }
    }

    /** The leaving and the coming song's share of their volume at [t] (0 to 1 of the fade): equal power. */
    fun levels(t: Float): Pair<Float, Float> {
        val x = t.coerceIn(0f, 1f) * (PI / 2)
        return cos(x).toFloat() to sin(x).toFloat()
    }
}
