package app.minimise.core.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * An icon button that steps once a tap, and over and over while held, as a clock's buttons do.
 *
 * The repeating lives in the touch itself: it starts once the finger has been down a moment and stops
 * when it lifts, slides off, or the touch is taken away, so nothing can leave it running. A tap, and
 * TalkBack's double tap, step through the button's own click; the click a hold's release gives is
 * skipped, as the hold has stepped already.
 */
@Composable
fun RepeatingIconButton(onStep: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val step by rememberUpdatedState(onStep)
    val hold = remember { Hold() }
    IconButton(
        onClick = { if (!hold.stepping) step() },
        modifier = modifier.pointerInput(Unit) {
            coroutineScope {
                awaitEachGesture {
                    // The button sees the touch first and takes it; this only watches.
                    awaitFirstDown(requireUnconsumed = false)
                    hold.stepping = false
                    val repeat = launch {
                        delay(HOLD_BEFORE_REPEAT_MS)
                        hold.stepping = true
                        while (true) {
                            step()
                            delay(REPEAT_EVERY_MS)
                        }
                    }
                    // The button has had its click by now, so the flag can go with the repeat.
                    waitForUpOrCancellation()
                    repeat.cancel()
                    hold.stepping = false
                }
            }
        },
    ) { content() }
}

/** Whether a hold is stepping; not state, as nothing is drawn from it. */
private class Hold {
    var stepping = false
}

private const val HOLD_BEFORE_REPEAT_MS = 400L
private const val REPEAT_EVERY_MS = 150L
