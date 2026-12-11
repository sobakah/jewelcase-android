package io.github.sobakah.jewelcase.mobile.library

import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The music folder's walk: a level's folders listed several at a time, the result as one by one. */
class WalkLevelsTest {
    /** Folder ID → its subfolders' names and files' names; IDs are the relative paths. */
    private val tree = buildMap {
        put("", listOf("A", "B", "C") to listOf("loose.flac"))
        for (artist in listOf("A", "B", "C")) {
            put(artist, (1..4).map { "$artist/Album $it" } to emptyList())
            for (album in 1..4) {
                put("$artist/Album $album", emptyList<String>() to listOf("01.flac", "02.mp3", "cover.jpg"))
            }
        }
    }

    private fun list(id: String, path: String, delayFor: (String) -> Long = { 0 }): FolderListing {
        Thread.sleep(delayFor(id))
        val (folders, files) = tree.getValue(id)
        fun at(name: String) = if (path.isEmpty()) name else "$path/$name"
        return FolderListing(
            audio = files.filter { FileKinds.isAudio(it, null) }.map { AudioDocument("uri:${at(it)}", at(it), 1, 1) },
            images = files.filter { FileKinds.isImage(it) }.map { ImageDocument("uri:${at(it)}", at(it)) },
            folders = folders.map { it to it }
        )
    }

    @Test
    fun aWalkInParallelFindsWhatOneByOneFindsInTheSameOrder() {
        val oneByOne = walkLevels("", 1) { id, path -> list(id, path) }
        // Later folders answer first, as a busy provider may.
        val parallel = walkLevels("", 4) { id, path -> list(id, path) { (20 - it.length).toLong().coerceAtLeast(0) } }
        assertEquals(1 + 3 * 4 * 2, oneByOne.audio.size)
        assertEquals(12, oneByOne.images.size)
        assertEquals(oneByOne, parallel)
        assertEquals("loose.flac", parallel.audio.first().relativePath)
        assertEquals("A/Album 1/01.flac", parallel.audio[1].relativePath)
    }

    @Test
    fun theFoldersOfALevelAreListedAtOnce() {
        val running = AtomicInteger()
        var most = 0
        walkLevels("", 4) { id, path ->
            val now = running.incrementAndGet()
            synchronized(this) { most = maxOf(most, now) }
            Thread.sleep(30)
            running.decrementAndGet()
            list(id, path)
        }
        assertTrue("at most $most at once", most > 1)
        assertTrue("at most $most at once", most <= 4)
    }

    @Test(expected = IOException::class)
    fun aFolderThatCantBeListedFailsTheWalk() {
        walkLevels("", 4) { id, path ->
            if (id == "B/Album 3") throw IOException("gone")
            list(id, path)
        }
    }
}
