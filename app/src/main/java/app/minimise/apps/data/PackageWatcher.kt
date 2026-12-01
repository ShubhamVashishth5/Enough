package app.minimise.apps.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import app.minimise.apps.domain.AppCategory
import app.minimise.apps.domain.AutoVault
import app.minimise.apps.domain.PrivateSpace
import app.minimise.apps.domain.UninstalledApps
import app.minimise.core.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Watches installs and uninstalls for as long as the app runs. An uninstall starts the 24 hours after
 * which [UninstalledApps] forgets what was chosen for the app; an install is checked against those
 * first, then handed to [AutoVault].
 */
@Singleton
class PackageWatcher @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    private val privateSpace: PrivateSpace,
    private val uninstalledApps: Provider<UninstalledApps>,
    private val autoVault: Provider<AutoVault>,
) {
    private var started = false

    fun start() {
        if (started) return
        started = true
        context.getSystemService(LauncherApps::class.java).registerCallback(
            object : LauncherApps.Callback() {
                override fun onPackageAdded(packageName: String, user: UserHandle) = onAdded(packageName)

                override fun onPackageRemoved(packageName: String, user: UserHandle) = recheck(packageName)

                override fun onPackageChanged(packageName: String, user: UserHandle) = Unit

                override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
                    packageNames.forEach(::recheck)

                override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = Unit
            },
            Handler(Looper.getMainLooper()),
        )
        // Catches up on whatever happened while the app wasn't running, and looks again whenever a
        // locked Private space or paused work profile can answer for its apps.
        scope.launch {
            privateSpace.changes.onStart { emit(Unit) }.collect {
                runCatching { uninstalledApps.get().sweep() }.onFailure { Timber.e(it, "Checking uninstalled apps failed") }
            }
        }
    }

    private fun recheck(packageName: String) {
        scope.launch { checkNow(packageName) }
    }

    private suspend fun checkNow(packageName: String) {
        runCatching { uninstalledApps.get().check(packageName) }
            .onFailure { Timber.e(it, "Checking %s after an install or uninstall failed", packageName) }
    }

    private fun onAdded(packageName: String) {
        val info = runCatching { context.packageManager.getApplicationInfo(packageName, 0) }.getOrNull()
        scope.launch {
            // Forgets an app gone long enough before Auto-Vault reads its kind.
            checkNow(packageName)
            if (info == null) return@launch
            val label = info.loadLabel(context.packageManager).toString()
            runCatching { autoVault.get().onInstalled(packageName, label, categoryOf(info)) }
                .onFailure { Timber.e(it, "Auto-Vault failed for %s", packageName) }
        }
    }

    @Suppress("DEPRECATION")
    private fun categoryOf(info: ApplicationInfo): AppCategory = when {
        info.category == ApplicationInfo.CATEGORY_GAME || info.flags and ApplicationInfo.FLAG_IS_GAME != 0 -> AppCategory.GAME
        info.category == ApplicationInfo.CATEGORY_SOCIAL -> AppCategory.SOCIAL
        info.category == ApplicationInfo.CATEGORY_VIDEO -> AppCategory.VIDEO
        info.category == ApplicationInfo.CATEGORY_NEWS -> AppCategory.NEWS
        else -> AppCategory.OTHER
    }
}
