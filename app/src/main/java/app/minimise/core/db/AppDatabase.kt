package app.minimise.core.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [EventEntity::class, AppEntity::class, PendingChangeEntity::class, GrantEntity::class, TaskEntity::class, SwapEntity::class, ScheduleEntity::class, KeyEntity::class, FocusSessionEntity::class, ModeEntity::class, BufferedNotificationEntity::class, NoteEntity::class, FriendCodeEntity::class, PlaceEntity::class, ModeStickerEntity::class, FriendAuthenticatorEntity::class, PlanEntity::class],
    version = 21,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
        AutoMigration(from = 11, to = 12),
        AutoMigration(from = 12, to = 13),
        AutoMigration(from = 13, to = 14),
        AutoMigration(from = 14, to = 15),
        AutoMigration(from = 15, to = 16),
        AutoMigration(from = 16, to = 17),
        AutoMigration(from = 17, to = 18),
        AutoMigration(from = 18, to = 19),
        AutoMigration(from = 19, to = 20),
        AutoMigration(from = 20, to = 21),
    ],
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun eventDao(): EventDao

    abstract fun appDao(): AppDao

    abstract fun pendingChangeDao(): PendingChangeDao

    abstract fun grantDao(): GrantDao

    abstract fun taskDao(): TaskDao

    abstract fun swapDao(): SwapDao

    abstract fun scheduleDao(): ScheduleDao

    abstract fun keyDao(): KeyDao

    abstract fun focusSessionDao(): FocusSessionDao

    abstract fun modeDao(): ModeDao

    abstract fun bufferedNotificationDao(): BufferedNotificationDao

    abstract fun noteDao(): NoteDao

    abstract fun friendCodeDao(): FriendCodeDao

    abstract fun placeDao(): PlaceDao

    abstract fun modeStickerDao(): ModeStickerDao

    abstract fun friendAuthenticatorDao(): FriendAuthenticatorDao

    abstract fun planDao(): PlanDao

    companion object {
        const val NAME = "minimise.db"
    }
}
