package app.minimise.gate.rules

import app.minimise.apps.domain.AppKind
import app.minimise.gate.domain.Decision
import app.minimise.gate.domain.GateContext
import app.minimise.testing.app
import app.minimise.usage.domain.TodayUsage
import java.time.Instant
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Test

class VaultPauseRuleTest {
    private val instagram = app("Instagram", AppKind.VAULT)
    private val steps = listOf(10, 20, 40, 60, 120).map { it.seconds }

    private fun pause(opens: Int, minimum: Int? = null) = VaultPauseRule.evaluate(
        GateContext(app = instagram.copy(vaultWait = minimum?.seconds), today = TodayUsage(proceededOpens = opens), now = Instant.EPOCH),
        steps,
    )

    @Test
    fun `waits follow the steps and the last one repeats`() {
        val waits = (0..6).map { VaultPauseRule.waitFor(it) }
        assertEquals(listOf(10, 20, 40, 60, 120, 120, 120).map { it.seconds }, waits)
    }

    @Test
    fun `an app's own pause is the shortest it waits, and the steps can still go past it`() {
        assertEquals(Decision.Pause(1.minutes), pause(opens = 0, minimum = 60))
        assertEquals(Decision.Pause(1.minutes), pause(opens = 3, minimum = 60))
        assertEquals(Decision.Pause(2.minutes), pause(opens = 4, minimum = 60))
        assertEquals(Decision.Pause(10.seconds), pause(opens = 0))
    }

    @Test
    fun `only vault apps pause here, whatever their own pause says`() {
        val breathe = instagram.copy(kind = AppKind.BREATHE, vaultWait = 60.seconds)
        assertEquals(Decision.Allow, VaultPauseRule.evaluate(GateContext(app = breathe, today = TodayUsage(), now = Instant.EPOCH), steps))
    }
}
