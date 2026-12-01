package app.minimise.gate.rules

import app.minimise.apps.domain.AppKind
import app.minimise.core.Defaults
import app.minimise.gate.domain.Decision
import app.minimise.gate.domain.GateContext
import app.minimise.gate.domain.Rule
import app.minimise.modes.domain.ActiveModeProvider
import javax.inject.Inject
import kotlin.time.Duration

/**
 * Every Vault open pauses first, and the pause grows with each open already gone through today. An app
 * with a shortest pause of its own never waits less than that.
 */
class VaultPauseRule @Inject constructor(
    private val activeMode: ActiveModeProvider,
) : Rule {
    override val id: String = "vault_pause"

    override suspend fun evaluate(ctx: GateContext): Decision = evaluate(ctx, activeMode.values().waitSteps)

    companion object {
        fun evaluate(ctx: GateContext, steps: List<Duration>): Decision {
            if (ctx.app.kind != AppKind.VAULT) return Decision.Allow
            val step = waitFor(ctx.today.proceededOpens, steps)
            return Decision.Pause(ctx.app.vaultWait?.let { maxOf(it, step) } ?: step)
        }

        /** The last step repeats once the list runs out. */
        fun waitFor(proceededOpens: Int, steps: List<Duration> = Defaults.WAIT_STEPS): Duration =
            steps[proceededOpens.coerceIn(0, steps.lastIndex)]
    }
}
