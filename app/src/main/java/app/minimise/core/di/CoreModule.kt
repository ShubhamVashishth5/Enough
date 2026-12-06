package app.minimise.core.di

import android.content.Context
import androidx.room.Room
import app.minimise.apps.data.RoomAppRepository
import app.minimise.apps.domain.AppRepository
import app.minimise.core.db.AppDao
import app.minimise.core.db.AppDatabase
import app.minimise.core.db.BufferedNotificationDao
import app.minimise.core.db.EventDao
import app.minimise.core.db.FocusSessionDao
import app.minimise.core.db.FriendAuthenticatorDao
import app.minimise.core.db.FriendCodeDao
import app.minimise.core.db.GrantDao
import app.minimise.core.db.KeyDao
import app.minimise.core.db.ModeDao
import app.minimise.core.db.ModeStickerDao
import app.minimise.core.db.NoteDao
import app.minimise.core.db.PendingChangeDao
import app.minimise.core.db.PlaceDao
import app.minimise.core.db.PlanDao
import app.minimise.core.db.ScheduleDao
import app.minimise.core.db.SwapDao
import app.minimise.core.db.TaskDao
import app.minimise.core.prefs.DataStoreSettingsStore
import app.minimise.core.prefs.SettingsStore
import app.minimise.core.time.DayStartSource
import app.minimise.core.time.SettingsDayStart
import app.minimise.core.time.TamperAwareTimeSource
import app.minimise.core.time.TimeSource
import app.minimise.usage.data.RoomEventLog
import app.minimise.usage.domain.EventLog
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@Module
@InstallIn(SingletonComponent::class)
abstract class CoreBindings {
    @Binds
    abstract fun timeSource(impl: TamperAwareTimeSource): TimeSource

    @Binds
    abstract fun settingsStore(impl: DataStoreSettingsStore): SettingsStore

    @Binds
    abstract fun dayStart(impl: SettingsDayStart): DayStartSource

    @Binds
    abstract fun eventLog(impl: RoomEventLog): EventLog

    @Binds
    abstract fun appRepository(impl: RoomAppRepository): AppRepository
}

@Module
@InstallIn(SingletonComponent::class)
object CoreProviders {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME).build()

    @Provides
    fun eventDao(db: AppDatabase): EventDao = db.eventDao()

    @Provides
    fun appDao(db: AppDatabase): AppDao = db.appDao()

    @Provides
    fun pendingChangeDao(db: AppDatabase): PendingChangeDao = db.pendingChangeDao()

    @Provides
    fun grantDao(db: AppDatabase): GrantDao = db.grantDao()

    @Provides
    fun taskDao(db: AppDatabase): TaskDao = db.taskDao()

    @Provides
    fun swapDao(db: AppDatabase): SwapDao = db.swapDao()

    @Provides
    fun scheduleDao(db: AppDatabase): ScheduleDao = db.scheduleDao()

    @Provides
    fun keyDao(db: AppDatabase): KeyDao = db.keyDao()

    @Provides
    fun focusSessionDao(db: AppDatabase): FocusSessionDao = db.focusSessionDao()

    @Provides
    fun modeDao(db: AppDatabase): ModeDao = db.modeDao()

    @Provides
    fun bufferedNotificationDao(db: AppDatabase): BufferedNotificationDao = db.bufferedNotificationDao()

    @Provides
    fun noteDao(db: AppDatabase): NoteDao = db.noteDao()

    @Provides
    fun friendCodeDao(db: AppDatabase): FriendCodeDao = db.friendCodeDao()

    @Provides
    fun friendAuthenticatorDao(db: AppDatabase): FriendAuthenticatorDao = db.friendAuthenticatorDao()

    @Provides
    fun planDao(db: AppDatabase): PlanDao = db.planDao()

    @Provides
    fun placeDao(db: AppDatabase): PlaceDao = db.placeDao()

    @Provides
    fun modeStickerDao(db: AppDatabase): ModeStickerDao = db.modeStickerDao()

    @Provides
    @Singleton
    @ApplicationScope
    fun applicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}
