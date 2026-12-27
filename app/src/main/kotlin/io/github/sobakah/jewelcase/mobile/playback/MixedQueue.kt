package io.github.sobakah.jewelcase.mobile.playback

import io.github.sobakah.jewelcase.mobile.spotify.EndDetector
import kotlin.random.Random

/** The library side of the mixed queue: ExoPlayer, one file at a time with the next one lined up (gapless). */
interface LocalSide<T> {
    /** Plays [current] from [positionMs] (or holds it, paused), with [next] lined up after it. */
    fun load(current: T, positionMs: Long, play: Boolean, next: T?)

    /** What follows the current file; `null`: nothing (a Spotify song or the end comes next). */
    fun setNext(next: T?)

    fun play()

    fun pause()

    fun seekTo(positionMs: Long)

    fun stop()

    val positionMs: Long
}

/**
 * The Spotify side: App Remote. Commands only; what Spotify does comes back through
 * [MixedQueue.spotifyState] and [MixedQueue.spotifyFailed].
 */
interface SpotifySide {
    fun play(uri: String)

    fun pause()

    fun resume()

    fun seekTo(positionMs: Long)

    /** Asks what Spotify plays right now; the answer goes to [MixedQueue.spotifyAnswered]. */
    fun askState()
}

/** A command sent to Spotify, for what its failure means ([MixedQueue.spotifyCommandFailed]). */
enum class SpotifyCommand { Play, Resume, Pause, Seek, Other }

/**
 * The mixed queue (DESIGN.md §6.1): library songs and Spotify songs in one list, each played by
 * its side, and the hand-over between them. Pure logic on one thread (the player's), so tests
 * drive it with fakes; `MixedPlayer` makes a Media3 player of it.
 *
 * - A library song plays in ExoPlayer with the next song lined up when that is a library song
 *   too, so library songs follow each other without a gap.
 * - A Spotify song plays through App Remote; [EndDetector] tells from Spotify's states when it
 *   ended (then the queue decides what follows, not Spotify), and when the user chose another
 *   song in the Spotify app (then the queue lets go: [letGo]). It counts as playing once its
 *   position moves ([Start]); until then the queue is [Phase.Buffering].
 * - Going from Spotify to a library song, ExoPlayer takes the audio focus and Spotify pauses
 *   itself; going the other way, ExoPlayer is stopped first, so it gives the focus up and its
 *   loss is never taken for the user's pause.
 * - Songs added with *Play Next* or *Add to Queue* ([add]) form a *Next Up* block right after
 *   the current song, as on the desktop (Jewelcase's `Origin::User`).
 * - Shuffle reorders the list; the list is always the play order. Turned on, it shuffles what
 *   comes after the Next Up block, leaving the songs played and the block as they are; a new
 *   queue started shuffled plays its first song, then the rest at random. With [spreadKey]
 *   set, at random spread out ([spreadShuffle]): an artist's songs, and an album's, come apart.
 *   Turning it off restores the order, moves included. With [albumOf] set (*Shuffle Whole
 *   Albums*, Jewelcase's `shuffle-albums`) and songs of several albums, the albums come in
 *   random order (an artist's spread out), each in its order, the rest of the playing album
 *   first; one album's songs are shuffled one by one all the same.
 * - A move keeps a song in its part, as on the desktop: Next Up songs within the block, the
 *   others after it.
 */
class MixedQueue<T>(
    private val local: LocalSide<T>,
    private val spotify: SpotifySide,
    /** The Spotify URI of a stream, `null` for a library song. */
    private val streamUri: (T) -> String?,
    private val durationOf: (T) -> Long,
    private val clock: () -> Long,
    private val random: Random = Random.Default,
    /** Runs a block on the queue's thread after a delay (a Handler in the app). */
    private val schedule: (Long, () -> Unit) -> Unit = { _, _ -> },
    private val log: (String) -> Unit = {}
) {
    /** [user]: added with *Play Next* or *Add to Queue* (the Next Up block). */
    class Entry<T>(val uid: Long, val item: T, val user: Boolean = false)

    /**
     * An entry as it comes back after a restart. [place]: where it is in the unshuffled order,
     * while shuffled; `null`: not known.
     */
    data class Kept<T>(val item: T, val user: Boolean = false, val place: Int? = null)

    /** The queue to keep over a restart, in play order ([restore]). */
    fun kept(): List<Kept<T>> {
        val places = original?.withIndex()?.associate { (place, uid) -> uid to place }.orEmpty()
        return entries.map { Kept(it.item, it.user, places[it.uid]) }
    }

    enum class Phase { Idle, Buffering, Ready, Ended }

    /**
     * An entry's album, for shuffling whole albums; `null` shuffles songs. Changing it while
     * shuffled: [reshuffle].
     */
    var albumOf: ((T) -> String?)? = null

    /** An entry's artist and album, to spread a shuffle out ([spreadShuffle]); `null`: plain random. */
    var spreadKey: ((T) -> SpreadKey)? = null

    /** After every change (MixedPlayer's `invalidateState`). */
    var onChange: () -> Unit = {}

    /**
     * A song was left, with how far it played (ms): it ended, another was chosen, it started
     * over, it was removed, or the queue was replaced. For the listening statistics, which
     * decide whether it counts (Jewelcase's rule; PlayLog).
     */
    var onLeft: (T, Long) -> Unit = { _, _ -> }

    /** The current song is left where it is, if it was playing at all. */
    private fun leftHere() {
        val entry = current ?: return
        if (prepared && !ended && !letGo) onLeft(entry.item, positionMs())
    }

    /** A Spotify song of ours plays, the first since the queue was started or resumed (the device check). */
    var onSpotifyStarted: () -> Unit = {}

    private var nextUid = 1L
    private val entries = mutableListOf<Entry<T>>()

    /** The entries' unshuffled order (uids), while shuffled. */
    private var original: MutableList<Long>? = null

    val items: List<Entry<T>> get() = entries

    var index = -1
        private set
    var playWhenReady = false
        private set
    var repeatMode = REPEAT_OFF
        private set
    var shuffled = false
        private set

    /** Played to the end (repeat off). */
    var ended = false
        private set

    /** Asked to play (Media3's prepare); off after stop and after an error. */
    var prepared = false
        private set
    var error: String? = null
        private set

    /** The user chose another song in the Spotify app while ours played: ours let go (DESIGN.md §6.1). */
    var letGo = false
        private set

    /** Set when the queue moved on by itself; MixedPlayer reports it once and clears it. */
    var autoAdvanced = false

    private enum class Stream { None, Starting, Playing }

    private var stream = Stream.None
        set(value) {
            field = value
            if (value != Stream.Playing) starting = null
        }

    /**
     * Spotify says it plays, but its position hasn't moved yet. Just started itself, or without
     * a connection, it says so seconds before anything sounds and then begins again at the same
     * place: counted on from its first word, the song seemed to play and jump back. So the
     * position stays at [positionMs] until two of Spotify's states show it moving.
     */
    private class Start(val positionMs: Long) {
        /** Spotify's last state that had it playing from there. */
        var last: EndDetector.State? = null

        /** Since when Spotify has said it plays, without a break. */
        var claimedAt: Long? = null

        /** Its newest answer when asked, having it play. */
        var answer: EndDetector.State? = null

        /** Paused, not moving on, since when. */
        var paused: EndDetector.State? = null
        var looks = 0
    }

    private var starting: Start? = null
    private val detector = EndDetector()
    private var lastState: EndDetector.State? = null
    private var pendingSeekMs = 0L
    private var heldPositionMs = 0L
    private var lastCommandAt = Long.MIN_VALUE / 2
    private var commandedAt: Long? = null
    private var startedSincePlay = false
    private var localLoaded = false
    private var localNext: Long? = null

    val current: Entry<T>? get() = entries.getOrNull(index)

    /** Whether the current song is a Spotify song. */
    val currentIsStream: Boolean get() = current?.let { streamUri(it.item) != null } == true

    /** A Spotify song is playing or starting for the queue: App Remote's connection is needed. */
    val playsSpotify: Boolean get() = currentIsStream && stream != Stream.None

    val phase: Phase
        get() = when {
            entries.isEmpty() || !prepared -> Phase.Idle
            ended -> Phase.Ended
            currentIsStream && (stream == Stream.Starting || spotifyLoads) -> Phase.Buffering
            else -> Phase.Ready
        }

    /** Spotify has our song and should play it, but doesn't yet, or stopped to load more (speed 0). */
    private val spotifyLoads: Boolean
        get() = stream == Stream.Playing && playWhenReady &&
            (starting != null || lastState?.let { !it.paused && it.speed <= 0f } == true)

    /**
     * Where the current song goes on after a restart. One that played to its end, or that Spotify
     * left, is in the listening statistics already: restored where it was, it would count again.
     */
    val restartPositionMs: Long get() = if (ended || letGo) 0 else positionMs()

    fun positionMs(): Long {
        val entry = current ?: return 0
        if (ended) return durationOf(entry.item)
        if (streamUri(entry.item) == null) return if (localLoaded) local.positionMs else heldPositionMs
        return when (stream) {
            Stream.Playing -> starting?.positionMs ?: lastState?.let { s ->
                val played = if (s.paused) 0L else ((clock() - s.atMs) * s.speed).toLong()
                (s.positionMs + played).coerceIn(0, maxOf(s.durationMs, 0))
            } ?: heldPositionMs

            Stream.Starting -> pendingSeekMs

            Stream.None -> heldPositionMs
        }
    }

    // Commands (Media3's, through MixedPlayer) ------------------------------------------------

    fun setItems(items: List<T>, start: Int, positionMs: Long) {
        leftHere()
        leave()
        entries.clear()
        entries += items.map { Entry(nextUid++, it) }
        original = null
        index = if (entries.isEmpty()) -1 else start.coerceIn(entries.indices)
        if (shuffled) shuffleKeepingCurrent(fresh = true)
        ended = false
        letGo = false
        error = null
        startedSincePlay = false
        heldPositionMs = positionMs.coerceAtLeast(0)
        if (entries.isEmpty()) changed() else startCurrent(heldPositionMs)
    }

    /** The saved queue at start, as it was (already in play order when shuffled), paused. */
    fun restore(kept: List<Kept<T>>, start: Int, positionMs: Long, shuffle: Boolean, repeat: Int) {
        leave()
        entries.clear()
        entries += kept.map { Entry(nextUid++, it.item, it.user) }
        shuffled = shuffle
        original = if (shuffle) {
            // Without its places (kept by an older version) the play order stands for it.
            kept.indices.sortedBy { kept[it].place ?: it }.mapTo(mutableListOf()) { entries[it].uid }
        } else {
            null
        }
        repeatMode = repeat
        index = if (entries.isEmpty()) -1 else start.coerceIn(entries.indices)
        playWhenReady = false
        prepared = false
        ended = false
        heldPositionMs = positionMs.coerceAtLeast(0)
        changed()
    }

    fun prepare() {
        if (prepared && error == null) return
        prepared = true
        error = null
        if (entries.isEmpty()) changed() else startCurrent(heldPositionMs)
    }

    fun stop() {
        heldPositionMs = positionMs()
        leave()
        prepared = false
        changed()
    }

    fun release() = leave()

    fun setPlayWhenReady(play: Boolean) {
        if (play == playWhenReady && !(play && letGo)) return
        playWhenReady = play
        if (play) {
            letGo = false
            startedSincePlay = false
        }
        val entry = current
        if (entry == null || !prepared || ended) return changed()
        val uri = streamUri(entry.item)
        if (uri == null) {
            if (!localLoaded) return startCurrent(heldPositionMs)
            if (play) local.play() else local.pause()
        } else {
            when (stream) {
                Stream.Playing -> {
                    command()
                    if (play) {
                        detector.weResumed()
                        spotify.resume()
                        awaitProgress(positionMs())
                        startedSincePlay = true
                        onSpotifyStarted()
                    } else {
                        heldPositionMs = positionMs()
                        detector.wePaused()
                        spotify.pause()
                    }
                }

                // Paused before it started: the start pauses it.
                Stream.Starting -> Unit

                Stream.None -> if (play) startStream(uri, heldPositionMs)
            }
        }
        changed()
    }

    /** Media3's seek: within the current song, or to another one. */
    fun seek(target: Int, positionMs: Long) {
        if (target !in entries.indices) return
        val position = positionMs.coerceAtLeast(0)
        if (target == index && !ended && !letGo) {
            // Back to its start after a while: it starts over (a play of its own).
            if (position < START_OVER_MS && positionMs() >= START_OVER_MS) leftHere()
            val entry = entries[index]
            if (streamUri(entry.item) == null) {
                if (localLoaded) local.seekTo(position) else heldPositionMs = position
            } else {
                when (stream) {
                    Stream.Playing -> {
                        command()
                        spotify.seekTo(position)
                        lastState = lastState?.copy(positionMs = position, atMs = clock())
                        if (starting != null) awaitProgress(position)
                    }

                    Stream.Starting -> pendingSeekMs = position

                    Stream.None -> heldPositionMs = position
                }
            }
            return changed()
        }
        leftHere()
        index = target
        ended = false
        letGo = false
        // Going on from a song that couldn't play: the next one plays (a stopped queue stays stopped).
        if (error != null) {
            error = null
            prepared = true
        }
        startCurrent(position)
    }

    /** [item] in the current song's place, from its start; the rest of the queue stays as it is. */
    fun replaceCurrent(item: T) {
        val gone = current ?: return add(0, listOf(item))
        leftHere()
        val new = Entry(nextUid++, item, gone.user)
        entries[index] = new
        original?.replaceAll { if (it == gone.uid) new.uid else it }
        ended = false
        startCurrent(0)
    }

    /** [user]: into the Next Up block; else as the queue's own songs. */
    fun add(at: Int, items: List<T>, user: Boolean = true) {
        if (items.isEmpty()) return
        val new = items.map { Entry(nextUid++, it, user) }
        val position = at.coerceIn(0, entries.size)
        val wasEmpty = entries.isEmpty()
        val currentUid = current?.uid
        entries.addAll(position, new)
        original?.let { order ->
            // Play Next goes after the current song in the unshuffled order too; the rest at the end.
            val after = if (currentUid != null && position == index + 1) order.indexOf(currentUid) + 1 else order.size
            order.addAll(after.coerceIn(0, order.size), new.map { it.uid })
        }
        if (wasEmpty) {
            index = 0
            ended = false
            return startCurrent(0)
        }
        if (index >= position) index += new.size
        refreshNext()
        changed()
    }

    fun remove(from: Int, to: Int) {
        val end = to.coerceAtMost(entries.size)
        if (from < 0 || from >= end) return
        val removed = (from until end).map { entries[it].uid }.toSet()
        val currentRemoved = index in from until end
        if (currentRemoved) leftHere()
        repeat(end - from) { entries.removeAt(from) }
        original?.removeAll(removed)
        when {
            entries.isEmpty() -> {
                leave()
                index = -1
                ended = false
                changed()
            }

            currentRemoved -> {
                leave()
                when {
                    from < entries.size -> {
                        index = from
                        startCurrent(0)
                    }

                    repeatMode == REPEAT_ALL -> {
                        index = 0
                        startCurrent(0)
                    }

                    else -> {
                        index = entries.size - 1
                        ended = true
                        changed()
                    }
                }
            }

            else -> {
                if (index >= end) index -= end - from
                refreshNext()
                changed()
            }
        }
    }

    /**
     * Media3's move: the songs [from] until [to] go to [newIndex] (counted without them). One
     * upcoming song stays in its part (Jewelcase's `move_item`): a Next Up song within the
     * block, another after it; the unshuffled order follows the song before its new place.
     */
    fun move(from: Int, to: Int, newIndex: Int) {
        val end = to.coerceAtMost(entries.size)
        if (from < 0 || from >= end) return
        val currentUid = current?.uid
        val moved = entries.subList(from, end).toList()
        repeat(end - from) { entries.removeAt(from) }
        var at = newIndex.coerceIn(0, entries.size)
        if (moved.size == 1 && from > index && index >= 0) {
            val firstUpcoming = index + 1
            val blockEnd = userBlockEnd(firstUpcoming)
            at = if (moved[0].user) at.coerceIn(firstUpcoming, blockEnd) else at.coerceAtLeast(blockEnd)
        }
        entries.addAll(at, moved)
        index = entries.indexOfFirst { it.uid == currentUid }
        original?.let { order ->
            val uids = moved.map { it.uid }.toSet()
            order.removeAll(uids)
            val before = entries.getOrNull(at - 1)?.uid
            val place = if (before == null) 0 else order.indexOf(before).let { if (it < 0) order.size else it + 1 }
            order.addAll(place, moved.map { it.uid })
        }
        refreshNext()
        changed()
    }

    /** Where the Next Up block that starts at [start] ends (exclusive). */
    private fun userBlockEnd(start: Int): Int {
        var end = start.coerceIn(0, entries.size)
        while (end < entries.size && entries[end].user) end++
        return end
    }

    fun setShuffle(on: Boolean) {
        if (on == shuffled) return
        shuffled = on
        if (on) {
            shuffleKeepingCurrent(fresh = false)
        } else {
            val order = original
            original = null
            if (order != null) {
                val byUid = entries.associateBy { it.uid }
                val currentUid = current?.uid
                val restored = order.mapNotNull(byUid::get)
                entries.clear()
                entries += restored
                index = entries.indexOfFirst { it.uid == currentUid }
            }
        }
        refreshNext()
        changed()
    }

    fun setRepeat(mode: Int) {
        repeatMode = mode
        refreshNext()
        changed()
    }

    // What the sides report ---------------------------------------------------------------------

    /** ExoPlayer went on to the song lined up after the current one. */
    fun localAdvanced() {
        // The song that played to its end.
        current?.let { onLeft(it.item, durationOf(it.item)) }
        val next = nextIndex()
        if (next < 0 || entries[next].uid != localNext) {
            // The queue changed under it: start what should play now.
            return startCurrent(0)
        }
        index = next
        autoAdvanced = true
        val upcoming = upcomingLocal()
        localNext = upcoming?.uid
        local.setNext(upcoming?.item)
        changed()
    }

    /** ExoPlayer played to the end, with nothing lined up. */
    fun localEnded() {
        if (!localLoaded || currentIsStream) return
        advanceAfterEnd("library song ended")
    }

    /** ExoPlayer paused by itself: the audio focus went elsewhere for good, or headphones came out. */
    fun localPaused() {
        if (!playWhenReady || currentIsStream) return
        playWhenReady = false
        changed()
    }

    fun localFailed(reason: String) {
        if (currentIsStream) return
        heldPositionMs = positionMs()
        stopLocal()
        error = reason
        prepared = false
        changed()
    }

    /** A state from App Remote's subscription. */
    fun spotifyState(state: EndDetector.State) {
        val entry = current ?: return
        val ours = streamUri(entry.item) ?: return
        if (stream == Stream.None) return
        when (val verdict = detector.observe(state)) {
            EndDetector.Verdict.Started -> {
                stream = Stream.Playing
                lastState = state
                commandedAt?.let { log("Spotify plays $ours ${clock() - it} ms after the command") }
                commandedAt = null
                if (pendingSeekMs > 0) {
                    command()
                    spotify.seekTo(pendingSeekMs)
                    lastState = state.copy(positionMs = pendingSeekMs)
                }
                if (!playWhenReady) {
                    command()
                    detector.wePaused()
                    spotify.pause()
                } else {
                    awaitProgress(if (pendingSeekMs > 0) pendingSeekMs else state.positionMs)
                    progressed(state)
                    if (!startedSincePlay) {
                        startedSincePlay = true
                        onSpotifyStarted()
                    }
                }
                pendingSeekMs = 0
                changed()
            }

            is EndDetector.Verdict.Ended -> {
                stream = Stream.None
                lastState = null
                val next = entries.getOrNull(nextIndex())
                val nextUri = next?.let { streamUri(it.item) }
                if (verdict.movedTo != null && nextUri != null && verdict.movedTo == nextUri) {
                    // Spotify plays our next song by itself already.
                    log("Spotify song ended (${verdict.how}); Spotify plays the next one itself")
                    current?.let { onLeft(it.item, durationOf(it.item)) }
                    index = nextIndex()
                    autoAdvanced = true
                    detector.expect(nextUri, alreadyPlaying = true)
                    stream = Stream.Playing
                    lastState = state
                    return changed()
                }
                if (verdict.movedTo != null && nextUri == null) {
                    // Spotify went on with something of its own: stop it before ours starts.
                    command()
                    spotify.pause()
                }
                advanceAfterEnd("Spotify song ended: ${verdict.how}")
            }

            is EndDetector.Verdict.UserChoice -> letGoFor(verdict)

            EndDetector.Verdict.Nothing -> {
                if (detector.deciding) {
                    // A moment without a song: another device, or a skip. Not mirrored meanwhile.
                    schedule(detector.settleMs) { settleSpotify() }
                    return
                }
                if (stream != Stream.Playing || state.uri != ours) return
                lastState = state
                progressed(state)
                // Paused or resumed in the Spotify app, its notification, or by a call; our
                // own commands echo back for a moment, so those are left alone.
                if (clock() - lastCommandAt > COMMAND_GRACE_MS) {
                    if (state.paused && playWhenReady) {
                        playWhenReady = false
                        heldPositionMs = state.positionMs
                    } else if (!state.paused && !playWhenReady) {
                        playWhenReady = true
                        starting = null
                    }
                }
                if (state.paused && !playWhenReady) starting = null
                changed()
            }
        }
    }

    /** Spotify's answer to [SpotifySide.askState]: only whether our song moves on yet. */
    fun spotifyAnswered(state: EndDetector.State) {
        val start = starting ?: return
        if (state.uri != current?.let { streamUri(it.item) }) return
        start.answer = state.takeIf { !it.paused && it.speed > 0f }
        progressed(state)
        if (starting == null) changed()
    }

    /** The song goes on from [positionMs] once Spotify's position moves; asks for it meanwhile. */
    private fun awaitProgress(positionMs: Long) {
        val start = Start(positionMs)
        starting = start
        lookAgain(start)
    }

    private fun lookAgain(start: Start) {
        schedule((LOOK_MS * ++start.looks).coerceAtMost(LOOK_AT_MOST_MS)) {
            if (starting !== start || !playWhenReady) return@schedule
            val claimed = start.claimedAt
            val answer = start.answer
            val paused = start.paused
            // Answers that show the song standing still are believed longer than none at all.
            val trust = if (answer == null) TRUST_MS else STILL_MS
            if (claimed != null && clock() - claimed >= trust) {
                // It says so all along, only its position can't be seen moving: believed, from
                // where it last was. Counted from its first word, the song leapt by the wait.
                log("Spotify's position doesn't move; taken as playing")
                answer?.let { lastState = it }
                starting = null
                changed()
            } else if (paused != null && clock() - paused.atMs >= TRUST_MS) {
                // Paused in Spotify right after our command, which looked like its echo; App
                // Remote doesn't say it again.
                log("Spotify stays paused")
                playWhenReady = false
                heldPositionMs = paused.positionMs
                lastState = paused
                starting = null
                changed()
            } else {
                spotify.askState()
                lookAgain(start)
            }
        }
    }

    /** Ends the wait for [starting] when [state] is further on than the one before, about as far as time. */
    private fun progressed(state: EndDetector.State) {
        val start = starting ?: return
        if (state.paused || state.speed <= 0f) {
            start.last = null
            start.claimedAt = null
            start.paused = if (state.paused) start.paused ?: state else null
            return
        }
        start.paused = null
        if (start.claimedAt == null) start.claimedAt = clock()
        // Still before the place we sent it to.
        if (state.positionMs < start.positionMs - SEEK_SLACK_MS) return
        val last = start.last
        val passed = last?.let { ((state.atMs - it.atMs) * state.speed).toLong() }
        if (passed != null && passed < MIN_PASSED_MS) return
        start.last = state
        if (last == null || passed == null || state.positionMs - last.positionMs < passed / 2) return
        lastState = state
        starting = null
    }

    /** A while after a moment without a song: ours didn't come back, so the user skipped it in Spotify. */
    private fun settleSpotify() {
        if (stream != Stream.Playing) return
        (detector.settle(clock()) as? EndDetector.Verdict.UserChoice)?.let(::letGoFor)
    }

    private fun letGoFor(verdict: EndDetector.Verdict.UserChoice) {
        log("Spotify plays ${verdict.movedTo ?: "nothing"} with ${verdict.leftMs ?: "?"} ms of ours left: letting go")
        heldPositionMs = positionMs()
        current?.let { onLeft(it.item, heldPositionMs) }
        stream = Stream.None
        lastState = null
        letGo = true
        playWhenReady = false
        changed()
    }

    /**
     * Spotify refused a command. A pause or a seek: noted only. A refused pause leaves Spotify
     * playing, which its states then show (and a library song starting takes the audio focus
     * from it anyway); its failure, arriving after the queue moved on, stopped the next song
     * ("Unable to pause", seen on the phone). Anything else: nothing plays, the player's error.
     */
    fun spotifyCommandFailed(command: SpotifyCommand, reason: String) {
        when (command) {
            SpotifyCommand.Pause, SpotifyCommand.Seek -> log("Spotify refused $command: $reason")
            else -> spotifyFailed(reason)
        }
    }

    /** App Remote couldn't connect or play: shown as the player's error; Play tries again. */
    fun spotifyFailed(reason: String) {
        if (!playsSpotify) return
        log("Spotify failed: $reason")
        heldPositionMs = positionMs()
        stream = Stream.None
        detector.forget()
        lastState = null
        error = reason
        prepared = false
        changed()
    }

    // Inside --------------------------------------------------------------------------------------

    private fun startCurrent(positionMs: Long) {
        val entry = current ?: return changed()
        letGo = false
        if (!prepared) {
            heldPositionMs = positionMs
            return changed()
        }
        val uri = streamUri(entry.item)
        if (uri == null) {
            leaveStream()
            val next = upcomingLocal()
            localNext = next?.uid
            localLoaded = true
            local.load(entry.item, positionMs, playWhenReady, next?.item)
        } else {
            val wasStreaming = stream != Stream.None
            stream = Stream.None
            detector.forget()
            lastState = null
            stopLocal()
            heldPositionMs = positionMs
            if (playWhenReady) {
                startStream(uri, positionMs)
            } else if (wasStreaming) {
                command()
                spotify.pause()
            }
        }
        changed()
    }

    private fun startStream(uri: String, positionMs: Long) {
        detector.expect(uri)
        stream = Stream.Starting
        pendingSeekMs = positionMs
        lastState = null
        command()
        commandedAt = clock()
        spotify.play(uri)
    }

    private fun advanceAfterEnd(why: String) {
        current?.let { onLeft(it.item, durationOf(it.item)) }
        val next = nextIndex()
        log("$why → ${if (next < 0) "the end" else "#${next + 1}"}")
        if (next < 0) {
            leave()
            ended = true
            return changed()
        }
        index = next
        autoAdvanced = true
        startCurrent(0)
    }

    /** What plays after the current song by itself: the same again (repeat one), the next, the first (repeat all). */
    private fun nextIndex(): Int = when {
        index < 0 -> -1
        repeatMode == REPEAT_ONE -> index
        index + 1 < entries.size -> index + 1
        repeatMode == REPEAT_ALL -> 0
        else -> -1
    }

    /** The library song to line up in ExoPlayer, if a library song comes next. */
    private fun upcomingLocal(): Entry<T>? = entries.getOrNull(nextIndex())?.takeIf { streamUri(it.item) == null }

    private fun refreshNext() {
        if (!localLoaded) return
        val next = upcomingLocal()
        if (next?.uid != localNext) {
            localNext = next?.uid
            local.setNext(next?.item)
        }
    }

    /** Shuffle again, the way [albumOf] says now (songs ↔ albums while shuffled, as on the desktop). */
    fun reshuffle() {
        if (!shuffled) return
        setShuffle(false)
        setShuffle(true)
    }

    /**
     * Shuffles: for a [fresh] queue the current song first and every other after it at random;
     * else only what follows the current song and the Next Up block, the rest staying in place.
     */
    private fun shuffleKeepingCurrent(fresh: Boolean) {
        original = entries.mapTo(mutableListOf()) { it.uid }
        val first = current
        val (kept, rest) = if (fresh || first == null) {
            listOfNotNull(first) to entries.filter { it !== first }
        } else {
            val start = userBlockEnd(index + 1)
            entries.subList(0, start).toList() to entries.subList(start, entries.size).toList()
        }
        // Whole albums only when there are several: one album's songs are shuffled one by one.
        val albumOf = albumOf?.takeIf { albumOf ->
            (rest + listOfNotNull(first)).mapNotNullTo(HashSet()) { albumOf(it.item) }.size > 1
        }
        val spread = spreadKey
        val mixed = when {
            albumOf != null -> albumsShuffled(rest, first, albumOf, before = kept.lastOrNull())
            spread != null -> spreadShuffle(rest, { spread(it.item) }, random, after = kept.lastOrNull())
            else -> rest.shuffled(random)
        }
        entries.clear()
        entries += kept
        entries += mixed
        index = if (first != null) entries.indexOf(first) else -1
    }

    /**
     * [rest] as whole albums in random order, each in the list's order: the songs of [first]'s
     * album that come after it lead, its songs before it are an album of their own. Songs
     * without an album are one each.
     */
    private fun albumsShuffled(
        rest: List<Entry<T>>,
        first: Entry<T>?,
        albumOf: (T) -> String?,
        // The song before the shuffled part: the current one, or the Next Up block's last.
        before: Entry<T>?
    ): List<Entry<T>> {
        val playing = first?.let { albumOf(it.item) }
        val firstAt = entries.indexOf(first)
        val groups = linkedMapOf<Any, MutableList<Entry<T>>>()
        val leadKey = Any()
        for (entry in rest) {
            val album = albumOf(entry.item)
            val key: Any = when {
                album == null -> entry
                album == playing && entries.indexOf(entry) > firstAt -> leadKey
                else -> album
            }
            groups.getOrPut(key) { mutableListOf() } += entry
        }
        val lead = groups.remove(leadKey).orEmpty()
        val spread = spreadKey ?: return lead + groups.values.shuffled(random).flatten()
        // Whole albums, an artist's spread out (by the album's first song).
        val albums = spreadShuffle(
            groups.values.toList(),
            { SpreadKey(spread(it.first().item).artist, null) },
            random,
            after = (lead.lastOrNull() ?: before)?.let(::listOf)
        )
        return lead + albums.flatten()
    }

    private fun leaveStream() {
        if (stream == Stream.None) return
        command()
        spotify.pause()
        stream = Stream.None
        detector.forget()
        lastState = null
    }

    private fun stopLocal() {
        if (!localLoaded) return
        local.stop()
        localLoaded = false
        localNext = null
    }

    private fun leave() {
        leaveStream()
        stopLocal()
    }

    private fun command() {
        lastCommandAt = clock()
    }

    private fun changed() = onChange()

    companion object {
        // Media3's repeat modes.
        const val REPEAT_OFF = 0
        const val REPEAT_ONE = 1
        const val REPEAT_ALL = 2

        /** Spotify's states this soon after our own command are its echo, not the user's doing. */
        const val COMMAND_GRACE_MS = 1_500L

        /** A seek to within this of the start, after at least this long, starts the song over. */
        const val START_OVER_MS = 1_000L

        /** How soon Spotify is asked whether its song moves; each time this much later, up to a limit. */
        private const val LOOK_MS = 300L
        private const val LOOK_AT_MOST_MS = 2_000L

        /** Spotify says this long that it plays: believed, also if its position doesn't show it. */
        private const val TRUST_MS = 5_000L

        /** … and this long when its answers show the song standing still: it loads. */
        private const val STILL_MS = 30_000L

        /** Two states closer together than this don't tell whether the song moves. */
        private const val MIN_PASSED_MS = 100L

        /** Spotify may land this much before the place it was sent to. */
        private const val SEEK_SLACK_MS = 1_000L
    }
}
