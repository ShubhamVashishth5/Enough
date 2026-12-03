package app.minimise.core.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A paired mode sticker. Only the SHA-256 of its ID is kept. [lengthKind] is "hours" ([lengthValue] hours),
 * "time" ([lengthValue] minutes after midnight) or "reset" (until the day resets).
 */
@Entity(tableName = "mode_stickers", indices = [Index(value = ["tagHash"], unique = true)])
data class ModeStickerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val tagHash: String,
    val modeId: Long,
    val lengthKind: String,
    val lengthValue: Int,
)
