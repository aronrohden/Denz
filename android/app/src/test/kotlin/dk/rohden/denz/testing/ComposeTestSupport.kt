package dk.rohden.denz.testing

import android.content.Context
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.IdlingResource
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.IntRect
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.R
import dk.rohden.denz.calendar.ui.CalendarViewModel
import dk.rohden.denz.data.device.CalendarViewPreference
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.gym.DeletedGym
import dk.rohden.denz.data.gym.GymEditing
import dk.rohden.denz.data.gym.GymOverview
import dk.rohden.denz.data.gym.GymOverviewSource
import dk.rohden.denz.data.gym.GymSupportReader
import dk.rohden.denz.data.masterdata.DeletedExercise
import dk.rohden.denz.data.masterdata.ExerciseArchiving
import dk.rohden.denz.data.masterdata.ExerciseLibrary
import dk.rohden.denz.data.masterdata.ExerciseLibrarySource
import dk.rohden.denz.data.masterdata.ExerciseReferences
import dk.rohden.denz.data.program.DeletedProgram
import dk.rohden.denz.data.program.LifecycleChange
import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.data.program.PlanShare
import dk.rohden.denz.data.program.PlanSnapshot
import dk.rohden.denz.data.program.PlanSource
import dk.rohden.denz.data.program.ProgramSummary
import dk.rohden.denz.data.schedule.NoWorkoutLogging
import dk.rohden.denz.data.schedule.ScheduleDay
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.schedule.WorkoutLogDestination
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DarkSurface
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionPosition
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.exercises.ui.EquipmentEditorViewModel
import dk.rohden.denz.exercises.ui.EquipmentListViewModel
import dk.rohden.denz.exercises.ui.ExerciseEditorViewModel
import dk.rohden.denz.exercises.ui.ExercisePickerViewModel
import dk.rohden.denz.exercises.ui.ExercisesViewModel
import dk.rohden.denz.exercises.ui.MuscleGroupEditorViewModel
import dk.rohden.denz.exercises.ui.MuscleGroupsViewModel
import dk.rohden.denz.exercises.ui.VariationEditorViewModel
import dk.rohden.denz.exercises.ui.VariationsViewModel
import dk.rohden.denz.gyms.ui.GymEditorViewModel
import dk.rohden.denz.gyms.ui.GymsViewModel
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.navigation.DenzApp
import dk.rohden.denz.portable.data.DefaultContentControls
import dk.rohden.denz.portable.data.DefaultVisibility
import dk.rohden.denz.portable.data.ExerciseShare
import dk.rohden.denz.portable.data.GymShare
import dk.rohden.denz.portable.data.RestoredDefaults
import dk.rohden.denz.portable.ui.ImportRequest
import dk.rohden.denz.portable.ui.ImportViewModel
import dk.rohden.denz.profile.ui.ProfileAccount
import dk.rohden.denz.profile.ui.ProfileUser
import dk.rohden.denz.profile.ui.ProfileViewModel
import dk.rohden.denz.programs.ui.ProgramEditorViewModel
import dk.rohden.denz.programs.ui.ProgramsViewModel
import dk.rohden.denz.settings.ui.SettingsPreferences
import dk.rohden.denz.settings.ui.SettingsThemePreferences
import dk.rohden.denz.settings.ui.SettingsViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** Row index the scroll-position tests scroll to; far enough down that row 1 is off screen. */
const val SCROLLED_ROW = 20

/** The brand dark surface as an ARGB int, taken from the theme constant. */
val BRAND_DARK_SURFACE: Int = DarkSurface.toArgb()

fun string(
    @StringRes id: Int,
    vararg formatArgs: Any,
): String = ApplicationProvider.getApplicationContext<Context>().getString(id, *formatArgs)

fun SemanticsNodeInteractionsProvider.screenTitle(
    @StringRes title: Int,
): SemanticsNodeInteraction = onNode(isHeading() and hasText(string(title)))

/** The colour of the root's top-left pixel, i.e. what the app paints behind its content. */
fun SemanticsNodeInteractionsProvider.renderedRootColor(): Int =
    onRoot()
        .captureToImage()
        .toPixelMap()[0, 0]
        .toArgb()

/** Handles to the running app, refreshed on every composition (state restoration creates new ones). */
class AppHandles {
    lateinit var navController: NavHostController
        internal set
    lateinit var backDispatcher: OnBackPressedDispatcher
        internal set
}

/**
 * Shows `DenzApp` inside `DenzTheme`. Pass `restoration::setContent` to show it through a
 * `StateRestorationTester` instead of directly on the rule.
 */
internal fun ComposeContentTestRule.showApp(
    setContent: (@Composable () -> Unit) -> Unit = { content -> this.setContent(content) },
    profileUser: ProfileUser = FakeProfileUser(),
    profileAccount: ProfileAccount = FakeProfileAccount(),
    masterData: MasterDataFixture? = null,
    settingsPreferences: SettingsPreferences? = null,
    importRequest: () -> ImportRequest? = { null },
    calendarSource: ScheduleSource = NoSchedules,
    workoutLoggingBridge: WorkoutLoggingBridge = NoWorkoutLogging(),
    onOpenWorkoutLog: ((WorkoutLogDestination) -> Unit)? = null,
): AppHandles {
    val handles = AppHandles()
    masterData?.let { registerIdlingResource(EditsInFlight(it)) }
    setContent {
        handles.backDispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
        handles.navController = rememberNavController()
        val homeViewModel = rememberHomeViewModel()
        val profileViewModel = rememberProfileViewModel(profileUser, profileAccount)
        val settingsViewModel = rememberSettingsViewModel(settingsPreferences, masterData?.defaultContent)
        val sources = AppSources(masterData)
        // Without master data the management screens ask Hilt, and there is none here.
        val request = importRequest()
        DenzTheme {
            ProvideRegionalSettings {
                if (masterData == null) {
                    DenzApp(
                        navController = handles.navController,
                        importViewModelProvider = { importViewModel(checkNotNull(masterData)) },
                        importRequest = request,
                        homeViewModelProvider = { homeViewModel },
                        profileViewModelProvider = { profileViewModel },
                        settingsViewModelProvider = { settingsViewModel },
                        exercisesViewModelProvider = { sources.exercises() },
                        gymsViewModelProvider = { sources.gyms() },
                        programsViewModelProvider = { sources.programs() },
                        calendarViewModelProvider = { calendarViewModel(calendarSource, workoutLoggingBridge) },
                        onOpenWorkoutLog = onOpenWorkoutLog,
                    )
                } else {
                    DenzApp(
                        navController = handles.navController,
                        importViewModelProvider = { importViewModel(masterData) },
                        importRequest = request,
                        homeViewModelProvider = { homeViewModel },
                        profileViewModelProvider = { profileViewModel },
                        settingsViewModelProvider = { settingsViewModel },
                        exercisesViewModelProvider = { sources.exercises() },
                        gymsViewModelProvider = { sources.gyms() },
                        programsViewModelProvider = { sources.programs() },
                        calendarViewModelProvider = { calendarViewModel(calendarSource, workoutLoggingBridge) },
                        onOpenWorkoutLog = onOpenWorkoutLog,
                        programEditorViewModelProvider = { sources.programEditor(it) },
                        exercisePickerViewModelProvider = { exercisePickerViewModel(masterData) },
                        muscleGroupsViewModelProvider = { muscleGroupsViewModel(masterData) },
                        muscleGroupEditorViewModelProvider = { muscleGroupEditorViewModel(masterData) },
                        equipmentListViewModelProvider = { equipmentListViewModel(masterData) },
                        equipmentEditorViewModelProvider = { equipmentEditorViewModel(masterData) },
                        variationsViewModelProvider = { variationsViewModel(masterData) },
                        variationEditorViewModelProvider = { variationEditorViewModel(masterData) },
                        exerciseEditorViewModelProvider = { exerciseEditorViewModel(masterData) },
                        gymEditorViewModelProvider = { gymEditorViewModel(masterData) },
                    )
                }
            }
        }
    }
    return handles
}

/** For a host of the app that shows Plan and has no master data. */
@Composable
internal fun emptyCalendarViewModel(): CalendarViewModel = calendarViewModel(NoSchedules)

@Composable
internal fun calendarViewModel(
    source: ScheduleSource,
    workoutLoggingBridge: WorkoutLoggingBridge = NoWorkoutLogging(),
): CalendarViewModel =
    viewModel {
        val preferences = memoryDevicePreferences()
        // The agenda has rows to scroll; the month view, which the calendar opens on otherwise, has none.
        if (source === LongAgenda) runBlocking { preferences.setCalendarView(CalendarViewPreference.LIST) }
        CalendarViewModel(source, preferences, Dispatchers.Unconfined, workoutLoggingBridge, clock = Clock.systemUTC())
    }

private object NoSchedules : ScheduleSource {
    override fun observeProjections(horizonDays: Long) =
        flowOf(ScheduleSnapshot(ScheduleDay(AGENDA_TODAY, ZoneId.of("UTC")), emptyList()))
}

private val AGENDA_TODAY = LocalDate.of(2026, 12, 29)
private const val AGENDA_WEEKS = 20

/** Each week of [LongAgenda] is a week header followed by one day. */
const val LONG_AGENDA_ROWS = AGENDA_WEEKS * 2

/** The heading of the session in week [number] of [LongAgenda], counted from 1. */
fun agendaSession(number: Int): String = string(R.string.calendar_session_heading, "Strength", "Session $number")

/** A calendar that scrolls. All of it lies after today, so it opens at its first row. */
internal object LongAgenda : ScheduleSource {
    override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> {
        val start = AGENDA_TODAY.plusWeeks(1)
        val run = ProgramRun("run", "strength", Instant.EPOCH, start)
        val sessions =
            (1..AGENDA_WEEKS).map { number ->
                ProjectionEntry.Session(
                    programId = run.programId,
                    programName = "Strength",
                    date = start.plusWeeks(number - 1L),
                    occurrence = OccurrenceKey(run.id, SlotKey("phase", number, "day"), "session"),
                    sessionId = "session",
                    name = "Session $number",
                    timeOfDayMinutes = null,
                    status = SessionStatus.PLANNED,
                    position = SessionPosition("Strength", "phase", "Base", 1, 1, number, 1, 7),
                    planOrder = 0,
                )
            }
        // A run of one day each, as the list would show the days between the sessions of a longer run as rest.
        val projections =
            sessions.map {
                val oneDay = run.copy(startDay = it.date)
                Projection(run.programId, "Strength", oneDay, listOf(it), "phase", it.date, false)
            }
        return flowOf(ScheduleSnapshot(ScheduleDay(AGENDA_TODAY, ZoneId.of("UTC")), projections))
    }
}

/**
 * An edit of a program is checked and stored on other threads and goes on on the main thread, which the clock of the
 * rule does not see. With this the rule is idle only when the edits are done.
 */
private class EditsInFlight(
    private val data: MasterDataFixture,
) : IdlingResource {
    override val isIdleNow: Boolean
        get() = !data.editing
}

/** The view models over what the screens read, which is empty without master data. */
private class AppSources(
    private val data: MasterDataFixture?,
) {
    @Composable
    fun exercises() =
        exercisesViewModel(
            data?.exerciseRepository ?: EmptyLibrary,
            data?.exerciseRepository ?: EmptyLibrary,
            data?.sharing ?: NoSharing,
            data?.defaultContent ?: NoDefaultContentControls,
        )

    @Composable
    fun gyms() =
        gymsViewModel(
            data?.gymRepository ?: NoGyms,
            data?.gymRepository ?: NoGyms,
            data?.gymSharing ?: NoGymSharing,
        )

    @Composable
    fun programs() =
        programsViewModel(
            data?.programRepository ?: NoPlans,
            data?.planWriter ?: NoPlans,
            data?.planSharing ?: NoPlanSharing,
            data?.clock ?: Clock.systemUTC(),
        )

    @Composable
    fun programEditor(graph: NavBackStackEntry): ProgramEditorViewModel {
        val masterData = checkNotNull(data)
        return programEditorViewModel(graph, masterData)
    }
}

@Composable
private fun exercisePickerViewModel(data: MasterDataFixture): ExercisePickerViewModel =
    viewModel {
        ExercisePickerViewModel(
            data.exerciseRepository,
            data.queue,
            createSavedStateHandle(),
            Dispatchers.Main,
            data.defaultContent,
        )
    }

@Composable
internal fun importViewModel(data: MasterDataFixture): ImportViewModel =
    viewModel {
        ImportViewModel(
            portableReader(),
            importCache(),
            data.importing.planner,
            data.importing.writer,
            createSavedStateHandle(),
        )
    }

/** For a host of the app that shows Plan and has no master data. */
@Composable
internal fun emptyExercisesViewModel(): ExercisesViewModel = exercisesViewModel(EmptyLibrary, EmptyLibrary)

internal val NoSharing = ExerciseShare { null }

private val NoGymSharing = GymShare { null }

private object NoGyms : GymOverviewSource, GymEditing {
    override fun observe() = flowOf(emptyList<GymOverview>())

    override fun saveName(
        id: String,
        name: String,
    ) = Unit

    override fun setDefault(id: String) = Unit

    override suspend fun delete(id: String): DeletedGym? = null

    override suspend fun restore(deleted: DeletedGym) = true
}

/** For a host of the app that shows Plan and has no master data. */
@Composable
internal fun emptyGymsViewModel(): GymsViewModel = gymsViewModel(NoGyms, NoGyms)

private val NoPlanSharing = PlanShare { _, _ -> null }

private val NoIds = IdGenerator { "none" }

private object NoPlans : PlanSource, PlanEditing {
    override fun observeSummaries() = flowOf(emptyList<ProgramSummary>())

    override fun observeExercises() = flowOf(emptyList<PlanExercise>())

    override fun observeCatalogue() = flowOf(emptyList<ProgramSummary>())

    override fun observeUnits() = flowOf(UnitDefaults(WeightUnit.KG, DistanceUnit.KM))

    override val revision = 0L

    override fun observePlan(programId: String) = flowOf(PlanSnapshot(null))

    override fun createBlank(name: String) = CompletableDeferred<String?>(null)

    override fun write(
        programId: String,
        edit: PlanEdit,
    ) = CompletableDeferred(false)

    override fun change(
        programId: String,
        change: LifecycleChange,
        startDay: LocalDate?,
    ) = CompletableDeferred(false)

    override fun copy(
        programId: String,
        start: Boolean,
        startDay: LocalDate?,
    ) = CompletableDeferred<String?>(null)

    override fun backfillRuns() = CompletableDeferred(Unit)

    override fun delete(programId: String) = CompletableDeferred<DeletedProgram?>(null)

    override fun restore(deleted: DeletedProgram) = CompletableDeferred(false)
}

/** For a host of the app that shows Plan and has no master data. */
@Composable
internal fun emptyProgramsViewModel(): ProgramsViewModel = programsViewModel(NoPlans, NoPlans, NoPlanSharing)

@Composable
private fun programsViewModel(
    source: PlanSource,
    editing: PlanEditing,
    sharing: PlanShare,
    clock: Clock = Clock.systemUTC(),
): ProgramsViewModel =
    viewModel {
        ProgramsViewModel(
            source,
            editing,
            createSavedStateHandle(),
            Dispatchers.Main,
            sharing,
            clock,
        )
    }

// One per editor graph, whose saved state holds the program's id, as with Hilt.
@Composable
private fun programEditorViewModel(
    graph: NavBackStackEntry,
    data: MasterDataFixture,
): ProgramEditorViewModel =
    viewModel(graph) {
        ProgramEditorViewModel(
            data.programRepository,
            data.planWriter,
            data.recoveryInputsReader,
            createSavedStateHandle(),
            Dispatchers.Main,
            data.ids,
            data.gymSupport,
            data.planSharing,
            testWording(),
            data.localUserEdits,
            clock = data.clock,
            applicationScope = data.editorScope,
        )
    }

@Composable
private fun gymsViewModel(
    source: GymOverviewSource,
    editing: GymEditing,
    sharing: GymShare = NoGymSharing,
): GymsViewModel = viewModel { GymsViewModel(source, editing, sharing) }

// The saved state holds the route's arguments, as with Hilt.
@Composable
private fun gymEditorViewModel(data: MasterDataFixture): GymEditorViewModel =
    viewModel {
        GymEditorViewModel(
            data.gymRepository,
            data.gymRepository,
            data.gymInventoryRepository,
            data.gymInventoryRepository,
            data.preferences,
            Dispatchers.Main,
            createSavedStateHandle(),
            data.ids,
        )
    }

internal object NoDefaultContentControls : DefaultContentControls {
    override fun observeVisibility() = flowOf(DefaultVisibility())

    override fun setShowDefaultExercises(show: Boolean) = Unit

    override fun setShowDefaultPrograms(show: Boolean) = Unit

    override suspend fun restore(): RestoredDefaults? = null

    override fun undo(restored: RestoredDefaults) = Unit
}

private object EmptyLibrary : ExerciseLibrarySource, ExerciseArchiving {
    override fun observe() = flowOf(ExerciseLibrary())

    override fun observeReferences(id: String) = flowOf(ExerciseReferences())

    override fun setArchived(
        id: String,
        archived: Boolean,
    ) = Unit

    override suspend fun delete(id: String): DeletedExercise? = null

    override fun restore(deleted: DeletedExercise) = Unit
}

@Composable
internal fun exercisesViewModel(
    source: ExerciseLibrarySource,
    archiving: ExerciseArchiving,
    sharing: ExerciseShare = NoSharing,
    defaultContent: DefaultContentControls = NoDefaultContentControls,
): ExercisesViewModel =
    viewModel { ExercisesViewModel(source, archiving, createSavedStateHandle(), sharing, defaultContent) }

@Composable
internal fun exerciseEditorViewModel(data: MasterDataFixture): ExerciseEditorViewModel =
    viewModel {
        ExerciseEditorViewModel(
            data.exerciseRepository,
            data.variationRepository,
            data.repository,
            data.equipmentRepository,
            data.optionRepository,
            createSavedStateHandle(),
            data.ids,
            Dispatchers.Main,
            data.sharing,
        )
    }

@Composable
internal fun muscleGroupsViewModel(data: MasterDataFixture): MuscleGroupsViewModel =
    viewModel { MuscleGroupsViewModel(data.repository, createSavedStateHandle()) }

// The saved state holds the route's arguments, as with Hilt.
@Composable
internal fun muscleGroupEditorViewModel(data: MasterDataFixture): MuscleGroupEditorViewModel =
    viewModel { MuscleGroupEditorViewModel(data.repository, createSavedStateHandle(), data.ids) }

@Composable
internal fun equipmentListViewModel(data: MasterDataFixture): EquipmentListViewModel =
    viewModel { EquipmentListViewModel(data.equipmentRepository, data.preferences, createSavedStateHandle()) }

@Composable
internal fun equipmentEditorViewModel(data: MasterDataFixture): EquipmentEditorViewModel =
    viewModel {
        EquipmentEditorViewModel(data.equipmentRepository, data.preferences, createSavedStateHandle(), data.ids)
    }

@Composable
internal fun variationsViewModel(data: MasterDataFixture): VariationsViewModel =
    viewModel { VariationsViewModel(data.variationRepository, createSavedStateHandle()) }

@Composable
internal fun variationEditorViewModel(data: MasterDataFixture): VariationEditorViewModel =
    viewModel { VariationEditorViewModel(data.variationRepository, createSavedStateHandle(), data.ids) }

@Composable
internal fun rememberHomeViewModel(stores: FakeHomeStores = FakeHomeStores(welcomeHandled = true)): HomeViewModel {
    val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Unconfined) }
    val viewModel = remember(scope) { HomeViewModel(stores, scope, observationScope = scope) }
    DisposableEffect(scope) {
        onDispose { scope.cancel() }
    }
    return viewModel
}

@Composable
internal fun rememberProfileViewModel(
    profileUser: ProfileUser = FakeProfileUser(),
    profileAccount: ProfileAccount = FakeProfileAccount(),
): ProfileViewModel {
    val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Unconfined) }
    val viewModel = remember(scope) { ProfileViewModel(profileUser, profileAccount, scope, scope) }
    DisposableEffect(scope) {
        onDispose { scope.cancel() }
    }
    return viewModel
}

@Composable
internal fun rememberSettingsViewModel(
    preferences: SettingsPreferences?,
    defaultContent: DefaultContentControls?,
): SettingsViewModel {
    val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Unconfined) }
    val viewModel =
        remember(scope) {
            SettingsViewModel(
                preferences = preferences ?: TestSettingsPreferences(),
                themePreferences = TestThemePreferences(),
                applicationScope = scope,
                observationScope = scope,
                defaultContent = defaultContent,
            )
        }
    DisposableEffect(scope) {
        onDispose { scope.cancel() }
    }
    return viewModel
}

private class TestSettingsPreferences : SettingsPreferences {
    private val values = MutableStateFlow<UserPreferences?>(UserPreferences(WeightUnit.KG, DistanceUnit.KM))

    override fun observe(): Flow<UserPreferences?> = values

    override suspend fun setWeightUnit(weightUnit: WeightUnit) {
        values.value = values.value!!.copy(weightUnit = weightUnit)
    }

    override suspend fun setDistanceUnit(distanceUnit: DistanceUnit) {
        values.value = values.value!!.copy(distanceUnit = distanceUnit)
    }

    override suspend fun setPbMinRepsDefault(reps: Int) {
        values.value = values.value!!.copy(pbMinRepsDefault = reps)
    }

    override suspend fun setRecoveryMode(mode: RecoveryMode) {
        values.value = values.value!!.copy(recoveryMode = mode)
    }

    override suspend fun setCrossProgramRecovery(enabled: Boolean) {
        values.value = values.value!!.copy(crossProgramRecovery = enabled)
    }
}

private class TestThemePreferences : SettingsThemePreferences {
    override fun observeTheme() = flowOf(ThemePreference.SYSTEM)

    override suspend fun setTheme(theme: ThemePreference) = Unit

    override suspend fun applyTheme(theme: ThemePreference) = Unit
}

/** The largest colour distance from the top-left (background) pixel within [region]; 0 when nothing is drawn there. */
fun PixelMap.inkStrength(region: IntRect): Int {
    val background = this[0, 0].toArgb()
    return (region.top until region.bottom).maxOf { y ->
        (region.left until region.right).maxOf { x -> channelDistance(this[x, y].toArgb(), background) }
    }
}

private fun channelDistance(
    first: Int,
    second: Int,
): Int =
    listOf(16, 8, 0).sumOf { shift ->
        abs(((first shr shift) and 0xFF) - ((second shr shift) and 0xFF))
    }
