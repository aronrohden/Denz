package dk.rohden.denz.notifications

import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

enum class ReminderStyle(
    val code: String,
) {
    OFF("off"),
    GENTLE("gentle"),
    ON_SCHEDULE("on_schedule"),
}

private const val DEFAULT_REMINDER_MINUTES = 17 * 60
private val MINUTES_OF_A_DAY = 0 until 24 * 60

/** Workout reminders are switched by their style, every other category by [switchedOn]. */
@Immutable
data class NotificationSettings(
    val style: ReminderStyle = ReminderStyle.GENTLE,
    val reminderMinutes: Int = DEFAULT_REMINDER_MINUTES,
    val switchedOn: Set<NotificationCategory> = NotificationCategory.entries.filter { it.onByDefault }.toSet(),
) {
    val usesReminderTime: Boolean
        get() =
            style == ReminderStyle.GENTLE ||
                isOn(NotificationCategory.MISSED_SESSIONS) ||
                isOn(NotificationCategory.PIN_BEFORE_START)

    fun isOn(category: NotificationCategory): Boolean =
        if (category == NotificationCategory.WORKOUT_REMINDERS) style != ReminderStyle.OFF else category in switchedOn

    fun switched(
        category: NotificationCategory,
        on: Boolean,
    ): NotificationSettings = copy(switchedOn = if (on) switchedOn + category else switchedOn - category)
}

/** The notification settings of this device. They never sync. */
@Singleton
class NotificationPrefs
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
    ) {
        fun observe(): Flow<NotificationSettings> =
            dataStore.data
                .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
                .map { preferences ->
                    val values = preferences.asMap()
                    NotificationSettings(
                        style =
                            ReminderStyle.entries.firstOrNull { it.code == values[STYLE_KEY] as? String }
                                ?: ReminderStyle.GENTLE,
                        reminderMinutes =
                            (values[MINUTES_KEY] as? Int)?.takeIf { it in MINUTES_OF_A_DAY }
                                ?: DEFAULT_REMINDER_MINUTES,
                        switchedOn =
                            NotificationCategory.entries
                                .filter { values[key(it)] as? Boolean ?: it.onByDefault }
                                .toSet(),
                    )
                }

        suspend fun setReminderStyle(style: ReminderStyle) {
            dataStore.edit { it[STYLE_KEY] = style.code }
        }

        suspend fun setReminderMinutes(minutes: Int) {
            dataStore.edit { it[MINUTES_KEY] = minutes }
        }

        suspend fun setSwitchedOn(
            category: NotificationCategory,
            on: Boolean,
        ) {
            dataStore.edit { it[key(category)] = on }
        }

        private fun key(category: NotificationCategory) = booleanPreferencesKey("notif_${category.channelId}")

        private companion object {
            val STYLE_KEY = stringPreferencesKey("notif_reminder_style")
            val MINUTES_KEY = intPreferencesKey("notif_reminder_minutes")
        }
    }
