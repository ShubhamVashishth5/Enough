package app.minimise.plan.data

import app.minimise.core.db.PlanDao
import app.minimise.core.db.PlanEntity
import app.minimise.plan.domain.Plan
import app.minimise.plan.domain.PlanRepository
import java.time.LocalDateTime
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomPlanRepository @Inject constructor(
    private val dao: PlanDao,
) : PlanRepository {
    override fun observeOverlapping(from: LocalDateTime, until: LocalDateTime): Flow<List<Plan>> =
        dao.observeOverlapping(from, until).map { rows -> rows.map { it.toDomain() } }

    override suspend fun save(plan: Plan) {
        val entity = PlanEntity(id = plan.id, title = plan.title.trim(), startsAt = plan.start, endsAt = plan.end)
        if (plan.id == 0L) dao.insert(entity) else dao.update(entity)
    }

    override suspend fun delete(id: Long) = dao.delete(id)

    override suspend fun endingAfter(time: LocalDateTime): List<Plan> = dao.endingAfter(time).map { it.toDomain() }

    override suspend fun addMissing(plans: List<Plan>) =
        dao.addMissing(plans.map { PlanEntity(title = it.title.trim(), startsAt = it.start, endsAt = it.end) })

    private fun PlanEntity.toDomain() = Plan(id = id, title = title, start = startsAt, end = endsAt)
}
