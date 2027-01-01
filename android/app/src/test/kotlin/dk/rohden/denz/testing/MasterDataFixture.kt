package dk.rohden.denz.testing

import android.content.Context
import android.os.Looper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.gym.GymEntity
import dk.rohden.denz.data.gym.GymEquipmentEntity
import dk.rohden.denz.data.gym.GymInventoryRepository
import dk.rohden.denz.data.gym.GymPlateEntity
import dk.rohden.denz.data.gym.GymRepository
import dk.rohden.denz.data.gym.GymSupportReader
import dk.rohden.denz.data.gym.GymUnitHandler
import dk.rohden.denz.data.masterdata.EquipmentEntity
import dk.rohden.denz.data.masterdata.EquipmentRepository
import dk.rohden.denz.data.masterdata.ExerciseEntity
import dk.rohden.denz.data.masterdata.ExerciseEquipmentOptionEntity
import dk.rohden.denz.data.masterdata.ExerciseOptionRepository
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.masterdata.MuscleGroupEntity
import dk.rohden.denz.data.masterdata.MuscleGroupRepository
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.data.masterdata.VariationEntity
import dk.rohden.denz.data.masterdata.VariationRepository
import dk.rohden.denz.data.program.PlanSharing
import dk.rohden.denz.data.program.PlanWriter
import dk.rohden.denz.data.program.ProgramBlockEntity
import dk.rohden.denz.data.program.ProgramDayEntity
import dk.rohden.denz.data.program.ProgramEntity
import dk.rohden.denz.data.program.ProgramExerciseReferenceCheck
import dk.rohden.denz.data.program.ProgramPhaseEntity
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.program.ProgramSessionEntity
import dk.rohden.denz.data.program.ProgramSetEntity
import dk.rohden.denz.data.recovery.RecoveryInputsReader
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.data.user.LocalUserEdits
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.WeightConvention.Known.TOTAL_INCL_BAR
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.portable.data.DefaultBundle
import dk.rohden.denz.portable.data.DefaultContentRepository
import dk.rohden.denz.portable.data.ExerciseSharing
import dk.rohden.denz.portable.data.ExerciseUnitHandler
import dk.rohden.denz.portable.data.GymSharing
import dk.rohden.denz.portable.data.ShareFileStore
import dk.rohden.denz.settings.ui.SettingsPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.rules.ExternalResource
import org.robolectric.Shadows.shadowOf
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

/**
 * Real master data storage in memory, with a fixed clock and counted ids. A screen test uses it as a rule outside the
 * Compose rule, so that the database is closed only after the screen that reads it is gone.
 */
class MasterDataFixture(
    val clock: Clock = Clock.fixed(NOW, ZoneOffset.UTC),
    /** Told the SQL of every statement, for a test of what is read. */
    onQuery: ((String) -> Unit)? = null,
) : ExternalResource(),
    AutoCloseable {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    val database: DenzDatabase =
        Room
            .inMemoryDatabaseBuilder(context, DenzDatabase::class.java)
            .allowMainThreadQueries()
            .apply { if (onQuery != null) setQueryCallback({ sql, _ -> onQuery(sql) }, { it.run() }) }
            .build()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    /** The application scope of a program editor, apart from [scope], where some work never ends. */
    val editorScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    /** Whether an edit is still being checked or stored. */
    val editing: Boolean
        get() =
            editorScope.coroutineContext.job.children
                .any()
    private val dataStore = MemoryDataStore()
    private val generated = AtomicInteger()

    val queue = LocalUserWriteQueue(scope)
    val ids = IdGenerator { "group-${generated.incrementAndGet()}" }
    val repository = MuscleGroupRepository(database, queue, clock)
    val equipmentRepository = EquipmentRepository(database, queue, clock)
    val variationRepository = VariationRepository(database, queue, clock)

    /** Stands for the features that will refer to exercises; nothing is referred to until a test says so. */
    val references = FakeExerciseReferences()
    val exerciseRepository =
        ExerciseRepository(context, database, queue, clock, setOf(references, ProgramExerciseReferenceCheck(database)))
    val optionRepository = ExerciseOptionRepository(database, queue, clock, setOf(references))
    val importing by lazy { Importing(database, queue, clock, exerciseRepository, importer(), ids) }
    val exerciseHandler by lazy { importing.handlers.getValue("exercise") as ExerciseUnitHandler }
    val shareFiles = ShareFileStore(context, clock, Dispatchers.IO, scope)
    val sharing by lazy { ExerciseSharing(queue, exerciseHandler, shareFiles, Dispatchers.Default) }
    val preferences = UserPreferencesRepository(database, LocalUserRepository(database, clock, ids), clock)
    val gymHandler by lazy { importing.handlers.getValue("gym") as GymUnitHandler }
    val gymSharing by lazy { GymSharing(context, queue, gymHandler, shareFiles, Dispatchers.Default) }

    val defaultContent by lazy { DefaultContentRepository(database, queue, importer(), preferences, clock) }
    val gymRepository = GymRepository(database, preferences, queue, clock)
    val gymInventoryRepository = GymInventoryRepository(database, queue, clock)
    val programRepository = ProgramRepository(database, exerciseRepository, Dispatchers.Default)
    val planWriter = PlanWriter(database, queue, clock, ids)
    val users = LocalUserRepository(database, clock, ids)
    val localUserEdits by lazy { LocalUserEdits(users, preferences, queue) }
    val planSharing by lazy {
        PlanSharing(context, queue, database, programRepository, users, shareFiles, Dispatchers.Default)
    }
    val gymSupport = GymSupportReader(database, preferences, Dispatchers.Default)
    val recoveryInputsReader = RecoveryInputsReader(database, Dispatchers.Unconfined)

    fun storedPrograms(): List<ProgramEntity> =
        runBlocking(Dispatchers.IO) {
            database
                .programDao()
                .observeSummaries()
                .first()
                .map { checkNotNull(programRow(it.id)) }
        }

    fun programRow(id: String): ProgramEntity? =
        runBlocking(Dispatchers.IO) { database.programDao().findByIdIncludingDeleted(id) }

    fun insert(program: ProgramEntity) = runBlocking(Dispatchers.IO) { database.programDao().insert(program) }

    fun update(program: ProgramEntity) = runBlocking(Dispatchers.IO) { database.programDao().update(program) }

    fun insertPhases(vararg rows: ProgramPhaseEntity) =
        runBlocking(Dispatchers.IO) { database.planDao().insertPhases(rows.toList()) }

    fun insertDays(vararg rows: ProgramDayEntity) =
        runBlocking(Dispatchers.IO) { database.planDao().insertDays(rows.toList()) }

    fun insertSessions(vararg rows: ProgramSessionEntity) =
        runBlocking(Dispatchers.IO) { database.planDao().insertSessions(rows.toList()) }

    fun insertBlocks(vararg rows: ProgramBlockEntity) =
        runBlocking(Dispatchers.IO) { database.planDao().insertBlocks(rows.toList()) }

    fun insertSets(vararg rows: ProgramSetEntity) =
        runBlocking(Dispatchers.IO) { database.planDao().insertSets(rows.toList()) }

    fun useWeightUnit(unit: WeightUnit) = runBlocking(Dispatchers.IO) { preferences.setWeightUnit(unit) }

    /** The settings screen's preferences over this storage. */
    internal val settingsPreferences =
        object : SettingsPreferences {
            override fun observe() = preferences.observe()

            override suspend fun setWeightUnit(weightUnit: WeightUnit) = preferences.setWeightUnit(weightUnit)

            override suspend fun setDistanceUnit(distanceUnit: DistanceUnit) = preferences.setDistanceUnit(distanceUnit)

            override suspend fun setPbMinRepsDefault(reps: Int) = preferences.setPbMinRepsDefault(reps)

            override suspend fun setRecoveryMode(mode: dk.rohden.denz.domain.recovery.RecoveryMode) =
                preferences.setRecoveryMode(mode)

            override suspend fun setCrossProgramRecovery(enabled: Boolean) =
                preferences.setCrossProgramRecovery(enabled)
        }

    fun useDistanceUnit(unit: DistanceUnit) = runBlocking(Dispatchers.IO) { preferences.setDistanceUnit(unit) }

    fun usePbMinReps(reps: Int) = runBlocking(Dispatchers.IO) { preferences.setPbMinRepsDefault(reps) }

    fun preferencesRow() = runBlocking(Dispatchers.IO) { database.userPreferencesDao().findLive() }

    fun library() = runBlocking(Dispatchers.IO) { exerciseRepository.observe().first() }

    fun storedEquipment(): List<EquipmentEntity> = runBlocking(Dispatchers.IO) { database.equipmentDao().findLive() }

    fun equipmentNamed(name: String): EquipmentEntity? = storedEquipment().firstOrNull { it.name == name }

    fun equipmentRow(id: String): EquipmentEntity? =
        runBlocking(Dispatchers.IO) { database.equipmentDao().findByIdIncludingDeleted(id) }

    fun update(equipment: EquipmentEntity) = runBlocking(Dispatchers.IO) { database.equipmentDao().update(equipment) }

    fun storedVariations(): List<VariationEntity> = runBlocking(Dispatchers.IO) { database.variationDao().findLive() }

    fun variationNamed(name: String): VariationEntity? = storedVariations().firstOrNull { it.name == name }

    fun variationRow(id: String): VariationEntity? =
        runBlocking(Dispatchers.IO) { database.variationDao().findByIdIncludingDeleted(id) }

    fun update(variation: VariationEntity) = runBlocking(Dispatchers.IO) { database.variationDao().update(variation) }

    fun storedExercises(): List<ExerciseEntity> = runBlocking(Dispatchers.IO) { database.exerciseDao().findLive() }

    fun exerciseRow(id: String): ExerciseEntity? =
        runBlocking(Dispatchers.IO) { database.exerciseDao().findByIdIncludingDeleted(id) }

    fun storedOptions(): List<ExerciseEquipmentOptionEntity> =
        runBlocking(Dispatchers.IO) { database.exerciseOptionDao().findLive() }

    fun optionRow(id: String): ExerciseEquipmentOptionEntity? =
        runBlocking(Dispatchers.IO) { database.exerciseOptionDao().findByIdIncludingDeleted(id) }

    fun insert(vararg exercises: ExerciseEntity) =
        runBlocking(Dispatchers.IO) { database.exerciseDao().insert(exercises.toList()) }

    fun storedGyms(): List<GymEntity> = runBlocking(Dispatchers.IO) { database.gymDao().observeLive().first() }

    fun gymOverviews() = runBlocking(Dispatchers.IO) { gymRepository.observe().first() }

    fun insert(vararg gyms: GymEntity) = runBlocking(Dispatchers.IO) { database.gymDao().insert(gyms.toList()) }

    fun insert(vararg rows: GymEquipmentEntity) =
        runBlocking(Dispatchers.IO) { database.gymInventoryDao().insertEquipment(rows.toList()) }

    fun insert(vararg rows: GymPlateEntity) =
        runBlocking(Dispatchers.IO) { database.gymInventoryDao().insertPlates(rows.toList()) }

    fun gymRow(id: String): GymEntity? = runBlocking(Dispatchers.IO) { database.gymDao().findByIdIncludingDeleted(id) }

    fun gymEquipmentRows(vararg ids: String): List<GymEquipmentEntity> =
        runBlocking(Dispatchers.IO) { database.gymInventoryDao().findEquipmentIncludingDeleted(ids.toList()) }

    fun gymPlateRows(vararg ids: String): List<GymPlateEntity> =
        runBlocking(Dispatchers.IO) { database.gymInventoryDao().findPlatesIncludingDeleted(ids.toList()) }

    fun insert(vararg options: ExerciseEquipmentOptionEntity) =
        runBlocking(Dispatchers.IO) { database.exerciseOptionDao().insert(options.toList()) }

    fun update(exercise: ExerciseEntity) = runBlocking(Dispatchers.IO) { database.exerciseDao().update(exercise) }

    fun update(option: ExerciseEquipmentOptionEntity) =
        runBlocking(Dispatchers.IO) { database.exerciseOptionDao().update(option) }

    /** A chest exercise of the user's own, with one option. */
    fun addChestExercise(
        id: String,
        movement: String,
        equipment: String = "barbell",
        variation: String? = null,
    ) {
        exerciseRepository.saveMovement(
            id,
            movement,
            NewExercise(
                variationIds = listOfNotNull(variation?.let(::variationId)),
                muscleIds = listOf(defaultId("chest")),
                options = listOf(NewOption("$id-option", equipmentId(equipment), TOTAL_INCL_BAR, 0)),
            ),
        )
        awaitWrites()
    }

    /** As deleting an exercise does: its options go with it. */
    fun deleteExercise(id: String) {
        update(checkNotNull(exerciseRow(id)).copy(deletedAt = NOW))
        storedOptions().filter { it.exerciseId == id }.forEach { update(it.copy(deletedAt = NOW)) }
    }

    fun importer(bundle: DefaultBundle = DefaultBundle(context)) =
        defaultContentImporter(context, database, dataStore, queue, clock, bundle)

    /** Adds the default content, as the first launch does. */
    fun seed(bundle: DefaultBundle = DefaultBundle(context)) = runBlocking(Dispatchers.IO) { importer(bundle).import() }

    /** Returns once every write that was queued before is stored. */
    fun awaitWrites() = runBlocking(Dispatchers.IO) { queue.submit {} }

    fun stored(): List<MuscleGroupEntity> = runBlocking(Dispatchers.IO) { database.muscleGroupDao().findLive() }

    fun storedNamed(name: String): MuscleGroupEntity? = stored().firstOrNull { it.name == name }

    fun row(id: String): MuscleGroupEntity? =
        runBlocking(Dispatchers.IO) { database.muscleGroupDao().findByIdIncludingDeleted(id) }

    fun update(group: MuscleGroupEntity) = runBlocking(Dispatchers.IO) { database.muscleGroupDao().update(group) }

    fun archive(name: String) = update(checkNotNull(storedNamed(name)).copy(archived = true))

    fun delete(name: String) = update(checkNotNull(storedNamed(name)).copy(deletedAt = NOW))

    override fun after() = close()

    override fun close() {
        awaitWrites()
        editorScope.cancel()
        join(scope)
        database.close()
    }

    // What still runs here, such as the rest timer of a process, reads the database.
    private fun join(ended: CoroutineScope) {
        val job = ended.coroutineContext.job
        job.cancel()
        val deadline = System.currentTimeMillis() + JOIN_MILLIS
        while (!job.isCompleted) {
            check(System.currentTimeMillis() < deadline) { "Work outlived the test" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(1)
        }
    }

    companion object {
        private const val JOIN_MILLIS = 10_000L
        val NOW: Instant = Instant.parse("2026-12-20T08:00:00Z")

        fun defaultId(slug: String) = DefaultIds.of("muscle_group", "muscle.$slug")

        fun equipmentId(slug: String) = DefaultIds.of("equipment", "equipment.$slug")

        fun variationId(slug: String) = DefaultIds.of("variation", "variation.$slug")

        fun exerciseId(slug: String) = DefaultIds.of("exercise", "exercise.$slug")

        fun optionId(
            exercise: String,
            equipment: String,
            convention: String,
        ) = DefaultIds.of("exercise_equipment_option", "option.$exercise.$equipment.$convention")
    }
}
