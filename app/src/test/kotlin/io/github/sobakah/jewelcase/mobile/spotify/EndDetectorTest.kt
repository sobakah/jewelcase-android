package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.spotify.EndDetector.State
import io.github.sobakah.jewelcase.mobile.spotify.EndDetector.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sequences as App Remote reported them on the phone (Spotify 9.2, phase 0); times in ms. */
class EndDetectorTest {
    private val ours = "spotify:track:ours"
    private val next = "spotify:track:next"
    private val duration = 173_000L

    private fun ours(at: Long, position: Long, paused: Boolean = false, speed: Float = if (paused) 0f else 1f) =
        State(ours, position, duration, paused, speed, at)

    private fun none(at: Long) = State(null, 0, 0, paused = false, speed = 0f, atMs = at)

    private fun started(detector: EndDetector = EndDetector()): EndDetector {
        detector.expect(ours)
        assertEquals(Verdict.Nothing, detector.observe(ours(0, 0, speed = 0f)))
        assertEquals(Verdict.Started, detector.observe(ours(150, 38)))
        return detector
    }

    @Test
    fun theStallBeforeTheEndIsTheEnd() {
        val detector = started()
        assertEquals(Verdict.Nothing, detector.observe(ours(18_000, 163_000, speed = 0f)))
        assertEquals(Verdict.Nothing, detector.observe(ours(18_100, 163_013)))
        val verdict = detector.observe(ours(27_100, 172_040, speed = 0f))
        assertTrue(verdict.toString(), verdict is Verdict.Ended)
        // What follows (no track, then ours paused at 0) is not a second verdict.
        assertEquals(Verdict.Nothing, detector.observe(none(28_050)))
        assertEquals(Verdict.Nothing, detector.observe(ours(28_080, 0, paused = true)))
    }

    @Test
    fun noTrackAfterTheLastSecondsIsTheEndEvenWithoutTheStall() {
        // The sequence the spike missed: it waited for "paused near the end".
        val detector = started()
        detector.observe(ours(18_100, 163_013))
        val verdict = detector.observe(none(28_050))
        assertTrue(verdict.toString(), verdict is Verdict.Ended && verdict.movedTo == null)
    }

    @Test
    fun backAtTheStartPausedRightAfterTheEndIsTheEnd() {
        val detector = started()
        detector.observe(ours(18_100, 163_013))
        val verdict = detector.observe(ours(28_100, 0, paused = true))
        assertTrue(verdict.toString(), verdict is Verdict.Ended)
    }

    @Test
    fun spotifysQueueMovingOnIsTheEnd() {
        val detector = started()
        detector.observe(ours(22_000, 172_569))
        val verdict = detector.observe(State(next, 0, 180_000, paused = false, speed = 0f, atMs = 22_440))
        assertEquals(Verdict.Ended("Spotify moved on with 0.0 s left", movedTo = next), verdict)
    }

    @Test
    fun aSkipMidSongIsTheUsersChoiceOnceNothingElseCame() {
        val detector = started()
        detector.observe(ours(5_000, 3_974))
        // No song, then ours paused at its start: a skip, or a move to another device beginning.
        assertEquals(Verdict.Nothing, detector.observe(none(5_100)))
        assertEquals(Verdict.Nothing, detector.observe(ours(5_200, 0, paused = true)))
        assertTrue(detector.deciding)
        assertEquals(Verdict.Nothing, detector.settle(6_000))
        val verdict = detector.settle(5_100 + detector.settleMs)
        assertTrue(verdict.toString(), verdict is Verdict.UserChoice && verdict.leftMs!! > 160_000)
    }

    @Test
    fun aMoveToAnotherDeviceIsNoChoice() {
        // The phone, 2026-11-22: playback moved to the computer while paused at 37.3 s.
        val detector = started()
        detector.observe(ours(40_000, 37_326, paused = true))
        assertEquals(Verdict.Nothing, detector.observe(none(49_000)))
        assertEquals(Verdict.Nothing, detector.observe(ours(49_060, 0, paused = true)))
        assertEquals(Verdict.Nothing, detector.observe(ours(49_170, 37_326, paused = true)))
        assertEquals(false, detector.deciding)
        assertEquals(Verdict.Nothing, detector.settle(60_000))
        // Still ours: another song later is a choice as before.
        val verdict = detector.observe(State(next, 0, 200_000, paused = false, speed = 1f, atMs = 70_000))
        assertTrue(verdict.toString(), verdict is Verdict.UserChoice)
    }

    @Test
    fun anotherSongChosenInSpotifyIsTheUsersChoice() {
        val detector = started()
        detector.observe(ours(5_000, 60_000))
        val verdict = detector.observe(State(next, 0, 200_000, paused = false, speed = 1f, atMs = 6_000))
        assertTrue(verdict.toString(), verdict is Verdict.UserChoice && verdict.movedTo == next)
    }

    @Test
    fun ourPauseAndResumeAreNoEnd() {
        val detector = started()
        detector.observe(ours(3_600, 3_601))
        detector.wePaused()
        assertEquals(Verdict.Nothing, detector.observe(ours(3_610, 3_601, paused = true)))
        detector.weResumed()
        assertEquals(Verdict.Nothing, detector.observe(ours(5_000, 3_974)))
        // Pausing near the end ourselves isn't the end either.
        detector.observe(ours(10_000, 171_000))
        detector.wePaused()
        assertEquals(Verdict.Nothing, detector.observe(ours(10_100, 171_100, paused = true)))
    }

    @Test
    fun echoesOfThePreviousSongAreIgnoredUntilOursPlays() {
        val detector = EndDetector()
        detector.expect(ours)
        assertEquals(Verdict.Nothing, detector.observe(State(next, 179_000, 180_000, false, 1f, 0)))
        assertEquals(Verdict.Nothing, detector.observe(none(10)))
        assertEquals(Verdict.Started, detector.observe(ours(200, 10)))
    }
}
