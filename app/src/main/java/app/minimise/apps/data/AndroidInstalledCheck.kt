package app.minimise.apps.data

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.UserHandle
import app.minimise.apps.domain.InstalledCheck
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Asks LauncherApps about each profile. Unlike the list of launchable apps, this still finds a disabled
 * app, so switching an app off for a day doesn't count as uninstalling it.
 */
class AndroidInstalledCheck @Inject constructor(
    @ApplicationContext context: Context,
    private val privateSpace: AndroidPrivateSpace,
) : InstalledCheck {
    private val launcherApps: LauncherApps = context.getSystemService(LauncherApps::class.java)

    override suspend fun isInstalled(packageName: String): Boolean? = withContext(Dispatchers.IO) {
        val profiles = runCatching { launcherApps.profiles }.getOrNull() ?: return@withContext null
        var unsure = false
        for (user in profiles) {
            when (installedFor(packageName, user)) {
                true -> return@withContext true
                // A locked Private space or paused work profile may not answer for what it holds.
                false -> if (privateSpace.isQuiet(user)) unsure = true
                null -> unsure = true
            }
        }
        if (unsure) null else false
    }

    private fun installedFor(packageName: String, user: UserHandle): Boolean? = try {
        launcherApps.getApplicationInfo(packageName, 0, user) != null
    } catch (e: PackageManager.NameNotFoundException) {
        false
    } catch (e: RuntimeException) {
        Timber.w(e, "Could not ask whether %s is installed", packageName)
        null
    }
}
