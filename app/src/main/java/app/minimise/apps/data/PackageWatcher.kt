package app.minimise.apps.data

import android.content.Context
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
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
 * Watches installs and uninstalls for as long as the app runs, for [UninstalledApps]: an uninstall
 * starts the 24 hours after which what was chosen for the app is forgotten, and an install within them
 * stops the clock. A new app starts as a Tool app; nothing goes into the Vault on its own.
 */
@Singleton
class PackageWatcher @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    private val privateSpace: PrivateSpace,
    private val uninstalledApps: Provider<UninstalledApps>,
) {
    private var started = false

    fun start() {
        if (started) return
        started = true
        context.getSystemService(LauncherApps::class.java).registerCallback(
            object : LauncherApps.Callback() {
                override fun onPackageAdded(packageName: String, user: UserHandle) = recheck(packageName)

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
        scope.launch {
            runCatching { uninstalledApps.get().check(packageName) }
                .onFailure { Timber.e(it, "Checking %s after an install or uninstall failed", packageName) }
        }
    }
}
