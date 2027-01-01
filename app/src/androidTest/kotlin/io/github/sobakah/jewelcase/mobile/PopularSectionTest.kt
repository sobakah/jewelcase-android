package io.github.sobakah.jewelcase.mobile

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isNotDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.library.DeezerSong
import io.github.sobakah.jewelcase.mobile.library.db.MostPlayedRow
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import io.github.sobakah.jewelcase.mobile.ui.library.PopularActions
import io.github.sobakah.jewelcase.mobile.ui.library.PopularLists
import io.github.sobakah.jewelcase.mobile.ui.library.PopularState
import io.github.sobakah.jewelcase.mobile.ui.library.popularSection
import io.github.sobakah.jewelcase.mobile.ui.player.LocalPlayer
import io.github.sobakah.jewelcase.mobile.ui.theme.JewelcaseTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Popular section's rows without a page: songs are found at once, [expanded] is what was last asked for. */
class NoPopularActions : PopularActions {
    var expanded by mutableStateOf(false)
    override val keepsQueue = MutableStateFlow(true)

    override fun expand(on: Boolean) {
        expanded = on
    }

    override fun find(entry: PopularState.DeezerEntry, then: (QueueSong) -> Unit) {
        entry.known?.let(then)
    }

    override fun findEach(entries: List<PopularState.DeezerEntry>) = entries.mapNotNull { it.known }.asFlow()
}

/**
 * An artist page's Popular section (the owner, 2026-12-11): with both lists, *Your Most Played*
 * first and a flick to *Popular on Deezer* and back, as high as the list shown; one list alone
 * without the buttons.
 */
@RunWith(AndroidJUnit4::class)
class PopularSectionTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<JewelcaseApplication>()

    private fun played(n: Int) = (1..n).map {
        MostPlayedRow(
            it.toLong(), null, "Played $it", "Artist",
            listOf(
                "Artist"
            ),
            "Album", 60_000, null, null, 10 - it, 0
        )
    }

    private fun deezer(n: Int) = (1..n).map {
        PopularState.DeezerEntry(
            DeezerSong(it.toLong(), "Deezer $it", "Artist", "Album", 60_000, null),
            it.toLong(),
            null
        )
    }

    private val actions = NoPopularActions()

    private fun show(played: List<MostPlayedRow>, deezer: List<PopularState.DeezerEntry>) {
        compose.setContent {
            JewelcaseTheme {
                CompositionLocalProvider(LocalPlayer provides app.container.player) {
                    LazyVerticalGrid(GridCells.Fixed(1)) {
                        val lists = PopularLists(played, deezer, actions.expanded)
                        popularSection(lists, connected = false, origin = "test", actions)
                    }
                }
            }
        }
    }

    private fun shown(text: String) = compose.onNodeWithText(text).isDisplayed()

    @Test
    fun bothListsAreTwoPagesStartingWithYourMostPlayed() {
        show(played(2), deezer(5))
        assertTrue(shown("Played 1"))
        assertFalse(shown("Deezer 1"))
        val pages = compose.onNodeWithTag("popular-pages")
        val short = pages.fetchSemanticsNode().size.height

        pages.performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertTrue(shown("Deezer 5"))
        assertFalse(shown("Played 1"))
        // As high as the longer list now, so the songs below the page don't hide behind it.
        assertTrue(pages.fetchSemanticsNode().size.height > short)

        pages.performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertTrue(shown("Played 2"))
        assertFalse(shown("Deezer 1"))
        assertTrue(pages.fetchSemanticsNode().size.height == short)

        compose.onNodeWithText("Popular on Deezer").performClick()
        compose.waitForIdle()
        assertTrue(shown("Deezer 1"))
    }

    @Test
    fun oneListAloneHasNoButtons() {
        show(played(3), emptyList())
        assertTrue(shown("Played 3"))
        assertFalse(shown("Popular on Deezer"))
        assertTrue(compose.onNodeWithTag("popular-pages").isNotDisplayed())
    }

    @Test
    fun aLongListShowsFiveSongsUntilAskedForMore() {
        show(played(2), deezer(12))
        // The short list has nothing more to show.
        assertFalse(shown("Show More"))
        compose.onNodeWithText("Popular on Deezer").performClick()
        compose.waitForIdle()
        assertTrue(shown("Deezer 5"))
        compose.onNodeWithText("Deezer 6").assertDoesNotExist()
        compose.onNodeWithText("Show More").performClick()
        compose.waitForIdle()
        assertTrue(shown("Deezer 6"))
        compose.onNodeWithText("Deezer 12").assertExists()
        compose.onNodeWithText("Show Less").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Deezer 6").assertDoesNotExist()
    }

    @Test
    fun oneLongListAloneShowsMoreToo() {
        show(played(7), emptyList())
        compose.onNodeWithText("Played 6").assertDoesNotExist()
        compose.onNodeWithText("Show More").performClick()
        compose.waitForIdle()
        assertTrue(shown("Played 7"))
        assertTrue(shown("Show Less"))
    }

    /** The owner, 2026-12-22: a tap emptied the queue. */
    @Test
    fun aTapKeepsTheQueueOrPlaysTheListFromThere() {
        fun stream(id: String) = QueueSong.Stream("spotify:track:$id", id, listOf("A"), null, 60_000, null)
        val songs = (1..3).map {
            PopularState.DeezerEntry(
                DeezerSong(it.toLong(), "Deezer $it", "Artist", "Album", 60_000, null),
                null,
                stream("d$it")
            )
        }
        val player = app.container.player
        fun queue() = player.state.value.let { s -> s.current?.title to s.queue.map { it.title } }
        fun waitFor(current: String, vararg titles: String) =
            compose.waitUntil("$current in ${titles.toList()}", 5_000) { queue() == current to titles.toList() }
        compose.runOnUiThread { player.connect() }
        try {
            show(emptyList(), songs)
            compose.waitUntil(5_000) {
                compose.runOnUiThread { player.playSongs(listOf("a", "b", "c").map(::stream), 1, "test") }
                queue().first == "b"
            }
            compose.onNodeWithText("Deezer 2").performClick()
            waitFor("d2", "a", "d2", "c")

            actions.keepsQueue.value = false
            compose.onNodeWithText("Deezer 2").performClick()
            waitFor("d2", "d1", "d2", "d3")
        } finally {
            compose.runOnUiThread { player.disconnect() }
        }
    }
}
