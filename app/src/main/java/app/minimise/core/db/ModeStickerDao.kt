package app.minimise.core.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ModeStickerDao {
    @Query("SELECT * FROM mode_stickers ORDER BY id")
    fun observeAll(): Flow<List<ModeStickerEntity>>

    @Query("SELECT * FROM mode_stickers ORDER BY id")
    suspend fun all(): List<ModeStickerEntity>

    @Query("SELECT * FROM mode_stickers WHERE tagHash = :tagHash")
    suspend fun byHash(tagHash: String): ModeStickerEntity?

    /** Replaces the row with the same tag hash, if there is one. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(sticker: ModeStickerEntity): Long

    @Query("DELETE FROM mode_stickers WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM mode_stickers WHERE modeId = :modeId")
    suspend fun deleteForMode(modeId: Long)

    @Query("DELETE FROM mode_stickers")
    suspend fun deleteAll()

    @Transaction
    suspend fun replaceAll(stickers: List<ModeStickerEntity>) {
        deleteAll()
        stickers.forEach { insert(it) }
    }
}
