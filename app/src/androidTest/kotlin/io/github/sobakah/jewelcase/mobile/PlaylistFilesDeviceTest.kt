package io.github.sobakah.jewelcase.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.library.PlaylistFiles
import io.github.sobakah.jewelcase.mobile.library.PlaylistFiles.Entry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** XSPF with Android's own XML parser (the JVM tests run the JDK's, which takes more features). */
@RunWith(AndroidJUnit4::class)
class PlaylistFilesDeviceTest {
    @Test
    fun anXspfFileIsReadOnThePhone() {
        val entries = listOf(
            Entry("RM/Indigo/01 Yun.flac", "Yun", "RM", "Indigo", 200_000),
            Entry(null, "Streamed", "Someone", null, 180_000, spotifyUri = "spotify:track:abc")
        )
        val text = PlaylistFiles.writeXspf("Road Trip", entries)
        assertEquals("Road Trip" to entries, PlaylistFiles.read(text, "Road Trip.xspf"))
    }
}
