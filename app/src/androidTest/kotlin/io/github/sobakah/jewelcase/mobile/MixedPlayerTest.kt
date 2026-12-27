package io.github.sobakah.jewelcase.mobile

import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.playback.Extras
import io.github.sobakah.jewelcase.mobile.playback.KeptQueue
import io.github.sobakah.jewelcase.mobile.playback.MediaIds
import io.github.sobakah.jewelcase.mobile.playback.MixedPlayer
import io.github.sobakah.jewelcase.mobile.playback.MixedQueue
import io.github.sobakah.jewelcase.mobile.playback.SpotifySide
import io.github.sobakah.jewelcase.mobile.playback.marked
import io.github.sobakah.jewelcase.mobile.playback.playOrPause
import io.github.sobakah.jewelcase.mobile.playback.startQueue
import io.github.sobakah.jewelcase.mobile.playback.streamMediaItem
import io.github.sobakah.jewelcase.mobile.spotify.EndDetector
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The mixed player with a real ExoPlayer and the generated one-second songs, and a stand-in
 * for App Remote that answers as Spotify did on the phone (DESIGN.md §6.1): the
 * song plays 200 ms after `play`, and ends with speed 0 a second before its stated end.
 */
@RunWith(AndroidJUnit4::class)
class MixedPlayerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val main = Handler(Looper.getMainLooper())
    private val calls = mutableListOf<String>()
    private lateinit var exo: ExoPlayer
    private lateinit var player: MixedPlayer
    private var fader: ExoPlayer? = null

    /** Plays a stream for [STREAM_MS], then ends it as Spotify does. */
    private val spotify = object : SpotifySide {
        override fun play(uri: String) {
            calls += "spotify play $uri"
            main.postDelayed({ state(uri, 0, speed = 1f) }, 200)
            main.postDelayed({ state(uri, STREAM_MS - 1_000, speed = 0f) }, 200 + STREAM_PLAYS_MS)
        }

        override fun pause() {
            calls += "spotify pause"
        }

        override fun resume() {
            calls += "spotify resume"
        }

        override fun seekTo(positionMs: Long) {
            calls += "spotify seek"
        }

        override fun askState() = Unit

        private fun state(uri: String, positionMs: Long, speed: Float) = player.queue.spotifyState(
            EndDetector.State(uri, positionMs, STREAM_MS, false, speed, SystemClock.elapsedRealtime())
        )
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun song(name: String, origin: String? = null): MediaItem {
        val file = File(instrumentation.targetContext.cacheDir, name)
        instrumentation.context.assets.open(name).use { input -> file.outputStream().use { input.copyTo(it) } }
        return MediaItem.Builder()
            .setMediaId(MediaIds.track(name.hashCode().toLong(), origin))
            .setUri(file.toURI().toString())
            .setMediaMetadata(MediaMetadata.Builder().setTitle(name).setDurationMs(1_000).build())
            .build()
    }

    private fun stream(id: String) = streamMediaItem("spotify:track:$id", id, listOf("A"), null, STREAM_MS, null, null)

    /** Plays [items] to the end; returns the transitions seen ("index reason"). */
    private fun playToTheEnd(items: List<MediaItem>): List<String> {
        val transitions = mutableListOf<String>()
        val ended = CountDownLatch(1)
        onMain {
            exo = ExoPlayer.Builder(instrumentation.targetContext).build()
            player = MixedPlayer(exo, spotify) {}
            player.addListener(
                object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        transitions += "${player.currentMediaItemIndex} $reason"
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_ENDED) ended.countDown()
                    }
                }
            )
            player.setMediaItems(items)
            player.prepare()
            player.play()
        }
        assertTrue("the queue didn't end", ended.await(20, TimeUnit.SECONDS))
        return transitions
    }

    @After
    fun release() = onMain {
        player.release()
        exo.release()
        fader?.release()
    }

    @Test
    fun aQueueStartedShuffledHasItsFirstSongFirstAndAllTheRestAfter() {
        val items = (0 until 10).map { stream("s$it") }
        onMain {
            exo = ExoPlayer.Builder(instrumentation.targetContext).build()
            player = MixedPlayer(exo, spotify) {}
            player.startQueue(items, 7, shuffle = true)
            assertEquals(0, player.currentMediaItemIndex)
            assertEquals(items[7].mediaId, player.currentMediaItem?.mediaId)
            assertEquals(10, player.mediaItemCount)
        }
    }

    @Test
    fun librarySongsFollowEachOther() {
        val transitions = playToTheEnd(listOf(song("song.flac"), song("song.mp3"), song("song.m4a")))
        // The first comes with the new list, then two automatic transitions.
        assertEquals(
            listOf(
                "0 ${Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED}",
                "1 ${Player.MEDIA_ITEM_TRANSITION_REASON_AUTO}",
                "2 ${Player.MEDIA_ITEM_TRANSITION_REASON_AUTO}"
            ),
            transitions
        )
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun libraryToSpotifyToSpotifyToLibrary() {
        val transitions = playToTheEnd(listOf(song("song.flac"), stream("x"), stream("y"), song("song.mp3")))
        assertEquals(
            listOf(
                "0 ${Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED}",
                "1 ${Player.MEDIA_ITEM_TRANSITION_REASON_AUTO}",
                "2 ${Player.MEDIA_ITEM_TRANSITION_REASON_AUTO}",
                "3 ${Player.MEDIA_ITEM_TRANSITION_REASON_AUTO}"
            ),
            transitions
        )
        // Spotify → Spotify by `play`, and nothing to pause at the ends.
        assertEquals(listOf("spotify play spotify:track:x", "spotify play spotify:track:y"), calls)
        onMain { assertEquals(3, player.currentMediaItemIndex) }
    }

    /** The player, playing nothing yet; [fading]: with a second one for crossfades. */
    private fun made(fading: Boolean = false) {
        exo = ExoPlayer.Builder(instrumentation.targetContext).build()
        if (fading) fader = ExoPlayer.Builder(instrumentation.targetContext).build()
        player = MixedPlayer(exo, spotify, fader) {}
    }

    @Test
    fun theButtonPausesASpotifySongThatIsStillStarting() = onMain {
        made()
        player.setMediaItems(listOf(stream("x")))
        player.prepare()
        player.playOrPause()
        assertEquals(Player.STATE_BUFFERING, player.playbackState)
        assertTrue(player.playWhenReady)
        player.playOrPause()
        assertFalse(player.playWhenReady)
    }

    @Test
    fun aNewQueuesFirstFadeFollowsItsOwnRules() = onMain {
        made(fading = true)
        val seen = mutableListOf<Boolean>()
        player.local.crossfadeFor = { _, _ ->
            seen += player.albumInOrder
            0
        }
        player.setMediaItems(listOf(song("song.flac", "playlist:1"), song("song.mp3", "playlist:1")))
        player.prepare()
        player.setMediaItems(listOf(song("song.flac", "album:a"), song("song.mp3", "album:a")))
        assertEquals(listOf(false, true), seen)
    }

    /** Waits (5 s at most) until [until], asked on the main thread. */
    private fun wait(what: String, until: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 5_000
        var there = false
        while (!there && SystemClock.elapsedRealtime() < end) {
            onMain { there = until() }
            if (!there) SystemClock.sleep(10)
        }
        assertTrue(what, there)
    }

    /** Two songs, the first fading into the second; returns while both sound. */
    private fun startFading(vararg more: MediaItem) {
        onMain {
            made(fading = true)
            player.local.crossfadeFor = { _, _ -> 1_000 }
            player.setMediaItems(listOf(song("song.flac"), song("song.mp3")) + more)
            player.localVolume = 0.5f
            player.prepare()
            player.play()
        }
        wait("no fade began") { player.local.active !== exo && exo.isPlaying && player.local.active.isPlaying }
    }

    @Test
    fun aFadeEndsWithTheNewSongAloneAtItsVolume() {
        startFading()
        onMain {
            assertEquals("the queue is at the new song", 1, player.currentMediaItemIndex)
            assertTrue("the new song starts quietly", player.local.active.volume < 0.5f)
        }
        wait("the old song plays on") { exo.mediaItemCount == 0 }
        onMain { assertEquals(0.5f, player.local.active.volume) }
        wait("the queue didn't end") { player.playbackState == Player.STATE_ENDED }
    }

    @Test
    fun pausingInAFadeLeavesOnlyTheNewSongToPlayOn() {
        startFading()
        onMain {
            player.pause()
            assertEquals("the old song is only paused", 0, exo.mediaItemCount)
            assertEquals(0.5f, player.local.active.volume)
            assertEquals(1, player.currentMediaItemIndex)
            player.play()
        }
        wait("the new song doesn't go on") { player.local.active.isPlaying && !exo.isPlaying }
    }

    @Test
    fun skippingInAFadeEndsBothSongs() {
        startFading(stream("x"))
        onMain {
            player.seekToNext()
            assertEquals(2, player.currentMediaItemIndex)
            assertFalse(exo.isPlaying)
            assertFalse(player.local.active.isPlaying)
        }
        wait("the stream doesn't play") { calls.lastOrNull() == "spotify play spotify:track:x" }
    }

    @Test
    fun theSongFadingOutStopsWhenAnotherAppTakesTheSound() {
        val audio = instrumentation.targetContext.getSystemService(AudioManager::class.java)
        val other = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setOnAudioFocusChangeListener {}.build()
        startFading()
        audio.requestAudioFocus(other)
        try {
            wait("the new song plays on") {
                // At once with it, not at the end of the fade.
                if (!player.playWhenReady) assertFalse("the old song plays on", exo.isPlaying)
                !player.playWhenReady
            }
        } finally {
            audio.abandonAudioFocusRequest(other)
        }
    }

    /** Play on headphones, the app not running: Media3 sets the queue it's given, the one restored. */
    @Test
    fun theRestoredQueueSetOnceMoreKeepsItsOrderAndParts() {
        val kept = listOf("c" to 2, "n" to 3, "a" to 0, "b" to 1).map { (id, place) ->
            MixedQueue.Kept(stream(id), user = id == "n", place)
        }
        onMain {
            exo = ExoPlayer.Builder(instrumentation.targetContext).build()
            player = MixedPlayer(exo, spotify) {}
            player.restore(KeptQueue(kept, 0, 40_000, shuffle = true, Player.REPEAT_MODE_ALL))
            val items = (0 until player.mediaItemCount).map(player::getMediaItemAt)
            player.setMediaItems(items, player.currentMediaItemIndex, player.currentPosition)
            fun titles() = (0 until player.mediaItemCount).map {
                player.getMediaItemAt(it).mediaMetadata.title.toString()
            }
            assertEquals(listOf("c", "n", "a", "b"), titles())
            assertEquals(listOf(false, true, false, false), player.queue.items.map { it.user })
            assertEquals(40_000, player.currentPosition)
            assertEquals(Player.REPEAT_MODE_ALL, player.repeatMode)
            player.shuffleModeEnabled = false
            assertEquals(listOf("a", "b", "c", "n"), titles())
        }
    }

    /** The queue moved on while the song was looked up: it takes the current song's place all the same. */
    @Test
    fun aSongPlayedInsteadFollowsTheCurrentSong() = onMain {
        exo = ExoPlayer.Builder(instrumentation.targetContext).build()
        player = MixedPlayer(exo, spotify) {}
        player.setMediaItems(listOf("a", "b", "c").map(::stream), 1, 0)
        player.replaceMediaItem(0, stream("x").marked(Extras.INSTEAD))
        assertEquals(listOf("a", "x", "c"), player.queue.items.map { it.item.mediaMetadata.title.toString() })
        assertEquals(1, player.currentMediaItemIndex)
    }

    /** Its file is gone, so nothing says that it was to play instead, and the queue moved on. */
    @Test
    fun aSongThatIsGoneTakesNoPlaceInTheQueue() = onMain {
        exo = ExoPlayer.Builder(instrumentation.targetContext).build()
        player = MixedPlayer(exo, spotify) {}
        player.setMediaItems(listOf("a", "b", "c").map(::stream), 1, 0)
        player.replaceMediaItems(0, 1, emptyList())
        assertEquals(listOf("a", "b", "c"), player.queue.items.map { it.item.mediaMetadata.title.toString() })
        assertEquals(1, player.currentMediaItemIndex)
    }

    private companion object {
        const val STREAM_MS = 3_000L

        /** How long a stream plays before Spotify reports its end (a second before the stated end). */
        const val STREAM_PLAYS_MS = 2_000L
    }
}
