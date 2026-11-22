package io.github.sobakah.jewelcase.mobile.ui.player

import androidx.compose.runtime.staticCompositionLocalOf
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection

/** The player for any screen that starts playback (album pages, song lists). */
val LocalPlayer = staticCompositionLocalOf<PlayerConnection> { error("No player") }
