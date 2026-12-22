package io.github.sobakah.jewelcase.mobile.nas

/**
 * The pull's progress as its notification shows it: at most once a second, and never again once
 * the job was stopped. The pull notices a stop a moment later, and a notification posted
 * meanwhile would stay: Android has removed the job's by then.
 */
class PullNotice(private val clock: () -> Long, private val show: (Puller.Progress) -> Unit) {
    private var last: Long? = null
    private var stopped = false

    @Synchronized
    fun update(progress: Puller.Progress) {
        val now = clock()
        if (stopped || last?.let { now - it < EVERY_MS } == true) return
        last = now
        show(progress)
    }

    @Synchronized
    fun stop() {
        stopped = true
    }

    private companion object {
        const val EVERY_MS = 1000L
    }
}
