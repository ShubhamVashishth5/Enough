package app.minimise.unlock.data

import app.minimise.core.db.FriendAuthenticatorDao
import app.minimise.core.db.FriendAuthenticatorEntity
import app.minimise.core.time.TimeSource
import app.minimise.unlock.domain.FriendAuthenticator
import app.minimise.unlock.domain.FriendAuthenticatorRepository
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

class RoomFriendAuthenticatorRepository @Inject constructor(
    private val dao: FriendAuthenticatorDao,
    private val timeSource: TimeSource,
) : FriendAuthenticatorRepository {
    override val paired: Flow<Boolean> = dao.observePaired()

    override suspend fun active(): FriendAuthenticator? = dao.active()?.toDomain()

    override suspend fun get(id: Long): FriendAuthenticator? = dao.get(id)?.toDomain()

    override suspend fun addWaiting(secret: String): Long =
        dao.replaceWaiting(FriendAuthenticatorEntity(secret = secret, createdAt = timeSource.now(), active = false))

    override suspend fun activate(id: Long) = dao.activate(id)

    override suspend fun deleteAll() = dao.deleteAll()

    override suspend fun markUsed(id: Long, step: Long): Boolean = dao.markUsed(id, step) > 0

    override suspend fun setWrongTries(id: Long, tries: Int, at: Instant?) = dao.setWrongTries(id, tries, at)

    private fun FriendAuthenticatorEntity.toDomain() = FriendAuthenticator(
        id = id,
        secret = secret,
        active = active,
        lastUsedStep = lastUsedStep,
        wrongTries = wrongTries,
        lastWrongAt = lastWrongAt,
    )
}
