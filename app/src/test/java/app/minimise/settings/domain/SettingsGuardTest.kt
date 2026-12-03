package app.minimise.settings.domain

import app.minimise.apps.domain.AppKind
import app.minimise.core.time.FakeTimeSource
import app.minimise.core.time.plus
import app.minimise.testing.FakeEventLog
import app.minimise.testing.FakeLockPeriod
import app.minimise.testing.FakePendingChangeStore
import app.minimise.testing.FakeSettingsTarget
import app.minimise.usage.domain.EventType
import java.time.LocalTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsGuardTest {
    private val clock = FakeTimeSource()
    private val target = FakeSettingsTarget()
    private val store = FakePendingChangeStore()
    private val eventLog = FakeEventLog()
    private val delay = object : LoosenDelay {
        override suspend fun current(): Duration = 24.hours
    }
    private val guard = SettingsGuard(target, store, clock, delay, eventLog, FakeLockPeriod(target))

    @Test
    fun `moving a tool app into the vault applies at once`() = runTest {
        val result = guard.request(SetAppKind("insta", AppKind.VAULT))
        assertEquals(GuardResult.AppliedNow, result)
        assertEquals(AppKind.VAULT, target.kinds["insta"])
        assertTrue(store.all().isEmpty())
        assertEquals(EventType.SETTING_CHANGED, eventLog.events.value.single().type)
    }

    @Test
    fun `hiding a tool app is tightening`() = runTest {
        assertEquals(GuardResult.AppliedNow, guard.request(SetAppKind("game", AppKind.HIDDEN)))
        assertEquals(AppKind.HIDDEN, target.kinds["game"])
    }

    @Test
    fun `moving out of the vault waits 24 hours`() = runTest {
        target.kinds["insta"] = AppKind.VAULT
        val result = guard.request(SetAppKind("insta", AppKind.TOOL))
        assertEquals(GuardResult.Scheduled(clock.now + 24.hours), result)
        assertEquals(AppKind.VAULT, target.kinds["insta"])
        assertEquals(1, store.all().size)
        assertTrue(eventLog.events.value.isEmpty())
    }

    @Test
    fun `a longer vault pause applies at once, and a shorter step anywhere waits 24 hours`() = runTest {
        assertEquals(GuardResult.AppliedNow, guard.request(SetWaitSteps(listOf(20, 40, 60, 120, 300))))
        assertEquals(listOf(20, 40, 60, 120, 300).map { it.seconds }, target.waitSteps)

        val result = guard.request(SetWaitSteps(listOf(5, 60, 120, 180, 600)))
        assertEquals(GuardResult.Scheduled(clock.now + 24.hours), result)
        assertEquals(listOf(20, 40, 60, 120, 300).map { it.seconds }, target.waitSteps)
        clock.advance(24.hours)
        guard.applyDue()
        assertEquals(listOf(5, 60, 120, 180, 600).map { it.seconds }, target.waitSteps)
    }

    @Test
    fun `vault to hidden is loosening, hidden to vault is tightening`() = runTest {
        target.kinds["a"] = AppKind.VAULT
        target.kinds["b"] = AppKind.HIDDEN
        assertTrue(guard.request(SetAppKind("a", AppKind.HIDDEN)) is GuardResult.Scheduled)
        assertEquals(GuardResult.AppliedNow, guard.request(SetAppKind("b", AppKind.VAULT)))
    }

    @Test
    fun `a pending loosen applies once its time has come, not before`() = runTest {
        target.kinds["insta"] = AppKind.VAULT
        guard.request(SetAppKind("insta", AppKind.TOOL))

        clock.advance(24.hours - 1.minutes)
        guard.applyDue()
        assertEquals(AppKind.VAULT, target.kinds["insta"])

        clock.advance(1.minutes)
        guard.applyDue()
        assertEquals(AppKind.TOOL, target.kinds["insta"])
        assertTrue(store.all().isEmpty())
        assertEquals(1, eventLog.events.value.count { it.type == EventType.SETTING_CHANGED })
    }

    @Test
    fun `a pending loosen can be cancelled`() = runTest {
        target.kinds["insta"] = AppKind.VAULT
        guard.request(SetAppKind("insta", AppKind.TOOL))
        guard.cancel(store.all().single().id)

        clock.advance(48.hours)
        guard.applyDue()
        assertEquals(AppKind.VAULT, target.kinds["insta"])
    }

    @Test
    fun `choosing the current value again cancels the pending change`() = runTest {
        target.kinds["insta"] = AppKind.VAULT
        guard.request(SetAppKind("insta", AppKind.TOOL))
        assertEquals(GuardResult.AppliedNow, guard.request(SetAppKind("insta", AppKind.VAULT)))
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `asking again for a loosen restarts its wait`() = runTest {
        target.budgetMinutes = 45
        guard.request(SetBudget(60))
        clock.advance(23.hours)
        val again = guard.request(SetBudget(60))
        assertEquals(GuardResult.Scheduled(clock.now + 24.hours), again)
        assertEquals(1, store.all().size)
    }

    @Test
    fun `a lower budget applies at once and replaces a pending raise`() = runTest {
        target.budgetMinutes = 45
        assertTrue(guard.request(SetBudget(60)) is GuardResult.Scheduled)
        assertEquals(GuardResult.AppliedNow, guard.request(SetBudget(30)))
        assertEquals(30, target.budgetMinutes)
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `a higher budget waits`() = runTest {
        target.budgetMinutes = 45
        assertTrue(guard.request(SetBudget(50)) is GuardResult.Scheduled)
        assertEquals(45, target.budgetMinutes)
    }

    @Test
    fun `a later day start applies at once, an earlier one waits`() = runTest {
        target.dayStart = LocalTime.of(4, 0)
        assertEquals(GuardResult.AppliedNow, guard.request(SetDayStart.of(LocalTime.of(6, 0))))
        assertEquals(LocalTime.of(6, 0), target.dayStart)
        assertEquals(GuardResult.Scheduled(clock.now + 24.hours), guard.request(SetDayStart.of(LocalTime.MIDNIGHT)))
        assertEquals(LocalTime.of(6, 0), target.dayStart)
        assertEquals(null, dayStartChangeDirection(LocalTime.of(6, 0), LocalTime.of(6, 0)))
    }

    @Test
    fun `pending changes for different settings are independent`() = runTest {
        target.kinds["a"] = AppKind.VAULT
        target.kinds["b"] = AppKind.VAULT
        guard.request(SetAppKind("a", AppKind.TOOL))
        guard.request(SetAppKind("b", AppKind.TOOL))
        assertEquals(2, store.all().size)
    }

    @Test
    fun `direction helpers`() {
        assertEquals(Direction.TIGHTEN, kindChangeDirection(AppKind.TOOL, AppKind.VAULT))
        assertEquals(Direction.LOOSEN, kindChangeDirection(AppKind.VAULT, AppKind.TOOL))
        assertEquals(Direction.LOOSEN, kindChangeDirection(AppKind.HIDDEN, AppKind.TOOL))
        assertEquals(null, kindChangeDirection(AppKind.TOOL, AppKind.TOOL))
        assertEquals(Direction.TIGHTEN, kindChangeDirection(AppKind.TOOL, AppKind.BREATHE))
        assertEquals(Direction.TIGHTEN, kindChangeDirection(AppKind.HIDDEN, AppKind.BREATHE))
        assertEquals(Direction.TIGHTEN, kindChangeDirection(AppKind.BREATHE, AppKind.VAULT))
        assertEquals(Direction.LOOSEN, kindChangeDirection(AppKind.VAULT, AppKind.BREATHE))
        assertEquals(Direction.LOOSEN, kindChangeDirection(AppKind.BREATHE, AppKind.TOOL))
        assertEquals(Direction.LOOSEN, kindChangeDirection(AppKind.BREATHE, AppKind.HIDDEN))
        assertEquals(Direction.TIGHTEN, budgetChangeDirection(45, 30))
        assertEquals(Direction.LOOSEN, budgetChangeDirection(45, 46))
        assertEquals(null, budgetChangeDirection(45, 45))
    }

    @Test
    fun `a longer breathe pause is instant, a shorter one waits`() {
        assertEquals(Direction.TIGHTEN, breatheWaitChangeDirection(from = null, to = 30, usualSeconds = 10))
        assertEquals(Direction.LOOSEN, breatheWaitChangeDirection(from = null, to = 5, usualSeconds = 10))
        assertEquals(Direction.LOOSEN, breatheWaitChangeDirection(from = 30, to = null, usualSeconds = 10))
        assertEquals(Direction.TIGHTEN, breatheWaitChangeDirection(from = 5, to = null, usualSeconds = 10))
        // The usual pause written out as its own number changes nothing, so it just applies.
        assertEquals(Direction.TIGHTEN, breatheWaitChangeDirection(from = null, to = 10, usualSeconds = 10))
        assertEquals(null, breatheWaitChangeDirection(from = 30, to = 30, usualSeconds = 10))
    }

    @Test
    fun `a new or longer vault pause for one app is instant, a shorter one or none waits`() = runTest {
        assertEquals(GuardResult.AppliedNow, guard.request(SetVaultWait("insta", 60)))
        assertEquals(GuardResult.AppliedNow, guard.request(SetVaultWait("insta", 300)))
        assertEquals(300, target.vaultWaits["insta"])
        assertTrue(guard.request(SetVaultWait("insta", 30)) is GuardResult.Scheduled)
        assertTrue(guard.request(SetVaultWait("insta", null)) is GuardResult.Scheduled)
        assertEquals(300, target.vaultWaits["insta"])
        assertEquals(null, vaultWaitChangeDirection(from = 60, to = 60))
    }

    @Test
    fun `adding or lowering an open limit is instant, raising or removing one waits`() = runTest {
        assertEquals(GuardResult.AppliedNow, guard.request(SetOpenLimit("wa", 15)))
        assertEquals(GuardResult.AppliedNow, guard.request(SetOpenLimit("wa", 10)))
        assertTrue(guard.request(SetOpenLimit("wa", 20)) is GuardResult.Scheduled)
        assertTrue(guard.request(SetOpenLimit("wa", null)) is GuardResult.Scheduled)
        assertEquals(10, target.openLimits["wa"])
    }

    @Test
    fun `a place goes into the event log without its coordinates`() = runTest {
        guard.request(SavePlace(0, "Home", modeId = 3, radiusMeters = 200, latitude = 51.123456, longitude = -0.654321))
        val data = eventLog.events.value.single().data.orEmpty()
        assertTrue(data, "save_place" in data && "Home" in data)
        assertTrue(data, "51.12" !in data && "0.65" !in data)
    }

    @Test
    fun `a change from a sticker says so in its event`() = runTest {
        guard.request(SetManualMode(2, untilEpochMillis = 1_000L), source = "sticker")
        assertTrue(eventLog.events.value.single().data.orEmpty().contains(""""source":"sticker""""))
    }
}
