package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.library.PlaylistFiles.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistFilesTest {
    private val paths = mapOf("RM/Indigo/01 Yun.flac" to 1L, "Indigo/01 Yun.flac" to 2L, "TXT/樂-STAR/02 Song.m4a" to 3L)

    @Test
    fun readsJewelcasesM3u8WithItsAbsolutePaths() {
        val text = """
            #EXTM3U
            #EXTINF:200,RM - Yun
            /home/someone/Musik/RM/Indigo/01 Yun.flac
            #EXTINF:-1,Only a Title
            C:\Music\TXT\樂-STAR\02 Song.m4a
            http://example.com/stream.mp3
        """.trimIndent()
        val (name, entries) = PlaylistFiles.read(text, "Road Trip.m3u8")
        assertEquals("Road Trip", name)
        assertEquals(
            listOf(
                Entry("/home/someone/Musik/RM/Indigo/01 Yun.flac", "Yun", "RM", durationMs = 200_000),
                Entry("C:/Music/TXT/樂-STAR/02 Song.m4a", "Only a Title")
            ),
            entries
        )
        // The longest path it ends with, on a folder boundary.
        assertEquals(1L, PlaylistFiles.matchPath(entries[0].location!!, paths))
        assertEquals(3L, PlaylistFiles.matchPath(entries[1].location!!, paths))
        assertNull(PlaylistFiles.matchPath("/x/XRM/Indigo/01 Yun.flac2", paths))
    }

    @Test
    fun readsJewelcasesXspfWithFileUris() {
        val text = """
            <?xml version="1.0" encoding="UTF-8"?>
            <playlist version="1" xmlns="http://xspf.org/ns/0/">
              <title>Rock &amp; Roll</title>
              <trackList>
                <track>
                  <location>file:///home/someone/Musik/RM/Indigo/01%20Yun.flac</location>
                  <title>Yun</title><creator>RM</creator><album>Indigo</album><duration>200000</duration>
                </track>
                <track><title>Spotify Only</title><creator>A &amp; B</creator></track>
              </trackList>
            </playlist>
        """.trimIndent()
        val (name, entries) = PlaylistFiles.read(text, "whatever.xspf")
        assertEquals("Rock & Roll", name)
        assertEquals(
            listOf(
                Entry("/home/someone/Musik/RM/Indigo/01 Yun.flac", "Yun", "RM", "Indigo", 200_000),
                Entry(title = "Spotify Only", artist = "A & B")
            ),
            entries
        )
    }

    @Test
    fun xspfKeepsFilesAndSpotifySongsThroughARoundTrip() {
        val entries = listOf(
            Entry("TXT/樂-STAR/02 Song & More.m4a", "Song & More", "TXT", "樂-STAR", 180_000),
            Entry(null, "Streamed", "Someone", null, 200_000, spotifyUri = "spotify:track:abc"),
            Entry("odd/a:b #1.flac", "Odd")
        )
        val text = PlaylistFiles.writeXspf("Mine <3", entries)
        // Relative URI references, as Jewelcase reads them against the playlist's folder.
        assertEquals(true, "<location>TXT/%E6%A8%82-STAR/02%20Song%20%26%20More.m4a</location>" in text)
        assertEquals("Mine <3" to entries, PlaylistFiles.read(text, "x.xspf"))
    }

    @Test
    fun readsTheM3uOfAnOlderWindowsProgram() {
        // "Björk - It’s" in Windows-1252; the same as UTF-8 stays as it is.
        val line = "#EXTINF:200,Bj\u00F6rk - It\u2019s\nBj\u00F6rk.flac\n"
        val old = line.map { if (it == '\u2019') 0x92.toByte() else it.code.toByte() }.toByteArray()
        for (bytes in listOf(old, line.toByteArray())) {
            val entry = PlaylistFiles.read(PlaylistFiles.decode(bytes), "Mix.m3u").second.single()
            assertEquals(
                listOf("Bj\u00F6rk", "It\u2019s", "Bj\u00F6rk.flac"),
                listOf(entry.artist, entry.title, entry.location)
            )
        }
    }

    @Test
    fun m3u8ListsFilesOnly() {
        val text = PlaylistFiles.writeM3u8(
            listOf(
                Entry("RM/Indigo/01 Yun.flac", "Yun", "RM", durationMs = 200_500),
                Entry(null, "Streamed", spotifyUri = "spotify:track:abc")
            )
        )
        assertEquals("#EXTM3U\n#EXTINF:200,RM - Yun\nRM/Indigo/01 Yun.flac\n", text)
        assertEquals(
            listOf(Entry("RM/Indigo/01 Yun.flac", "Yun", "RM", durationMs = 200_000)),
            PlaylistFiles.read(text, "a.m3u8").second
        )
    }

    @Test
    fun m3uEntriesAreKeptWhenTheirLocationIsOddButTheyHaveATitle() {
        val text = """
            #EXTM3U
            #EXTINF:200,RM - Yun
            file:///C:/Music/RM/Indigo/01 Yun.flac
            #EXTINF:100,AC/DC - Thunder
            AC:DC/Album/01 Thunder.flac
            #EXTINF:180,Someone - On the Radio
            https://example.com/stream.mp3
        """.trimIndent()
        assertEquals(
            listOf(
                Entry("/C:/Music/RM/Indigo/01 Yun.flac", "Yun", "RM", durationMs = 200_000),
                Entry("AC:DC/Album/01 Thunder.flac", "Thunder", "AC/DC", durationMs = 100_000),
                // Found by title, artist and length, if at all.
                Entry(null, "On the Radio", "Someone", durationMs = 180_000)
            ),
            PlaylistFiles.read(text, "x.m3u").second
        )
        assertEquals(1L, PlaylistFiles.matchPath("/C:/Music/RM/Indigo/01 Yun.flac", paths))
    }
}
