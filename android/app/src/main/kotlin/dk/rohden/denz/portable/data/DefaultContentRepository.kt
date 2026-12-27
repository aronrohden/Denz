package dk.rohden.denz.portable.data

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.enqueueTransaction
import dk.rohden.denz.data.masterdata.unlessWriteFails
import dk.rohden.denz.data.masterdata.withArchived
import dk.rohden.denz.data.sync.SyncedRecord
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.data.user.toUserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/** Which default content the user wants to be offered. */
data class DefaultVisibility(
    val exercises: Boolean = true,
    val programs: Boolean = true,
)

/** What a restore changed, so that it can be taken back. */
data class RestoredDefaults(
    val unarchived: Set<String>,
    val visibility: DefaultVisibility,
)

/** The user's choices about the default content. Writes are queued, so they finish also when the screen is gone. */
interface DefaultContentControls {
    fun observeVisibility(): Flow<DefaultVisibility>

    fun setShowDefaultExercises(show: Boolean)

    fun setShowDefaultPrograms(show: Boolean)

    /** Null when storage rejects the change, which then has changed nothing. */
    suspend fun restore(): RestoredDefaults?

    fun undo(restored: RestoredDefaults)
}

class DefaultContentRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val queue: LocalUserWriteQueue,
        private val importer: DefaultContentImporter,
        private val preferences: UserPreferencesRepository,
        private val clock: Clock,
    ) : DefaultContentControls {
        override fun observeVisibility(): Flow<DefaultVisibility> = preferences.observe().map { it.visibility() }

        override fun setShowDefaultExercises(show: Boolean) =
            queue.enqueueTransaction(database) { preferences.setShowDefaultExercises(show) }

        override fun setShowDefaultPrograms(show: Boolean) =
            queue.enqueueTransaction(database) { preferences.setShowDefaultPrograms(show) }

        /**
         * Shows every hidden default item again and adds the ones that were never added. A deleted default stays
         * deleted.
         */
        override suspend fun restore(): RestoredDefaults? =
            queue.submit {
                unlessWriteFails {
                    // Read here, so that the transaction does not wait for the asset.
                    val keys = importer.keys()
                    database.withTransaction {
                        val before =
                            database
                                .userPreferencesDao()
                                .findLive()
                                ?.toUserPreferences()
                                .visibility()
                        importer.addMissing()
                        val unarchived = setArchived(false, clock.instant()) { _, key -> key in keys }
                        show(DefaultVisibility())
                        RestoredDefaults(unarchived, before)
                    }
                }
            }

        override fun undo(restored: RestoredDefaults) =
            queue.enqueueTransaction(database) {
                setArchived(true, clock.instant()) { id, _ -> id in restored.unarchived }
                show(restored.visibility)
            }

        private suspend fun show(visibility: DefaultVisibility) {
            preferences.setShowDefaultExercises(visibility.exercises)
            preferences.setShowDefaultPrograms(visibility.programs)
        }

        /** Changes the live items that [select] picks by id and default key, and returns the ids of those. */
        private suspend fun setArchived(
            archived: Boolean,
            now: Instant,
            select: (id: String, defaultKey: String?) -> Boolean,
        ): Set<String> {
            val changed = mutableSetOf<String>()

            suspend fun <E : SyncedRecord> List<E>.change(
                matches: (E) -> Boolean,
                write: suspend (E) -> Unit,
            ) = filter(matches).forEach {
                write(it)
                changed += it.id
            }

            val groups = database.muscleGroupDao()
            groups.findLive().change({ it.archived != archived && select(it.id, it.defaultKey) }) {
                groups.update(it.withArchived(archived, now))
            }
            val equipment = database.equipmentDao()
            equipment.findLive().change({ it.archived != archived && select(it.id, it.defaultKey) }) {
                equipment.update(it.withArchived(archived, now))
            }
            val variations = database.variationDao()
            variations.findLive().change({ it.archived != archived && select(it.id, it.defaultKey) }) {
                variations.update(it.withArchived(archived, now))
            }
            val exercises = database.exerciseDao()
            exercises.findLive().change({ it.archived != archived && select(it.id, it.defaultKey) }) {
                exercises.update(it.withArchived(archived, now))
            }
            return changed
        }
    }

private fun UserPreferences?.visibility() =
    DefaultVisibility(this?.showDefaultExercises ?: true, this?.showDefaultPrograms ?: true)
