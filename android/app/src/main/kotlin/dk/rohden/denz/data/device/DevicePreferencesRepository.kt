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

data class DevicePreferences(
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val welcomeCardHandled: Boolean = false,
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
                    )
                }

        internal companion object {
            private val THEME_KEY = stringPreferencesKey("theme")
            val WELCOME_CARD_HANDLED_KEY = booleanPreferencesKey("welcome_card_handled")
        }
    }
