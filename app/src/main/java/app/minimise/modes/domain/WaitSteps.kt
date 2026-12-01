package app.minimise.modes.domain

import app.minimise.core.Defaults
import kotlin.time.Duration

/** The Vault pause as it's edited: always [COUNT] steps, each one of [Defaults.VAULT_WAITS]. */
object WaitSteps {
    const val COUNT = 5

    /**
     * [steps] as exactly [COUNT]. A shorter list repeats its last step, as the pause does, so nothing
     * changes; a longer one (only a backup could hold one) keeps its first [COUNT].
     */
    fun fill(steps: List<Duration>): List<Duration> {
        val known = steps.ifEmpty { Defaults.WAIT_STEPS }
        return List(COUNT) { known.getOrElse(it) { known.last() } }
    }

    /** The next choice up from [wait], or null at the top. A wait between choices goes to the next one. */
    fun longer(wait: Duration, choices: List<Duration> = Defaults.VAULT_WAITS): Duration? = choices.firstOrNull { it > wait }

    /** The next choice down from [wait], or null at the bottom. */
    fun shorter(wait: Duration, choices: List<Duration> = Defaults.VAULT_WAITS): Duration? = choices.lastOrNull { it < wait }

    /** [steps] with the one at [index] moved a choice up or down; unchanged at either end. */
    fun step(steps: List<Duration>, index: Int, longer: Boolean): List<Duration> {
        val next = (if (longer) longer(steps[index]) else shorter(steps[index])) ?: return steps
        return steps.toMutableList().also { it[index] = next }
    }
}
