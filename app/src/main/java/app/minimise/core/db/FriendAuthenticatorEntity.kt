package app.minimise.core.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * A friend's authenticator. [secret] is the setup key itself (an authenticator needs the same one), so
 * it never leaves this table: not in a backup, the event log or a pending change. At most one row is
 * [active]; at most one more waits its 24 hours to take over.
 */
@Entity(tableName = "friend_authenticators")
data class FriendAuthenticatorEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val secret: String,
    val createdAt: Instant,
    val active: Boolean,
    val lastUsedStep: Long? = null,
    @ColumnInfo(defaultValue = "0") val wrongTries: Int = 0,
    val lastWrongAt: Instant? = null,
)

@Dao
interface FriendAuthenticatorDao {
    @Query("SELECT EXISTS(SELECT 1 FROM friend_authenticators WHERE active = 1)")
    fun observePaired(): Flow<Boolean>

    @Query("SELECT * FROM friend_authenticators WHERE active = 1 LIMIT 1")
    suspend fun active(): FriendAuthenticatorEntity?

    @Query("SELECT * FROM friend_authenticators WHERE id = :id")
    suspend fun get(id: Long): FriendAuthenticatorEntity?

    @Insert
    suspend fun insert(row: FriendAuthenticatorEntity): Long

    @Query("DELETE FROM friend_authenticators WHERE active = 0")
    suspend fun deleteWaiting()

    @Transaction
    suspend fun replaceWaiting(row: FriendAuthenticatorEntity): Long {
        deleteWaiting()
        return insert(row)
    }

    @Query("DELETE FROM friend_authenticators WHERE id != :id")
    suspend fun deleteAllBut(id: Long)

    @Query("UPDATE friend_authenticators SET active = 1, wrongTries = 0, lastWrongAt = NULL WHERE id = :id")
    suspend fun markActive(id: Long)

    @Transaction
    suspend fun activate(id: Long) {
        deleteAllBut(id)
        markActive(id)
    }

    @Query("DELETE FROM friend_authenticators")
    suspend fun deleteAll()

    /** Returns how many rows changed: 1 when [step] is later than any used before. */
    @Query(
        "UPDATE friend_authenticators SET lastUsedStep = :step " +
            "WHERE id = :id AND active = 1 AND (lastUsedStep IS NULL OR lastUsedStep < :step)",
    )
    suspend fun markUsed(id: Long, step: Long): Int

    @Query("UPDATE friend_authenticators SET wrongTries = :tries, lastWrongAt = :at WHERE id = :id")
    suspend fun setWrongTries(id: Long, tries: Int, at: Instant?)
}
