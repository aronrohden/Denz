package dk.rohden.denz.testing

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.data.gym.GymWeights
import dk.rohden.denz.data.program.start
import dk.rohden.denz.data.records.RecordsRepository
import dk.rohden.denz.data.recovery.ProjectedSession
import dk.rohden.denz.data.recovery.ProjectedSessionsSource
import dk.rohden.denz.data.recovery.RecoveryInputsReader
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.data.timer.RestAlerter
import dk.rohden.denz.data.timer.RestEndAlarm
import dk.rohden.denz.data.timer.RestInfoSource
import dk.rohden.denz.data.timer.RestTimerController
import dk.rohden.denz.data.timer.RestTimerStore
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.data.workout.HistoryReader
import dk.rohden.denz.data.workout.InstallId
import dk.rohden.denz.data.workout.MachineNoteRepository
import dk.rohden.denz.data.workout.WorkoutLoggingBridgeImpl
import dk.rohden.denz.data.workout.WorkoutRepository
import dk.rohden.denz.data.workout.WorkoutStarter
import dk.rohden.denz.data.workout.WorkoutWriter
import dk.rohden.denz.domain.recovery.RecoveryExecutionCheck
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.notifications.DenzPendingIntents
import dk.rohden.denz.notifications.NotificationChannels
import dk.rohden.denz.notifications.NotificationGate
import dk.rohden.denz.notifications.NotificationPermission
import dk.rohden.denz.notifications.NotificationPoster
import dk.rohden.denz.notifications.NotificationPrefs
import dk.rohden.denz.notifications.pinned.PinnedActionHandler
import dk.rohden.denz.notifications.pinned.PinnedCardRenderer
import dk.rohden.denz.notifications.pinned.PinnedDismissal
import dk.rohden.denz.notifications.pinned.PinnedSessionPublisher
import dk.rohden.denz.notifications.pinned.SessionInteractions
import dk.rohden.denz.sync.data.FirstFrame
import dk.rohden.denz.sync.data.UndoWindow
import dk.rohden.denz.workout.ui.WorkoutGymReader
import dk.rohden.denz.workout.ui.WorkoutRecoveryCheck
import dk.rohden.denz.workout.ui.WorkoutRecoveryReader
import dk.rohden.denz.workout.ui.WorkoutViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.time.LocalDate
import java.time.ZoneId

/**
 * Workout logging over the real storage of [data]. With a [harness] the main dispatcher is its test dispatcher, so
 * suspending calls go through [await]. Screen tests have none.
 */
private const val STORED_MILLIS = 5_000L

@OptIn(ExperimentalCoroutinesApi::class)
internal class WorkoutFixture(
    val data: MasterDataFixture,
    val harness: ViewModelHarness? = null,
    var zone: ZoneId = ZoneId.of("Europe/Copenhagen"),
) {
    private val dataStore = MemoryDataStore()

    /** Outlives [endProcess], as the file does. */
    val deviceState = HookedDataStore(MemoryDataStore())
    val restTimers = RestTimerStore(deviceState)

    /** The app as a whole, in front until a test says otherwise. */
    val process = TestProcess()

    // The stores follow the database and answer on the main dispatcher.
    private val storeScope =
        CoroutineScope(
            SupervisorJob(
                data.scope.coroutineContext.job
                    .takeIf { harness == null },
            ) + Dispatchers.Unconfined,
        ).also { harness?.endOnClose(it) }
    private var processScope = newProcessScope()
    val installId = InstallId(dataStore, data.ids)
    val writer = WorkoutWriter(data.database, data.queue, data.clock)
    var store = newStore()
        private set
    lateinit var restInfo: RestInfoSource
        private set
    val device = memoryDevicePreferences()
    val notificationPrefs = NotificationPrefs(MemoryDataStore())
    val notificationGate =
        NotificationGate(
            ApplicationProvider.getApplicationContext(),
            notificationPrefs,
            process.lifecycle,
            Dispatchers.Unconfined,
        )
    val notificationPermission =
        NotificationPermission(deviceState, notificationPrefs, notificationGate, Dispatchers.Unconfined)
    val dismissal = PinnedDismissal(deviceState)
    val interactions = SessionInteractions(dismissal, storeScope)
    var rest = newRest()
        private set
    var starter = newStarter()
        private set
    val bridge = WorkoutLoggingBridgeImpl(data.database, store, starter)

    fun poster(dispatcher: CoroutineDispatcher = Dispatchers.Default) =
        NotificationPoster(
            ApplicationProvider.getApplicationContext(),
            notificationPrefs,
            notificationGate,
            NotificationChannels(ApplicationProvider.getApplicationContext()),
            dispatcher,
        )

    /** The pinned card of the process there is now. It is not started. */
    fun pinnedSession(
        firstFrame: FirstFrame = FirstFrame(),
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        posterDispatcher: CoroutineDispatcher = Dispatchers.Default,
    ): PinnedSessionPublisher {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return PinnedSessionPublisher(
            store,
            rest,
            notificationGate,
            dismissal,
            data.exerciseRepository,
            HistoryReader(data.database, Dispatchers.Default),
            PinnedCardRenderer(context, poster(posterDispatcher), DenzPendingIntents(context)),
            firstFrame,
            data.clock,
            processScope,
            dispatcher,
        )
    }

    /** The buttons of the card [publisher] keeps, in the process there is now. */
    fun pinnedActions(publisher: PinnedSessionPublisher = pinnedSession()) =
        PinnedActionHandler(
            store,
            rest,
            HistoryReader(data.database, Dispatchers.Default),
            data.queue,
            interactions,
            publisher,
        )

    val repository = WorkoutRepository(data.database, writer, data.clock)

    fun records(dispatcher: CoroutineDispatcher = Dispatchers.Main) =
        RecordsRepository(data.database, data.exerciseRepository, dispatcher)

    /** The workout screen of [workoutId], registered with and collected until the [harness] closes. */
    fun workoutViewModel(
        workoutId: String,
        records: RecordsRepository = records(),
        dispatcher: CoroutineDispatcher = Dispatchers.Main,
    ): WorkoutViewModel {
        val viewModel =
            checkNotNull(harness).register(
                "workout",
                WorkoutViewModel(
                    SavedStateHandle(mapOf("workoutId" to workoutId)),
                    store,
                    ClosedWorkouts(store),
                    UndoWindow(ApplicationProvider.getApplicationContext<Context>()),
                    data.exerciseRepository,
                    data.programRepository,
                    WorkoutGymReader(data.gymRepository, GymWeights(data.database, data.preferences, Dispatchers.Main)),
                    HistoryReader(data.database, Dispatchers.Main),
                    records,
                    recovery(),
                    MachineNoteRepository(data.database, data.queue, data.clock),
                    device,
                    rest,
                    notificationPermission,
                    interactions,
                    data.ids,
                    dispatcher,
                ),
            )
        data.scope.launch { viewModel.uiState.collect {} }
        return viewModel
    }

    /** Forgets everything held in memory, as when the process ends. The writes are stored first. */
    fun endProcess(whileGone: () -> Unit = {}) {
        data.awaitWrites()
        runBlocking { withTimeout(STORED_MILLIS) { deviceState.data.first { storesTheRest() } } }
        processScope.cancel()
        whileGone()
        processScope = newProcessScope()
        store = newStore()
        rest = newRest()
        starter = newStarter()
    }

    /** Returns once nothing that lives as long as the process runs any more. */
    fun stopProcess() =
        runBlocking {
            processScope.coroutineContext.job
                .cancelAndJoin()
        }

    // Read as at its start, as a test may have moved the clock meanwhile.
    private suspend fun storesTheRest() =
        restTimers.load(rest.state.value?.startedAt ?: data.clock.instant()) == rest.state.value

    private fun newProcessScope(): CoroutineScope {
        val context = (if (harness == null) data.scope else storeScope).coroutineContext
        return CoroutineScope(context + SupervisorJob(context[Job]))
    }

    /** The rest timer of [store], started as the app starts it. */
    private fun newRest(): RestTimerController {
        restInfo = RestInfoSource(store, data.exerciseRepository, Dispatchers.Default, processScope)
        val alerter = RestAlerter(ApplicationProvider.getApplicationContext(), device, Dispatchers.Unconfined)
        return RestTimerController(
            store,
            restInfo,
            restTimers,
            alerter,
            RestEndAlarm(
                ApplicationProvider.getApplicationContext(),
                DenzPendingIntents(ApplicationProvider.getApplicationContext()),
                data.clock,
            ),
            data.clock,
            process.lifecycle,
            processScope,
        ).apply { start() }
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
}
