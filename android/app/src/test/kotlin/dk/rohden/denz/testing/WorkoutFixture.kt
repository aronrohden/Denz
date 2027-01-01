package dk.rohden.denz.testing

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.data.program.start
import dk.rohden.denz.data.recovery.ProjectedSession
import dk.rohden.denz.data.recovery.ProjectedSessionsSource
import dk.rohden.denz.data.recovery.RecoveryInputsReader
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.data.timer.RestInfoSource
import dk.rohden.denz.data.timer.RestTimerController
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.InstallId
import dk.rohden.denz.data.workout.WorkoutLoggingBridgeImpl
import dk.rohden.denz.data.workout.WorkoutRepository
import dk.rohden.denz.data.workout.WorkoutStarter
import dk.rohden.denz.data.workout.WorkoutWriter
import dk.rohden.denz.domain.recovery.RecoveryExecutionCheck
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.workout.ui.WorkoutRecoveryCheck
import dk.rohden.denz.workout.ui.WorkoutRecoveryReader
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.ZoneId

/**
 * Workout logging over the real storage of [data]. With a [harness] the main dispatcher is its test dispatcher, so
 * suspending calls go through [await]. Screen tests have none.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class WorkoutFixture(
    val data: MasterDataFixture,
    val harness: ViewModelHarness? = null,
    var zone: ZoneId = ZoneId.of("Europe/Copenhagen"),
) {
    private val dataStore = InstallDataStore()

    // The stores follow the database and answer on the main dispatcher.
    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also { harness?.endOnClose(it) }
    val installId = InstallId(dataStore, data.ids)
    val writer = WorkoutWriter(data.database, data.queue, data.clock)
    var store = newStore()
        private set
    lateinit var restInfo: RestInfoSource
        private set
    var rest = newRest()
        private set
    var starter = newStarter()
        private set
    val bridge = WorkoutLoggingBridgeImpl(data.database, store, starter)
    val repository = WorkoutRepository(data.database, writer, data.clock)
    val device = memoryDevicePreferences()

    /** Forgets everything held in memory, as when the process ends. The writes are stored first. */
    fun endProcess() {
        data.awaitWrites()
        store = newStore()
        rest = newRest()
        starter = newStarter()
    }

    /** The rest timer of [store], started as the app starts it. */
    private fun newRest(): RestTimerController {
        val scope = if (harness == null) data.scope else storeScope
        restInfo = RestInfoSource(store, data.exerciseRepository, Dispatchers.Default, scope)
        return RestTimerController(store, restInfo, data.clock, scope).apply { start() }
    }

    private fun newStarter() =
        WorkoutStarter(
            data.database,
            store,
            data.programRepository,
            installId,
            data.ids,
            data.clock,
            ScheduleZoneProvider { zone },
            ApplicationProvider.getApplicationContext<Context>(),
        )

    /** The recovery check of a workout, over the stored recovery inputs and the logged workouts. */
    fun recovery(
        projected: ProjectedSessionsSource = NoProjectedSessions,
        dispatcher: CoroutineDispatcher = Dispatchers.Main,
        check: WorkoutRecoveryCheck = RecoveryExecutionCheck::check,
    ) = WorkoutRecoveryReader(
        RecoveryInputsReader(data.database, dispatcher),
        bridge,
        projected,
        data.programRepository,
        check,
    )

    /** As after a process start. */
    fun newStore() =
        ActiveWorkoutStore(
            data.database,
            writer,
            installId,
            data.clock,
            if (harness ==
                null
            ) {
                data.scope
            } else {
                storeScope
            },
        )

    fun <T> await(block: suspend () -> T): T {
        val result = data.scope.async { block() }
        if (harness == null) return runBlocking { result.await() }
        harness.awaitTrue { result.isCompleted }
        return result.getCompleted()
    }

    fun <T> first(flow: Flow<T>): T = await { flow.first() }

    fun stored(id: String) = runBlocking { data.database.workoutDao().findIncludingDeleted(id) }

    /** "Strength" with "Push" on its first day: two working sets of the press, then one of the fly. */
    fun startStrength(startDay: LocalDate = LocalDate.now(data.clock)): OccurrenceKey {
        data.seed()
        data.addChestExercise("press", "Bench press")
        data.addChestExercise("fly", "Chest fly", equipment = "dumbbell")
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("base", "strength", name = "Base"))
        data.insertDays(dayRow("push-day", "strength", "base", position = 0))
        data.insertDays(dayRow("rest", "strength", "base", position = 1, rest = true))
        data.insertSessions(sessionRow("push", "strength", "push-day", name = "Push"))
        data.insertBlocks(blockRow("press-block", "strength", "push", "press").copy(notes = "Slow"))
        data.insertBlocks(blockRow("fly-block", "strength", "push", "fly", position = 1))
        data.insertSets(
            setRow("press-1", "strength", "press-block"),
            setRow("press-2", "strength", "press-block", position = 1),
            setRow("fly-1", "strength", "fly-block"),
        )
        check(await { data.planWriter.start("strength", startDay).await() })
        val run =
            runBlocking {
                data.database
                    .programRunDao()
                    .findLiveForProgram("strength")
                    .single()
            }
        return OccurrenceKey(run.id, SlotKey("base", 0, "push-day"), "push")
    }

    private object NoProjectedSessions : ProjectedSessionsSource {
        override fun observeUpcoming(
            from: LocalDate,
            days: Int,
        ): Flow<List<ProjectedSession>> = flowOf(emptyList())
    }

    private class InstallDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }
}
