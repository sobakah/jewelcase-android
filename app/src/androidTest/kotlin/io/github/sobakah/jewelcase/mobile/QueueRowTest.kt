package io.github.sobakah.jewelcase.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.playback.PlayerConnection
import io.github.sobakah.jewelcase.mobile.ui.player.QueueRow
import io.github.sobakah.jewelcase.mobile.ui.player.QueueSheetColor
import io.github.sobakah.jewelcase.mobile.ui.theme.JewelcaseTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The queue's rows lie on the sheet's colour, not on a darker box of their own (the owner's report). */
@RunWith(AndroidJUnit4::class)
class QueueRowTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aRowHasTheSheetsColour() {
        var sheet = Color.Unspecified
        compose.setContent {
            JewelcaseTheme {
                sheet = QueueSheetColor()
                Box(Modifier.background(sheet).width(400.dp)) {
                    Box(Modifier.testTag("row")) {
                        QueueRow(PlayerConnection.Song(0, "track:1@0", "Song", "Artist", "Album", null, 60_000))
                    }
                }
            }
        }
        val image = compose.onNodeWithTag("row").captureToImage().asAndroidBitmap()
        // Between the cover and the title, where only the row's background shows.
        val x = (image.width * 0.18f).toInt()
        assertEquals(Integer.toHexString(sheet.toArgb()), Integer.toHexString(image.getPixel(x, 4)))
    }
}
