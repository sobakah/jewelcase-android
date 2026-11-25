package io.github.sobakah.jewelcase.mobile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.ui.components.CoverPage
import io.github.sobakah.jewelcase.mobile.ui.components.SheenHeader
import io.github.sobakah.jewelcase.mobile.ui.components.sheenBarColors
import io.github.sobakah.jewelcase.mobile.ui.components.sheenTint
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A cover page's bar, as the album, artist and playlist pages have it: clear at the top, so the
 * sheen shows through; filled with the sheen's tint once the list has scrolled, so the header
 * goes under the bar instead of being cut off at an invisible edge (the owner, 2026-11-26).
 */
@RunWith(AndroidJUnit4::class)
class SheenBarTest {
    @get:Rule
    val compose = createComposeRule()

    private var tint = Color.Unspecified
    private var background = Color.Unspecified

    @OptIn(ExperimentalMaterial3Api::class)
    private fun show() {
        compose.setContent {
            CoverPage(null, null) { sheen ->
                tint = sheenTint()
                background = MaterialTheme.colorScheme.background
                val list = rememberLazyListState()
                Column(Modifier.fillMaxSize()) {
                    TopAppBar(
                        title = {},
                        colors = sheenBarColors(scrolled = list.canScrollBackward),
                        modifier = Modifier.testTag("bar")
                    )
                    LazyColumn(Modifier.fillMaxSize().testTag("list"), state = list) {
                        item {
                            SheenHeader(sheen) { Box(Modifier.size(300.dp).sheenCover()) }
                        }
                        items(100) { Text("Song $it", Modifier.fillMaxWidth().height(56.dp)) }
                    }
                }
            }
        }
    }

    /** The bar's colour at its left end (no icons there). */
    private fun barColour(): Color {
        val pixels = compose.onNodeWithTag("bar").captureToImage().toPixelMap()
        return pixels[4, pixels.height / 2]
    }

    private fun near(a: Color, b: Color) =
        abs(a.red - b.red) < 0.02f && abs(a.green - b.green) < 0.02f && abs(a.blue - b.blue) < 0.02f

    @Test
    fun scrolledTheBarHasTheSheensTintInsteadOfThePageBehindIt() {
        show()
        compose.onNodeWithTag("list").performScrollToIndex(40)
        compose.waitForIdle()
        // The header is far up: the page behind the bar is its background, the bar the tint.
        assertTrue("tint and background differ", !near(tint, background))
        val bar = barColour()
        assertTrue("bar $bar, tint $tint", near(bar, tint))
    }
}
