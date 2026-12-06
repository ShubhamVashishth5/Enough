package app.minimise.core.db

import androidx.room.TypeConverter
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class Converters {
    @TypeConverter
    fun instantToMillis(instant: Instant?): Long? = instant?.toEpochMilli()

    @TypeConverter
    fun millisToInstant(millis: Long?): Instant? = millis?.let(Instant::ofEpochMilli)

    @TypeConverter
    fun dateToEpochDay(date: LocalDate?): Long? = date?.toEpochDay()

    @TypeConverter
    fun epochDayToDate(epochDay: Long?): LocalDate? = epochDay?.let(LocalDate::ofEpochDay)

    /** A wall-clock time with no zone, stored as if it were UTC so it sorts and compares as a number. */
    @TypeConverter
    fun localDateTimeToSeconds(time: LocalDateTime?): Long? = time?.toEpochSecond(ZoneOffset.UTC)

    @TypeConverter
    fun secondsToLocalDateTime(seconds: Long?): LocalDateTime? = seconds?.let { LocalDateTime.ofEpochSecond(it, 0, ZoneOffset.UTC) }
}
