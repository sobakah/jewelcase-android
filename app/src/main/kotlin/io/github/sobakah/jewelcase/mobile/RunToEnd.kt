package io.github.sobakah.jewelcase.mobile

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async

/**
 * [block] run in this scope (the app's, with a SupervisorJob) and awaited: work that must
 * finish once started (a playlist created on Spotify, a change sent there) isn't cut off when
 * the caller is cancelled, a page left or a sheet closed; only the waiting for it is.
 */
suspend fun <T> CoroutineScope.runToEnd(block: suspend CoroutineScope.() -> T): T = async(block = block).await()
