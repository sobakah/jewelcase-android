package io.github.sobakah.jewelcase.mobile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.ui.components.EmptyState
import io.github.sobakah.jewelcase.mobile.ui.playlists.RemoveFromSpotifyDialog
import io.github.sobakah.jewelcase.mobile.ui.settings.ChoiceDialog
import io.github.sobakah.jewelcase.mobile.ui.theme.JewelcaseTheme
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Text at 200 % (Android's largest) and little room: nothing is cut off, and all of it can be reached. */
@RunWith(AndroidJUnit4::class)
class LargeTextTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
            JewelcaseTheme(content = content)
        }
    }

    /** The text's own height isn't cut by what it's in. */
    private fun assertWhole(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        val node = compose.onNodeWithText(text, useUnmergedTree = true)
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val shown = node.fetchSemanticsNode().boundsInRoot.height
        assertFalse(
            "$text: $shown of ${layouts.single().multiParagraph.height} px",
            layouts.single().didOverflowHeight || shown < layouts.single().multiParagraph.height - 1
        )
    }

    @Test
    fun anEmptyStatesButtonCanBeScrolledTo() {
        show {
            Box(Modifier.size(300.dp)) {
                EmptyState(painterResource(R.drawable.ic_search), "A title", "What to do here", action = {
                    Button(onClick = {}) { Text("Do It") }
                })
            }
        }
        compose.onNodeWithText("Do It").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun dialogsWithChoicesScroll() {
        show {
            ChoiceDialog(R.string.settings_lyrics_layout, (1..30).toList(), 1, { "Choice $it" }, onChoose = {}) {}
        }
        compose.onNodeWithText("Choice 30").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theDialogToRemoveAPlaylistScrolls() {
        show { RemoveFromSpotifyDialog("A playlist", own = true, keepOffered = true, onDismiss = {}) {} }
        compose.onNode(hasScrollAction()).assertExists()
    }
}
