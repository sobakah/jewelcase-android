package io.github.sobakah.jewelcase.mobile.spotify

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri

/** Spotify URIs from what people paste: `spotify:track:…` or an open.spotify.com link. */
object SpotifyUris {
    private val types = setOf("track", "album", "playlist", "artist", "episode", "show")
    private val idPattern = Regex("[0-9A-Za-z]{22}")

    /** `spotify:<type>:<id>`, or null when [text] is neither a URI nor a link to one. */
    fun parse(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.startsWith("spotify:")) {
            val parts = trimmed.split(':')
            return trimmed.takeIf { parts.size == 3 && parts[1] in types && idPattern.matches(parts[2]) }
        }
        val path = Regex("^https?://open\\.spotify\\.com/(.*)$").find(trimmed)?.groupValues?.get(1) ?: return null
        val segments = path.substringBefore('?').substringBefore('#').split('/').filter { it.isNotEmpty() }
        // Links may start with a locale: open.spotify.com/intl-de/track/<id>
        val start = if (segments.firstOrNull()?.startsWith("intl-") == true) 1 else 0
        val type = segments.getOrNull(start) ?: return null
        val id = segments.getOrNull(start + 1) ?: return null
        return if (type in types && idPattern.matches(id)) "spotify:$type:$id" else null
    }

    /** The open.spotify.com page of `spotify:<type>:<id>`, or null for anything else (local files). */
    fun webUrl(uri: String): String? {
        val parts = uri.split(':')
        return if (parts.size == 3 && parts[0] == "spotify" && parts[1] in types && idPattern.matches(parts[2])) {
            "https://open.spotify.com/${parts[1]}/${parts[2]}"
        } else {
            null
        }
    }

    /** Opens [uri] in the Spotify app, or its web page when the app isn't there. */
    fun open(context: Context, uri: String) {
        val view = { target: String ->
            Intent(Intent.ACTION_VIEW, target.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(view(uri))
        } catch (_: ActivityNotFoundException) {
            webUrl(uri)?.let { context.startActivity(view(it)) }
        }
    }

    const val SPOTIFY_PACKAGE = "com.spotify.music"
}

/**
 * Spotify's album images come in 640, 300 and 64 px, with addresses that differ only in a size
 * code (`ab67616d0000b273…`, `…00001e02…`, `…00004851…`). Songs keep the 300 px one, for rows;
 * the full player asks for the 640 px one, and falls back to the stored one if it fails.
 */
object SpotifyImages {
    private val albumImage = Regex("^(https://i\\.scdn\\.co/image/ab67616d0000)(1e02|4851)([0-9a-f]+)$")

    /** The 640 px copy of a Spotify album image, or null when [url] isn't a smaller one. */
    fun large(url: String?): String? = url?.let { albumImage.matchEntire(it) }
        ?.let { "${it.groupValues[1]}b273${it.groupValues[3]}" }
}
