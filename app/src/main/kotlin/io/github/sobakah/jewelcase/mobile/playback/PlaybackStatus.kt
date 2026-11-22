package io.github.sobakah.jewelcase.mobile.playback

/**
 * What the player shows besides Media3's state (DESIGN.md §6.1, §7.3): the service writes it,
 * the screens read it (one process).
 */
data class PlaybackStatus(
    /** The user chose another song in the Spotify app: "Playing in Spotify" until Play. */
    val letGo: Boolean = false,
    /** Spotify plays on another device (Spotify Connect): its name; `null` on this phone or unknown. */
    val device: String? = null,
    /** The login predates the permission to ask which device Spotify plays on. */
    val deviceUnknown: Boolean = false
)
