package io.github.sobakah.jewelcase.mobile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.library.KeptData
import io.github.sobakah.jewelcase.mobile.library.KeptFiles
import io.github.sobakah.jewelcase.mobile.library.db.LibraryDatabase
import io.github.sobakah.jewelcase.mobile.ui.settings.KINDS_TAG
import io.github.sobakah.jewelcase.mobile.ui.settings.KeptSection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Settings → *Kept on This Phone*: folded, it unfolds straight down, at full width from the start. */
@RunWith(AndroidJUnit4::class)
class KeptSectionTest {
    @get:Rule
    val compose = createComposeRule()

    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        LibraryDatabase::class.java
    ).build()

    @After
    fun close() = db.close()

    @Test
    fun theKindsUnfoldDownwardsNotDiagonally() {
        val kept = KeptData(db.keptDao(), KeptFiles { null }, KeptFiles { null }, clearAllImages = {})
        compose.setContent { Column(Modifier.fillMaxWidth()) { KeptSection(kept) } }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Kept on This Phone").performClick()
        // Partway through the unfolding.
        compose.mainClock.advanceTimeBy(100)
        val width = compose.onRoot().getBoundsInRoot().width
        val midway = compose.onNodeWithTag(KINDS_TAG).getBoundsInRoot()
        assertEquals(width, midway.width)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        val unfolded = compose.onNodeWithTag(KINDS_TAG).getBoundsInRoot()
        assertTrue("${midway.height} < ${unfolded.height}", midway.height < unfolded.height - 1.dp)
    }
}
