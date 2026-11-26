package io.github.sobakah.jewelcase.mobile.ui.library

import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** A library artist's page keeps the Spotify artist its Follow button showed. */
class KeepShownTest {
    private fun artist(id: String, followed: Int?) = SpotifyArtistEntity(id, "IVE", null, emptyList(), followed)

    @Test
    fun unfollowedWhileAnotherOfTheNameIsKnownTheButtonStays() = runBlocking {
        val known = MutableStateFlow<SpotifyArtistEntity?>(null)
        val stored = mutableMapOf("f" to artist("f", null))
        val shown = keepShown(known) { id -> flowOf(stored[id]) }
        // Nothing known of the name: no button.
        assertEquals(null, shown.first())
        known.value = artist("f", 0)
        assertEquals("f", shown.first()?.id)
        // Unfollowed on the page; another IVE is known, so the name alone names none.
        known.value = null
        assertEquals("f", shown.first()?.id)
    }
}
