package io.github.sobakah.jewelcase.mobile.spotify

/**
 * Tells from App Remote's player states when the song we asked Spotify to play has ended, and
 * when the user chose something else in Spotify (Jewelcase's rule, CONCEPT.md §9.7). Pure
 * logic, so tests replay the sequences seen on the phone (DESIGN.md §6.1, *As built*).
 *
 * How a song played with `play(uri)` ends on Spotify 9.2 (phase 0): about a second before the
 * end it reports speed 0 while not paused; then a state without a track (twice); then the same
 * song again, paused at 0. With Spotify's queue holding the next song, the next song's state
 * comes instead. A skip looks the same as an end, only with more of the song left.
 */
class EndDetector(
    /** Speed 0 this close to the end counts as the end. */
    private val stallWindowMs: Long = 2_000,
    /** Another song (or none) with at most this much of ours left: ours ended. More: the user's choice. */
    private val choiceThresholdMs: Long = 15_000,
    /** How long a moment without a song may last before it counts as a skip ([settle]). */
    val settleMs: Long = 2_000
) {
    data class State(
        val uri: String?,
        val positionMs: Long,
        val durationMs: Long,
        val paused: Boolean,
        val speed: Float,
        val atMs: Long
    )

    sealed interface Verdict {
        data object Nothing : Verdict

        /** The song we asked for plays now. */
        data object Started : Verdict

        /** Ours ended; [movedTo] is what Spotify plays now, if anything. */
        data class Ended(val how: String, val movedTo: String?) : Verdict

        /** The user chose something else in Spotify with [leftMs] of ours left. */
        data class UserChoice(val leftMs: Long?, val movedTo: String?) : Verdict
    }

    private var expected: String? = null
    private var waitingForStart = false
    private var last: State? = null
    private var weDidntPause = true

    /**
     * A moment without a song while much of ours was left, and what was left then. Moving
     * Spotify to another device looks like that, and so does a skip: no song, then ours paused
     * at 0. On a move, ours comes back where it was within a tenth of a second (the phone,
     * 2026-11-22); after a skip nothing more comes, so [settle] decides after [settleMs].
     */
    private var gapSince: Long? = null
    private var gapLeft: Long? = null

    /** Waiting to tell a move to another device from a skip; [settle] is due [settleMs] after the gap. */
    val deciding: Boolean get() = gapSince != null

    /** We asked Spotify to play [uri] (or it plays it from its queue). */
    fun expect(uri: String, alreadyPlaying: Boolean = false) {
        expected = uri
        waitingForStart = !alreadyPlaying
        last = null
        weDidntPause = true
        gapSince = null
        gapLeft = null
    }

    /** Stop watching (the list ended, or we let go). */
    fun forget() {
        expected = null
        waitingForStart = false
        last = null
        gapSince = null
        gapLeft = null
    }

    fun wePaused() {
        weDidntPause = false
    }

    fun weResumed() {
        weDidntPause = true
    }

    fun observe(state: State): Verdict {
        val ours = expected ?: return Verdict.Nothing
        if (waitingForStart) {
            // Until ours plays, states are echoes of what played before: ignore them.
            if (state.uri == ours && !state.paused && state.speed > 0) {
                waitingForStart = false
                last = state
                return Verdict.Started
            }
            return Verdict.Nothing
        }
        if (gapSince != null) {
            when {
                state.uri == null -> return Verdict.Nothing

                // Ours at its start, paused: a skip, or the first state of a move. Wait.
                state.uri == ours && state.paused && state.positionMs <= 1_000 -> return Verdict.Nothing

                // Ours back where it was: Spotify moved to another device (or back).
                state.uri == ours -> {
                    gapSince = null
                    gapLeft = null
                    last = state
                    return Verdict.Nothing
                }

                else -> {
                    val left = gapLeft
                    forget()
                    return Verdict.UserChoice(left, movedTo = state.uri)
                }
            }
        }
        if (state.uri == ours) {
            val toEnd = state.durationMs - state.positionMs
            val verdict = when {
                !state.paused && state.speed == 0f && toEnd <= stallWindowMs ->
                    Verdict.Ended("stalled ${toEnd / 1000.0} s before its end", movedTo = null)

                state.paused && weDidntPause && toEnd <= 3_000 ->
                    Verdict.Ended("paused ${toEnd / 1000.0} s before its end", movedTo = null)

                state.paused && state.positionMs <= 1_000 && (remaining(state.atMs) ?: Long.MAX_VALUE) <= 3_000 ->
                    Verdict.Ended("back at its start, paused", movedTo = null)

                else -> Verdict.Nothing
            }
            if (verdict is Verdict.Ended) forget() else last = state
            return verdict
        }
        // Another song, or none: did ours end, or did the user choose?
        val left = remaining(state.atMs)
        if (state.uri == null && left != null && left > choiceThresholdMs) {
            gapSince = state.atMs
            gapLeft = left
            return Verdict.Nothing
        }
        forget()
        return if (left != null && left <= choiceThresholdMs) {
            Verdict.Ended(
                if (state.uri == null) {
                    "Spotify stopped with ${left / 1000.0} s left"
                } else {
                    "Spotify moved on with ${left / 1000.0} s left"
                },
                movedTo = state.uri
            )
        } else {
            Verdict.UserChoice(left, movedTo = state.uri)
        }
    }

    /**
     * [settleMs] after a moment without a song: if ours didn't come back where it was, the
     * user skipped it in Spotify, their choice.
     */
    fun settle(nowMs: Long): Verdict {
        val since = gapSince ?: return Verdict.Nothing
        if (nowMs - since < settleMs) return Verdict.Nothing
        val left = gapLeft
        forget()
        return Verdict.UserChoice(left, movedTo = null)
    }

    /** What was left of ours at [atMs], counted on from the last state if it played. */
    private fun remaining(atMs: Long): Long? {
        val previous = last ?: return null
        val played = if (previous.paused) 0L else ((atMs - previous.atMs) * previous.speed).toLong()
        return (previous.durationMs - previous.positionMs - played).coerceAtLeast(0)
    }
}
