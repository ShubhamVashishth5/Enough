package app.minimise.testing

import app.minimise.apps.domain.AppEntry
import app.minimise.apps.domain.AppKind
import app.minimise.apps.domain.AppRepository
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlin.time.Duration.Companion.seconds

/** Every entry is a stored row; [uninstalledAt] notes the ones found uninstalled. */
class FakeAppRepository(initial: List<AppEntry> = emptyList()) : AppRepository {
    val state = MutableStateFlow(initial)
    val uninstalledAt = mutableMapOf<String, Instant>()

    override val apps: Flow<List<AppEntry>> = state

    override val webTargets: Flow<List<AppEntry>> = state.map { list -> list.filter { it.packageName.startsWith("web:") } }

    override val kinds: Flow<Map<String, AppKind>> = state.map { list -> list.associate { it.packageName to it.kind } }

    override suspend fun entry(packageName: String): AppEntry? = state.value.firstOrNull { it.packageName == packageName }

    override suspend fun kindOf(packageName: String): AppKind = entry(packageName)?.kind ?: AppKind.TOOL

    override suspend fun setKind(packageName: String, kind: AppKind) {
        state.value = state.value.map { if (it.packageName == packageName) it.copy(kind = kind) else it }
    }

    override suspend fun openLimitOf(packageName: String): Int? = entry(packageName)?.openLimit

    override suspend fun openLimits(): Map<String, Int> =
        state.value.mapNotNull { app -> app.openLimit?.let { app.packageName to it } }.toMap()

    override suspend fun setOpenLimit(packageName: String, limit: Int?) {
        state.value = state.value.map { if (it.packageName == packageName) it.copy(openLimit = limit) else it }
    }

    override suspend fun breatheWaitOf(packageName: String): Int? = entry(packageName)?.breatheWait?.inWholeSeconds?.toInt()

    override suspend fun breatheWaits(): Map<String, Int> =
        state.value.mapNotNull { app -> app.breatheWait?.let { app.packageName to it.inWholeSeconds.toInt() } }.toMap()

    override suspend fun setBreatheWait(packageName: String, seconds: Int?) {
        state.value = state.value.map { if (it.packageName == packageName) it.copy(breatheWait = seconds?.seconds) else it }
    }

    override suspend fun vaultWaitOf(packageName: String): Int? = entry(packageName)?.vaultWait?.inWholeSeconds?.toInt()

    override suspend fun vaultWaits(): Map<String, Int> =
        state.value.mapNotNull { app -> app.vaultWait?.let { app.packageName to it.inWholeSeconds.toInt() } }.toMap()

    override suspend fun setVaultWait(packageName: String, seconds: Int?) {
        state.value = state.value.map { if (it.packageName == packageName) it.copy(vaultWait = seconds?.seconds) else it }
    }

    override suspend fun remembered(): Map<String, Instant?> =
        state.value.filterNot { it.packageName.startsWith("web:") }.associate { it.packageName to uninstalledAt[it.packageName] }

    override suspend fun setUninstalledAt(packageName: String, at: Instant?) {
        if (at == null) uninstalledAt.remove(packageName) else uninstalledAt[packageName] = at
    }

    override suspend fun forget(packageName: String) {
        state.value = state.value.filterNot { it.packageName == packageName }
        uninstalledAt.remove(packageName)
    }

    override suspend fun setHomeSlot(packageName: String, slot: Int) {
        state.value = state.value.map {
            when {
                it.packageName == packageName -> it.copy(homeSlot = slot)
                it.homeSlot == slot -> it.copy(homeSlot = null)
                else -> it
            }
        }
    }

    override suspend fun clearHomeSlot(slot: Int) {
        state.value = state.value.map { if (it.homeSlot == slot) it.copy(homeSlot = null) else it }
    }
}

fun app(label: String, kind: AppKind = AppKind.TOOL) =
    AppEntry(packageName = "pkg.${label.lowercase()}", label = label, kind = kind, homeSlot = null)
