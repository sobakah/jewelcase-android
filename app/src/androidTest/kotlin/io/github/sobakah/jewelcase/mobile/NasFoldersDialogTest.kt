package io.github.sobakah.jewelcase.mobile

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.ui.settings.NasFoldersDialog
import io.github.sobakah.jewelcase.mobile.ui.theme.JewelcaseTheme
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Settings → NAS → *Folders to Pull*. */
@RunWith(AndroidJUnit4::class)
class NasFoldersDialogTest {
    @get:Rule
    val compose = createComposeRule()
    private var saved: Set<String>? = null

    private fun show(excluded: Set<String>, folders: suspend (String) -> List<String>) = compose.setContent {
        JewelcaseTheme { NasFoldersDialog(excluded, folders, onSave = { saved = it }, onDismiss = {}) }
    }

    @Test
    fun aFolderAndOneInsideAnotherAreLeftOut() {
        val nas = mapOf("" to listOf("Artist", "Podcasts"), "Artist" to listOf("Demos", "Live"))
        show(emptySet()) { nas.getValue(it) }
        compose.onNodeWithContentDescription("Podcasts").assertIsOn().performClick().assertIsOff()
        // Left out as a whole: nothing in it to choose.
        compose.onNodeWithText("Podcasts").assertHasNoClickAction()
        compose.onNodeWithText("Artist").performClick()
        compose.onNodeWithContentDescription("Demos").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Artist").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Indeterminate)
        )
        compose.onNodeWithText("Save").performClick()
        assertEquals(setOf("Podcasts", "Artist/Demos"), saved)
    }

    @Test
    fun withoutTheNasAFolderLeftOutCanBePulledAgain() {
        show(setOf("Podcasts")) { throw IOException("no route") }
        compose.onNodeWithContentDescription("Podcasts").assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText("Save").performClick()
        assertEquals(emptySet<String>(), saved)
    }
}
