package app.minimise.stickers.data

import android.content.Context
import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/** How writing a sticker went. */
enum class WriteResult {
    WRITTEN,

    /** Locked, so nothing can be written to it. */
    READ_ONLY,

    /** Holds less than the two short records need. */
    TOO_SMALL,

    /** Not a kind of tag that can hold NDEF at all. */
    NOT_NDEF,

    /** Moved away too soon, or the write failed: try again. */
    FAILED,
}

/**
 * Writes a mode sticker: a record of a MIME type only Enough handles, plus an Android Application Record,
 * so Android opens Enough when the sticker is tapped on any screen. What the sticker does is decided by its
 * ID, never by what's written on it, so the same record copied onto another sticker does nothing.
 */
class StickerWriter @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    suspend fun write(tag: Tag): WriteResult = withContext(Dispatchers.IO) {
        val message = message(context.packageName)
        try {
            Ndef.get(tag)?.let { ndef ->
                return@withContext ndef.use {
                    it.connect()
                    when {
                        !it.isWritable -> WriteResult.READ_ONLY
                        it.maxSize < message.byteArrayLength -> WriteResult.TOO_SMALL
                        else -> {
                            it.writeNdefMessage(message)
                            WriteResult.WRITTEN
                        }
                    }
                }
            }
            NdefFormatable.get(tag)?.let { blank ->
                return@withContext blank.use {
                    it.connect()
                    it.format(message)
                    WriteResult.WRITTEN
                }
            }
            WriteResult.NOT_NDEF
        } catch (e: IOException) {
            Timber.w(e, "Writing the sticker failed")
            WriteResult.FAILED
        } catch (e: FormatException) {
            Timber.w(e, "Writing the sticker failed")
            WriteResult.FAILED
        } catch (e: SecurityException) {
            // The tag left the field and its handle went stale.
            Timber.w(e, "Writing the sticker failed")
            WriteResult.FAILED
        }
    }

    companion object {
        /** Only Enough's manifest asks for this type, so a tap opens no other app. */
        const val MIME_TYPE = "application/vnd.app.minimise.mode"

        /** The payload says nothing about the mode; it's only a version, should the record ever change. */
        private val PAYLOAD = byteArrayOf(1)

        fun message(packageName: String): NdefMessage = NdefMessage(
            NdefRecord.createMime(MIME_TYPE, PAYLOAD),
            NdefRecord.createApplicationRecord(packageName),
        )
    }
}
