package app.minimise.stickers.ui

import android.nfc.Tag
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.minimise.BuildConfig
import app.minimise.keys.domain.KeyRepository
import app.minimise.keys.domain.KeySecrets
import app.minimise.keys.domain.KeyType
import app.minimise.modes.domain.Mode
import app.minimise.modes.domain.ModeLength
import app.minimise.modes.domain.ModeRepository
import app.minimise.stickers.ModeStickerActivity
import app.minimise.stickers.data.StickerWriter
import app.minimise.stickers.data.WriteResult
import app.minimise.stickers.domain.ModeSticker
import app.minimise.stickers.domain.ModeStickerRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.security.SecureRandom
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** @property isKey the same sticker is paired as the physical key, so a second tap ends its mode. */
data class StickerRow(val sticker: ModeSticker, val modeName: String?, val isKey: Boolean)

/**
 * A sticker being paired: what it turns on and for how long, then [holding] while waiting for the sticker.
 * [problem] is why the last write didn't work.
 */
data class StickerDraft(
    val label: String = "",
    val modeId: Long? = null,
    val length: ModeLength = ModeLength.ForHours(2),
    val holding: Boolean = false,
    val writing: Boolean = false,
    val problem: WriteResult? = null,
)

data class ModeStickersUiState(
    val rows: List<StickerRow> = emptyList(),
    val modes: List<Mode> = emptyList(),
    val draft: StickerDraft? = null,
    val confirmingRemoval: StickerRow? = null,
    /** The label of the sticker just paired. */
    val paired: String? = null,
    /** Debug builds: the ID of the last pretend sticker, to tap it from adb. */
    val debugTagHex: String? = null,
)

@HiltViewModel
class ModeStickersViewModel @Inject constructor(
    private val stickers: ModeStickerRepository,
    private val writer: StickerWriter,
    modeRepository: ModeRepository,
    keyRepository: KeyRepository,
) : ViewModel() {
    private val local = MutableStateFlow(Local())

    val uiState: StateFlow<ModeStickersUiState> = combine(
        stickers.stickers,
        modeRepository.modes,
        keyRepository.keys,
        local,
    ) { stickers, modes, keys, local ->
        val keyHashes = keys.filter { it.type == KeyType.NFC }.map { it.secretHash }.toSet()
        val rows = stickers.map { sticker ->
            StickerRow(sticker, modes.firstOrNull { it.id == sticker.modeId }?.name, isKey = sticker.tagHash in keyHashes)
        }
        ModeStickersUiState(
            rows = rows,
            modes = modes,
            draft = local.draft,
            confirmingRemoval = local.removing?.let { id -> rows.firstOrNull { it.sticker.id == id } },
            paired = local.paired,
            debugTagHex = local.debugTagHex,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ModeStickersUiState())

    fun onPair() = local.update { it.copy(draft = StickerDraft(modeId = uiState.value.modes.firstOrNull()?.id), paired = null) }

    fun onLabelChange(label: String) = updateDraft { it.copy(label = label.take(MAX_LABEL_LENGTH)) }

    fun onModeChange(modeId: Long) = updateDraft { it.copy(modeId = modeId) }

    fun onLengthChange(length: ModeLength) = updateDraft { it.copy(length = length) }

    /** On to holding the sticker to the phone. */
    fun onNext() = updateDraft { if (it.modeId == null) it else it.copy(holding = true, problem = null) }

    fun onDismiss() = local.update { it.copy(draft = null) }

    /** A sticker held to the phone while pairing: write the record, then keep the hash of its ID. */
    fun onTag(tag: Tag) {
        val draft = local.value.draft?.takeIf { it.holding && !it.writing } ?: return
        updateDraft { it.copy(writing = true, problem = null) }
        viewModelScope.launch {
            when (val result = writer.write(tag)) {
                WriteResult.WRITTEN -> pair(draft, tag.id)
                else -> updateDraft { it.copy(writing = false, problem = result) }
            }
        }
    }

    /** Debug builds only, for emulators without NFC: pairs a made-up sticker and shows its ID. */
    fun onDebugPretend() {
        if (!BuildConfig.DEBUG) return
        val draft = local.value.draft?.takeIf { it.holding } ?: return
        val id = ByteArray(7).also(SecureRandom()::nextBytes)
        viewModelScope.launch {
            pair(draft, id)
            local.update { it.copy(debugTagHex = ModeStickerActivity.bytesToHex(id)) }
        }
    }

    fun onRemove(row: StickerRow) = local.update { it.copy(removing = row.sticker.id) }

    fun onRemoveDismissed() = local.update { it.copy(removing = null) }

    fun onRemoveConfirmed() {
        val id = local.value.removing ?: return
        local.update { it.copy(removing = null) }
        viewModelScope.launch { stickers.delete(id) }
    }

    private suspend fun pair(draft: StickerDraft, tagId: ByteArray) {
        val modeId = draft.modeId ?: return
        val label = draft.label.trim().ifEmpty { uiState.value.modes.firstOrNull { it.id == modeId }?.name.orEmpty() }
        stickers.save(ModeSticker(id = 0, label = label, tagHash = KeySecrets.hashOf(tagId), modeId = modeId, length = draft.length))
        local.update { it.copy(draft = null, paired = label) }
    }

    private fun updateDraft(change: (StickerDraft) -> StickerDraft) = local.update { it.copy(draft = it.draft?.let(change)) }

    private data class Local(
        val draft: StickerDraft? = null,
        val removing: Long? = null,
        val paired: String? = null,
        val debugTagHex: String? = null,
    )

    private companion object {
        const val MAX_LABEL_LENGTH = 30
    }
}
