package io.github.sobakah.jewelcase.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.ui.components.COVER_BAR_TAG
import io.github.sobakah.jewelcase.mobile.ui.components.CoverPage
import io.github.sobakah.jewelcase.mobile.ui.components.CoverPageLayout
import io.github.sobakah.jewelcase.mobile.ui.components.SheenHeader
import io.github.sobakah.jewelcase.mobile.ui.components.sheenBarColors
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A cover page's bar, as the album, artist and playlist pages have it: over the list, which
 * starts below it and runs on behind it, so a cover scrolled up stays in sight under the bar
 * instead of being cut off at its edge (the owner, 2026-11-26).
 */
@RunWith(AndroidJUnit4::class)
class SheenBarTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scroll: (Int) -> Unit

    @OptIn(ExperimentalMaterial3Api::class)
    private fun show() {
        compose.setContent {
            CoverPage(null, null) { sheen ->
                val list = rememberLazyListState()
                val scope: CoroutineScope = rememberCoroutineScope()
                scroll = { px -> scope.launch { list.scrollBy(px.toFloat()) } }
                CoverPageLayout(list.canScrollBackward, bar = {
                    TopAppBar(title = {}, colors = sheenBarColors())
                }) { top ->
                    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(top = top)) {
                        item {
                            SheenHeader(sheen) {
                                // A pure red cover: easy to find in the bar's pixels.
                                Box(Modifier.size(300.dp).background(Color.Red).testTag("cover").sheenCover())
                            }
                        }
                        items(100) { Text("Song $it", Modifier.fillMaxWidth().height(56.dp)) }
                    }
                }
            }
        }
    }

    /** The bar's colour at its left end, below the status bar (no icons there). */
    private fun barColour(): Color {
        val pixels = compose.onNodeWithTag(COVER_BAR_TAG).captureToImage().toPixelMap()
        return pixels[4, pixels.height * 3 / 4]
    }

    @Test
    fun atTheTopTheCoverStartsBelowTheBar() {
        show()
        compose.waitForIdle()
        val bar = compose.onNodeWithTag(COVER_BAR_TAG).getBoundsInRoot()
        val cover = compose.onNodeWithTag("cover").getBoundsInRoot()
        assertTrue("bar ends ${bar.bottom}, cover starts ${cover.top}", abs((cover.top - bar.bottom).value) < 1f)
        val colour = barColour()
        assertTrue("no red in the bar at the top: $colour", colour.red - colour.blue < 0.3f)
    }

    @Test
    fun scrolledTheCoverShowsThroughTheBar() {
        show()
        compose.waitForIdle()
        // A third of the cover goes up behind the bar.
        compose.runOnIdle { scroll(300) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        val colour = barColour()
        // Red under the tint's fade: plainly redder than blue or green.
        assertTrue("the cover shows through the bar: $colour", colour.red - colour.blue > 0.2f)
        assertTrue("the fade lies over it: $colour", colour.green > 0.05f)
    }
}
