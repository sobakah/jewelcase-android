package io.github.sobakah.jewelcase.mobile.library

import kotlinx.coroutines.sync.Mutex

/**
 * Runs the library's scans one at a time. A scan asked for while one runs is dropped (that one
 * covers it), but a regroup asked for then runs once after it: new aliases from the desktop
 * sync arrive while the start's scan runs, and that scan may have grouped without them.
 */
class SerialScans(private val scan: suspend (regroup: Boolean) -> Unit) {
    private val running = Mutex()

    @Volatile
    private var regroupPending = false

    suspend fun run(regroup: Boolean) {
        if (regroup) regroupPending = true
        while (running.tryLock()) {
            try {
                val withRegroup = regroupPending
                regroupPending = false
                scan(withRegroup)
            } finally {
                running.unlock()
            }
            if (!regroupPending) return
        }
    }
}
