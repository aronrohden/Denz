package dk.rohden.denz.data.masterdata

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.domain.exercise.DEFAULT_COOLDOWN_SECONDS
import dk.rohden.denz.domain.exercise.DEFAULT_RECOVERY_HOURS
import dk.rohden.denz.domain.exercise.recoverySeconds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/**
 * Adds the starter items that are missing, once per starter set version. An item with its id, deleted or edited, is
 * left as it is, and a seeded item has change time 0 in every field, so that any chosen value wins over it.
 */
class StarterSetSeeder
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val starterSet: StarterSet,
        private val database: DenzDatabase,
        private val dataStore: DataStore<Preferences>,
        private val queue: LocalUserWriteQueue,
        private val clock: Clock,
    ) : DefaultContent {
        override val keys: Set<String>
            get() =
                with(starterSet) { muscleGroups + equipment + variations + exercises }
                    .mapTo(mutableSetOf()) { it.defaultKey }

        override val firstImportDone: Flow<Boolean>
            get() = dataStore.data.map { (it[VERSION_KEY] ?: 0) > 0 }

        /** Seeds in the background, in turn with the other writes. */
        fun start() =
            queue.enqueue {
                // When it fails, the next start tries again.
                unlessWriteFails { seed() }
            }

        /** After the local data was erased, starter items included. The marker survives that, so it goes first. */
        internal suspend fun seedAgain() {
            dataStore.edit { it.remove(VERSION_KEY) }
            seed()
        }

        internal suspend fun seed() {
            if ((dataStore.data.first()[VERSION_KEY] ?: 0) >= starterSet.version) return

            database.withTransaction { addMissingItems(clock.instant()) }
            dataStore.edit { it[VERSION_KEY] = starterSet.version }
        }

        private suspend fun addMissingItems(now: Instant) {
            val muscleGroups = database.muscleGroupDao()
            muscleGroups.insert(
                missing("muscle_group", starterSet.muscleGroups, muscleGroups::findIdsIncludingDeleted)
                    .map { (id, item) -> muscleGroup(id, item, now) },
            )
            val equipment = database.equipmentDao()
            equipment.insert(
                missing("equipment", starterSet.equipment, equipment::findIdsIncludingDeleted)
                    .map { (id, item) -> equipment(id, item, now) },
            )
            val variations = database.variationDao()
            variations.insert(
                missing("variation", starterSet.variations, variations::findIdsIncludingDeleted)
                    .map { (id, item) -> variation(id, item, now) },
            )
            val exercises = database.exerciseDao()
            val options = database.exerciseOptionDao()
            exercises.insert(
                missing("exercise", starterSet.exercises, exercises::findIdsIncludingDeleted)
                    .map { (id, item) -> exercise(id, item, now) },
            )
            options.insert(
                missing(
                    "exercise_equipment_option",
                    starterSet.exercises.flatMap { it.options },
                    options::findIdsIncludingDeleted,
                ).map { (id, item) -> option(id, item, now) },
            )
        }

        private fun exercise(
            id: String,
            item: StarterExercise,
            now: Instant,
        ) = ExerciseEntity(
            id = id,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
            localRevision = 1,
            movement = context.getString(item.movement),
            movementChangedAt = Instant.EPOCH,
            variation1Id = item.variation?.let { DefaultIds.of("variation", "variation.$it") },
            variation1IdChangedAt = Instant.EPOCH,
            variation2Id = null,
            variation2IdChangedAt = Instant.EPOCH,
            alsoKnownAs = item.alsoKnownAs?.let(context::getString),
            alsoKnownAsChangedAt = Instant.EPOCH,
            icon = null,
            iconChangedAt = Instant.EPOCH,
            trackingType = item.trackingType.code,
            trackingTypeChangedAt = Instant.EPOCH,
            primaryMuscleId = item.muscleId(0),
            primaryMuscleIdChangedAt = Instant.EPOCH,
            secondaryMuscleId = item.muscleId(1),
            secondaryMuscleIdChangedAt = Instant.EPOCH,
            tertiaryMuscleId = item.muscleId(2),
            tertiaryMuscleIdChangedAt = Instant.EPOCH,
            cooldownSeconds = DEFAULT_COOLDOWN_SECONDS,
            cooldownSecondsChangedAt = Instant.EPOCH,
            archived = false,
            archivedChangedAt = Instant.EPOCH,
            defaultKey = item.defaultKey,
            defaultKeyChangedAt = Instant.EPOCH,
        )

        private fun StarterExercise.muscleId(role: Int): String? =
            muscles.getOrNull(role)?.let { DefaultIds.of("muscle_group", "muscle.$it") }

        private fun option(
            id: String,
            item: StarterOption,
            now: Instant,
        ) = ExerciseEquipmentOptionEntity(
            id = id,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
            localRevision = 1,
            exerciseId = DefaultIds.of("exercise", "exercise.${item.exercise}"),
            exerciseIdChangedAt = Instant.EPOCH,
            equipmentId = DefaultIds.of("equipment", "equipment.${item.equipment}"),
            equipmentIdChangedAt = Instant.EPOCH,
            convention = item.convention.code,
            conventionChangedAt = Instant.EPOCH,
            position = item.position,
            positionChangedAt = Instant.EPOCH,
            pbMinReps = null,
            pbMinRepsChangedAt = Instant.EPOCH,
            pbMinDistanceM = null,
            pbMinDistanceMChangedAt = Instant.EPOCH,
            archived = false,
            archivedChangedAt = Instant.EPOCH,
            defaultKey = item.defaultKey,
            defaultKeyChangedAt = Instant.EPOCH,
        )

        private suspend fun <T : StarterItem> missing(
            table: String,
            items: List<T>,
            storedIds: suspend (List<String>) -> List<String>,
        ): Map<String, T> {
            val byId = items.associateBy { DefaultIds.of(table, it.defaultKey) }
            return byId - storedIds(byId.keys.toList()).toSet()
        }

        private fun muscleGroup(
            id: String,
            item: StarterMuscleGroup,
            now: Instant,
        ) = MuscleGroupEntity(
            id = id,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
            localRevision = 1,
            name = context.getString(item.name),
            nameChangedAt = Instant.EPOCH,
            recoverySeconds = recoverySeconds(DEFAULT_RECOVERY_HOURS),
            recoverySecondsChangedAt = Instant.EPOCH,
            archived = false,
            archivedChangedAt = Instant.EPOCH,
            defaultKey = item.defaultKey,
            defaultKeyChangedAt = Instant.EPOCH,
        )

        private fun equipment(
            id: String,
            item: StarterEquipment,
            now: Instant,
        ) = EquipmentEntity(
            id = id,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
            localRevision = 1,
            name = context.getString(item.name),
            nameChangedAt = Instant.EPOCH,
            defaultConvention = item.convention.code,
            defaultConventionChangedAt = Instant.EPOCH,
            defaultIncrementKg = item.incrementKg,
            defaultIncrementKgChangedAt = Instant.EPOCH,
            showInName = item.showInName,
            showInNameChangedAt = Instant.EPOCH,
            archived = false,
            archivedChangedAt = Instant.EPOCH,
            defaultKey = item.defaultKey,
            defaultKeyChangedAt = Instant.EPOCH,
        )

        private fun variation(
            id: String,
            item: StarterVariation,
            now: Instant,
        ) = VariationEntity(
            id = id,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
            localRevision = 1,
            name = context.getString(item.name),
            nameChangedAt = Instant.EPOCH,
            archived = false,
            archivedChangedAt = Instant.EPOCH,
            defaultKey = item.defaultKey,
            defaultKeyChangedAt = Instant.EPOCH,
        )

        internal companion object {
            val VERSION_KEY = intPreferencesKey("starter_set_version")
        }
    }
