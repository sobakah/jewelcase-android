package io.github.sobakah.jewelcase.mobile.library

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class SerialScansTest {
    @Test
    fun aRegroupAskedForDuringAScanRunsAfterItAndAPlainScanIsDropped() = runBlocking {
        val runs = mutableListOf<Boolean>()
        val firstGoesOn = CompletableDeferred<Unit>()
        val scans = SerialScans { regroup ->
            runs += regroup
            if (runs.size == 1) firstGoesOn.await()
        }
        val first = launch { scans.run(regroup = false) }
        yield()
        // New aliases while the start's scan runs, and another plain scan.
        scans.run(regroup = true)
        scans.run(regroup = false)
        firstGoesOn.complete(Unit)
        first.join()
        assertEquals(listOf(false, true), runs)
    }
}
