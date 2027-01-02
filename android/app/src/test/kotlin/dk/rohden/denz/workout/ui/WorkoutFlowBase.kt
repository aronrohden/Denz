package dk.rohden.denz.workout.ui

import android.content.Context
import android.os.Looper
import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.R
import dk.rohden.denz.calendar.ui.CalendarViewMode
import dk.rohden.denz.calendar.ui.CalendarViewModel
import dk.rohden.denz.calendar.ui.SessionPreviewViewModel
import dk.rohden.denz.data.gym.GymWeights
import dk.rohden.denz.data.progress.MilestoneStore
import dk.rohden.denz.data.progress.NoRecentAchievements
import dk.rohden.denz.data.progress.ProgressRepository
import dk.rohden.denz.data.progress.TrendRepository
import dk.rohden.denz.data.progress.WorkoutAggregateStore
import dk.rohden.denz.data.records.RecordsRepository
import dk.rohden.denz.data.schedule.DayTicker
import dk.rohden.denz.data.schedule.ScheduleRecoveryAdapter
import dk.rohden.denz.data.schedule.ScheduleRepository
import dk.rohden.denz.data.schedule.ScheduleResumeEvents
import dk.rohden.denz.data.schedule.ScheduleWriter
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.data.summary.NoBodyCard
import dk.rohden.denz.data.summary.NoSessionAchievements
import dk.rohden.denz.data.summary.NoSessionGoalProgress
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.data.workout.HistoryReader
import dk.rohden.denz.data.workout.MachineNoteRepository
import dk.rohden.denz.data.workout.NoBodyweight
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.PROGRESS_STRIP_TAG
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.domain.workout.CurrentRules
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.exercises.ui.ExercisePickerViewModel
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.home.ui.StoreHomeSchedule
import dk.rohden.denz.home.ui.StoreHomeWorkouts
import dk.rohden.denz.logdetail.ui.LogDetailViewModel
import dk.rohden.denz.navigation.DenzApp
import dk.rohden.denz.navigation.LogDetailRoute
import dk.rohden.denz.navigation.PlanGraph
import dk.rohden.denz.navigation.ProvideWorkoutUndo
import dk.rohden.denz.navigation.SessionPreviewDestination
import dk.rohden.denz.navigation.TrendViewModelProviders
import dk.rohden.denz.navigation.WorkoutRoute
import dk.rohden.denz.navigation.WorkoutSummaryRoute
import dk.rohden.denz.navigation.forTrend
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.progress.ui.AllExercisesViewModel
import dk.rohden.denz.progress.ui.ProgressViewModel
import dk.rohden.denz.progress.ui.TrendViewModel
import dk.rohden.denz.schedule.ui.ScheduleActions
import dk.rohden.denz.schedule.ui.StartActions
import dk.rohden.denz.summary.ui.WorkoutSummaryViewModel
import dk.rohden.denz.sync.data.UndoWindow
import dk.rohden.denz.testing.FakeHomeStores
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MemoryDataStore
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SharingScopes
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.emptyExercisesViewModel
import dk.rohden.denz.testing.emptyGymsViewModel
import dk.rohden.denz.testing.emptyProgramsViewModel
import dk.rohden.denz.testing.importViewModel
import dk.rohden.denz.testing.memoryDevicePreferences
import dk.rohden.denz.testing.muscleGroupEditorViewModel
import dk.rohden.denz.testing.muscleGroupsViewModel
import dk.rohden.denz.testing.rememberProfileViewModel
import dk.rohden.denz.testing.rememberSettingsViewModel
import dk.rohden.denz.testing.string
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.ZoneOffset

private const val TIMEOUT_MILLIS = 5_000L
private const val ELAPSED_AT_START = "00:00"

/** The app over real storage, for journeys through the workout, on a phone's screen. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
internal abstract class WorkoutFlowBase {
    /** The time of the storage and the rest timer, which a test can move on. */
    internal val clock = MutableClock(MasterDataFixture.NOW)

    @get:Rule(order = 0)
    val data = MasterDataFixture(clock)

    @get:Rule(order = 1)
    internal val sharing = SharingScopes()

    @get:Rule(order = 2)
    val rule = createComposeRule()

    protected lateinit var navController: NavHostController
    protected lateinit var backDispatcher: OnBackPressedDispatcher
    protected lateinit var view: View
    internal var workoutModel: WorkoutViewModel? = null

    /** Set before the app is shown, to restore it later as after the process has ended. */
    protected var restoration: StateRestorationTester? = null

    /** Set to have the session preview warn about recovery, as Home does. */
    protected open val previewRecovery: ScheduleRecoveryAdapter? = null
    protected val closed by lazy { ClosedWorkouts(workouts.store) }

    protected val workouts by lazy { WorkoutFixture(data, zone = ZoneOffset.UTC) }
    protected val schedules by lazy {
        ScheduleRepository(
            database = data.database,
            programs = data.programRepository,
            ticker =
                dayTicker(),
            workoutLogging = workouts.bridge,
            dispatcher = Dispatchers.Default,
            calculateProjection =
                { skeleton, run, today, horizon, zone, decisions, performed ->
                    ScheduleProjector.project(skeleton, run, today, horizon, zone, decisions, performed)
                },
            sharingScope = sharing.create(),
        )
    }

    private fun dayTicker() =
        DayTicker(
            ApplicationProvider.getApplicationContext(),
            data.clock,
            Dispatchers.Default,
            ScheduleZoneProvider { ZoneOffset.UTC },
            ScheduleResumeEvents { {} },
        )

    protected val actions by lazy {
        ScheduleActions(
            schedules,
            ScheduleWriter(data.database, data.queue, data.clock, data.planWriter),
            data.clock,
            data.ids,
            data.scope,
        )
    }

    protected fun openList() {
        rule.onNodeWithTag(PROGRESS_STRIP_TAG).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodesWithTag(EXERCISE_LIST_TAG).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    protected fun listRow(name: String) =
        rule.onNode(hasContentDescription(name) and hasAnyAncestor(hasTestTag(EXERCISE_LIST_TAG)))

    protected fun pick(name: String) {
        awaitText(string(R.string.exercise_picker_title))
        rule.onNode(hasSetTextAction() and hasText(string(R.string.exercise_search_label))).performTextReplacement(name)
        val row = hasContentDescription(name) and hasClickAction() and hasAnyAncestor(isDialog())
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(row)[0].performClick()
    }

    protected fun exerciseIds() =
        workouts.store.workout.value
            ?.exercises
            ?.map { it.exerciseId }

    protected fun currentExercise() =
        workouts.store.workout.value
            ?.let(CurrentRules::currentExercise)
            ?.exerciseId

    protected fun startPushFromPlan() {
        showPlan()
        val session = string(R.string.calendar_session_heading, "Strength", "Push")
        awaitText(session)
        rule.onNodeWithText(session).performClick()
        awaitText(string(R.string.program_start))
        rule.onNodeWithText(string(R.string.program_start)).performClick()
        awaitWorkoutScreen()
        awaitExercise("Barbell Bench press")
    }

    /** A quick workout with one added exercise of [sets] sets and no targets. */
    protected fun startQuickWithSets(sets: Int) {
        showPlan()
        rule.navigationItem(R.string.home_title).performClick()
        awaitText(string(R.string.workout_start_empty))
        rule.onNodeWithText(string(R.string.workout_start_empty)).performClick()
        awaitText(string(R.string.workout_no_exercises))
        rule.runOnIdle {
            workouts.store.apply(
                AddExercise(
                    WorkoutExercise(
                        id = "added",
                        position = 0,
                        exerciseId = "press",
                        optionId = "press-option",
                        plannedOptionId = null,
                        blockId = null,
                        trackingType = TrackingType.Known.REPS_WEIGHT,
                        convention = WeightConvention.Known.TOTAL_INCL_BAR,
                        sets = List(sets) { WorkoutSet("added-$it", it, SetKind.Known.WORKING) },
                    ),
                ),
            )
        }
        awaitExercise("Barbell Bench press")
    }

    protected fun startFromHome() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        startQuickWithSets(8)
    }

    protected fun storedSets() =
        workouts.store.workout.value
            ?.exercises
            ?.flatMap { it.sets }
            .orEmpty()

    protected fun statuses() = storedSets().map { it.status }

    protected fun isEnabled(text: String) =
        rule
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .config
            .contains(SemanticsProperties.Disabled)
            .not()

    protected inline fun <reified T : Any> awaitDestination() =
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.waitForIdle()
            navController.currentDestination?.hasRoute<T>() == true
        }

    protected fun awaitTag(tag: String) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    protected fun awaitText(text: String) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    /**
     * The node with [text] once it is there. The screen's state is put together on a background dispatcher, which
     * waiting for idle does not wait for.
     */
    protected fun awaitShown(
        text: String,
        substring: Boolean = false,
    ): SemanticsNodeInteraction {
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule
                .onAllNodesWithText(text, substring = substring, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        return rule.onNodeWithText(text, substring = substring, useUnmergedTree = true)
    }

    /** For what is stored after a read, which reading the store alone does not wait for. */
    protected fun awaitStored(condition: () -> Boolean) =
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.waitForIdle()
            condition()
        }

    protected fun awaitWorkoutScreen() =
        rule.waitUntil(TIMEOUT_MILLIS) {
            // Reading the back stack alone does not run the main looper.
            rule.waitForIdle()
            navController.currentDestination?.hasRoute<WorkoutRoute>() == true
        }

    protected fun awaitExercise(name: String) =
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.onAllNodesWithContentDescription(name).fetchSemanticsNodes().isNotEmpty()
        }

    protected fun showPlan() {
        val calendar =
            sharing.end(
                CalendarViewModel(
                    schedules,
                    memoryDevicePreferences(),
                    Dispatchers.Unconfined,
                    workouts.bridge,
                    actions,
                    clock = data.clock,
                ),
            )
        calendar.setViewMode(CalendarViewMode.LIST)
        val app: @Composable () -> Unit = {
            view = LocalView.current
            backDispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            navController = rememberNavController()
            DenzTheme {
                ProvideRegionalSettings {
                    val regional = LocalRegionalSettings.current
                    CompositionLocalProvider(
                        LocalRegionalSettings provides regional.copy(datePattern = "EEEE, d MMMM yyyy"),
                    ) {
                        ProvideViewModelStore {
                            ProvideWorkoutUndo(closed) {
                                DenzApp(
                                    navController = navController,
                                    homeViewModelProvider = { homeViewModel() },
                                    progressViewModelProvider = { progressViewModel() },
                                    trendViewModelProviders =
                                        TrendViewModelProviders(
                                            trend = { trendViewModel(it) },
                                            allExercises = { allExercisesViewModel() },
                                            selected = { entry, key -> selectedTrend(entry, key) },
                                        ),
                                    profileViewModelProvider = { rememberProfileViewModel() },
                                    exercisesViewModelProvider = { emptyExercisesViewModel() },
                                    gymsViewModelProvider = { emptyGymsViewModel() },
                                    muscleGroupsViewModelProvider = { muscleGroupsViewModel(data) },
                                    muscleGroupEditorViewModelProvider = { muscleGroupEditorViewModel(data) },
                                    programsViewModelProvider = { emptyProgramsViewModel() },
                                    calendarViewModelProvider = { remember(it) { calendar } },
                                    sessionPreviewViewModelProvider = { previewViewModel(it) },
                                    workoutViewModelProvider = { workoutViewModel(it) },
                                    logDetailViewModelProvider = { logDetailViewModel(it) },
                                    summaryViewModelProvider = { summaryViewModel(it) },
                                    settingsViewModelProvider = { rememberSettingsViewModel(null, null) },
                                    miniBarViewModelProvider = { miniBarViewModel() },
                                    exercisePickerViewModelProvider = { pickerViewModel() },
                                    importViewModelProvider = { importViewModel(data) },
                                )
                            }
                        }
                    }
                }
            }
        }
        restoration?.setContent(app) ?: rule.setContent(app)
        rule.runOnIdle { navController.navigate(PlanGraph) }
    }

    /** A restored screen gets view models that hold nothing, as in a new process. */
    @Composable
    private fun ProvideViewModelStore(content: @Composable () -> Unit) {
        if (restoration == null) return content()
        val owner =
            remember {
                object : ViewModelStoreOwner {
                    override val viewModelStore = ViewModelStore()
                }
            }
        CompositionLocalProvider(LocalViewModelStoreOwner provides owner, content = content)
    }

    private val milestones = MilestoneStore(MemoryDataStore())

    @Composable
    private fun progressViewModel(): ProgressViewModel =
        viewModel {
            ProgressViewModel(
                progressRepository(),
                RecordsRepository(data.database, data.exerciseRepository, Dispatchers.Default),
                data.preferences,
                schedules,
                workouts.bridge,
                NoRecentAchievements(),
                milestones,
                Dispatchers.Default,
            )
        }

    @Composable
    private fun trendViewModel(entry: NavBackStackEntry): TrendViewModel =
        viewModel(entry) { trendViewModel(entry.savedStateHandle) }

    @Composable
    private fun selectedTrend(
        entry: NavBackStackEntry,
        key: RecordKey,
    ): TrendViewModel = viewModel(entry.forTrend(key), key = "trend/$key") { trendViewModel(createSavedStateHandle()) }

    private fun trendViewModel(saved: SavedStateHandle) =
        TrendViewModel(
            saved,
            TrendRepository(
                data.database.progressSetReader(),
                data.exerciseRepository,
                RecordsRepository(data.database, data.exerciseRepository, Dispatchers.Default),
                NoBodyweight(),
                Dispatchers.Default,
            ),
            data.preferences,
            dayTicker(),
            Dispatchers.Default,
        )

    @Composable
    private fun allExercisesViewModel(): AllExercisesViewModel =
        viewModel {
            AllExercisesViewModel(createSavedStateHandle(), progressRepository(), Dispatchers.Default)
        }

    private fun progressRepository() =
        ProgressRepository(
            WorkoutAggregateStore(data.database.progressSetReader(), sharing.create(), Dispatchers.Default),
            data.exerciseRepository,
            NoBodyweight(),
            dayTicker(),
            Dispatchers.Default,
        )

    @Composable
    protected fun pickerViewModel(): ExercisePickerViewModel =
        viewModel {
            sharing.end(
                ExercisePickerViewModel(
                    data.exerciseRepository,
                    data.queue,
                    createSavedStateHandle(),
                    Dispatchers.Default,
                    data.defaultContent,
                ),
            )
        }

    @Composable
    protected fun miniBarViewModel(): MiniBarViewModel =
        viewModel { sharing.end(MiniBarViewModel(workouts.store, data.exerciseRepository, workouts.rest, data.clock)) }

    @Composable
    protected fun homeViewModel(): HomeViewModel =
        viewModel {
            sharing.end(
                HomeViewModel(
                    FakeHomeStores(welcomeHandled = true),
                    data.scope,
                    homeWorkouts(),
                    homeSchedule(),
                    createSavedStateHandle(),
                ),
            )
        }

    protected fun homeWorkouts() =
        StoreHomeWorkouts(
            workouts.store,
            workouts.starter,
            workouts.rest,
            data.exerciseRepository,
            workouts.repository,
            data.clock,
        )

    protected fun recoveryAdapter() =
        ScheduleRecoveryAdapter(
            data.programRepository,
            data.recoveryInputsReader,
            workouts.bridge,
            Dispatchers.Default,
        )

    protected fun homeSchedule() =
        StoreHomeSchedule(
            schedules,
            data.programRepository,
            workouts.bridge,
            StartActions(workouts.bridge, actions),
            actions,
            recoveryAdapter(),
            data.clock,
        )

    @Composable
    protected fun workoutViewModel(entry: NavBackStackEntry): WorkoutViewModel {
        val destination = entry.toRoute<WorkoutRoute>()
        return viewModel(entry) {
            sharing.end(
                WorkoutViewModel(
                    createSavedStateHandle(),
                    workouts.store,
                    closed,
                    UndoWindow(ApplicationProvider.getApplicationContext<Context>()),
                    data.exerciseRepository,
                    data.programRepository,
                    WorkoutGymReader(
                        data.gymRepository,
                        GymWeights(data.database, data.preferences, Dispatchers.Default),
                    ),
                    HistoryReader(data.database, Dispatchers.Default),
                    workouts.records(Dispatchers.Default),
                    workouts.recovery(dispatcher = Dispatchers.Default),
                    MachineNoteRepository(data.database, data.queue, data.clock),
                    workouts.device,
                    workouts.rest,
                    workouts.notificationPermission,
                    workouts.interactions,
                    data.ids,
                    Dispatchers.Default,
                ),
            )
        }.also { workoutModel = it }
    }

    @Composable
    protected fun logDetailViewModel(entry: NavBackStackEntry): LogDetailViewModel {
        val destination = entry.toRoute<LogDetailRoute>()
        return viewModel(entry) {
            sharing.end(
                LogDetailViewModel(
                    SavedStateHandle(mapOf("workoutId" to destination.workoutId)),
                    workouts.store,
                    workouts.repository,
                    data.exerciseRepository,
                    data.programRepository,
                    workouts.installId,
                    workouts.starter,
                    NoBodyweight(),
                    closed,
                    data.planWriter,
                    data.ids,
                    Dispatchers.Default,
                ),
            )
        }
    }

    @Composable
    protected fun summaryViewModel(entry: NavBackStackEntry): WorkoutSummaryViewModel {
        val destination = entry.toRoute<WorkoutSummaryRoute>()
        return viewModel(entry) {
            sharing.end(
                WorkoutSummaryViewModel(
                    SavedStateHandle(
                        mapOf("workoutId" to destination.workoutId, "fromFinish" to destination.fromFinish),
                    ),
                    workouts.store,
                    workouts.repository,
                    data.exerciseRepository,
                    data.programRepository,
                    NoBodyweight(),
                    workouts.records(Dispatchers.Default),
                    NoSessionAchievements(),
                    NoSessionGoalProgress(),
                    NoBodyCard(),
                    workouts.device,
                    Dispatchers.Default,
                ),
            )
        }
    }

    /** Finishing opens the summary, which leads on to the log. */
    protected fun openLogFromSummary() {
        awaitDestination<WorkoutSummaryRoute>()
        rule.onNodeWithText(string(R.string.summary_edit_log)).performClick()
        awaitDestination<LogDetailRoute>()
    }

    @Composable
    protected fun previewViewModel(entry: NavBackStackEntry): SessionPreviewViewModel {
        val destination = entry.toRoute<SessionPreviewDestination>()
        return viewModel(entry) {
            sharing.end(
                SessionPreviewViewModel(
                    savedState =
                        SavedStateHandle(
                            mapOf(
                                "runId" to destination.runId,
                                "phaseId" to destination.phaseId,
                                "iteration" to destination.iteration,
                                "dayId" to destination.dayId,
                                "sessionId" to destination.sessionId,
                            ),
                        ),
                    schedules = schedules,
                    programs = data.programRepository,
                    workoutLogging = workouts.bridge,
                    scheduleActions = actions,
                    startActions = StartActions(workouts.bridge, actions),
                    recoveryAdapter = previewRecovery,
                    clock = data.clock,
                    dispatcher = Dispatchers.Default,
                ),
            )
        }
    }
}
