package app.minimise.unlock.domain

import app.minimise.core.Defaults
import app.minimise.core.time.TimeSource
import app.minimise.core.time.plus
import app.minimise.keys.domain.KeySecrets
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

/**
 * The one-time codes friends were given before the friend key became an authenticator. No new ones are
 * made: the ones left keep working until an authenticator is paired. Only their hashes are stored.
 */
interface FriendCodeRepository {
    val unused: Flow<Int>

    suspend fun unusedCount(): Int

    /** Throws away every earlier code. */
    suspend fun replaceAll(hashes: List<String>)

    /** Spends the code with [hash]. False when no unused code matches. */
    suspend fun spend(hash: String): Boolean
}

object FriendCodes {
    /** Spaces, dashes and case don't matter when the code is typed back. */
    fun normalise(input: String): String = input.uppercase().filter { it.isLetterOrDigit() }

    fun hashOf(code: String): String = KeySecrets.hashOf(normalise(code))
}

/**
 * A friend's authenticator: the [secret] (a base32 setup key) is in their authenticator app too.
 *
 * @property active false while a new pairing waits its 24 hours; only an active one's codes count.
 * @property lastUsedStep the 30-second step of the last code that worked, so no code works twice.
 * @property wrongTries wrong codes in a row, the last at [lastWrongAt].
 */
data class FriendAuthenticator(
    val id: Long,
    val secret: String,
    val active: Boolean,
    val lastUsedStep: Long? = null,
    val wrongTries: Int = 0,
    val lastWrongAt: Instant? = null,
)

/** The friend's authenticator. Its secret never goes in a backup or the event log. */
interface FriendAuthenticatorRepository {
    /** True while one is paired and working. */
    val paired: Flow<Boolean>

    /** The one whose codes count now. */
    suspend fun active(): FriendAuthenticator?

    suspend fun get(id: Long): FriendAuthenticator?

    /** Keeps a new one that doesn't work yet, in place of any other waiting. Returns its id. */
    suspend fun addWaiting(secret: String): Long

    /** Makes [id] the one that works; every other one goes. */
    suspend fun activate(id: Long)

    suspend fun deleteAll()

    /** Records [step] as spent. False when it, or a later one, was spent already. */
    suspend fun markUsed(id: Long, step: Long): Boolean

    suspend fun setWrongTries(id: Long, tries: Int, at: Instant?)
}

sealed interface FriendCheck {
    data object Right : FriendCheck

    data object Wrong : FriendCheck

    /** Too many wrong codes in a row: none is checked until [until]. */
    data class TooMany(val until: Instant) : FriendCheck
}

/**
 * A friend reads you the code their authenticator shows now. Each code works once, and after
 * [Defaults.FRIEND_KEY_WRONG_TRIES] wrong ones in a row no code is checked for
 * [Defaults.FRIEND_KEY_WRONG_PAUSE], so six digits can't be guessed. Until an authenticator is paired,
 * the one-time codes from before still work.
 */
class FriendCodeMethod @Inject constructor(
    private val authenticators: FriendAuthenticatorRepository,
    private val codes: FriendCodeRepository,
    private val timeSource: TimeSource,
) : UnlockMethod {
    override val id: UnlockMethodId = UnlockMethodId.FRIEND_CODE

    override suspend fun isAvailable(): Boolean = authenticators.active() != null || codes.unusedCount() > 0

    /** Null for an authenticator, which never runs out; otherwise the one-time codes left. */
    override suspend fun usesLeft(): Int? = if (authenticators.active() != null) null else codes.unusedCount()

    /** True when the codes come from an authenticator (six digits), not the one-time codes from before. */
    suspend fun usesAuthenticator(): Boolean = authenticators.active() != null

    /** Spends the code if it's good. */
    suspend fun check(input: String): FriendCheck {
        val authenticator = authenticators.active()
            ?: return if (FriendCodes.normalise(input).isNotEmpty() && codes.spend(FriendCodes.hashOf(input))) {
                FriendCheck.Right
            } else {
                FriendCheck.Wrong
            }
        val now = timeSource.now()
        authenticator.pausedUntil()?.takeIf { now.isBefore(it) }?.let { return FriendCheck.TooMany(it) }
        val step = Totp.matchingStep(authenticator.secret, input, now, authenticator.lastUsedStep)
        if (step != null && authenticators.markUsed(authenticator.id, step)) {
            if (authenticator.wrongTries > 0) authenticators.setWrongTries(authenticator.id, 0, null)
            return FriendCheck.Right
        }
        // A run of wrong codes counts only while each comes within the pause of the last.
        val inARun = authenticator.lastWrongAt?.let { now.isBefore(it + Defaults.FRIEND_KEY_WRONG_PAUSE) } == true
        val tries = if (inARun && authenticator.wrongTries < Defaults.FRIEND_KEY_WRONG_TRIES) authenticator.wrongTries + 1 else 1
        authenticators.setWrongTries(authenticator.id, tries, now)
        return if (tries >= Defaults.FRIEND_KEY_WRONG_TRIES) FriendCheck.TooMany(now + Defaults.FRIEND_KEY_WRONG_PAUSE) else FriendCheck.Wrong
    }

    /** True when the code is good; spends it. */
    suspend fun verify(input: String): Boolean = check(input) == FriendCheck.Right

    private fun FriendAuthenticator.pausedUntil(): Instant? =
        lastWrongAt?.takeIf { wrongTries >= Defaults.FRIEND_KEY_WRONG_TRIES }?.let { it + Defaults.FRIEND_KEY_WRONG_PAUSE }
}
