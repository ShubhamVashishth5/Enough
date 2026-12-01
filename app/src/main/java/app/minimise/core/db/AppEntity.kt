package app.minimise.core.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import app.minimise.apps.domain.AppKind
import java.time.Instant

/**
 * What the user chose for a package. A row outlives an uninstall for the loosen delay (24 hours), so an
 * app reinstalled within it keeps its kind; after that UninstalledApps deletes it.
 */
@Entity(tableName = "apps")
data class AppEntity(
    @PrimaryKey val packageName: String,
    val kind: AppKind,
    val homeSlot: Int?,
    /** Most proceeded opens a day, or null for no limit. */
    val openLimit: Int? = null,
    /** A Breathe app's own pause in seconds, or null for the usual one. */
    val breatheWaitSeconds: Int? = null,
    /** A Vault app's shortest pause in seconds, whatever the day's step, or null for none. */
    val vaultWaitSeconds: Int? = null,
    /** When the app was first found uninstalled from every profile, or null while it's installed. */
    val uninstalledAt: Instant? = null,
)
