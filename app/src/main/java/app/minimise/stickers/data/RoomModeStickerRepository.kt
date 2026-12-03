package app.minimise.stickers.data

import app.minimise.core.db.ModeStickerDao
import app.minimise.core.db.ModeStickerEntity
import app.minimise.modes.domain.ModeLength
import app.minimise.stickers.domain.ModeSticker
import app.minimise.stickers.domain.ModeStickerRepository
import java.time.LocalTime
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomModeStickerRepository @Inject constructor(
    private val dao: ModeStickerDao,
) : ModeStickerRepository {
    override val stickers: Flow<List<ModeSticker>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun all(): List<ModeSticker> = dao.all().map { it.toDomain() }

    override suspend fun byHash(tagHash: String): ModeSticker? = dao.byHash(tagHash)?.toDomain()

    override suspend fun save(sticker: ModeSticker) {
        // Pairing a sticker again keeps its row, so its id (and place in the list) stays.
        val id = sticker.id.takeIf { it != 0L } ?: dao.byHash(sticker.tagHash)?.id ?: 0L
        dao.insert(sticker.copy(id = id).toEntity())
    }

    override suspend fun delete(id: Long) = dao.delete(id)

    override suspend fun deleteForMode(modeId: Long) = dao.deleteForMode(modeId)

    override suspend fun replaceAll(stickers: List<ModeSticker>) = dao.replaceAll(stickers.map { it.copy(id = 0).toEntity() })

    private fun ModeStickerEntity.toDomain() = ModeSticker(id, label, tagHash, modeId, StickerLengths.decode(lengthKind, lengthValue))

    private fun ModeSticker.toEntity(): ModeStickerEntity {
        val (kind, value) = StickerLengths.encode(length)
        return ModeStickerEntity(id = id, label = label, tagHash = tagHash, modeId = modeId, lengthKind = kind, lengthValue = value)
    }
}

/** A [ModeLength] as a kind and a number, for the table and for backups. Never rename a kind. */
object StickerLengths {
    const val HOURS = "hours"
    const val TIME = "time"
    const val RESET = "reset"

    fun encode(length: ModeLength): Pair<String, Int> = when (length) {
        is ModeLength.ForHours -> HOURS to length.hours
        is ModeLength.UntilTime -> TIME to length.time.hour * 60 + length.time.minute
        ModeLength.UntilReset -> RESET to 0
    }

    /** Anything unreadable (only a damaged backup could hold it) lasts until the day resets. */
    fun decode(kind: String, value: Int): ModeLength = when (kind) {
        HOURS -> ModeLength.ForHours(value.coerceIn(1, 24))
        TIME -> value.mod(24 * 60).let { ModeLength.UntilTime(LocalTime.of(it / 60, it % 60)) }
        else -> ModeLength.UntilReset
    }
}
