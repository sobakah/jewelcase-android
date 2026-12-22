package io.github.sobakah.jewelcase.mobile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.library.PickerSort
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistRow
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity
import io.github.sobakah.jewelcase.mobile.ui.playlists.AlreadyDialog
import io.github.sobakah.jewelcase.mobile.ui.playlists.PickerList
import io.github.sobakah.jewelcase.mobile.ui.theme.JewelcaseTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The playlists of *Add to Playlist…*: their order, and what a tap on one that has the song asks. */
@RunWith(AndroidJUnit4::class)
class PlaylistPickerTest {
    @get:Rule
    val compose = createComposeRule()

    private fun spotify(id: String, name: String) =
        SpotifyPlaylistEntity(id, name, "ME", true, false, "s", "s", 1, null, false, 0, "me")

    private val liked = spotify(SpotifyPlaylistEntity.LIKED_SONGS, "")

    /** The rows' names from the top. */
    private fun names() = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        .sortedBy { it.positionInRoot.y }
        .map { it.config.getOrNull(SemanticsProperties.Text)?.first()?.text }

    /** The owner, 2026-12-22: below the playlists that have the song, above all others. */
    @Test
    fun likedSongsComeRightAfterThePlaylistsThatHaveTheSong() {
        var likedHas by mutableStateOf(0)
        var tapped: Pair<String, Int>? = null
        compose.setContent {
            JewelcaseTheme {
                PickerList(
                    local = listOf(LocalPlaylistRow(1, "Phone", 9, 3, 1), LocalPlaylistRow(2, "Phone Has", 1, 3, 1)),
                    covers = emptyList(),
                    spotify = listOf(spotify("a", "Spotify"), spotify("b", "Spotify Has")),
                    liked = liked,
                    has = { if (it.id == 2L) 1 else 0 },
                    spotifyHas = {
                        if (it == liked) {
                            likedHas
                        } else if (it.id == "b") {
                            1
                        } else {
                            0
                        }
                    },
                    of = 1,
                    sort = PickerSort.Changed,
                    finding = null,
                    onNew = {},
                    onLocal = { _, _ -> },
                    onSpotify = { playlist, has -> tapped = playlist.id to has }
                )
            }
        }
        val order = listOf("New Playlist…", "Phone Has", "Spotify Has", "Liked Songs", "Phone", "Spotify")
        assertEquals(order, names())
        compose.onNodeWithText("Liked Songs").performClick()
        assertEquals(SpotifyPlaylistEntity.LIKED_SONGS to 0, tapped)

        likedHas = 1
        compose.waitForIdle()
        assertEquals(order, names())
        compose.onNodeWithText("Liked Songs").performClick()
        assertEquals(SpotifyPlaylistEntity.LIKED_SONGS to 1, tapped)
    }

    @Test
    fun aSongCantBeAddedToLikedSongsTwice() {
        var has by mutableStateOf(2)
        compose.setContent {
            JewelcaseTheme { AlreadyDialog("Liked Songs", has, 2, liked = true, {}, {}, {}) }
        }
        compose.onNodeWithText("Remove the 2 songs from your Liked Songs?").assertExists()
        compose.onNodeWithText("Add Again").assertDoesNotExist()
        compose.onNodeWithText("Add the Others").assertDoesNotExist()
        has = 1
        compose.onNodeWithText("Add the Others").assertExists()
    }
}
