package io.github.sobakah.jewelcase.mobile

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunToEndTest {
    @Test
    fun theWorkFinishesWhenTheCallerIsCancelled() = runBlocking {
        val app = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val finished = CompletableDeferred<Unit>()
        val page = launch {
            app.runToEnd {
                delay(100)
                finished.complete(Unit)
            }
        }
        delay(20)
        page.cancel()
        withTimeout(2_000) { finished.await() }
        assertTrue(page.isCancelled)
        app.cancel()
    }

    @Test
    fun aFailureReachesTheCallerAndLeavesTheScope() = runBlocking {
        val app = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val failed = runCatching { app.runToEnd { error("no") } }
        assertEquals("no", failed.exceptionOrNull()?.message)
        assertTrue(
            app.launch { }.let {
                it.join()
                !it.isCancelled
            }
        )
        app.cancel()
    }
}
