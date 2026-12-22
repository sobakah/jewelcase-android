package io.github.sobakah.jewelcase.mobile

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.asImage
import coil3.memory.MemoryCache
import io.github.sobakah.jewelcase.mobile.ui.covers.CoverThumbnails
import io.github.sobakah.jewelcase.mobile.ui.covers.forgetCovers
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** A song's new cover shows without starting the app again. */
@RunWith(AndroidJUnit4::class)
class CoverMemoryTest {
    @Test
    fun aChangedCoverLeavesTheMemoryInEverySize() {
        val memory = MemoryCache.Builder().maxSizeBytes(1_000_000).build()
        fun put(key: String, size: String) {
            memory[MemoryCache.Key(key, mapOf("size" to size))] =
                MemoryCache.Value(Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).asImage())
        }
        put("e:changed", "100")
        put("e:changed", "600")
        put("e:other", "100")
        val folder = Files.createTempDirectory("covers").toFile()
        forgetCovers(listOf("e:changed"), CoverThumbnails(folder), memory)
        assertEquals(listOf("e:other"), memory.keys.map { it.key })
        folder.deleteRecursively()
    }
}
