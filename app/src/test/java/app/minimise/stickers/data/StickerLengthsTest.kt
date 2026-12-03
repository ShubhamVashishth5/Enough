package app.minimise.stickers.data

import app.minimise.modes.domain.ModeLength
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Test

class StickerLengthsTest {
    @Test
    fun `every length survives the table and a backup`() {
        listOf(ModeLength.ForHours(2), ModeLength.UntilTime(LocalTime.of(18, 30)), ModeLength.UntilReset).forEach { length ->
            val (kind, value) = StickerLengths.encode(length)
            assertEquals(length, StickerLengths.decode(kind, value))
        }
        assertEquals("hours" to 4, StickerLengths.encode(ModeLength.ForHours(4)))
        assertEquals("time" to 1110, StickerLengths.encode(ModeLength.UntilTime(LocalTime.of(18, 30))))
    }

    @Test
    fun `anything unreadable lasts until the day resets`() {
        assertEquals(ModeLength.UntilReset, StickerLengths.decode("fortnight", 3))
        assertEquals(ModeLength.ForHours(24), StickerLengths.decode("hours", 500))
        assertEquals(ModeLength.UntilTime(LocalTime.of(0, 30)), StickerLengths.decode("time", 24 * 60 + 30))
    }
}
