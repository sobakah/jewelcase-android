package io.github.sobakah.jewelcase.mobile.nas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the pull row in Settings → NAS does for each state, and where *Check Again* is. */
class PullRowTest {
    private val song = RemoteFile("Artist/Album/01.flac", 100, 1)
    private val toPull = PullPlan(listOf(song), emptyList(), emptyList(), emptyList(), 0)
    private val toAdopt = PullPlan(emptyList(), listOf(song), emptyList(), emptyList(), 0)
    private val upToDate = PullPlan(emptyList(), emptyList(), listOf("gone.flac"), emptyList(), 3)

    @Test
    fun aCheckThatFoundSomethingPullsOnTapAndOffersCheckAgain() {
        for (plan in listOf(toPull, toAdopt)) {
            val ready = NasPull.State.Ready(plan)
            assertEquals(PullRow.Tap.START, PullRow.tap(ready))
            assertTrue(PullRow.offersCheckAgain(ready))
        }
    }

    @Test
    fun everywhereElseTheTapChecksAndThereIsNoCheckAgain() {
        val states = listOf(
            NasPull.State.Idle,
            NasPull.State.Ready(upToDate),
            NasPull.State.Done(Puller.Result(1, 0, emptyList()), toPull),
            NasPull.State.NoRoom(10, 5),
            NasPull.State.Failed("no route")
        )
        for (state in states) {
            assertEquals(state.toString(), PullRow.Tap.CHECK, PullRow.tap(state))
            assertFalse(state.toString(), PullRow.offersCheckAgain(state))
        }
    }

    @Test
    fun whileCheckingOrPullingThereIsNoCheckAgain() {
        val pulling = NasPull.State.Pulling(Puller.Progress(0, 100, 0, 1, null))
        assertEquals(PullRow.Tap.STOP, PullRow.tap(pulling))
        assertEquals(PullRow.Tap.NOTHING, PullRow.tap(NasPull.State.Checking))
        assertFalse(PullRow.offersCheckAgain(pulling))
        assertFalse(PullRow.offersCheckAgain(NasPull.State.Checking))
    }
}
