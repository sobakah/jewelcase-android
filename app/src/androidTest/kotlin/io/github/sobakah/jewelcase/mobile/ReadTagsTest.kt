package io.github.sobakah.jewelcase.mobile

import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.core.TagException
import io.github.sobakah.jewelcase.mobile.core.Tags
import io.github.sobakah.jewelcase.mobile.core.readTags
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Rust library through UniFFI on Android: tags read from a file descriptor, as the scan
 * does with a document's. The files are rust/tests/data (tools/make-test-media.py).
 */
@RunWith(AndroidJUnit4::class)
class ReadTagsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun read(name: String): Tags {
        // Assets sit inside the APK at an offset; the scan's descriptors start at 0, so copy.
        val file = File(instrumentation.targetContext.cacheDir, name)
        instrumentation.context.assets.open(name).use { input -> file.outputStream().use { input.copyTo(it) } }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { readTags(it.fd, name) }
    }

    @Test
    fun flac() {
        val tags = read("song.flac")
        assertEquals("Test Song 1", tags.title)
        assertEquals("KRA382400001", tags.isrc)
        assertEquals(-7.53, tags.replaygainTrackDb!!, 0.001)
        assertTrue(tags.hasLyrics && tags.lyricsSynced && tags.hasCover)
        assertEquals("FLAC", tags.format)
    }

    @Test
    fun m4aIsrcFromXid() {
        val tags = read("song.m4a")
        assertEquals("USUM71900001", tags.isrc)
        assertTrue(tags.hasLyrics && tags.lyricsSynced)
    }

    @Test
    fun mp3IsrcFromTsrc() {
        val tags = read("song.mp3")
        assertEquals("GBAYE1500001", tags.isrc)
        assertTrue(tags.hasLyrics && !tags.lyricsSynced)
    }

    @Test(expected = TagException.Io::class)
    fun badDescriptor() {
        readTags(-1, "x.flac")
    }
}
