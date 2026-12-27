package io.github.sobakah.jewelcase.mobile.playback

import io.github.sobakah.jewelcase.mobile.spotify.EndDetector
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The mixed queue's hand-overs with fake sides (DESIGN.md §6.1). Songs are strings; "spotify:…" streams. */
class MixedQueueTest {
    private var now = 1_000_000L
    private val calls = mutableListOf<String>()

    private val local = object : LocalSide<String> {
        override var positionMs = 0L

        override fun load(current: String, positionMs: Long, play: Boolean, next: String?) {
            calls += "local load $current at $positionMs${if (play) " playing" else ""}, next $next"
            this.positionMs = positionMs
        }

        override fun setNext(next: String?) {
            calls += "local next $next"
        }

        override fun play() {
            calls += "local play"
        }

        override fun pause() {
            calls += "local pause"
        }

        override fun seekTo(positionMs: Long) {
            calls += "local seek $positionMs"
        }

        override fun stop() {
            calls += "local stop"
        }
    }

    private val spotify = object : SpotifySide {
        override fun play(uri: String) {
            calls += "spotify play $uri"
        }

        override fun pause() {
            calls += "spotify pause"
        }

        override fun resume() {
            calls += "spotify resume"
        }

        override fun seekTo(positionMs: Long) {
            calls += "spotify seek $positionMs"
        }

        override fun askState() {
            asked++
        }
    }

    private var spotifyStarts = 0

    /** How often the queue asked what Spotify plays. */
    private var asked = 0

    /** Blocks the queue scheduled, with when they're due. */
    private val scheduled = mutableListOf<Pair<Long, () -> Unit>>()

    private fun runDue() {
        val due = scheduled.filter { it.first <= now }
        scheduled.removeAll(due)
        due.forEach { it.second() }
    }
    private val queue = MixedQueue(
        local,
        spotify,
        streamUri = { it.takeIf { s -> s.startsWith("spotify:") } },
        durationOf = { DURATION },
        clock = { now },
        random = Random(7),
        schedule = { delay, block -> scheduled += (now + delay) to block }
    ).apply { onSpotifyStarted = { spotifyStarts++ } }

    private fun state(uri: String?, positionMs: Long, paused: Boolean = false, speed: Float = 1f) =
        EndDetector.State(uri, positionMs, DURATION, paused, speed, now)

    private fun kept(vararg songs: String) = songs.map { MixedQueue.Kept(it) }

    private fun start(vararg songs: String, at: Int = 0) {
        queue.setItems(songs.toList(), at, 0)
        queue.prepare()
        queue.setPlayWhenReady(true)
    }

    /** Spotify has [uri] playing from [from]: its first word, and a state further on. */
    private fun spotifyPlays(uri: String, from: Long = 0) {
        now += 200
        queue.spotifyState(state(uri, from))
        now += 300
        queue.spotifyAnswered(state(uri, from + 300))
    }

    /** Spotify starts the song we asked for, then plays it to its end (speed 0 a second before, as on the phone). */
    private fun spotifyPlaysToTheEnd(uri: String) {
        now += 200
        queue.spotifyState(state(uri, 0))
        now += DURATION - 1_000
        queue.spotifyState(state(uri, DURATION - 1_000, speed = 0f))
    }

    @Test
    fun libraryToSpotifyAndBack() {
        start("a", "spotify:track:x", "b")
        assertEquals(listOf("local load a at 0, next null", "local play"), calls)
        calls.clear()

        queue.localEnded()
        assertEquals(1, queue.index)
        assertEquals(MixedQueue.Phase.Buffering, queue.phase)
        // ExoPlayer is stopped before Spotify plays: its focus goes, and isn't lost to Spotify.
        assertEquals(listOf("local stop", "spotify play spotify:track:x"), calls)
        calls.clear()

        spotifyPlaysToTheEnd("spotify:track:x")
        assertEquals(2, queue.index)
        assertTrue(queue.autoAdvanced)
        // The library song takes the focus, and Spotify, at its end, needs no pause.
        assertEquals(listOf("local load b at 0 playing, next null"), calls)
        assertEquals(1, spotifyStarts)
    }

    @Test
    fun librarySongsFollowEachOtherWithoutAGap() {
        start("a", "b", "c")
        assertEquals("local load a at 0, next b", calls.first())
        calls.clear()
        queue.localAdvanced()
        assertEquals(1, queue.index)
        assertEquals(listOf("local next c"), calls)
    }

    @Test
    fun aSpotifySongThatSpotifyMovesOnFromCountsAsPlayed() {
        val left = mutableListOf<Pair<String, Long>>()
        queue.onLeft = { song, ms -> left += song to ms }
        start("spotify:track:x", "spotify:track:y")
        now += 200
        queue.spotifyState(state("spotify:track:x", 0))
        // Spotify's own queue goes on to our next song as ours ends.
        now += DURATION
        queue.spotifyState(state("spotify:track:y", 0))
        assertEquals(1, queue.index)
        assertEquals(listOf("spotify:track:x" to DURATION), left)
    }

    @Test
    fun spotifyToSpotifyHandsOverWithoutAPause() {
        start("spotify:track:x", "spotify:track:y")
        spotifyPlaysToTheEnd("spotify:track:x")
        assertEquals(1, queue.index)
        assertEquals(listOf("spotify play spotify:track:x", "spotify play spotify:track:y"), calls)
        spotifyPlays("spotify:track:y")
        assertEquals(MixedQueue.Phase.Ready, queue.phase)
        // Hand-overs within the queue don't ask for the device again.
        assertEquals(1, spotifyStarts)
    }

    @Test
    fun anotherSongChosenInSpotifyLetsGoAndPlayStartsOursAgain() {
        start("spotify:track:x", "a")
        now += 200
        queue.spotifyState(state("spotify:track:x", 0))
        now += 50_000
        queue.spotifyState(state("spotify:track:x", 50_000))
        calls.clear()
        now += 1_000
        queue.spotifyState(state("spotify:track:other", 0))
        assertTrue(queue.letGo)
        assertFalse(queue.playWhenReady)
        assertEquals(0, queue.index)
        assertEquals(emptyList<String>(), calls)
        assertEquals(51_000, queue.positionMs())

        queue.setPlayWhenReady(true)
        assertFalse(queue.letGo)
        assertEquals(listOf("spotify play spotify:track:x"), calls)
        now += 200
        queue.spotifyState(state("spotify:track:x", 0))
        assertEquals("spotify seek 51000", calls.last())
    }

    @Test
    fun movingSpotifyToAnotherDeviceKeepsFollowingIt() {
        // The phone, 2026-11-22: moved to the computer, Spotify reported no song for a moment.
        start("spotify:track:x", "a")
        now += 200
        queue.spotifyState(state("spotify:track:x", 0))
        now += 37_000
        queue.spotifyState(state("spotify:track:x", 37_000))
        now += 100
        queue.spotifyState(state(null, 0, speed = 0f))
        now += 60
        queue.spotifyState(state("spotify:track:x", 0, paused = true))
        now += 110
        queue.spotifyState(state("spotify:track:x", 37_160))
        now += 5_000
        runDue()
        assertFalse(queue.letGo)
        assertTrue(queue.playWhenReady)
        assertEquals(42_160, queue.positionMs())
        // The song still ends into the queue's next one.
        now += DURATION - 1_000 - 42_160
        queue.spotifyState(state("spotify:track:x", DURATION - 1_000, speed = 0f))
        assertEquals(1, queue.index)
    }

    @Test
    fun skippingInSpotifyLetsGoOnceNothingElseCame() {
        start("spotify:track:x", "a")
        now += 200
        queue.spotifyState(state("spotify:track:x", 0))
        now += 30_000
        queue.spotifyState(state(null, 0, speed = 0f))
        queue.spotifyState(state("spotify:track:x", 0, paused = true))
        // Not mirrored while deciding: no pause yet.
        assertTrue(queue.playWhenReady)
        now += 1_000
        runDue()
        assertFalse(queue.letGo)
        now += 1_000
        runDue()
        assertTrue(queue.letGo)
        assertFalse(queue.playWhenReady)
    }

    @Test
    fun pausingInSpotifyPausesTheQueueButOurOwnPauseIsNotUndoneByItsEcho() {
        start("spotify:track:x")
        now += 200
        queue.spotifyState(state("spotify:track:x", 0))
        now += 10_000
        queue.spotifyState(state("spotify:track:x", 10_000, paused = true))
        assertFalse(queue.playWhenReady)
        now += 5_000
        queue.spotifyState(state("spotify:track:x", 10_000))
        assertTrue(queue.playWhenReady)

        calls.clear()
        queue.setPlayWhenReady(false)
        assertEquals(listOf("spotify pause"), calls)
        now += 100
        // A state from before the pause arrives late.
        queue.spotifyState(state("spotify:track:x", 15_100))
        assertFalse(queue.playWhenReady)
        // Resuming asks for the device again ("after starting or resuming").
        queue.setPlayWhenReady(true)
        assertEquals("spotify resume", calls.last())
        assertEquals(2, spotifyStarts)
    }

    @Test
    fun aSeekBeforeSpotifyStartsWaitsForTheStart() {
        start("spotify:track:x")
        queue.seek(0, 30_000)
        assertEquals(30_000, queue.positionMs())
        now += 200
        queue.spotifyState(state("spotify:track:x", 0))
        assertEquals("spotify seek 30000", calls.last())
        assertEquals(30_000, queue.positionMs())
        // Not there yet: its position moves, but from the song's start.
        now += 300
        queue.spotifyAnswered(state("spotify:track:x", 300))
        assertEquals(30_000, queue.positionMs())
        assertEquals(MixedQueue.Phase.Buffering, queue.phase)
        now += 300
        queue.spotifyAnswered(state("spotify:track:x", 30_000))
        now += 300
        queue.spotifyAnswered(state("spotify:track:x", 30_300))
        assertEquals(MixedQueue.Phase.Ready, queue.phase)
        now += 1_000
        assertEquals(31_300, queue.positionMs())
    }

    @Test
    fun aSpotifySongDoesntMoveBeforeSpotifyReallyPlaysIt() {
        start("spotify:track:x")
        now += 200
        // Spotify, just started, says it plays; nothing sounds yet.
        queue.spotifyState(state("spotify:track:x", 0))
        repeat(3) {
            now += 1_000
            runDue()
            queue.spotifyAnswered(state("spotify:track:x", 0))
            assertEquals(0, queue.positionMs())
            assertEquals(MixedQueue.Phase.Buffering, queue.phase)
        }
        assertTrue("Spotify wasn't asked", asked > 0)
        // Then it does, from the same place.
        queue.spotifyState(state("spotify:track:x", 0))
        now += 300
        queue.spotifyAnswered(state("spotify:track:x", 280))
        assertEquals(MixedQueue.Phase.Ready, queue.phase)
        now += 1_000
        assertEquals(1_280, queue.positionMs())
        // And isn't asked any more.
        asked = 0
        now += 10_000
        runDue()
        assertEquals(0, asked)
    }

    @Test
    fun aSpotifySongResumedWaitsWhereItWasPaused() {
        start("spotify:track:x")
        spotifyPlays("spotify:track:x")
        now += 20_000
        queue.setPlayWhenReady(false)
        queue.spotifyState(state("spotify:track:x", 20_300, paused = true))
        assertEquals(20_300, queue.positionMs())
        now += 600_000
        queue.setPlayWhenReady(true)
        assertEquals(MixedQueue.Phase.Buffering, queue.phase)
        now += 4_000
        queue.spotifyState(state("spotify:track:x", 20_300))
        now += 3_000
        assertEquals(20_300, queue.positionMs())
        queue.spotifyState(state("spotify:track:x", 20_300))
        now += 300
        queue.spotifyAnswered(state("spotify:track:x", 20_600))
        assertEquals(MixedQueue.Phase.Ready, queue.phase)
        assertEquals(20_600, queue.positionMs())
    }

    @Test
    fun aSpotifySongThatStopsToLoadIsBuffering() {
        start("spotify:track:x")
        spotifyPlays("spotify:track:x")
        now += 60_000
        queue.spotifyState(state("spotify:track:x", 60_300, speed = 0f))
        assertEquals(MixedQueue.Phase.Buffering, queue.phase)
        now += 4_000
        assertEquals(60_300, queue.positionMs())
        queue.spotifyState(state("spotify:track:x", 60_300))
        assertEquals(MixedQueue.Phase.Ready, queue.phase)
    }

    @Test
    fun spotifyIsBelievedWhenItsPositionNeverShowsTheSongMoving() {
        start("spotify:track:x")
        now += 200
        queue.spotifyState(state("spotify:track:x", 0))
        // No answers at all: the song isn't left waiting for good.
        repeat(10) {
            now += 1_000
            runDue()
        }
        assertEquals(MixedQueue.Phase.Ready, queue.phase)
        assertEquals(10_000, queue.positionMs())
    }

    /** After 5 s it was taken as playing since Spotify's first word: the bar leapt, then jumped back. */
    @Test
    fun aSpotifySongThatTakesLongToStartDoesntLeapAhead() {
        start("spotify:track:x")
        now += 200
        queue.spotifyState(state("spotify:track:x", 0))
        repeat(20) {
            now += 1_000
            runDue()
            queue.spotifyAnswered(state("spotify:track:x", 0))
            assertEquals(0, queue.positionMs())
            assertEquals(MixedQueue.Phase.Buffering, queue.phase)
        }
        // Believed in the end, from where Spotify last had it.
        repeat(15) {
            now += 1_000
            runDue()
            queue.spotifyAnswered(state("spotify:track:x", 0))
        }
        assertEquals(MixedQueue.Phase.Ready, queue.phase)
        assertTrue("${queue.positionMs()}", queue.positionMs() < 10_000)
    }

    /** Taken for the echo of our own command, and never said again: it waited for good. */
    @Test
    fun aPauseInSpotifyRightAfterOurPlayIsNoticed() {
        start("spotify:track:x")
        spotifyPlays("spotify:track:x")
        now += 20_000
        queue.setPlayWhenReady(false)
        queue.spotifyState(state("spotify:track:x", 20_300, paused = true))
        now += 60_000
        queue.setPlayWhenReady(true)
        now += 500
        queue.spotifyState(state("spotify:track:x", 20_300))
        now += 500
        queue.spotifyState(state("spotify:track:x", 20_400, paused = true))
        assertEquals(MixedQueue.Phase.Buffering, queue.phase)
        repeat(8) {
            now += 1_000
            runDue()
            queue.spotifyAnswered(state("spotify:track:x", 20_400, paused = true))
        }
        assertFalse(queue.playWhenReady)
        assertEquals(20_400, queue.positionMs())
        // And Spotify isn't asked any more.
        asked = 0
        now += 10_000
        runDue()
        assertEquals(0, asked)
        // Resumed there after all, the queue goes on.
        queue.spotifyState(state("spotify:track:x", 20_400))
        assertTrue(queue.playWhenReady)
    }

    @Test
    fun skippingFromSpotifyToALibrarySongPausesSpotify() {
        start("spotify:track:x", "a")
        now += 200
        queue.spotifyState(state("spotify:track:x", 0))
        calls.clear()
        queue.seek(1, 0)
        assertEquals(listOf("spotify pause", "local load a at 0 playing, next null"), calls)
        // Spotify's pause, once it's not ours any more, changes nothing.
        queue.spotifyState(state("spotify:track:x", 3_000, paused = true))
        assertTrue(queue.playWhenReady)
    }

    private fun names() = queue.items.map { it.item }

    @Test
    fun shuffleLeavesThePlayedSongsAndNextUpAsTheyAreAndOffRestoresTheOrder() {
        queue.setItems(listOf("a", "b", "c", "d", "e", "f"), 2, 0)
        // Play Next and Add to Queue: the Next Up block after the current song.
        queue.add(3, listOf("n1"))
        queue.add(4, listOf("n2"))
        repeat(10) {
            queue.setShuffle(true)
            assertEquals(listOf("a", "b", "c", "n1", "n2"), names().take(5))
            assertEquals(setOf("d", "e", "f"), names().drop(5).toSet())
            assertEquals(2, queue.index)
            queue.setShuffle(false)
            assertEquals(listOf("a", "b", "c", "n1", "n2", "d", "e", "f"), names())
        }
        // Play Next while shuffled: after the current song in both orders.
        queue.setShuffle(true)
        queue.add(3, listOf("p"))
        queue.setShuffle(false)
        assertEquals(listOf("a", "b", "c", "p", "n1", "n2", "d", "e", "f"), names())
        assertEquals(2, queue.index)
    }

    @Test
    fun aNewQueueStartedShuffledPlaysItsSongFirstThenAllTheRest() {
        queue.setShuffle(true)
        queue.setItems(listOf("a", "b", "c", "d", "e"), 2, 0)
        assertEquals("c", names()[0])
        assertEquals(0, queue.index)
        assertEquals(setOf("a", "b", "c", "d", "e"), names().toSet())
    }

    @Test
    fun aMoveKeepsASongInItsPartAndTurningShuffleOffKeepsTheMove() {
        queue.setItems(listOf("a", "b", "c", "d"), 0, 0)
        queue.add(1, listOf("n1", "n2"))
        assertEquals(listOf("a", "n1", "n2", "b", "c", "d"), names())
        // An album song dragged into Next Up lands after the block; a Next Up song below the
        // album's stays at the block's end.
        queue.move(5, 6, 1)
        assertEquals(listOf("a", "n1", "n2", "d", "b", "c"), names())
        queue.move(1, 2, 4)
        assertEquals(listOf("a", "n2", "n1", "d", "b", "c"), names())
        queue.move(4, 5, 3)
        assertEquals(listOf("a", "n2", "n1", "b", "d", "c"), names())

        queue.setItems(listOf("a", "b", "c", "d", "e"), 0, 0)
        queue.setShuffle(true)
        val last = names().last()
        queue.move(4, 5, 1)
        queue.setShuffle(false)
        assertEquals(listOf("a", last) + listOf("b", "c", "d", "e").filter { it != last }, names())
    }

    @Test
    fun shufflingWholeAlbumsKeepsEachInOrderAndThePlayingOneFinishesFirst() {
        val order = listOf("A/1", "A/2", "A/3", "B/1", "B/2", "B/3", "C/1", "solo")
        queue.albumOf = { it.substringBefore('/', "").ifEmpty { null } }
        repeat(20) {
            queue.setItems(order, 1, 0)
            queue.setShuffle(true)
            val shuffled = names()
            // The song played stays, the playing album finishes first.
            assertEquals(listOf("A/1", "A/2", "A/3"), shuffled.take(3))
            assertEquals(order.toSet(), shuffled.toSet())
            val b = shuffled.indexOf("B/1")
            assertEquals(listOf("B/1", "B/2", "B/3"), shuffled.subList(b, b + 3))
            queue.setShuffle(false)
            assertEquals(order, names())
        }
        // Songs ↔ albums while shuffled: shuffled again the new way, the current song where it is.
        queue.setShuffle(true)
        queue.albumOf = null
        queue.reshuffle()
        assertEquals(listOf("A/1", "A/2"), names().take(2))
        queue.setShuffle(false)
        assertEquals(order, names())
    }

    @Test
    fun aShuffleSpreadsAnArtistsSongsAndWholeAlbumsByArtist() {
        // "artist/album/n"
        queue.spreadKey = { SpreadKey(it.substringBefore('/'), it.substringBeforeLast('/')) }
        val songs = listOf("A", "B").flatMap { a -> (1..4).map { "$a/x/$it" } } + listOf("C/y/1", "D/z/1")
        var together = 0
        repeat(50) {
            queue.setItems(listOf("E/e/1") + songs, 0, 0)
            queue.setShuffle(true)
            val shuffled = names()
            assertEquals("E/e/1", shuffled.first())
            assertEquals(songs.toSet(), shuffled.drop(1).toSet())
            together += shuffled.zipWithNext().count { (a, b) -> a.substringBefore('/') == b.substringBefore('/') }
            queue.setShuffle(false)
        }
        // At random about 2.4 a shuffle here (120 in 50).
        assertTrue("same artist next to each other $together times in 50 shuffles", together < 30)

        // Whole albums: an artist's two albums don't follow each other when others can come between.
        queue.albumOf = { it.substringBeforeLast('/') }
        val albums = listOf("A/one/1", "A/one/2", "A/two/1", "A/two/2", "B/b/1", "C/c/1", "D/d/1")
        var albumsTogether = 0
        repeat(50) {
            queue.setItems(listOf("E/e/1") + albums, 0, 0)
            queue.setShuffle(true)
            val shuffled = names()
            if (shuffled.indexOf("A/two/1") - shuffled.indexOf("A/one/2") == 1 ||
                shuffled.indexOf("A/one/1") - shuffled.indexOf("A/two/2") == 1
            ) {
                albumsTogether++
            }
            queue.setShuffle(false)
        }
        assertTrue("A's albums together $albumsTogether times in 50 shuffles", albumsTogether < 10)
    }

    @Test
    fun wholeAlbumsDontStartWithTheArtistOfTheLastNextUpSong() {
        queue.spreadKey = { SpreadKey(it.substringBefore('/'), it.substringBeforeLast('/')) }
        queue.albumOf = { it.substringBeforeLast('/') }
        // Playing E; Next Up holds a song by A; A has an album among others.
        val albums = listOf("A/one/1", "A/one/2", "B/b/1", "C/c/1", "D/d/1")
        repeat(50) {
            queue.setItems(listOf("E/e/1") + albums, 0, 0)
            queue.add(1, listOf("A/next/1"))
            queue.setShuffle(true)
            val shuffled = names()
            assertEquals(listOf("E/e/1", "A/next/1"), shuffled.take(2))
            assertTrue(shuffled.toString(), !shuffled[2].startsWith("A/"))
            queue.setShuffle(false)
        }
    }

    @Test
    fun oneAlbumIsShuffledSongBySongEvenWithWholeAlbums() {
        val album = (1..8).map { "A/$it" }
        queue.albumOf = { it.substringBefore('/') }
        queue.setShuffle(true)
        queue.setItems(album, 0, 0)
        assertEquals("A/1", names()[0])
        assertEquals(album.toSet(), names().toSet())
        assertTrue(names() != album)
    }

    @Test
    fun songsLeftAreReportedWithHowFarTheyPlayed() {
        val left = mutableListOf<Pair<String, Long>>()
        queue.onLeft = { song, ms -> left += song to ms }
        // A restored queue that never played: nothing.
        queue.restore(kept("x", "y"), 0, 5_000, shuffle = false, repeat = 0)
        queue.setItems(listOf("a", "b", "c", "spotify:track:s", "d"), 0, 0)
        assertEquals(emptyList<Pair<String, Long>>(), left)
        queue.prepare()
        queue.setPlayWhenReady(true)

        // Played to its end, the next lined up.
        queue.localAdvanced()
        // Skipped after 40 s.
        local.positionMs = 40_000
        queue.seek(2, 0)
        // Back to its start after 50 s: a play of its own; a seek within it isn't.
        local.positionMs = 50_000
        queue.seek(2, 0)
        local.positionMs = 10_000
        queue.seek(2, 30_000)
        assertEquals(listOf("a" to DURATION, "b" to 40_000L, "c" to 50_000L), left)

        // A Spotify song to its end.
        left.clear()
        queue.seek(3, 0)
        spotifyPlaysToTheEnd("spotify:track:s")
        assertEquals("spotify:track:s" to DURATION, left.last())
    }

    @Test
    fun repeatOneLinesUpTheSameSongAndTheEndStops() {
        start("a")
        assertEquals("local load a at 0, next null", calls.first())
        queue.setRepeat(MixedQueue.REPEAT_ONE)
        assertEquals("local next a", calls.last())
        queue.setRepeat(MixedQueue.REPEAT_OFF)
        queue.localEnded()
        assertTrue(queue.ended)
        assertEquals(MixedQueue.Phase.Ended, queue.phase)
    }

    @Test
    fun removingThePlayingSpotifySongGoesOnWithTheNext() {
        start("spotify:track:x", "a")
        now += 200
        queue.spotifyState(state("spotify:track:x", 0))
        calls.clear()
        queue.remove(0, 1)
        assertEquals(listOf("spotify pause", "local load a at 0 playing, next null"), calls)
        assertEquals(0, queue.index)
    }

    @Test
    fun appRemoteIsNeededOnlyWhileASpotifySongPlays() {
        start("a", "spotify:track:x")
        assertFalse(queue.playsSpotify)
        queue.seek(1, 0)
        assertTrue(queue.playsSpotify)
        queue.spotifyFailed("The connection was lost")
        assertFalse(queue.playsSpotify)
    }

    @Test
    fun aFailureIsShownAndPlayTriesAgain() {
        start("spotify:track:x")
        queue.spotifyFailed("The Spotify app isn't installed")
        assertEquals("The Spotify app isn't installed", queue.error)
        assertEquals(MixedQueue.Phase.Idle, queue.phase)
        calls.clear()
        queue.prepare()
        assertNull(queue.error)
        assertEquals(listOf("spotify play spotify:track:x"), calls)
    }

    @Test
    fun aPauseSpotifyRefusesDoesntStopTheQueue() {
        start("spotify:track:x", "b")
        now += 200
        queue.spotifyState(state("spotify:track:x", 0))
        queue.setPlayWhenReady(false)
        // Spotify answers the pause with an error ("Unable to pause", seen on the phone).
        queue.spotifyCommandFailed(SpotifyCommand.Pause, "Unable to pause")
        assertNull(queue.error)
        assertTrue(queue.prepared)
        // Spotify plays on: its state is mirrored once our command's echo time is over.
        now += MixedQueue.COMMAND_GRACE_MS + 1
        queue.spotifyState(state("spotify:track:x", 5_000))
        assertTrue(queue.playWhenReady)
        assertTrue(queue.playsSpotify)
    }

    @Test
    fun aLatePauseFailureDoesntStopTheNextSpotifySong() {
        start("spotify:track:x", "a", "spotify:track:y")
        now += 200
        queue.spotifyState(state("spotify:track:x", 0))
        queue.seek(1, 0) // to the library song: Spotify is paused
        queue.seek(2, 0) // on to the next Spotify song at once
        calls.clear()
        // The pause's failure arrives while the next song starts.
        queue.spotifyCommandFailed(SpotifyCommand.Pause, "Unable to pause")
        queue.spotifyCommandFailed(SpotifyCommand.Seek, "Unable to seek")
        assertNull(queue.error)
        assertEquals(MixedQueue.Phase.Buffering, queue.phase)
        spotifyPlays("spotify:track:y")
        assertEquals(MixedQueue.Phase.Ready, queue.phase)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun aPlaySpotifyRefusesIsTheQueuesError() {
        start("spotify:track:x")
        queue.spotifyCommandFailed(SpotifyCommand.Play, "Unable to play")
        assertEquals("Unable to play", queue.error)
        assertEquals(MixedQueue.Phase.Idle, queue.phase)
    }

    @Test
    fun skippingPastASpotifySongThatFailedPlaysTheNext() {
        start("spotify:track:x", "a")
        queue.spotifyFailed("The Spotify app isn't installed")
        calls.clear()
        queue.seek(1, 0)
        assertNull(queue.error)
        assertEquals(MixedQueue.Phase.Ready, queue.phase)
        assertEquals(listOf("local load a at 0 playing, next null"), calls)
    }

    @Test
    fun theFocusGoingElsewherePausesALibrarySong() {
        start("a")
        queue.localPaused()
        assertFalse(queue.playWhenReady)
    }

    @Test
    fun aRestoredQueueHoldsItsPositionUntilPrepared() {
        queue.restore(kept("a", "spotify:track:x"), 1, 42_000, shuffle = false, repeat = MixedQueue.REPEAT_ALL)
        assertEquals(42_000, queue.positionMs())
        assertEquals(emptyList<String>(), calls)
        queue.prepare()
        // Paused: nothing goes to Spotify until Play.
        assertEquals(emptyList<String>(), calls)
        queue.setPlayWhenReady(true)
        assertEquals(listOf("spotify play spotify:track:x"), calls)
        now += 200
        queue.spotifyState(state("spotify:track:x", 0))
        assertEquals("spotify seek 42000", calls.last())
    }

    private fun songs() = queue.items.map { it.item }

    @Test
    fun aSongInTheCurrentOnesPlaceKeepsTheRestOfTheQueue() {
        val left = mutableListOf<Pair<String, Long>>()
        queue.onLeft = { song, played -> left += song to played }
        start("a", "b", "c", at = 1)
        queue.add(2, listOf("next"))
        local.positionMs = 40_000
        calls.clear()
        queue.replaceCurrent("spotify:track:x")
        assertEquals(listOf("a", "spotify:track:x", "next", "c"), songs())
        assertEquals(1, queue.index)
        assertEquals(listOf("local stop", "spotify play spotify:track:x"), calls)
        assertEquals(listOf("b" to 40_000L), left)

        // Back to a file, and the queue goes on after it.
        now += 200
        queue.spotifyState(state("spotify:track:x", 0))
        calls.clear()
        queue.replaceCurrent("y")
        assertEquals(listOf("spotify pause", "local load y at 0 playing, next next"), calls)
        queue.localAdvanced()
        assertEquals("next", queue.current?.item)
    }

    @Test
    fun aSongInTheCurrentOnesPlaceTakesItsPlaceInTheOrderToo() {
        start("a", "b", "c", "d", at = 2)
        queue.setShuffle(true)
        queue.replaceCurrent("x")
        queue.setShuffle(false)
        assertEquals(listOf("a", "b", "x", "d"), songs())
        assertEquals(2, queue.index)
    }

    @Test
    fun aSongInPlaceOfTheLastOnePlaysAfterTheEnd() {
        start("a")
        queue.localEnded()
        assertEquals(MixedQueue.Phase.Ended, queue.phase)
        calls.clear()
        queue.replaceCurrent("x")
        assertEquals(listOf("local load x at 0 playing, next null"), calls)
        assertEquals(MixedQueue.Phase.Ready, queue.phase)
    }

    @Test
    fun songsThatContinueTheQueueAreNotNextUp() {
        start("a")
        queue.add(1, listOf("b"), user = false)
        queue.add(1, listOf("n"))
        assertEquals(listOf("a" to false, "n" to true, "b" to false), queue.items.map { it.item to it.user })
    }

    private companion object {
        const val DURATION = 200_000L
    }

    /** Saved at the end, or after Spotify went on with a song of the user's, and restored after a restart. */
    @Test
    fun aSongCountedBeforeARestartIsNotCountedAgain() {
        val left = mutableListOf<Pair<String, Long>>()
        queue.onLeft = { song, ms -> left += song to ms }
        start("a")
        queue.localEnded()
        assertEquals(listOf("a" to DURATION), left)
        queue.restore(kept("a"), 0, queue.restartPositionMs, shuffle = false, repeat = MixedQueue.REPEAT_OFF)
        queue.prepare()
        queue.setItems(listOf("b"), 0, 0)
        assertEquals(listOf("a" to DURATION, "a" to 0L), left)

        // Left in the middle, the place stays.
        queue.setPlayWhenReady(true)
        local.positionMs = 40_000
        assertEquals(40_000, queue.restartPositionMs)
    }

    @Test
    fun shuffleTurnedOffAfterARestartBringsTheOrderBack() {
        val songs = listOf("a", "b", "c", "d", "e", "f")
        start(*songs.toTypedArray())
        queue.setShuffle(true)
        queue.add(1, listOf("next"))
        val order = queue.items.map { it.item }
        val kept = queue.kept()

        queue.restore(kept, 0, 0, shuffle = true, repeat = MixedQueue.REPEAT_OFF)
        assertEquals(order, queue.items.map { it.item })
        assertEquals(listOf("next"), queue.items.filter { it.user }.map { it.item })
        queue.setShuffle(false)
        assertEquals(listOf("a", "next") + songs.drop(1), queue.items.map { it.item })
    }

    @Test
    fun aQueueKeptWithoutItsPlacesStaysInPlayOrder() {
        queue.restore(kept("b", "a"), 0, 0, shuffle = true, repeat = MixedQueue.REPEAT_OFF)
        queue.setShuffle(false)
        assertEquals(listOf("b", "a"), queue.items.map { it.item })
    }
}
