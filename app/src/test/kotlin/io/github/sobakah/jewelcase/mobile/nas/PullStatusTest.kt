package io.github.sobakah.jewelcase.mobile.nas

import org.junit.Assert.assertEquals
import org.junit.Test

/** Settings → NAS's state of the pull around a stop. */
class PullStatusTest {
    private fun progress(files: Int) = Puller.Progress(files * 10L, 100, files, 10, "A/$files.flac")

    @Test
    fun progressArrivingAfterAStopDoesntBringThePullBack() {
        val status = PullStatus()
        status.started(progress(0))
        status.progress(progress(1))
        status.stopped()
        // The download's thread hadn't noticed the stop yet (seen on the emulator: the row
        // stayed at Stop the Pull with nothing running).
        status.progress(progress(2))
        status.finished(NasPull.State.Failed("cut off"))
        assertEquals(NasPull.State.Idle, status.state.value)
    }

    @Test
    fun aPullStartedAgainShowsItsProgress() {
        val status = PullStatus()
        status.started(progress(0))
        status.stopped()
        // Android starts the job again, or the user pulls again.
        status.started(progress(3))
        status.progress(progress(4))
        assertEquals(NasPull.State.Pulling(progress(4)), status.state.value)
        val done = NasPull.State.Failed("done")
        status.finished(done)
        assertEquals(done, status.state.value)
    }
}
