package app.minimise.settings.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.minimise.R
import app.minimise.core.time.TimeSource
import app.minimise.keys.domain.NfcKeyMethod
import app.minimise.keys.domain.QrKeyMethod
import app.minimise.launcher.ui.Destination
import app.minimise.settings.domain.AddKey
import app.minimise.settings.domain.GuardResult
import app.minimise.settings.domain.SKIP_METHODS
import app.minimise.settings.domain.SetFriendKey
import app.minimise.settings.domain.SettingsGuard
import app.minimise.settings.domain.skippableBy
import app.minimise.unlock.domain.FriendCheck
import app.minimise.unlock.domain.FriendCodeMethod
import app.minimise.unlock.domain.TypingPenance
import app.minimise.unlock.domain.UnlockMethod
import app.minimise.unlock.domain.UnlockMethodId
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDateTime
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** @property usesLeft for the one-time friend codes from before, how many are left; null for an authenticator. */
data class SkipMethod(val method: UnlockMethodId, val usesLeft: Int?)

/** Which ways can skip a change's wait: any, or only a key of the same kind already paired. */
enum class SkipScope { ANY, PHYSICAL_KEY, FRIEND_KEY }

data class ApplyNowUiState(
    val methods: List<SkipMethod> = emptyList(),
    val scope: SkipScope = SkipScope.ANY,
    /** Null while choosing a method. */
    val method: UnlockMethodId? = null,
    val passage: String = "",
    val typed: String = "",
    /** The friend's codes are six digits from an authenticator, not the one-time codes from before. */
    val friendDigits: Boolean = false,
    /** The last code, tap or scan didn't match. */
    val failed: Boolean = false,
    /** After too many wrong friend codes, none is checked until then. */
    val friendPausedUntil: LocalDateTime? = null,
    /** Set when a lock period refused the change. */
    val lockedUntil: LocalDateTime? = null,
    val done: Boolean = false,
)

/**
 * Applies one pending loosen now, once the user passes a friend code, typing penance or a physical
 * key. Never available during a lock period. A new key is let in early only by one of its kind already
 * paired (see [skippableBy]).
 */
@HiltViewModel
class ApplyNowViewModel @Inject constructor(
    savedState: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val settingsGuard: SettingsGuard,
    private val methods: Map<UnlockMethodId, @JvmSuppressWildcards UnlockMethod>,
    private val friendCode: FriendCodeMethod,
    private val nfcKey: NfcKeyMethod,
    private val qrKey: QrKeyMethod,
    private val timeSource: TimeSource,
) : ViewModel() {
    private val pendingId = savedState.toRoute<Destination.ApplyNow>().pendingId
    private val _uiState = MutableStateFlow(ApplyNowUiState())
    val uiState: StateFlow<ApplyNowUiState> = _uiState.asStateFlow()
    private var applying = false

    init {
        viewModelScope.launch {
            val change = settingsGuard.pending.first().firstOrNull { it.id == pendingId }?.change
            val allowed = change?.skippableBy ?: SKIP_METHODS
            val offered = OFFERED.filter { it in allowed }.mapNotNull { id ->
                val method = methods[id] ?: return@mapNotNull null
                if (method.isAvailable()) SkipMethod(id, if (id == UnlockMethodId.FRIEND_CODE) method.usesLeft() else null) else null
            }
            val scope = when (change) {
                is AddKey -> SkipScope.PHYSICAL_KEY
                is SetFriendKey -> SkipScope.FRIEND_KEY
                else -> SkipScope.ANY
            }
            _uiState.update {
                it.copy(methods = offered, scope = scope, friendDigits = friendCode.usesAuthenticator(), lockedUntil = lockedUntil())
            }
        }
    }

    fun onMethodChosen(method: UnlockMethodId) {
        if (_uiState.value.methods.none { it.method == method }) return
        val passage = if (method == UnlockMethodId.TYPING) {
            TypingPenance.passage(context.resources.getStringArray(R.array.typing_words).toList())
        } else {
            ""
        }
        _uiState.update { it.copy(method = method, passage = passage, typed = "", failed = false, friendPausedUntil = null) }
    }

    fun onBack() {
        _uiState.update { it.copy(method = null, failed = false, friendPausedUntil = null) }
    }

    /** Only keystroke-sized edits are taken, so the passage can't be pasted in. */
    fun onTyped(text: String) {
        val state = _uiState.value
        if (state.method != UnlockMethodId.TYPING || !TypingPenance.accepts(state.typed, text)) return
        _uiState.update { it.copy(typed = text) }
        if (TypingPenance.isDone(state.passage, text)) apply(UnlockMethodId.TYPING)
    }

    fun onFriendCode(code: String) {
        if (_uiState.value.method != UnlockMethodId.FRIEND_CODE) return
        viewModelScope.launch {
            when (val result = friendCode.check(code)) {
                FriendCheck.Right -> apply(UnlockMethodId.FRIEND_CODE)
                FriendCheck.Wrong -> _uiState.update { it.copy(failed = true, friendPausedUntil = null) }
                is FriendCheck.TooMany -> _uiState.update {
                    it.copy(failed = false, friendPausedUntil = result.until.atZone(timeSource.zone()).toLocalDateTime())
                }
            }
        }
    }

    fun onNfcTag(tagId: ByteArray) {
        viewModelScope.launch { checked(UnlockMethodId.NFC_KEY, nfcKey.verify(tagId)) }
    }

    fun onQrScanned(text: String) {
        viewModelScope.launch { checked(UnlockMethodId.QR_KEY, qrKey.verify(text)) }
    }

    private fun checked(method: UnlockMethodId, matched: Boolean) {
        if (_uiState.value.method != method) return
        if (matched) apply(method) else _uiState.update { it.copy(failed = true) }
    }

    private fun apply(method: UnlockMethodId) {
        if (applying) return
        applying = true
        viewModelScope.launch {
            when (val result = settingsGuard.applyNow(pendingId, method)) {
                is GuardResult.Refused -> if (result.reason == GuardResult.LOCKED) {
                    _uiState.update { it.copy(lockedUntil = result.until?.atZone(timeSource.zone())?.toLocalDateTime()) }
                } else {
                    _uiState.update { it.copy(failed = true) }
                }
                else -> _uiState.update { it.copy(done = true) }
            }
            applying = false
        }
    }

    private suspend fun lockedUntil(): LocalDateTime? = settingsGuard.lockedUntil()?.atZone(timeSource.zone())?.toLocalDateTime()

    private companion object {
        /** In the order they're offered. */
        val OFFERED = listOf(UnlockMethodId.FRIEND_CODE, UnlockMethodId.NFC_KEY, UnlockMethodId.QR_KEY, UnlockMethodId.TYPING)
    }
}
