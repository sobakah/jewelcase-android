package io.github.sobakah.jewelcase.mobile.nas

/**
 * What Settings → NAS offers for the pull's [NasPull.State]: what a tap on *Pull From the NAS*
 * does, and whether *Check Again* is there. Once a check has found something, the tap pulls;
 * *Check Again* is the way to look at the NAS anew first (it may have changed since).
 */
object PullRow {
    enum class Tap { CHECK, START, STOP, NOTHING }

    fun tap(state: NasPull.State): Tap = when (state) {
        NasPull.State.Checking -> Tap.NOTHING
        is NasPull.State.Pulling -> Tap.STOP
        is NasPull.State.Ready -> if (hasWork(state.plan)) Tap.START else Tap.CHECK
        else -> Tap.CHECK
    }

    /** Only where a tap would pull: everywhere else the tap itself checks. */
    fun offersCheckAgain(state: NasPull.State): Boolean = tap(state) == Tap.START

    private fun hasWork(plan: PullPlan) = plan.download.isNotEmpty() || plan.adopt.isNotEmpty()
}
