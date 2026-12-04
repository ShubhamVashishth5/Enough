package app.minimise.settings.domain

import java.time.Instant

sealed interface GuardResult {
    /** Tightening (or no change at all): in effect already. */
    data object AppliedNow : GuardResult

    /** Loosening: waits until [applyAt]. */
    data class Scheduled(val applyAt: Instant) : GuardResult

    /** Not allowed: a lock period is on until [until], or (see [reason]) not this way. */
    data class Refused(val reason: String, val until: Instant? = null) : GuardResult

    companion object {
        /** [Refused.reason] during a lock period. */
        const val LOCKED = "locked"

        /** [Refused.reason] when the way offered can't skip this change's wait. */
        const val NOT_THIS_WAY = "not_this_way"
    }
}
