package io.github.sobakah.jewelcase.mobile

import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.ui.player.CoverPage
import io.github.sobakah.jewelcase.mobile.ui.player.HINT_MS
import io.github.sobakah.jewelcase.mobile.ui.player.LYRICS
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The labels on the player's cover: a tap on one turns to its page while it can be seen. */
@RunWith(AndroidJUnit4::class)
class CoverLabelsTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val song = PlayerConnection.Song(0, "track:1@0", "Song", "Artist", "Album", null, 1000)
    private var went = -1

    private fun show() {
        compose.setContent {
            val pager = rememberPagerState(initialPage = 1) { 3 }
            CoverPage(pager, song, playing = true, goTo = { went = it })
        }
    }

    /** The cover: the node whose tap shows the labels. */
    private val cover = SemanticsMatcher("the cover") {
        it.config.getOrNull(SemanticsActions.OnClick)?.label == context.getString(R.string.player_show_hints)
    }

    @Test
    fun aTapOnAShownLabelTurnsThePage() {
        show()
        compose.onNode(cover).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(context.getString(R.string.player_lyrics), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(LYRICS, went)
    }

    @Test
    fun aTapOnAFadingLabelTurnsThePageToo() {
        compose.mainClock.autoAdvance = false
        show()
        compose.onNode(cover).performClick()
        // The labels' time is up and they fade out: a frame or two into it, they still show.
        compose.mainClock.advanceTimeBy(HINT_MS + 32)
        compose.onNodeWithText(context.getString(R.string.player_lyrics), useUnmergedTree = true).performClick()
        compose.mainClock.advanceTimeBy(100)
        assertEquals(LYRICS, went)
    }
}
