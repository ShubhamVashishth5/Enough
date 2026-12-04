package app.minimise.settings.domain

import app.minimise.apps.domain.AppKind
import app.minimise.core.time.WeeklyWindow
import app.minimise.unlock.domain.UnlockMethodId
import java.time.LocalTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class Direction { TIGHTEN, LOOSEN }

/**
 * A request to change a rule setting. Changes go through [SettingsGuard], never straight to storage.
 * Stored as JSON while pending, so keep field names stable.
 */
@Serializable
sealed interface SettingChange {
    /** Changes with the same key are the same setting: a new request replaces a pending one. */
    val key: String
}

@Serializable
@SerialName("set_app_kind")
data class SetAppKind(val packageName: String, val kind: AppKind) : SettingChange {
    override val key: String get() = "app_kind:$packageName"
}

@Serializable
@SerialName("set_budget")
data class SetBudget(val minutes: Int) : SettingChange {
    override val key: String get() = "budget"
}

/**
 * When a new day starts, in minutes after midnight. An earlier start brings a fresh budget sooner, so it
 * is loosening; a later one is tightening.
 */
@Serializable
@SerialName("set_day_start")
data class SetDayStart(val minute: Int) : SettingChange {
    override val key: String get() = "day_start"

    /** A minute outside the day (only a damaged backup could hold one) wraps round into it. */
    val time: LocalTime get() = minute.mod(24 * 60).let { LocalTime.of(it / 60, it % 60) }

    companion object {
        fun of(time: LocalTime) = SetDayStart(time.hour * 60 + time.minute)
    }
}

/**
 * The Vault pause outside any mode, in seconds: a step per open already gone through today, the last one
 * repeating. A longer step tightens; any shorter one loosens, so the whole change waits.
 */
@Serializable
@SerialName("set_wait_steps")
data class SetWaitSteps(val seconds: List<Long>) : SettingChange {
    override val key: String get() = "wait_steps"
}

/** A daily cap on opens of one app; null removes it. */
@Serializable
@SerialName("set_open_limit")
data class SetOpenLimit(val packageName: String, val limit: Int?) : SettingChange {
    override val key: String get() = "open_limit:$packageName"
}

/** A Breathe app's own pause in seconds; null goes back to the usual one. A longer pause is tightening. */
@Serializable
@SerialName("set_breathe_wait")
data class SetBreatheWait(val packageName: String, val seconds: Int?) : SettingChange {
    override val key: String get() = "breathe_wait:$packageName"
}

/**
 * A Vault app's shortest pause in seconds, whatever step the day's opens have reached and whatever mode
 * is on; null takes it off. A longer one is tightening.
 */
@Serializable
@SerialName("set_vault_wait")
data class SetVaultWait(val packageName: String, val seconds: Int?) : SettingChange {
    override val key: String get() = "vault_wait:$packageName"
}

/** Adds (id 0) or edits a schedule. Times are minutes after midnight; days have Monday as bit 0. */
@Serializable
@SerialName("save_schedule")
data class SaveSchedule(val id: Long, val name: String, val days: Int, val startMinute: Int, val endMinute: Int) : SettingChange {
    override val key: String get() = "schedule:$id"
}

/** Shares its key with [SaveSchedule], so removing a schedule replaces a pending edit of it. */
@Serializable
@SerialName("remove_schedule")
data class RemoveSchedule(val id: Long) : SettingChange {
    override val key: String get() = "schedule:$id"
}

@Serializable
@SerialName("set_first_hour_rule")
data class SetFirstHourRule(val enabled: Boolean) : SettingChange {
    override val key: String get() = "first_hour_rule"
}

/**
 * Pairs a physical key. [secretHash] is the SHA-256 of the sticker ID or the QR text. Waits 24 hours,
 * unless a key already paired skips it. [type] is stored as "keyType": "type" names the kind of change.
 */
@Serializable
@SerialName("add_key")
data class AddKey(@SerialName("keyType") val type: String, val label: String, val secretHash: String) : SettingChange {
    override val key: String get() = "key:add:$secretHash"
}

@Serializable
@SerialName("remove_key")
data class RemoveKey(val id: Long) : SettingChange {
    override val key: String get() = "key:$id"
}

/**
 * Makes the friend's authenticator [authenticatorId] the one whose codes skip a wait, in place of any
 * paired before. Its secret stays in its own table, so neither this change nor the event log holds it.
 */
@Serializable
@SerialName("set_friend_key")
data class SetFriendKey(val authenticatorId: Long) : SettingChange {
    override val key: String get() = FRIEND_KEY
}

/** Takes the friend key away: no friend's code skips a wait any more. Replaces a new pairing still waiting. */
@Serializable
@SerialName("remove_friend_key")
data object RemoveFriendKey : SettingChange {
    override val key: String get() = FRIEND_KEY
}

private const val FRIEND_KEY = "friend_key"

/**
 * Picks a mode by hand until [untilEpochMillis], when the schedules take over again; null goes back to
 * following them now. An end is part of the choice: the app always asks for one, and only changes made
 * before it existed (or restored from them) have none, which means the pick lasts until changed.
 */
@Serializable
@SerialName("set_manual_mode")
data class SetManualMode(val modeId: Long?, val untilEpochMillis: Long? = null) : SettingChange {
    override val key: String get() = "manual_mode"
}

/**
 * Adds (id 0, with a [name]) or edits a mode. A null allowlist keeps every app's usual kind;
 * scheduleDays 0 means no schedule. [waitStepsSeconds] null keeps the mode's waits (a new mode takes
 * them from the mode it started from). [name] null keeps the name; only the user's own modes are renamed.
 */
@Serializable
@SerialName("save_mode")
data class SaveMode(
    val id: Long,
    val budgetMinutes: Int,
    val allowlist: List<String>?,
    val scheduleDays: Int,
    val scheduleStartMinute: Int,
    val scheduleEndMinute: Int,
    val waitStepsSeconds: List<Long>? = null,
    val name: String? = null,
) : SettingChange {
    /** New modes are told apart by name, so adding two (from a backup) doesn't replace one with the other. */
    override val key: String get() = if (id == 0L) "mode:new:${name.orEmpty()}" else "mode:$id"
}

/** Removes one of the user's own modes. Shares its key with [SaveMode], so it replaces a pending edit. */
@Serializable
@SerialName("remove_mode")
data class RemoveMode(val id: Long) : SettingChange {
    override val key: String get() = "mode:$id"
}

/**
 * Adds (id 0) or edits a place: a centre, a radius in metres and the mode it turns on. [latitude] and
 * [longitude] null keep an edited place where it is; a new one needs both. Moving a place or changing its
 * radius always waits 24 hours; its mode is weighed against the one it replaces.
 */
@Serializable
@SerialName("save_place")
data class SavePlace(
    val id: Long,
    val name: String,
    val modeId: Long,
    val radiusMeters: Int,
    val latitude: Double? = null,
    val longitude: Double? = null,
) : SettingChange {
    /** New places are told apart by name, so adding two doesn't replace one with the other. */
    override val key: String get() = if (id == 0L) "place:new:$name" else "place:$id"

    /** As it goes into the event log: never coordinates, so the CSV export holds none. */
    fun withoutCoordinates(): SavePlace = copy(latitude = null, longitude = null)
}

/** Removes a place; the away mode takes over there. Shares its key with [SavePlace], so it replaces a pending edit. */
@Serializable
@SerialName("remove_place")
data class RemovePlace(val id: Long) : SettingChange {
    override val key: String get() = "place:$id"
}

/** The mode while the phone is at none of its places; null for the main settings. */
@Serializable
@SerialName("set_away_mode")
data class SetAwayMode(val modeId: Long?) : SettingChange {
    override val key: String get() = "away_mode"
}

/** Switches the block on one feed (assets/feed_rules.json) on or off. */
@Serializable
@SerialName("set_feed_blocked")
data class SetFeedBlocked(val feedId: String, val blocked: Boolean) : SettingChange {
    override val key: String get() = "feed:$feedId"
}

/** Starts (or extends) a lock period: until then nothing can be loosened. Shortening one isn't possible. */
@Serializable
@SerialName("start_lock")
data class StartLock(val untilEpochMillis: Long) : SettingChange {
    override val key: String get() = "lock"
}

/** Taper down to [floorMinutes] a day; null stops tapering. A lower floor is tightening, like a lower limit. */
@Serializable
@SerialName("set_taper")
data class SetTaper(val floorMinutes: Int?) : SettingChange {
    override val key: String get() = "taper"
}

/** Earn-it adds minutes to the budget, so switching it on is loosening and off is tightening. */
@Serializable
@SerialName("set_earn_it")
data class SetEarnIt(val enabled: Boolean) : SettingChange {
    override val key: String get() = "earn_it"
}

/** Calendar focus: events with "focus" in the title start sessions. On is tightening. */
@Serializable
@SerialName("set_calendar_focus")
data class SetCalendarFocus(val enabled: Boolean) : SettingChange {
    override val key: String get() = "calendar_focus"
}

/**
 * A new physical key is a new way past a scheduled block or a locked focus session, so it waits like
 * any loosening. Null when that key is paired already.
 */
fun addKeyDirection(alreadyPaired: Boolean): Direction? = if (alreadyPaired) null else Direction.LOOSEN

/**
 * Pairing a friend's authenticator gives a new way to skip waits, so it waits too. Null when there's
 * nothing waiting to pair (it's paired already, or gone).
 */
fun setFriendKeyDirection(waiting: Boolean): Direction? = if (waiting) Direction.LOOSEN else null

/** The friend key is a way past waits: taking it away is tightening. Null when there's none. */
fun removeFriendKeyDirection(exists: Boolean): Direction? = if (exists) Direction.TIGHTEN else null

/** Every way to skip the rest of a wait (see [SettingsGuard.applyNow]). */
val SKIP_METHODS: Set<UnlockMethodId> =
    setOf(UnlockMethodId.FRIEND_CODE, UnlockMethodId.NFC_KEY, UnlockMethodId.QR_KEY, UnlockMethodId.TYPING)

/**
 * Which ways can skip this change's wait. A new key only by a key of the same kind already paired:
 * otherwise typing a passage once would buy a key that ends locked focus sessions, or an authenticator
 * of your own that skips every wait after. With none paired yet, a new key waits the full 24 hours.
 */
val SettingChange.skippableBy: Set<UnlockMethodId>
    get() = when (this) {
        is AddKey -> setOf(UnlockMethodId.NFC_KEY, UnlockMethodId.QR_KEY)
        is SetFriendKey -> setOf(UnlockMethodId.FRIEND_CODE)
        else -> SKIP_METHODS
    }

/** The app a change to one app's own settings is about; null for every other change. */
val SettingChange.appPackage: String?
    get() = when (this) {
        is SetAppKind -> packageName
        is SetOpenLimit -> packageName
        is SetBreatheWait -> packageName
        is SetVaultWait -> packageName
        else -> null
    }

/**
 * How strict each kind is. Vault apps get every rule and Breathe apps only the pause, so leaving the
 * Vault is always loosening, and so is going from Breathe to Tool or Hidden (no pause at all).
 */
private val AppKind.strictness: Int
    get() = when (this) {
        AppKind.TOOL -> 0
        AppKind.HIDDEN -> 1
        AppKind.BREATHE -> 2
        AppKind.VAULT -> 3
    }

/** Null when nothing would change. */
fun kindChangeDirection(from: AppKind, to: AppKind): Direction? = when {
    to == from -> null
    to.strictness > from.strictness -> Direction.TIGHTEN
    else -> Direction.LOOSEN
}

/** Adding a limit or lowering one is tightening; raising or removing one is loosening. */
fun openLimitChangeDirection(from: Int?, to: Int?): Direction? = when {
    to == from -> null
    from == null -> Direction.TIGHTEN
    to == null -> Direction.LOOSEN
    to < from -> Direction.TIGHTEN
    else -> Direction.LOOSEN
}

/**
 * A new schedule, or an edit whose window covers the old one, is tightening (a rename alone too).
 * Shrinking or moving a window is loosening. Null when nothing would change.
 */
fun scheduleChangeDirection(old: WeeklyWindow?, oldName: String?, new: WeeklyWindow, newName: String): Direction? = when {
    new.days.isEmpty() && old == null -> null
    old == null -> Direction.TIGHTEN
    old == new && oldName == newName -> null
    new.covers(old) -> Direction.TIGHTEN
    else -> Direction.LOOSEN
}

/**
 * A longer Breathe pause is tightening; a shorter one is loosening. Null (the usual pause) counts as
 * [usualSeconds]; going between it and the same number of seconds just records the choice.
 */
fun breatheWaitChangeDirection(from: Int?, to: Int?, usualSeconds: Int): Direction? {
    if (from == to) return null
    val before = from ?: usualSeconds
    val after = to ?: usualSeconds
    return if (after >= before) Direction.TIGHTEN else Direction.LOOSEN
}

/** Adding a shortest Vault pause, or lengthening one, is tightening; shortening or removing one is loosening. */
fun vaultWaitChangeDirection(from: Int?, to: Int?): Direction? = when {
    to == from -> null
    to == null -> Direction.LOOSEN
    from == null || to > from -> Direction.TIGHTEN
    else -> Direction.LOOSEN
}

/** Switching a rule on is tightening; off is loosening. */
fun switchDirection(from: Boolean, to: Boolean): Direction? = when {
    from == to -> null
    to -> Direction.TIGHTEN
    else -> Direction.LOOSEN
}

/**
 * A later day start is tightening: the day in progress runs longer on the same budget. An earlier one is
 * loosening. Null when nothing would change.
 */
fun dayStartChangeDirection(from: LocalTime, to: LocalTime): Direction? = when {
    to == from -> null
    to.isAfter(from) -> Direction.TIGHTEN
    else -> Direction.LOOSEN
}

/** A smaller budget is tightening; a bigger one is loosening. Null when nothing would change. */
fun budgetChangeDirection(fromMinutes: Int, toMinutes: Int): Direction? = when {
    toMinutes == fromMinutes -> null
    toMinutes < fromMinutes -> Direction.TIGHTEN
    else -> Direction.LOOSEN
}
