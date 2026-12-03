package app.minimise.stickers.domain

import app.minimise.modes.domain.ModeLength
import kotlinx.coroutines.flow.Flow

/**
 * An NFC sticker that turns a mode on for [length] when tapped: one on the desk for Work, one by the bed for
 * Sleep. Only the SHA-256 of the sticker's ID is kept, as for the physical key, so the record copied onto
 * another sticker does nothing.
 */
data class ModeSticker(
    val id: Long,
    val label: String,
    val tagHash: String,
    val modeId: Long,
    val length: ModeLength,
)

/**
 * Pairing and removing stickers isn't a guarded setting: a sticker only does what picking the mode by hand
 * does, and the power to end a mode early comes from the physical key, which is guarded already.
 */
interface ModeStickerRepository {
    val stickers: Flow<List<ModeSticker>>

    suspend fun all(): List<ModeSticker>

    suspend fun byHash(tagHash: String): ModeSticker?

    /** Adds one (id 0), or replaces the one with the same tag hash, so pairing a sticker again re-points it. */
    suspend fun save(sticker: ModeSticker)

    suspend fun delete(id: Long)

    /** A removed mode takes its stickers with it. */
    suspend fun deleteForMode(modeId: Long)

    /** Every sticker at once, from a backup. */
    suspend fun replaceAll(stickers: List<ModeSticker>)
}
