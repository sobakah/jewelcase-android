package io.github.sobakah.jewelcase.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.library.KeptKind
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyAlbumSongsEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyArtistEntity
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.spotify.SpotifyAlbumScreen
import io.github.sobakah.jewelcase.mobile.ui.spotify.SpotifyArtistScreen
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Spotify's pages without a login: nothing is asked of Spotify, and the page says what's wrong. */
@RunWith(AndroidJUnit4::class)
class SpotifyPagesTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<JewelcaseApplication>()

    private fun show(page: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalPlayer provides app.container.player, content = page)
    }

    private fun waitFor(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun clearSpotify() = runBlocking { app.container.kept.clear(KeptKind.Spotify) }

    @Test
    fun anAlbumThatCantBeReadSaysWhy() {
        show { SpotifyAlbumScreen("not-kept", open = {}, back = {}) }
        waitFor("Spotify can't be asked right now")
    }

    /** Asked again, which fails here: before, the page was empty. */
    @Test
    fun anOpenAlbumIsReadAgainWhenSpotifysDataIsCleared() {
        val now = System.currentTimeMillis()
        val album =
            SpotifyAlbumEntity("kept", "Kept Album", listOf("A"), emptyList(), 2020, "album", 0, null, null, null, null)
        runBlocking {
            app.container.shelfDao.upsertAlbums(listOf(album))
            app.container.shelfDao.saveAlbumSongs(SpotifyAlbumSongsEntity("kept", "[]", now))
        }
        show { SpotifyAlbumScreen("kept", open = {}, back = {}) }
        waitFor("Kept Album")
        clearSpotify()
        waitFor("Spotify can't be asked right now")
    }

    @Test
    fun anOpenArtistIsReadAgainWhenSpotifysDataIsCleared() {
        val now = System.currentTimeMillis()
        runBlocking {
            app.container.shelfDao.upsertArtists(
                listOf(SpotifyArtistEntity("kept", "Kept Artist", null, emptyList(), null, now, 0))
            )
        }
        show { SpotifyArtistScreen("kept", open = {}, back = {}) }
        waitFor("Kept Artist")
        clearSpotify()
        waitFor("Spotify can't be asked right now")
    }
}
