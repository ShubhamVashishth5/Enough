package app.minimise.apps.domain

import app.minimise.core.time.TimeSource
import app.minimise.core.time.plus
import app.minimise.settings.domain.LoosenDelay
import app.minimise.settings.domain.SettingsGuard
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Whether an app is installed anywhere on the phone. */
interface InstalledCheck {
    /**
     * True if [packageName] is installed in any profile, even disabled; false if it's in none; null when
     * that can't be told, as when a locked Private space might hold it.
     */
    suspend fun isInstalled(packageName: String): Boolean?
}

/**
 * What the user chose for an app (its kind, open limit and pause) outlives an uninstall for the loosen
 * delay, 24 hours, so uninstalling and reinstalling can't shake off the Vault. After that it's
 * forgotten, and installing the app again starts fresh. Forgetting loosens, so like any loosening it
 * waits while a lock period lasts.
 *
 * The time counts from when the app is first found missing, and only once the system can say it's gone
 * from every profile: when in doubt, the app is remembered.
 */
@Singleton
class UninstalledApps @Inject constructor(
    private val appRepository: AppRepository,
    private val installedCheck: InstalledCheck,
    private val settingsGuard: SettingsGuard,
    private val loosenDelay: LoosenDelay,
    private val timeSource: TimeSource,
) {
    private val mutex = Mutex()

    /** Looks at every remembered app. Call on start, and when a profile is locked, unlocked, paused or resumed. */
    suspend fun sweep() = mutex.withLock {
        appRepository.remembered().forEach { (packageName, since) -> checkLocked(packageName, since) }
    }

    /** Looks at one app. Call when it's installed or uninstalled, and on install before anything reads its kind. */
    suspend fun check(packageName: String) = mutex.withLock {
        val remembered = appRepository.remembered()
        if (packageName in remembered) checkLocked(packageName, remembered[packageName])
    }

    private suspend fun checkLocked(packageName: String, uninstalledAt: Instant?) {
        val installed = installedCheck.isInstalled(packageName) ?: return
        val now = timeSource.now()
        when {
            uninstalledAt == null -> if (!installed) appRepository.setUninstalledAt(packageName, now)
            // Still within the delay, or held by a lock period: an app that's back keeps everything.
            now < uninstalledAt + loosenDelay.current() || settingsGuard.lockedUntil() != null ->
                if (installed) appRepository.setUninstalledAt(packageName, null)
            // Gone long enough, whether it's still gone or was installed again since.
            else -> {
                settingsGuard.dropPendingFor(packageName)
                appRepository.forget(packageName)
            }
        }
    }
}
