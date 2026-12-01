package app.minimise.modes.domain

import app.minimise.core.Defaults
import app.minimise.settings.domain.Direction
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WaitStepsTest {
    private fun secs(vararg s: Int) = s.map { it.seconds }

    @Test
    fun `every editor shows five steps, a shorter list repeating its last as the pause does`() {
        assertEquals(secs(60, 120, 300, 300, 300), WaitSteps.fill(secs(60, 120, 300)))
        assertEquals(secs(1, 2, 3, 4, 5), WaitSteps.fill(secs(1, 2, 3, 4, 5, 6)))
        assertEquals(Defaults.WAIT_STEPS, WaitSteps.fill(emptyList()))
        // Filling changes nothing the pause does, so saving it unedited is no change at all.
        assertNull(waitStepsChangeDirection(secs(60, 120, 300), WaitSteps.fill(secs(60, 120, 300))))
    }

    @Test
    fun `each step moves through the choices on its own, in any order`() {
        val steps = WaitSteps.fill(Defaults.WAIT_STEPS)
        assertEquals(secs(10, 20, 40, 60, 180), WaitSteps.step(steps, 4, longer = true))
        assertEquals(secs(5, 20, 40, 60, 120), WaitSteps.step(steps, 0, longer = false))
        // Nothing keeps them rising: the first can be the longest.
        val first = (1..6).fold(steps) { s, _ -> WaitSteps.step(s, 0, longer = true) }
        assertEquals(secs(90, 20, 40, 60, 120), first)
    }

    @Test
    fun `the ends stop, and a wait between choices goes to the next one`() {
        assertEquals(secs(5), WaitSteps.step(secs(5), 0, longer = false))
        assertEquals(listOf(10.minutes), WaitSteps.step(listOf(10.minutes), 0, longer = true))
        assertEquals(15.seconds, WaitSteps.longer(12.seconds))
        assertEquals(10.seconds, WaitSteps.shorter(12.seconds))
    }

    @Test
    fun `longer at every step tightens, shorter at any step waits`() {
        val base = Defaults.WAIT_STEPS
        assertEquals(Direction.TIGHTEN, waitStepsChangeDirection(base, secs(10, 20, 40, 60, 300)))
        assertEquals(Direction.LOOSEN, waitStepsChangeDirection(base, secs(5, 20, 40, 60, 120)))
        assertEquals(Direction.LOOSEN, waitStepsChangeDirection(base, secs(5, 20, 40, 60, 600)))
        assertNull(waitStepsChangeDirection(base, base))
    }
}
