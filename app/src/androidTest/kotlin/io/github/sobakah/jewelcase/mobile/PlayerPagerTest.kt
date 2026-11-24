package io.github.sobakah.jewelcase.mobile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.ui.player.PlayerPager
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The player's pages: a short slow swipe turns the page, a shorter one springs back; none stops halfway. */
@RunWith(AndroidJUnit4::class)
class PlayerPagerTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var pager: PagerState

    private fun show() {
        compose.setContent {
            pager = rememberPagerState(initialPage = 1) { 3 }
            PlayerPager(pager, Modifier.size(400.dp).testTag("pages")) { Box(Modifier.fillMaxSize()) }
        }
    }

    /** A drag of [share] of the width to the left, slow, held still before letting go (no fling). */
    private fun slowSwipeLeft(share: Float) = compose.onNodeWithTag("pages").performTouchInput {
        down(center)
        val steps = 20
        repeat(steps) {
            advanceEventTime(30)
            moveBy(androidx.compose.ui.geometry.Offset(-width * share / steps, 0f))
        }
        advanceEventTime(400)
        up()
    }

    @Test
    fun aQuarterTurnsThePage() {
        show()
        slowSwipeLeft(0.25f)
        compose.waitForIdle()
        assertEquals(2, pager.settledPage)
        assertEquals(0f, pager.currentPageOffsetFraction, 0.001f)
    }

    @Test
    fun aTenthSpringsBack() {
        show()
        slowSwipeLeft(0.1f)
        compose.waitForIdle()
        assertEquals(1, pager.settledPage)
        assertEquals(0f, pager.currentPageOffsetFraction, 0.001f)
    }
}
