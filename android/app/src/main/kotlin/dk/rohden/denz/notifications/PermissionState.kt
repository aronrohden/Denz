package dk.rohden.denz.notifications

import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import dk.rohden.denz.di.DeviceState
import dk.rohden.denz.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

enum class PermissionState {
    GRANTED,

    /** Android still shows its dialog. */
    REQUESTABLE,

    /** Only Android's settings can turn notifications on. */
    BLOCKED,
}

/**
 * [permitted] is whether Denz can post; [runtimeGranted] and [showRationale] are Android's answers about the
 * permission, and [requested] whether Denz has asked for it on this device.
 */
fun permissionState(
    sdk: Int,
    permitted: Boolean,
    runtimeGranted: Boolean,
    requested: Boolean,
    showRationale: Boolean,
): PermissionState =
    when {
        permitted -> PermissionState.GRANTED
        sdk < Build.VERSION_CODES.TIRAMISU || runtimeGranted -> PermissionState.BLOCKED
        !requested || showRationale -> PermissionState.REQUESTABLE
        else -> PermissionState.BLOCKED
    }

/** Whether the permission was asked for on this device, and when Denz asks on its own. */
@Singleton
class NotificationPermission
    @Inject
    constructor(
        @DeviceState private val dataStore: DataStore<Preferences>,
        private val prefs: NotificationPrefs,
        private val gate: NotificationGate,
        @IoDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        fun observeRequested(): Flow<Boolean> =
            dataStore.data
                .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
                .map { it[REQUESTED_KEY] ?: false }

        suspend fun markRequested() {
            try {
                dataStore.edit { it[REQUESTED_KEY] = true }
            } catch (_: IOException) {
                return
            }
        }

        /**
         * True once on a device: at the first workout start with Pinned session or Cooldown finished on, when Denz
         * cannot post and never asked. The request is then the caller's to make.
         */
        suspend fun claimFirstStart(): Boolean = wantsFirstStartRequest() && claim()

        private suspend fun wantsFirstStartRequest(): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
            val settings = prefs.observe().first()
            val wanted =
                settings.isOn(NotificationCategory.PINNED_SESSION) ||
                    settings.isOn(NotificationCategory.COOLDOWN_FINISHED)
            return wanted && !withContext(dispatcher) { gate.permitted() }
        }

        private suspend fun claim(): Boolean {
            var claimed = false
            return try {
                dataStore.edit {
                    claimed = it[REQUESTED_KEY] != true
                    it[REQUESTED_KEY] = true
                }
                claimed
            } catch (_: IOException) {
                false
            }
        }

        /** Call after Android has answered a request. */
        fun refresh() = gate.refresh()

        private companion object {
            val REQUESTED_KEY = booleanPreferencesKey("notif_permission_requested")
        }
    }
