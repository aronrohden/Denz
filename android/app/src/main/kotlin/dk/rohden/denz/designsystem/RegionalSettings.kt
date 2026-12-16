package dk.rohden.denz.designsystem

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.Immutable
import androidx.core.text.util.LocalePreferences
import java.time.DayOfWeek
import java.time.ZoneId
import java.util.Locale

private const val DATE_SKELETON = "yMMMd"
private const val TIME_SKELETON_24_HOUR = "Hm"
private const val TIME_SKELETON_12_HOUR = "hm"
private const val CODE_LENGTH = 3

@Immutable
data class RegionalSettings(
    val locale: Locale,
    val zone: ZoneId,
    val firstDayOfWeek: DayOfWeek,
    val datePattern: String,
    val timePattern: String,
) {
    companion object {
        fun from(context: Context): RegionalSettings =
            resolve(
                locale = context.resources.configuration.locales[0],
                is24Hour = DateFormat.is24HourFormat(context),
                zone = ZoneId.systemDefault(),
            )

        fun resolve(
            locale: Locale,
            is24Hour: Boolean,
            zone: ZoneId,
        ): RegionalSettings {
            val timeSkeleton = if (is24Hour) TIME_SKELETON_24_HOUR else TIME_SKELETON_12_HOUR
            return RegionalSettings(
                locale = locale,
                zone = zone,
                firstDayOfWeek = firstDayOfWeek(locale),
                datePattern = DateFormat.getBestDateTimePattern(locale, DATE_SKELETON),
                timePattern = DateFormat.getBestDateTimePattern(locale, timeSkeleton),
            )
        }
    }
}

private fun firstDayOfWeek(locale: Locale): DayOfWeek {
    val code = LocalePreferences.getFirstDayOfWeek(locale)
    return DayOfWeek.entries.first { it.name.take(CODE_LENGTH).lowercase() == code }
}
