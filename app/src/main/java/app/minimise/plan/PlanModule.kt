package app.minimise.plan

import app.minimise.plan.data.RoomPlanRepository
import app.minimise.plan.domain.PlanRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class PlanModule {
    @Binds
    abstract fun planRepository(impl: RoomPlanRepository): PlanRepository
}
