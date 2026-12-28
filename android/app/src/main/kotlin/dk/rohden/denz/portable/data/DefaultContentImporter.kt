package dk.rohden.denz.portable.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.gym.GymUnitHandler
import dk.rohden.denz.data.masterdata.DefaultContent
import dk.rohden.denz.data.masterdata.NewEquipment
import dk.rohden.denz.data.masterdata.newEquipment
import dk.rohden.denz.data.masterdata.newExercise
import dk.rohden.denz.data.masterdata.newGroup
import dk.rohden.denz.data.masterdata.newOption
import dk.rohden.denz.data.masterdata.newVariation
import dk.rohden.denz.data.masterdata.unlessWriteFails
import dk.rohden.denz.data.program.PlanImports
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.IoDispatcher
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.recoveryHours
import dk.rohden.denz.domain.portable.DEFAULTS_FORMAT
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.ReadResult
import dk.rohden.denz.domain.portable.readPortableFile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Adds the default items that are missing, once per bundle version. An item with its id, deleted or edited, is left as
 * it is, and an added item has change time 0 in every field, so that any chosen value wins over it.
 */
@Singleton
class DefaultContentImporter
    @Inject
    constructor(
        private val bundle: DefaultBundle,
        private val database: DenzDatabase,
        private val dataStore: DataStore<Preferences>,
        private val queue: LocalUserWriteQueue,
        private val gyms: GymUnitHandler,
        private val plans: PlanImports,
        private val clock: Clock,
        @IoDispatcher private val dispatcher: CoroutineDispatcher,
    ) : DefaultContent {
        @Volatile
        private var readContent: PortableFileV3? = null

        override val firstImportDone: Flow<Boolean>
            get() = dataStore.data.map { (it[VERSION_KEY] ?: 0) > 0 }

        private val failed = MutableStateFlow(false)
        override val importFailed: StateFlow<Boolean> = failed.asStateFlow()

        override suspend fun keys(): Set<String> {
            val file = content() ?: return emptySet()
            val named = file.muscleGroups + file.equipment + file.variations
            return (named.map { it.defaultKey } + file.exercises.map { it.defaultKey }).filterNotNull().toSet()
        }

        /** Imports in the background, in turn with the other writes. */
        fun start() =
            queue.enqueue {
                // When it fails, the next start tries again.
                unlessWriteFails { import() }
            }

        override suspend fun importAgain() {
            // The marker survives the erasing of the local data, so it goes first.
            dataStore.edit { it.remove(VERSION_KEY) }
            import()
        }

        internal suspend fun import() {
            var imported = false
            try {
                imported = importNewVersion()
            } finally {
                failed.value = !imported
            }
        }

        /** Adds the missing default items. For a caller that is in a transaction. */
        internal suspend fun addMissing() {
            content()?.let { addMissingItems(it, clock.instant()) }
        }

        /** False when the bundle cannot be read. */
        private suspend fun importNewVersion(): Boolean {
            val upToDate = (dataStore.data.first()[VERSION_KEY] ?: 0) >= bundle.version
            val file = if (upToDate) null else content()
            if (file != null) {
                database.withTransaction { addMissingItems(file, clock.instant()) }
                dataStore.edit { it[VERSION_KEY] = bundle.version }
            }
            return upToDate || file != null
        }

        /** Null when the bundle fails a check, which the build's tests rule out. */
        private suspend fun content(): PortableFileV3? =
            readContent ?: withContext(dispatcher) {
                val result = readPortableFile(bundle.bytes(), emptySet(), DEFAULTS_FORMAT)
                (result as? ReadResult.Accepted)?.content?.file
            }.also { readContent = it }

        private suspend fun addMissingItems(
            file: PortableFileV3,
            now: Instant,
        ) {
            val muscleIds = ids("muscle_group", file.muscleGroups) { it.ref to it.defaultKey }
            val equipmentIds = ids("equipment", file.equipment) { it.ref to it.defaultKey }
            val variationIds = ids("variation", file.variations) { it.ref to it.defaultKey }
            val exerciseIds = ids("exercise", file.exercises) { it.ref to it.defaultKey }
            val idsByRef = muscleIds + equipmentIds + variationIds

            val muscleGroups = database.muscleGroupDao()
            muscleGroups.insert(
                missing(file.muscleGroups, { muscleIds.getValue(it.ref) }, muscleGroups::findIdsIncludingDeleted)
                    .map { (id, item) ->
                        val hours = recoveryHours(item.recoverySeconds.toDouble())
                        newGroup(id, item.name, hours, now, Instant.EPOCH, item.defaultKey)
                    },
            )
            val equipment = database.equipmentDao()
            equipment.insert(
                missing(file.equipment, { equipmentIds.getValue(it.ref) }, equipment::findIdsIncludingDeleted)
                    .map { (id, item) ->
                        val values =
                            NewEquipment(
                                WeightConvention.fromCode(item.defaultConvention),
                                item.defaultIncrementKg,
                                item.showInName,
                            )
                        newEquipment(id, item.name, values, now, Instant.EPOCH, item.defaultKey)
                    },
            )
            val variations = database.variationDao()
            variations.insert(
                missing(file.variations, { variationIds.getValue(it.ref) }, variations::findIdsIncludingDeleted)
                    .map { (id, item) -> newVariation(id, item.name, now, Instant.EPOCH, item.defaultKey) },
            )

            val new =
                file.exercises.map { item ->
                    val exercise =
                        item.newExercise(
                            idOf = idsByRef::getValue,
                            optionId = { DefaultIds.of("exercise_equipment_option", checkNotNull(it.defaultKey)) },
                            optionKey = { it.defaultKey },
                        )
                    Triple(exerciseIds.getValue(item.ref), item, exercise)
                }
            val exercises = database.exerciseDao()
            exercises.insert(
                missing(new, { it.first }, exercises::findIdsIncludingDeleted)
                    .map { (id, row) ->
                        val (_, item, exercise) = row
                        newExercise(id, item.movement, exercise, now, Instant.EPOCH, item.defaultKey)
                    },
            )
            val options = database.exerciseOptionDao()
            options.insert(
                missing(
                    new.flatMap { (exerciseId, _, exercise) -> exercise.options.map { exerciseId to it } },
                    { it.second.id },
                    options::findIdsIncludingDeleted,
                ).map { (_, row) -> newOption(row.first, row.second, now, Instant.EPOCH) },
            )
            addMissingAggregates(file, now)
        }

        // Gyms and programs, each of which its own writer adds with everything in it.
        private suspend fun addMissingAggregates(
            file: PortableFileV3,
            now: Instant,
        ) {
            gyms.addMissingDefaults(file, now)
            plans.addMissingDefaults(file, now)
        }

        // Every item of the bundle has a key, which the build's tests make sure of.
        private fun <T> ids(
            table: String,
            items: List<T>,
            refAndKey: (T) -> Pair<String, String?>,
        ): Map<String, String> =
            items.map(refAndKey).associate { (ref, key) -> ref to DefaultIds.of(table, checkNotNull(key)) }

        /** The [items] by id whose id no row has, deleted rows included. */
        private suspend fun <T> missing(
            items: List<T>,
            id: (T) -> String,
            storedIds: suspend (List<String>) -> List<String>,
        ): Map<String, T> {
            val byId = items.associateBy(id)
            return byId - storedIds(byId.keys.toList()).toSet()
        }

        internal companion object {
            val VERSION_KEY = intPreferencesKey("default_content_version")
        }
    }
