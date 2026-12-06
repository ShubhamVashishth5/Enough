package app.minimise.plan.ui

import app.minimise.core.time.TimeSource
import java.time.LocalDateTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** The local time at once, then at the start of every minute, so "now" moves on when the clock does. */
fun minuteTicks(timeSource: TimeSource): Flow<LocalDateTime> = flow {
    while (true) {
        val now = timeSource.now().atZone(timeSource.zone()).toLocalDateTime()
        emit(now)
        val intoMinute = now.second * 1_000L + now.nano / 1_000_000
        delay(60_000L - intoMinute + 50L)
    }
}
