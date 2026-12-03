package app.minimise.stickers

import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import app.minimise.BuildConfig
import app.minimise.R
import app.minimise.core.time.TimeSource
import app.minimise.core.time.durationBetween
import app.minimise.core.ui.dateTimeText
import app.minimise.core.ui.durationText
import app.minimise.core.ui.timeText
import app.minimise.stickers.domain.StickerTap
import app.minimise.stickers.domain.TapOutcome
import dagger.hilt.android.AndroidEntryPoint
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.launch

/**
 * Receives a tapped mode sticker (Android opens it for Enough's own record type, on any screen), lets
 * [StickerTap] act on the sticker's ID, says what happened in one line, and goes. It has no screen of its
 * own, so the app underneath stays in front.
 *
 * It doesn't read stickers with reader mode, as the physical key check does: reader mode stops the phone
 * acting as a card, so tap-to-pay would fail while home is shown.
 */
@AndroidEntryPoint
class ModeStickerActivity : ComponentActivity() {
    @Inject
    lateinit var stickerTap: StickerTap

    @Inject
    lateinit var timeSource: TimeSource

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tagId = if (savedInstanceState == null) tagIdOf(intent) else null
        if (tagId == null) {
            finish()
            return
        }
        lifecycleScope.launch {
            line(stickerTap.tap(tagId))?.let { Toast.makeText(applicationContext, it, Toast.LENGTH_LONG).show() }
            finish()
        }
    }

    // TODO(question): any app can start this activity with a made-up ID, as any app can send a tag. Only a
    // sticker's real ID does anything, but someone who has read their key sticker's ID could end a mode
    // early from another app. Require the sticker to still be in reach for that?
    private fun tagIdOf(intent: Intent): ByteArray? {
        if (intent.action == NfcAdapter.ACTION_NDEF_DISCOVERED) {
            IntentCompat.getParcelableExtra(intent, NfcAdapter.EXTRA_TAG, Tag::class.java)?.id?.let { return it }
            intent.getByteArrayExtra(NfcAdapter.EXTRA_ID)?.let { return it }
        }
        // Emulators have no NFC: debug builds take a sticker's ID as hex from adb.
        if (BuildConfig.DEBUG) intent.getStringExtra(EXTRA_DEBUG_TAG_ID)?.let { return hexToBytes(it) }
        return null
    }

    private fun line(outcome: TapOutcome): String? = when (outcome) {
        TapOutcome.Unknown -> null
        TapOutcome.ModeGone -> getString(R.string.sticker_mode_gone)
        is TapOutcome.Started -> getString(R.string.sticker_started, outcome.mode, time(outcome.until))
        is TapOutcome.Waiting -> getString(R.string.sticker_waiting, outcome.mode, durationText(this, durationBetween(timeSource.now(), outcome.applyAt)))
        is TapOutcome.Refused -> getString(R.string.sticker_refused, outcome.mode, dateTime(outcome.lockedUntil))
        is TapOutcome.AlreadyOn -> outcome.until
            ?.let { getString(R.string.sticker_left, outcome.mode, durationText(this, durationBetween(timeSource.now(), it))) }
            ?: getString(R.string.sticker_on_until_changed, outcome.mode)
        is TapOutcome.Ended -> getString(R.string.sticker_ended, outcome.mode)
        is TapOutcome.CantEnd -> getString(R.string.sticker_cant_end, outcome.mode, dateTime(outcome.lockedUntil))
    }

    private fun time(at: Instant): String = timeText(this, at.atZone(timeSource.zone()).toLocalTime())

    private fun dateTime(at: Instant?): String = at?.let { dateTimeText(this, it.atZone(timeSource.zone()).toLocalDateTime()) }.orEmpty()

    companion object {
        /** Debug builds only: a sticker ID as hex, standing in for a tap. */
        const val EXTRA_DEBUG_TAG_ID = "debug_tag_id"

        fun hexToBytes(hex: String): ByteArray? = hex.trim().takeIf { it.length % 2 == 0 && it.all(Char::isLetterOrDigit) }
            ?.chunked(2)
            ?.map { it.toIntOrNull(16)?.toByte() ?: return null }
            ?.toByteArray()

        fun bytesToHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
    }
}
