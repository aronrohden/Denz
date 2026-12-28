package dk.rohden.denz.auth.data

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val CHANGED_OR_DELETED = "local_revision > 1 OR deleted_at IS NOT NULL"
private const val NEVER = "0"

// Default content has a default key; the user's own items have none.
private const val OWN_CHANGED_OR_DELETED = "default_key IS NULL OR $CHANGED_OR_DELETED"

/**
 * Whether the device holds anything the user created, changed or deleted.
 *
 * Every row of every table counts, so a new table is safe without being registered here. A table that gets rows the
 * user did not create (automatic or default content) needs an entry in [overrides] that leaves untouched ones out.
 * A new table that must survive the removal of local data must also be left out of `LocalDataWiper`, which clears
 * every table.
 */
class LocalDataDetector
    @Inject
    constructor(
        private val database: DenzDatabase,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) {
        suspend fun hasLocalData(): Boolean =
            withContext(ioDispatcher) {
                database.withTransaction {
                    tableNames().any(::holdsUserData)
                }
            }

        private fun tableNames(): List<String> =
            database.openHelper.writableDatabase
                .query(
                    "SELECT name FROM sqlite_master WHERE type = 'table' " +
                        "AND name NOT IN ('room_master_table', 'android_metadata') " +
                        "AND name NOT LIKE 'sqlite!_%' ESCAPE '!'",
                ).use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
                }

        private fun holdsUserData(table: String): Boolean {
            val criterion = overrides[table] ?: "1"
            return database.openHelper.writableDatabase
                .query("SELECT EXISTS(SELECT 1 FROM `$table` WHERE $criterion)")
                .use { cursor -> cursor.moveToFirst() && cursor.getInt(0) == 1 }
        }

        internal companion object {
            // ensureLocalUser() creates these rows with revision 1.
            val overrides =
                mapOf(
                    "user_profile" to CHANGED_OR_DELETED,
                    "user_preferences" to CHANGED_OR_DELETED,
                    // Sync's own bookkeeping, not something the user made.
                    "sync_state" to NEVER,
                    "sync_rejection" to NEVER,
                    "muscle_group" to OWN_CHANGED_OR_DELETED,
                    "equipment" to OWN_CHANGED_OR_DELETED,
                    "variation" to OWN_CHANGED_OR_DELETED,
                    "exercise" to OWN_CHANGED_OR_DELETED,
                    "exercise_equipment_option" to OWN_CHANGED_OR_DELETED,
                    "gym" to OWN_CHANGED_OR_DELETED,
                    // Default programs and everything in them have a default key.
                    "program" to OWN_CHANGED_OR_DELETED,
                    "program_phase" to OWN_CHANGED_OR_DELETED,
                    "program_day" to OWN_CHANGED_OR_DELETED,
                    "program_session" to OWN_CHANGED_OR_DELETED,
                    "program_block" to OWN_CHANGED_OR_DELETED,
                    "program_set" to OWN_CHANGED_OR_DELETED,
                )
        }
    }
