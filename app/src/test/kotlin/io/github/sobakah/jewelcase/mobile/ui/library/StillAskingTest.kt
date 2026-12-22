package io.github.sobakah.jewelcase.mobile.ui.library

import io.github.sobakah.jewelcase.mobile.ui.spotify.Asked
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When an artist's page pulled down shows that it's still asking. */
class StillAskingTest {
    @Test
    fun releasesNobodyAsksForDontKeepThePageBusy() {
        // A library artist not followed on Spotify: the releases stay at Asking for good.
        assertFalse(stillAsking(Asked.Asking, AboutAsk.Idle, asksReleases = false))
        assertTrue(stillAsking(Asked.Asking, AboutAsk.Idle))
        assertTrue(stillAsking(Asked.Asking, AboutAsk.Asking, asksReleases = false))
        assertFalse(stillAsking(Asked.Failed("offline"), AboutAsk.Off))
    }
}
