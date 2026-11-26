package io.github.sobakah.jewelcase.mobile.playback

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shuffle that spreads artists and albums out (the owner, 2026-11-26). */
class SpreadShuffleTest {
    /** "artist/album/n": the song's key from its name; "-" for an unknown part. */
    private fun key(song: String): SpreadKey {
        val (artist, album) = song.split('/')
        return SpreadKey(artist.takeIf { it != "-" }, album.takeIf { it != "-" })
    }

    private fun artist(song: String) = song.substringBefore('/')

    /** How often a song follows one by the same artist. */
    private fun sameArtistNeighbours(order: List<String>) =
        order.zipWithNext().count { (a, b) -> artist(a) == artist(b) }

    /** A playlist of three artists with five songs each and ten others, each by its own artist. */
    private val playlist =
        listOf("A", "B", "C").flatMap { a -> (1..5).map { "$a/x/$it" } } + (1..10).map { "solo$it/-/1" }

    @Test
    fun everySongStaysAndTheOrderIsRandom() {
        val orders = (1..20).map { spreadShuffle(playlist, ::key, Random(it)) }
        orders.forEach { assertEquals(playlist.sorted(), it.sorted()) }
        assertTrue("20 shuffles, ${orders.toSet().size} orders", orders.toSet().size == 20)
    }

    @Test
    fun anArtistsSongsComeApartFarMoreOftenThanAtRandom() {
        val runs = 500
        val spread = (1..runs).sumOf { sameArtistNeighbours(spreadShuffle(playlist, ::key, Random(it))) }
        val plain = (1..runs).sumOf { sameArtistNeighbours(playlist.shuffled(Random(it))) }
        // At random, about 2.4 a shuffle here (3 artists × 4 pairs × 5/25 … ); spread, nearly none.
        assertTrue("plain $plain, spread $spread", plain > runs)
        assertTrue("plain $plain, spread $spread", spread < runs / 20)
    }

    @Test
    fun anArtistsAlbumsTakeTurns() {
        // One artist, two albums of four: their songs mostly alternate. Two groups starting close
        // together may swap a pair (the places' jitter), as in Spotify's shuffle.
        val songs = (1..4).map { "A/one/$it" } + (1..4).map { "A/two/$it" }
        val runs = 200
        fun together(order: List<String>) = order.zipWithNext().count { (a, b) -> key(a).album == key(b).album }
        val spread = (1..runs).sumOf { together(spreadShuffle(songs, ::key, Random(it))) }
        val plain = (1..runs).sumOf { together(songs.shuffled(Random(it))) }
        // At random 3 of the 7 neighbours a shuffle; spread, about a quarter of one.
        assertTrue("plain $plain, spread $spread", spread * 5 < plain)
    }

    @Test
    fun theSongBeforeDoesntHaveItsArtistNext() {
        repeat(100) { seed ->
            val order = spreadShuffle(playlist, ::key, Random(seed), after = "A/x/0")
            assertTrue(order.toString(), artist(order.first()) != "A")
        }
        // Nothing else to lead with: it stays.
        val one = listOf("A/x/1", "A/x/2")
        assertEquals(setOf("A/x/1", "A/x/2"), spreadShuffle(one, ::key, Random(1), after = "A/x/0").toSet())
    }

    @Test
    fun theLeadArtistOfACredit() {
        assertEquals("rm", leadArtist("RM (feat. eAeon)"))
        assertEquals("bang chan", leadArtist("Bang Chan, Changbin, HAN"))
        assertEquals("tomorrow x together", leadArtist("TOMORROW X TOGETHER"))
        assertEquals("iu", leadArtist("IU feat. SUGA"))
        // Any case: a tag's "Feat." is the same credit.
        assertEquals("iu", leadArtist("IU Feat. SUGA"))
        assertEquals("rm", leadArtist("RM (FEAT. eAeon)"))
        assertEquals(null, leadArtist(" "))
    }
}
