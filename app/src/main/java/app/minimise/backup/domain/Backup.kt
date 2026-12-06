package app.minimise.backup.domain

import app.minimise.apps.domain.AppKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Every setting in one file, for moving to a new phone, and the plans still to come. The event log isn't
 * in it; that's the CSV export. Physical keys are there only as the hashes the app keeps; the friend key isn't there at all,
 * as its secret is the key itself. Field names are part of the
 * file format: add fields with defaults, never rename one, and bump [BackupCodec.VERSION] when an old
 * app couldn't read the new file correctly.
 *
 * @property apps every app or website ever given a kind, a limit or a Breathe pause, installed or not.
 * @property manualMode the mode picked by hand, if any: a preset key ("work", "sleep"), or
 * [CUSTOM_PREFIX] and the name for one of the user's own.
 * @property manualModeUntilMillis when that pick ends; null for one that lasts until changed.
 */
@Serializable
data class Backup(
    val format: String = BackupCodec.FORMAT,
    val version: Int = BackupCodec.VERSION,
    val exportedAtMillis: Long,
    val apps: List<App> = emptyList(),
    val budgetMinutes: Int,
    /** When a new day starts, in minutes after midnight. Missing from files made before 0.5, which leave this phone's alone. */
    val dayStartMinute: Int? = null,
    /** The Vault pause outside any mode. Missing from older files, which leave this phone's alone. */
    val waitStepsSeconds: List<Long>? = null,
    val taperFloorMinutes: Int? = null,
    val firstHourRule: Boolean = false,
    val earnIt: Boolean = false,
    val calendarFocus: Boolean = false,
    val lockedUntilMillis: Long? = null,
    val blockedFeeds: List<String> = emptyList(),
    val modes: List<Mode> = emptyList(),
    val manualMode: String? = null,
    val manualModeUntilMillis: Long? = null,
    val schedules: List<Schedule> = emptyList(),
    val keys: List<Key> = emptyList(),
    /** Written by earlier versions, and no longer read: friend codes aren't restored from a file. */
    val friendCodeHashes: List<String> = emptyList(),
    /** Mode stickers, kept like keys as the hash of each one's ID. Missing from files made before 0.7, which leave this phone's alone. */
    val modeStickers: List<ModeSticker>? = null,
    val swaps: List<Swap> = emptyList(),
    val digestEnabled: Boolean = false,
    val digestExempt: List<String> = emptyList(),
    val grayscaleMode: String = "OFF",
    val focusAllowlist: List<String>? = null,
    /** Missing from files made before version 2; a restore then leaves this phone's home screen alone. */
    val home: Home? = null,
    /** Home's icons, in order. Missing from files made before 0.4, which leave this phone's alone. */
    val shortcuts: List<Shortcut>? = null,
    /** Typeface and text sizes. Missing from files made before 0.4, which leave this phone's alone. */
    val appearance: Appearance? = null,
    /** Plans from the start of the day the file was made. Missing from files made before 0.9, which add none. */
    val plans: List<Plan>? = null,
) {
    @Serializable
    data class App(
        val packageName: String,
        val kind: AppKind,
        val openLimit: Int? = null,
        val breatheWaitSeconds: Int? = null,
        val vaultWaitSeconds: Int? = null,
    )

    /**
     * A shipped mode, matched by [preset] on import since ids differ between phones, or one of the
     * user's own ([preset] [CUSTOM], matched by [name]). An older app skips the user's own: it finds no
     * preset by that key.
     */
    @Serializable
    data class Mode(
        val preset: String,
        val budgetMinutes: Int,
    /** When a new day starts, in minutes after midnight. Missing from files made before 0.5, which leave this phone's alone. */
    val dayStartMinute: Int? = null,
        val waitStepsSeconds: List<Long>,
        val allowlist: List<String>? = null,
        val scheduleDays: Int = 0,
        val scheduleStartMinute: Int = 0,
        val scheduleEndMinute: Int = 0,
        val name: String? = null,
    )

    /** Matched by [name] on import. Days have Monday as bit 0; times are minutes after midnight. */
    @Serializable
    data class Schedule(val name: String, val days: Int, val startMinute: Int, val endMinute: Int)

    /** A paired physical key: its type (NFC or QR), label and the SHA-256 of its secret. */
    @Serializable
    data class Key(val type: String, val label: String, val secretHash: String)

    /**
     * A mode sticker: the SHA-256 of its ID, its mode as in [manualMode] (a preset key, or [CUSTOM_PREFIX]
     * and a name), and how long it turns the mode on for: [lengthKind] "hours", "time" (minutes after
     * midnight) or "reset".
     */
    @Serializable
    data class ModeSticker(
        val label: String,
        val tagHash: String,
        val mode: String,
        val lengthKind: String,
        val lengthValue: Int = 0,
    )

    @Serializable
    data class Swap(val text: String, val packageName: String? = null)

    /** The home screen's optional parts (HomeOptions). */
    @Serializable
    data class Home(
        val lockButton: Boolean = true,
        val swipeDownShade: Boolean = true,
        val hideStatusBar: Boolean = false,
        val battery: Boolean = true,
        val nextAlarm: Boolean = true,
        val music: Boolean = true,
        /** Missing from files made before 0.9, which leave it off. */
        val plan: Boolean = false,
        val weather: Boolean = false,
        val airQuality: Boolean = false,
        /** TemperatureChoice by name. */
        val temperatureUnit: String = "AUTOMATIC",
    )

    /** A plan, its times wall-clock times written as "2026-12-06T14:00". */
    @Serializable
    data class Plan(val title: String, val start: String, val end: String)

    /** One of home's icons: a ShortcutIcon by name, and the app chosen for it (null: the phone's default). */
    @Serializable
    data class Shortcut(val icon: String, val packageName: String? = null)

    /** FontChoice, TextSize and HomeTextSize, by name. */
    @Serializable
    data class Appearance(
        val font: String = "SYSTEM",
        val textSize: String = "DEFAULT",
        val clockSize: String = "MEDIUM",
        val appNameSize: String = "MEDIUM",
        val iconSize: String = "MEDIUM",
    )

    companion object {
        /** [Mode.preset] of the user's own modes. */
        const val CUSTOM = "custom"

        /** Before a name in [manualMode], for one of the user's own modes. */
        const val CUSTOM_PREFIX = "custom:"
    }
}

object BackupCodec {
    const val FORMAT = "enough-settings"

    /** 2: the Breathe app kind, which version 1 can't read, and the home screen's options. */
    const val VERSION = 2

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    sealed interface Decoded {
        data class Ok(val backup: Backup) : Decoded

        /** Made by a newer version of the app, which may mean things this one would get wrong. */
        data class TooNew(val version: Int) : Decoded

        /** Not a settings file, or damaged. */
        data object Unreadable : Decoded
    }

    fun encode(backup: Backup): String = json.encodeToString(Backup.serializer(), backup)

    fun decode(text: String): Decoded = runCatching {
        val root = json.parseToJsonElement(text).jsonObject
        if (root["format"]?.jsonPrimitive?.content != FORMAT) return Decoded.Unreadable
        val version = root["version"]?.jsonPrimitive?.intOrNull ?: return Decoded.Unreadable
        if (version > VERSION) return Decoded.TooNew(version)
        Decoded.Ok(json.decodeFromJsonElement(Backup.serializer(), root))
    }.getOrDefault(Decoded.Unreadable)
}
