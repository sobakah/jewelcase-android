package io.github.sobakah.jewelcase.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.ui.player.PlayerLayers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The growing player: the full player's top row takes its taps once open, not the unseen mini player. */
@RunWith(AndroidJUnit4::class)
class PlayerLayersTest {
    @get:Rule
    val compose = createComposeRule()

    private val taps = mutableListOf<String>()
    private var progress by mutableFloatStateOf(0f)

    private fun show() {
        compose.setContent {
            Box(Modifier.fillMaxSize().testTag("container")) {
                PlayerLayers(
                    progress = { progress },
                    windowHeight = 600.dp,
                    full = { Box(Modifier.fillMaxSize().clickable { taps += "full" }) },
                    mini = { modifier ->
                        Box(modifier.fillMaxWidth().height(64.dp).clickable { taps += "mini" })
                    }
                )
            }
        }
    }

    private fun tapTheTop() = compose.onNodeWithTag("container").performTouchInput { click(Offset(centerX, 40f)) }

    @Test
    fun theOpenPlayersTopRowGetsTheTap() {
        progress = 1f
        show()
        tapTheTop()
        compose.waitForIdle()
        assertEquals(listOf("full"), taps)
    }

    @Test
    fun theMiniPlayerGetsItWhileClosed() {
        progress = 0f
        show()
        tapTheTop()
        compose.waitForIdle()
        assertEquals(listOf("mini"), taps)
    }
}
