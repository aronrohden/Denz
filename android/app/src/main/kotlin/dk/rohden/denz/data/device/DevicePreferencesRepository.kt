package dk.rohden.denz.data.device

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject

enum class ThemePreference(
    val code: String,
) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark"),
}

enum class CalendarViewPreference(
    val code: String,
) {
    MONTH("month"),
    LIST("list"),
}

data class DevicePreferences(
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val welcomeCardHandled: Boolean = false,
    val calendarView: CalendarViewPreference = CalendarViewPreference.MONTH,
    val keepScreenOnDuringWorkouts: Boolean = true,
    val setDoneHaptics: Boolean = true,
    val restEndVibrate: Boolean = true,
    val restEndSound: Boolean = false,
)

class DevicePreferencesRepository
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
    ) {
        suspend fun setTheme(theme: ThemePreference) {
            dataStore.edit { preferences -> preferences[THEME_KEY] = theme.code }
        }

        suspend fun setWelcomeCardHandled(handled: Boolean) {
            dataStore.edit { preferences -> preferences[WELCOME_CARD_HANDLED_KEY] = handled }
        }

        suspend fun setCalendarView(view: CalendarViewPreference) {
            dataStore.edit { preferences -> preferences[CALENDAR_VIEW_KEY] = view.code }
        }

        suspend fun setKeepScreenOnDuringWorkouts(keepOn: Boolean) {
            dataStore.edit { preferences -> preferences[KEEP_SCREEN_ON_KEY] = keepOn }
        }

        suspend fun setSetDoneHaptics(haptics: Boolean) {
            dataStore.edit { preferences -> preferences[SET_DONE_HAPTICS_KEY] = haptics }
        }

        suspend fun setRestEndVibrate(vibrate: Boolean) {
            dataStore.edit { preferences -> preferences[REST_END_VIBRATE_KEY] = vibrate }
        }

        suspend fun setRestEndSound(sound: Boolean) {
            dataStore.edit { preferences -> preferences[REST_END_SOUND_KEY] = sound }
        }

        fun observe(): Flow<DevicePreferences> =
            dataStore.data
                .catch { exception ->
                    if (exception is IOException) {
                        emit(emptyPreferences())
                    } else {
                        throw exception
                    }
                }.map { preferences ->
                    val values = preferences.asMap()
                    val themeCode = values[THEME_KEY] as? String
                    DevicePreferences(
                        theme = ThemePreference.entries.firstOrNull { it.code == themeCode } ?: ThemePreference.SYSTEM,
                        welcomeCardHandled = values[WELCOME_CARD_HANDLED_KEY] as? Boolean ?: false,
                        calendarView =
                            CalendarViewPreference.entries.firstOrNull {
                                it.code == values[CALENDAR_VIEW_KEY] as? String
                            }
                                ?: CalendarViewPreference.MONTH,
                        keepScreenOnDuringWorkouts = values[KEEP_SCREEN_ON_KEY] as? Boolean ?: true,
                        setDoneHaptics = values[SET_DONE_HAPTICS_KEY] as? Boolean ?: true,
                        restEndVibrate = values[REST_END_VIBRATE_KEY] as? Boolean ?: true,
                        restEndSound = values[REST_END_SOUND_KEY] as? Boolean ?: false,
                    )
                }

        internal companion object {
            private val THEME_KEY = stringPreferencesKey("theme")
            private val CALENDAR_VIEW_KEY = stringPreferencesKey("calendar_view")
            private val KEEP_SCREEN_ON_KEY = booleanPreferencesKey("keep_screen_on_workout")
            private val SET_DONE_HAPTICS_KEY = booleanPreferencesKey("set_done_haptics")
            private val REST_END_VIBRATE_KEY = booleanPreferencesKey("rest_end_vibrate")
            private val REST_END_SOUND_KEY = booleanPreferencesKey("rest_end_sound")
            val WELCOME_CARD_HANDLED_KEY = booleanPreferencesKey("welcome_card_handled")
        }
    }
