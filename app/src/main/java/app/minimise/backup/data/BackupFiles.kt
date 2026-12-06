package app.minimise.backup.data

import android.content.Context
import android.net.Uri
import app.minimise.backup.domain.Backup
import app.minimise.backup.domain.BackupCodec
import app.minimise.backup.domain.BackupDiff
import app.minimise.backup.domain.BackupPlans
import app.minimise.core.prefs.Appearance
import app.minimise.core.prefs.HomeOptions
import app.minimise.core.prefs.enumByName
import app.minimise.launcher.domain.Shortcut
import app.minimise.launcher.domain.ShortcutIcon
import app.minimise.core.prefs.SettingsStore
import app.minimise.core.prefs.TemperatureChoice
import app.minimise.core.time.DayBoundary
import app.minimise.core.time.TimeSource
import app.minimise.display.domain.GrayscaleMode
import app.minimise.settings.domain.GuardResult
import app.minimise.settings.domain.SettingsGuard
import app.minimise.swaps.domain.Swap
import app.minimise.modes.domain.ModeRepository
import app.minimise.plan.domain.PlanRepository
import app.minimise.stickers.data.StickerLengths
import app.minimise.stickers.domain.ModeSticker
import app.minimise.stickers.domain.ModeStickerRepository
import app.minimise.swaps.domain.SwapRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Writes every setting to a file the user picked (ACTION_CREATE_DOCUMENT). */
class BackupExporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val reader: LocalSettingsReader,
) {
    /** False when the file couldn't be written. */
    suspend fun export(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val text = BackupCodec.encode(reader.read().settings)
            context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(text) } ?: return@runCatching false
            true
        }.onFailure { Timber.e(it, "Settings backup failed") }.getOrDefault(false)
    }
}

/**
 * Restores a backup file (ACTION_OPEN_DOCUMENT). Every rule setting that differs goes through
 * [SettingsGuard]: tighter applies now, looser waits 24 hours, and nothing loosens during a lock.
 * The few settings the app never guards (the Instead list, digest, grayscale, focus apps, the home
 * screen's options and icons, the app's look) are written as they are, as their own screens do. The
 * friend key isn't in a backup at all. Plans aren't rules: the ones still to come are added beside
 * this phone's, and none is taken away.
 */
class BackupImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val reader: LocalSettingsReader,
    private val settingsGuard: SettingsGuard,
    private val settingsStore: SettingsStore,
    private val swapRepository: SwapRepository,
    private val stickerRepository: ModeStickerRepository,
    private val modeRepository: ModeRepository,
    private val planRepository: PlanRepository,
    private val dayBoundary: DayBoundary,
    private val timeSource: TimeSource,
) {
    sealed interface Result {
        /** [waiting] looser changes wait 24 hours; [refused] were turned down because a lock period is on. */
        data class Restored(val applied: Int, val waiting: Int, val refused: Int) : Result

        data class TooNew(val version: Int) : Result

        data object Unreadable : Result
    }

    suspend fun import(uri: Uri): Result = withContext(Dispatchers.IO) {
        val text = runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }
            .onFailure { Timber.w(it, "Could not read the backup") }
            .getOrNull()
            ?: return@withContext Result.Unreadable
        when (val decoded = BackupCodec.decode(text)) {
            is BackupCodec.Decoded.Ok -> restore(decoded.backup)
            is BackupCodec.Decoded.TooNew -> Result.TooNew(decoded.version)
            BackupCodec.Decoded.Unreadable -> Result.Unreadable
        }
    }

    private suspend fun restore(incoming: Backup): Result.Restored {
        val local = reader.read()
        var applied = 0
        var waiting = 0
        var refused = 0
        BackupDiff.changes(incoming, local, nowMillis = timeSource.now().toEpochMilli()).forEach { change ->
            when (settingsGuard.request(change)) {
                GuardResult.AppliedNow -> applied++
                is GuardResult.Scheduled -> waiting++
                is GuardResult.Refused -> refused++
            }
        }
        restoreUnguarded(incoming, local.settings)
        incoming.plans?.let { planRepository.addMissing(BackupPlans.fromBackup(it, from = BackupPlans.from(dayBoundary, timeSource))) }
        return Result.Restored(applied, waiting, refused)
    }

    private suspend fun restoreUnguarded(incoming: Backup, here: Backup) {
        settingsStore.update { settings ->
            settings.copy(
                digestEnabled = incoming.digestEnabled,
                digestExempt = incoming.digestExempt.toSet(),
                grayscaleMode = GrayscaleMode.entries.firstOrNull { it.name == incoming.grayscaleMode } ?: settings.grayscaleMode,
                focusAllowlist = incoming.focusAllowlist?.toSet(),
                swapsSeeded = true,
                home = incoming.home?.let {
                    HomeOptions(
                        lockButton = it.lockButton,
                        swipeDownShade = it.swipeDownShade,
                        hideStatusBar = it.hideStatusBar,
                        battery = it.battery,
                        nextAlarm = it.nextAlarm,
                        music = it.music,
                        plan = it.plan,
                        weather = it.weather,
                        airQuality = it.airQuality,
                        temperatureUnit = TemperatureChoice.entries.firstOrNull { choice -> choice.name == it.temperatureUnit }
                            ?: settings.home.temperatureUnit,
                    )
                } ?: settings.home,
                shortcuts = incoming.shortcuts?.let { list ->
                    list.mapNotNull { item ->
                        ShortcutIcon.entries.firstOrNull { it.name == item.icon }?.let { Shortcut(it, item.packageName) }
                    }.take(Shortcut.MAX)
                } ?: settings.shortcuts,
                appearance = incoming.appearance?.let {
                    Appearance(
                        font = enumByName(it.font, settings.appearance.font),
                        textSize = enumByName(it.textSize, settings.appearance.textSize),
                        clockSize = enumByName(it.clockSize, settings.appearance.clockSize),
                        appNameSize = enumByName(it.appNameSize, settings.appearance.appNameSize),
                        iconSize = enumByName(it.iconSize, settings.appearance.iconSize),
                    )
                } ?: settings.appearance,
            )
        }
        if (incoming.swaps != here.swaps) {
            swapRepository.all().forEach { swapRepository.delete(it.id) }
            incoming.swaps.forEach { swapRepository.save(Swap(text = it.text, packageName = it.packageName)) }
        }
        // Friend codes in a file from an earlier version aren't restored: anyone can write a hash into a
        // file, and codes that skip waits can't arrive unchecked. The friend key is paired again on a new phone.
        // After the guarded changes, so a mode of the user's own added from the backup is there to point at.
        // A sticker whose mode isn't here (one still waiting to be added) is skipped.
        incoming.modeStickers?.takeIf { it.toSet() != here.modeStickers.orEmpty().toSet() }?.let { list ->
            val modes = modeRepository.all()
            stickerRepository.replaceAll(
                list.mapNotNull { sticker ->
                    val mode = modes.firstOrNull { (it.presetKey ?: (Backup.CUSTOM_PREFIX + it.name)) == sticker.mode } ?: return@mapNotNull null
                    ModeSticker(0, sticker.label, sticker.tagHash, mode.id, StickerLengths.decode(sticker.lengthKind, sticker.lengthValue))
                }.distinctBy { it.tagHash },
            )
        }
    }
}
