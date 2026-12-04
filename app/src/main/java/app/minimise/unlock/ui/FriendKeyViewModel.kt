package app.minimise.unlock.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.minimise.core.time.TimeSource
import app.minimise.core.time.durationBetween
import app.minimise.core.ui.ticker
import app.minimise.settings.domain.GuardResult
import app.minimise.settings.domain.RemoveFriendKey
import app.minimise.settings.domain.SetFriendKey
import app.minimise.settings.domain.SettingsGuard
import app.minimise.unlock.domain.FriendAuthenticatorRepository
import app.minimise.unlock.domain.FriendCodeRepository
import app.minimise.unlock.domain.Totp
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDateTime
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * A new pairing being set up. The [secret] lives only here until the friend's first code proves they
 * have it; then it's kept, and this goes.
 *
 * @property shared the key was copied or sent, so the copy left in a chat is worth deleting.
 */
data class FriendKeySetup(val secret: String, val uri: String, val wrongCode: Boolean = false, val shared: Boolean = false)

sealed interface FriendKeyResult {
    /**
     * Set up, and waiting its 24 hours as pending change [pendingId].
     *
     * @property canSkip a friend key is paired already, whose code can start the new one now.
     * @property shared the key was copied or sent.
     */
    data class Waiting(val pendingId: Long, val canSkip: Boolean, val shared: Boolean) : FriendKeyResult

    /** A lock period is on: nothing new that skips waits can be paired until it ends. */
    data class Locked(val until: LocalDateTime?) : FriendKeyResult
}

/**
 * @property paired an authenticator is paired and its codes work.
 * @property codesLeft one-time codes from before, still working until an authenticator is paired.
 * @property waitingId the pending change of a new pairing still waiting; [waitingFor] how long is left.
 */
data class FriendKeyUiState(
    val paired: Boolean = false,
    val codesLeft: Int = 0,
    val waitingId: Long? = null,
    val waitingFor: Duration? = null,
    val setup: FriendKeySetup? = null,
    val result: FriendKeyResult? = null,
    val confirmingRemoval: Boolean = false,
)

@HiltViewModel
class FriendKeyViewModel @Inject constructor(
    private val authenticators: FriendAuthenticatorRepository,
    private val codes: FriendCodeRepository,
    private val settingsGuard: SettingsGuard,
    private val timeSource: TimeSource,
) : ViewModel() {
    private val local = MutableStateFlow(FriendKeyUiState())

    val uiState: StateFlow<FriendKeyUiState> = combine(
        authenticators.paired,
        codes.unused,
        settingsGuard.pending,
        local,
        // Applies a pairing whose wait is over while the screen is open, as the other settings screens do.
        ticker(REFRESH).onEach { settingsGuard.applyDue() },
    ) { paired, codesLeft, pending, local, _ ->
        val waiting = pending.firstOrNull { it.change is SetFriendKey }
        local.copy(
            // Once its wait is over (or skipped on Apply now), the overview says it's set up.
            result = local.result.takeUnless { it is FriendKeyResult.Waiting && pending.none { p -> p.id == it.pendingId } },
            paired = paired,
            codesLeft = if (paired) 0 else codesLeft,
            waitingId = waiting?.id,
            waitingFor = waiting?.let { durationBetween(timeSource.now(), it.applyAt) },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FriendKeyUiState())

    /** Makes a new secret to show as a QR code and a setup key. [account] is the name it gets in the authenticator. */
    fun onSetUp(account: String) {
        val secret = Totp.newSecret()
        local.update { it.copy(setup = FriendKeySetup(secret, Totp.setupUri(secret, account)), result = null) }
    }

    fun onShared() {
        local.update { state -> state.copy(setup = state.setup?.copy(shared = true)) }
    }

    /**
     * The friend reads back the code their app shows now. A match proves the key reached them intact;
     * then it's kept, and waits 24 hours like any new way past a wait.
     */
    fun onConfirm(code: String) {
        val setup = local.value.setup ?: return
        viewModelScope.launch {
            if (Totp.matchingStep(setup.secret, code, timeSource.now(), lastUsed = null) == null) {
                local.update { it.copy(setup = setup.copy(wrongCode = true)) }
                return@launch
            }
            // Checked first, so a pairing already waiting from before the lock isn't thrown away.
            settingsGuard.lockedUntil()?.let { until ->
                local.update { it.copy(setup = null, result = FriendKeyResult.Locked(until.atZone(timeSource.zone()).toLocalDateTime())) }
                return@launch
            }
            val canSkip = authenticators.active() != null || codes.unusedCount() > 0
            val id = authenticators.addWaiting(setup.secret)
            val result = when (val outcome = settingsGuard.request(SetFriendKey(id))) {
                is GuardResult.Refused -> FriendKeyResult.Locked(outcome.until?.atZone(timeSource.zone())?.toLocalDateTime())
                else -> settingsGuard.pending.first().firstOrNull { it.change == SetFriendKey(id) }
                    ?.let { FriendKeyResult.Waiting(it.id, canSkip, setup.shared) }
            }
            local.update { it.copy(setup = null, result = result) }
        }
    }

    fun onCancelSetup() {
        local.update { it.copy(setup = null) }
    }

    fun onDone() {
        local.update { it.copy(result = null) }
    }

    fun onRemove() {
        local.update { it.copy(confirmingRemoval = true) }
    }

    /** Taking the friend key away only tightens, so it happens at once, even during a lock. */
    fun onRemoveConfirmed() {
        local.update { it.copy(confirmingRemoval = false) }
        viewModelScope.launch { settingsGuard.request(RemoveFriendKey) }
    }

    fun onRemoveDismissed() {
        local.update { it.copy(confirmingRemoval = false) }
    }

    /** The secret goes with the screen: leaving it means starting again. */
    override fun onCleared() {
        local.update { it.copy(setup = null) }
    }

    private companion object {
        val REFRESH = 15.seconds
    }
}
