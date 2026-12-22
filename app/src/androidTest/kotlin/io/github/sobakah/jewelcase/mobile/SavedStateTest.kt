package io.github.sobakah.jewelcase.mobile

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.ui.playlists.RemoveFromSpotifyDialog
import io.github.sobakah.jewelcase.mobile.ui.settings.NasDialog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What dialogs keep when the activity is made again (the phone turned), and what they mustn't. */
@RunWith(AndroidJUnit4::class)
class SavedStateTest {
    @get:Rule
    val compose = createComposeRule()
    private val restoring = StateRestorationTester(compose)

    @Test
    fun keepACopyStaysOffWhenThePhoneIsTurned() {
        restoring.setContent {
            RemoveFromSpotifyDialog("A playlist", own = true, keepOffered = true, onDismiss = {}) {}
        }
        compose.onNode(isToggleable()).performClick().assertIsOff()
        restoring.emulateSavedInstanceStateRestore()
        compose.onNode(isToggleable()).assertIsOff()
    }

    @Test
    fun theNasPasswordIsntInTheSavedState() {
        restoring.setContent { NasDialog(null, hasPassword = false, { _, _ -> null }, { _, _ -> }, {}) }
        compose.onNodeWithText("User").performTextInput("someone")
        compose.onNodeWithText("Password").performTextInput("typed-for-the-test")
        restoring.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("someone").assertExists()
        compose.onNodeWithText("•".repeat(18)).assertDoesNotExist()
    }
}
