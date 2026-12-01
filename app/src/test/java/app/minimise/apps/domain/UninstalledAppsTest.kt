package app.minimise.apps.domain

import app.minimise.core.prefs.Settings
import app.minimise.core.time.FakeTimeSource
import app.minimise.core.time.plus
import app.minimise.settings.domain.GuardResult
import app.minimise.settings.domain.LockPeriod
import app.minimise.settings.domain.LoosenDelay
import app.minimise.settings.domain.SetAppKind
import app.minimise.settings.domain.SettingsGuard
import app.minimise.testing.AppSettingsTargetForTest
import app.minimise.testing.FakeAppRepository
import app.minimise.testing.FakeEventLog
import app.minimise.testing.FakePendingChangeStore
import app.minimise.testing.FakeSettingsStore
import app.minimise.testing.app
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UninstalledAppsTest {
    private val clock = FakeTimeSource()
    private val events = FakeEventLog()
    private val game = app("Game", AppKind.VAULT).copy(openLimit = 3)
    private val notes = app("Notes")
    private val apps = FakeAppRepository(listOf(game, notes))
    private val pending = FakePendingChangeStore()

    /** What the phone says is installed; null in it means it can't tell. */
    private val installed = mutableMapOf<String, Boolean?>(game.packageName to true, notes.packageName to true)
    private val check = object : InstalledCheck {
        override suspend fun isInstalled(packageName: String): Boolean? =
            if (packageName in installed) installed[packageName] else false
    }
    private val lock = object : LockPeriod {
        var until: Instant? = null

        override suspend fun lockedUntil(): Instant? = until
    }
    private val delay = object : LoosenDelay {
        override suspend fun current(): Duration = 24.hours
    }
    private val guard = SettingsGuard(AppSettingsTargetForTest(apps), pending, clock, delay, events, lock)
    private val uninstalledApps = UninstalledApps(apps, check, guard, delay, clock)

    private suspend fun uninstall(packageName: String) {
        installed.remove(packageName)
        uninstalledApps.check(packageName)
    }

    private suspend fun install(packageName: String) {
        installed[packageName] = true
        uninstalledApps.check(packageName)
    }

    @Test
    fun `an app reinstalled within 24 hours keeps the vault`() = runTest {
        uninstall(game.packageName)
        assertEquals(clock.now, apps.uninstalledAt[game.packageName])

        clock.advance(23.hours)
        install(game.packageName)
        assertEquals(AppKind.VAULT, apps.kindOf(game.packageName))
        assertEquals(3, apps.openLimitOf(game.packageName))
        assertNull(apps.uninstalledAt[game.packageName])

        // Installed again, the clock has stopped for good.
        clock.advance(2.days)
        uninstalledApps.sweep()
        assertEquals(AppKind.VAULT, apps.kindOf(game.packageName))
    }

    @Test
    fun `24 hours after an uninstall, everything chosen for the app is forgotten`() = runTest {
        apps.setKind(notes.packageName, AppKind.VAULT)
        assertTrue(guard.request(SetAppKind(game.packageName, AppKind.BREATHE)) is GuardResult.Scheduled)
        assertTrue(guard.request(SetAppKind(notes.packageName, AppKind.TOOL)) is GuardResult.Scheduled)
        uninstall(game.packageName)

        clock.advance(24.hours - 1.hours)
        uninstalledApps.sweep()
        assertEquals(AppKind.VAULT, apps.kindOf(game.packageName))

        clock.advance(1.hours)
        uninstalledApps.sweep()
        assertFalse(game.packageName in apps.remembered())
        assertEquals(AppKind.TOOL, apps.kindOf(game.packageName))
        assertNull(apps.openLimitOf(game.packageName))
        // Its waiting loosen goes too, so it can't land on a fresh install; other apps' changes stay.
        assertEquals(listOf(notes.packageName), pending.all().map { (it.change as SetAppKind).packageName })
        assertEquals(AppKind.VAULT, apps.kindOf(notes.packageName))
    }

    @Test
    fun `reinstalled after the 24 hours, an app starts fresh even before a sweep`() = runTest {
        uninstall(game.packageName)
        clock.advance(25.hours)
        install(game.packageName)
        assertEquals(AppKind.TOOL, apps.kindOf(game.packageName))
        assertNull(apps.openLimitOf(game.packageName))
    }

    @Test
    fun `a lock period keeps the app remembered until it ends`() = runTest {
        lock.until = clock.now + 3.days
        uninstall(game.packageName)
        clock.advance(2.days)
        uninstalledApps.sweep()
        assertEquals(AppKind.VAULT, apps.kindOf(game.packageName))

        // Still gone when the lock ends: forgotten at the next look.
        clock.advance(1.days)
        uninstalledApps.sweep()
        assertEquals(AppKind.TOOL, apps.kindOf(game.packageName))
    }

    @Test
    fun `reinstalled during a lock period, an app keeps everything`() = runTest {
        lock.until = clock.now + 7.days
        uninstall(game.packageName)
        clock.advance(2.days)
        install(game.packageName)
        assertEquals(AppKind.VAULT, apps.kindOf(game.packageName))
        assertNull(apps.uninstalledAt[game.packageName])

        clock.advance(7.days)
        uninstalledApps.sweep()
        assertEquals(AppKind.VAULT, apps.kindOf(game.packageName))
    }

    @Test
    fun `nothing starts while the phone can't tell whether the app is there`() = runTest {
        installed[game.packageName] = null
        uninstalledApps.sweep()
        assertNull(apps.uninstalledAt[game.packageName])

        clock.advance(2.days)
        uninstalledApps.sweep()
        assertEquals(AppKind.VAULT, apps.kindOf(game.packageName))
    }

    @Test
    fun `an auto-vaulted game comes back as a tool app once forgotten`() = runTest {
        val newGame = app("Arcade")
        apps.state.value = apps.state.value + newGame
        installed[newGame.packageName] = true
        val notices = mutableListOf<String>()
        val autoVault = AutoVault(apps, guard, FakeSettingsStore(Settings(onboardingDone = true)), events, clock, object : AutoVaultNotice {
            override fun show(appLabel: String) {
                notices += appLabel
            }
        })
        autoVault.onInstalled(newGame.packageName, "Arcade", AppCategory.GAME)
        assertEquals(AppKind.VAULT, apps.kindOf(newGame.packageName))

        uninstall(newGame.packageName)
        clock.advance(1.days)
        install(newGame.packageName)
        autoVault.onInstalled(newGame.packageName, "Arcade", AppCategory.GAME)
        assertEquals(AppKind.TOOL, apps.kindOf(newGame.packageName))
        assertEquals(listOf("Arcade"), notices)
    }
}
