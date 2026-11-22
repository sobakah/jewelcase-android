package io.github.sobakah.jewelcase.mobile.playback

import kotlin.math.min
import kotlin.math.pow

/** The ReplayGain setting (Jewelcase's `replaygain`: off, auto, track, album). */
enum class ReplayGainMode(val key: String) {
    Off("off"),

    /** Album gain while an album plays in order, track gain otherwise. */
    Auto("auto"),
    Track("track"),
    Album("album")
    ;

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: Auto
    }
}

/** Jewelcase's ReplayGain rules (`core/src/playback.rs`, `app/src/player.rs`), as a volume. */
object ReplayGain {
    /**
     * On top of ReplayGain's −18 LUFS reference: +4 dB is about Spotify's −14 LUFS, so local and
     * Spotify songs play equally loud (Jewelcase's `PREAMP_DB`).
     */
    const val PREAMP_DB = 4.0

    /**
     * The gain for a song in dB, or null to play it as it is (off, or no gain tags; Jewelcase
     * plays those at 0 dB unless measured, which this app doesn't).
     */
    fun gainDb(mode: ReplayGainMode, albumInOrder: Boolean, trackDb: Double?, albumDb: Double?): Double? {
        val album = when (mode) {
            ReplayGainMode.Off -> return null
            ReplayGainMode.Album -> true
            ReplayGainMode.Track -> false
            ReplayGainMode.Auto -> albumInOrder
        }
        val tagged = if (album) albumDb ?: trackDb else trackDb ?: albumDb
        return tagged?.plus(PREAMP_DB)
    }

    /**
     * The player volume for a gain. A volume can only attenuate, so gains above 0 dB play at
     * 0 dB (no clipping either, so no limiter needed; DESIGN.md §6.2).
     */
    fun volume(gainDb: Double?): Float = if (gainDb == null) 1f else 10.0.pow(min(gainDb, 0.0) / 20).toFloat()
}
