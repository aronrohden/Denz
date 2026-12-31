package dk.rohden.denz.data.workout

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dk.rohden.denz.di.IdGenerator
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** A random id of this install, made on first use. It decides which active workout is this device's own. */
@Singleton
class InstallId
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        private val idGenerator: IdGenerator,
    ) {
        /** The id if it has been made. Before that, no workout can be this install's. */
        suspend fun find(): String? = dataStore.data.first()[KEY]

        suspend fun get(): String =
            find()
                ?: checkNotNull(
                    dataStore.edit { preferences ->
                        if (preferences[KEY] == null) preferences[KEY] = idGenerator.newId()
                    }[KEY],
                )

        private companion object {
            val KEY = stringPreferencesKey("install_id")
        }
    }
