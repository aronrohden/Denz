package dk.rohden.denz.screenshot

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesCheckNames
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesElements
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.matcher.ElementMatchers.withText
import dk.rohden.denz.R
import dk.rohden.denz.calendar.ui.CalendarRoute
import dk.rohden.denz.calendar.ui.CalendarViewMode
import dk.rohden.denz.calendar.ui.CalendarViewModel
import dk.rohden.denz.calendar.ui.SessionPreviewBlock
import dk.rohden.denz.calendar.ui.SessionPreviewScreen
import dk.rohden.denz.calendar.ui.SessionPreviewUiState
import dk.rohden.denz.data.schedule.ScheduleDay
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.program.BlockSummary
import dk.rohden.denz.domain.recovery.RecoveryWarningDirection
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.SessionPosition
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.plan.ui.PlanScreen
import dk.rohden.denz.programs.ui.ReadOnlyBlockSummaryLine
import dk.rohden.denz.recovery.ui.RecoveryConflictDetail
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.schedule.ui.MissedPrompt
import dk.rohden.denz.schedule.ui.MissedPromptModel
import dk.rohden.denz.schedule.ui.StartAheadSessionModel
import dk.rohden.denz.schedule.ui.StartAheadSheetModel
import dk.rohden.denz.schedule.ui.StartDateSheet
import dk.rohden.denz.testing.memoryDevicePreferences
import dk.rohden.denz.testing.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.anyOf
import org.hamcrest.Matchers.equalTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(ParameterizedRobolectricTestRunner::class)
@OptIn(ExperimentalRoborazziApi::class)
class CalendarScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun agendaMatchesItsGoldenAndIsAccessible() {
        showCalendar(source(strength, running), viewMode = CalendarViewMode.LIST)

        rule.onNodeWithText("Strength · Push").assertIsDisplayed()
        rule.onNodeWithText("Running · Intervals").assertIsDisplayed()
        rule.onNodeWithText("Base · Day 1 of 3").assertIsDisplayed()
        rule.checkAccessibility(agendaAccessibility())
        rule.captureMatrixScreenshot("CalendarAgenda", case)
    }

    @Test
    fun monthMatchesItsGoldenAndIsAccessible() {
        showCalendar(source(strength, running))

        rule.onNodeWithTag("calendar_view_month").assertIsDisplayed()
        rule.onNodeWithTag("calendar_month_pager").assertIsDisplayed()
        rule.checkAccessibility(monthAccessibility())
        rule.captureMatrixScreenshot("CalendarMonth", case)
    }

    @Test
    fun missedPromptMatchesItsCalendarGoldenAndIsAccessible() {
        showCalendar(source(missedProgram))

        rule.onNodeWithTag("missed_prompt_strength").assertIsDisplayed()
        rule.checkAccessibility(monthAccessibility())
        rule.captureMatrixScreenshot("CalendarMissedPrompt", case)
    }

    @Test
    fun missedPromptMatchesItsGoldenWhenHostedOutsideCalendar() {
        val occurrence = OccurrenceKey(strengthRun.id, SlotKey("base", 0, "yesterday"), "push")
        rule.setContent {
            MatrixHost {
                MissedPrompt(
                    model =
                        MissedPromptModel(
                            programId = "strength",
                            programName = "Strength",
                            missedCount = 2,
                            earliestDate = TODAY.minusDays(1),
                            pushOccurrence = occurrence,
                            pushScopes = listOf(ScheduleScope.SESSION, ScheduleScope.DAY),
                        ),
                    onPush = { _, _ -> },
                    onSkip = {},
                    onPickUpTheSlack = {},
                )
            }
        }

        rule.onNodeWithTag("missed_prompt_strength").assertIsDisplayed()
        rule.checkAccessibility()
        rule.captureMatrixScreenshot("MissedPrompt", case)
    }

    @Test
    fun greyscaleMonthShowsAllSixStatusesByTheirIcons() {
        showCalendar(source(statusProgram), grayscale = true)

        rule.onNodeWithTag("calendar_month_pager").assertIsDisplayed()
        listOf(
            "done" to TODAY.minusDays(3),
            "missed" to TODAY.minusDays(2),
            "skipped" to TODAY.minusDays(1),
            "today" to TODAY,
            "planned" to TODAY.plusDays(1),
            "rest" to TODAY.plusDays(2),
        ).forEach { (status, date) ->
            rule
                .onNodeWithTag(
                    "calendar_status_${status}_${date.toEpochDay()}_strength_2026-12",
                    useUnmergedTree = true,
                ).assertIsDisplayed()
        }
        rule.checkAccessibility(monthAccessibility())
        rule.captureMatrixScreenshot("CalendarMonthGreyscale", case)
    }

    @Test
    fun emptyStateMatchesItsGoldenAndIsAccessible() {
        showCalendar(source())

        rule.onNodeWithText("Nothing is scheduled yet.").assertIsDisplayed()
        rule.onNodeWithText("Go to Programs").assertIsDisplayed()
        rule.checkAccessibility()
        rule.captureMatrixScreenshot("CalendarEmpty", case)
    }

    @Test
    fun startDateSheetMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    StartDateSheet(
                        today = TODAY,
                        onConfirm = {},
                        onDismiss = {},
                        modifier = Modifier.testTag(START_DATE_SHEET_TAG),
                    )
                }
            }
        }

        rule.onNodeWithText(string(R.string.schedule_start_date_title)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.schedule_start_confirm)).assertIsDisplayed()
        rule.onNodeWithTag(START_DATE_SHEET_TAG).checkAccessibility()
        rule.captureMatrixScreenshot("ScheduleStartDateSheet", case)
    }

    @Test
    fun sessionPreviewMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    SessionPreviewScreen(
                        state = previewState(),
                        contentPadding =
                            androidx.compose.foundation.layout
                                .PaddingValues(),
                        onNavigateUp = {},
                        onOpenInProgram = {},
                        onStart = {},
                        onPush = {},
                        onSkip = {},
                        onScopeSelect = {},
                        onScopeDismiss = {},
                        onStartAhead = {},
                        onStartAheadDismiss = {},
                        onUndo = {},
                        onUndoDismiss = {},
                        blockTitleContent = { ExerciseTitle(it) },
                        blockSummaryContent = { ReadOnlyBlockSummaryLine(it) },
                    )
                }
            }
        }

        rule.onNodeWithTag("session_preview_screen").assertIsDisplayed()
        rule.onNodeWithText("Strength").assertIsDisplayed()
        rule.onNodeWithContentDescription("Barbell Bench press").assertIsDisplayed()
        rule.checkAccessibility()
        rule.captureMatrixScreenshot("SessionPreview", case)
    }

    @Test
    fun sessionPreviewStartAheadSheetMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    SessionPreviewScreen(
                        state =
                            previewState().copy(
                                startAheadSheet =
                                    StartAheadSheetModel(
                                        targetName = "Legs",
                                        skippedOver = listOf(StartAheadSessionModel("Pull", TODAY.plusDays(1))),
                                    ),
                            ),
                        contentPadding =
                            androidx.compose.foundation.layout
                                .PaddingValues(),
                        onNavigateUp = {},
                        onOpenInProgram = {},
                        onStart = {},
                        onPush = {},
                        onSkip = {},
                        onScopeSelect = {},
                        onScopeDismiss = {},
                        onStartAhead = {},
                        onStartAheadDismiss = {},
                        onUndo = {},
                        onUndoDismiss = {},
                        blockTitleContent = { ExerciseTitle(it) },
                        blockSummaryContent = { ReadOnlyBlockSummaryLine(it) },
                    )
                }
            }
        }

        rule.onNodeWithTag("schedule_start_ahead_sheet").assertIsDisplayed()
        rule.onNodeWithText("Move skipped-over sessions after it").assertIsDisplayed()
        rule.onNodeWithTag("schedule_start_ahead_sheet").checkAccessibility()
        rule.captureMatrixScreenshot("SessionPreviewStartAhead", case)
    }

    private fun showCalendar(
        source: ScheduleSource,
        viewMode: CalendarViewMode = CalendarViewMode.MONTH,
        grayscale: Boolean = false,
    ) {
        val viewModel =
            CalendarViewModel(source, memoryDevicePreferences(), Dispatchers.Unconfined, clock = Clock.systemUTC())
        if (viewMode != CalendarViewMode.MONTH) viewModel.setViewMode(viewMode)
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    PlanScreen(
                        onManageMuscleGroups = {},
                        onManageEquipment = {},
                        onManageVariations = {},
                        onNewExercise = {},
                        exercisesContent = {},
                        onNewGym = {},
                        gymsContent = {},
                        onNewProgram = {},
                        programsContent = {},
                        calendarContent = { padding, onGoToPrograms ->
                            CalendarRoute(
                                viewModel,
                                padding,
                                onGoToPrograms,
                                modifier =
                                    if (grayscale) {
                                        Modifier.graphicsLayer {
                                            colorFilter =
                                                ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
                                        }
                                    } else {
                                        Modifier
                                    },
                            )
                        },
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun source(vararg projections: Projection): ScheduleSource =
        object : ScheduleSource {
            override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> =
                flowOf(ScheduleSnapshot(ScheduleDay(TODAY, ZoneId.of("UTC")), projections.toList()))
        }

    private fun previewState() =
        SessionPreviewUiState(
            loaded = true,
            programId = "strength",
            programName = "Strength",
            sessionName = "Legs",
            phaseName = "Base",
            dayNumber = 3,
            dayCount = 5,
            date = TODAY.plusDays(2),
            timeOfDayMinutes = 480,
            estimateMinutes = 42,
            blocks =
                listOf(
                    SessionPreviewBlock(
                        id = "press",
                        name = ExerciseName("Barbell", "Bench press", "Barbell Bench press"),
                        summary = BlockSummary(sets = 3, differ = false, warmups = 1, reps = "8"),
                    ),
                    SessionPreviewBlock(
                        id = "squat",
                        name = ExerciseName("", "Squat", "Squat"),
                        summary = BlockSummary(sets = 4, differ = true, warmups = 0, reps = "5/5/4/4"),
                    ),
                ),
            canStart = true,
            isFuture = true,
            canPush = true,
            canSkip = true,
            recoveryWarning = previewRecoveryWarning(),
        )

    private fun previewRecoveryWarning() =
        RecoveryPillModel(
            muscleName = "Chest",
            elapsedHours = 24,
            requiredHours = 48,
            furtherGroups = 0,
            conflicts =
                listOf(
                    RecoveryConflictDetail(
                        muscleId = "chest",
                        muscleName = "Chest",
                        earlierSessionId = "previous",
                        earlierSessionName = "Upper body",
                        earlierSessionNumber = 1,
                        earlierDayNumber = 1,
                        earlierPhaseName = "Base",
                        earlierPhaseNumber = 1,
                        laterSessionId = "legs",
                        laterSessionName = "Legs",
                        laterSessionNumber = 1,
                        laterDayId = "legs-day",
                        laterDayNumber = 3,
                        laterPhaseId = "base",
                        laterPhaseName = "Base",
                        laterPhaseNumber = 1,
                        laterPhaseDayCount = 5,
                        elapsedHours = 24,
                        requiredHours = 48,
                        previousRepetition = false,
                        previousPhase = false,
                        direction = RecoveryWarningDirection.BEFORE,
                    ),
                ),
        )

    // The same estimate flags the month's small labels at 85% only. ColourContrastTest checks their colour pairs.
    private fun monthAccessibility(): RoborazziATFAccessibilityCheckOptions {
        if (case.fontScale >= 1f) return strictAccessibility()
        val weekdays = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        val dates = (1..31).map(Int::toString)
        val names = listOf("Today", "Rest", "Push", "Pull", "Intervals", "Easy run")
        val statuses = listOf("Done", "Missed", "Skipped", "Planned")
        return exemptingSmallCalendarTextContrast(*(weekdays + dates + names + statuses).toTypedArray())
    }

    private fun agendaAccessibility() =
        if (case.fontScale < 1f) {
            exemptingSmallCalendarTextContrast("7:00 AM", "6:30 PM", "Today")
        } else {
            strictAccessibility()
        }

    // At 85% font scale, ATF's raster-based contrast estimate flags the small time and status labels.
    private fun exemptingSmallCalendarTextContrast(vararg texts: String) =
        RoborazziATFAccessibilityCheckOptions(
            checker =
                RoborazziATFAccessibilityChecker(
                    preset = AccessibilityCheckPreset.LATEST,
                    suppressions =
                        allOf(
                            matchesCheckNames(equalTo(TextContrastCheck::class.java.simpleName)),
                            matchesElements(anyOf(texts.map { withText(it) })),
                        ),
                ),
            failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
        )

    companion object {
        private const val START_DATE_SHEET_TAG = "schedule_start_date_sheet"

        val TODAY = LocalDate.of(2026, 12, 31)
        val strengthRun = ProgramRun("run-strength", "strength", Instant.EPOCH, TODAY)
        val runningRun = ProgramRun("run-running", "running", Instant.EPOCH, TODAY)
        val strengthPosition = SessionPosition("Strength", "base", "Base", 1, 1, 0, 1, 3)
        val runningPosition = SessionPosition("Running", "base", "Base", 1, 1, 0, 2, 7)
        val strength =
            projection(
                strengthRun,
                "Strength",
                listOf(
                    session(
                        strengthRun,
                        "Strength",
                        strengthPosition,
                        "push",
                        "Push",
                        TODAY,
                        1_110,
                        SessionStatus.TODAY,
                        0,
                    ),
                    rest(strengthRun, "Strength", TODAY.plusDays(1)),
                    rest(strengthRun, "Strength", TODAY.plusDays(2)),
                    rest(strengthRun, "Strength", TODAY.plusDays(3)),
                    session(
                        strengthRun,
                        "Strength",
                        strengthPosition.copy(dayNumber = 3),
                        "pull",
                        "Pull",
                        TODAY.plusDays(4),
                        420,
                        SessionStatus.PLANNED,
                        1,
                    ),
                ),
            )
        val running =
            projection(
                runningRun,
                "Running",
                listOf(
                    session(
                        runningRun,
                        "Running",
                        runningPosition,
                        "intervals",
                        "Intervals",
                        TODAY,
                        420,
                        SessionStatus.TODAY,
                        0,
                    ),
                    rest(runningRun, "Running", TODAY.plusDays(1)),
                    rest(runningRun, "Running", TODAY.plusDays(2)),
                    rest(runningRun, "Running", TODAY.plusDays(3)),
                    session(
                        runningRun,
                        "Running",
                        runningPosition.copy(dayNumber = 7),
                        "easy",
                        "Easy run",
                        TODAY.plusDays(5),
                        null,
                        SessionStatus.PLANNED,
                        1,
                    ),
                ),
            )
        val statusProgram =
            projection(
                strengthRun,
                "Strength",
                listOf(
                    session(
                        strengthRun,
                        "Strength",
                        strengthPosition,
                        "done",
                        "Done",
                        TODAY.minusDays(3),
                        null,
                        SessionStatus.DONE,
                        0,
                    ),
                    session(
                        strengthRun,
                        "Strength",
                        strengthPosition.copy(dayNumber = 2),
                        "missed",
                        "Missed",
                        TODAY.minusDays(2),
                        null,
                        SessionStatus.MISSED,
                        1,
                    ),
                    session(
                        strengthRun,
                        "Strength",
                        strengthPosition.copy(dayNumber = 3),
                        "skipped",
                        "Skipped",
                        TODAY.minusDays(1),
                        null,
                        SessionStatus.SKIPPED,
                        2,
                    ),
                    session(
                        strengthRun,
                        "Strength",
                        strengthPosition.copy(dayNumber = 4),
                        "today",
                        "Today",
                        TODAY,
                        null,
                        SessionStatus.TODAY,
                        3,
                    ),
                    session(
                        strengthRun,
                        "Strength",
                        strengthPosition.copy(dayNumber = 5),
                        "planned",
                        "Planned",
                        TODAY.plusDays(1),
                        null,
                        SessionStatus.PLANNED,
                        4,
                    ),
                    rest(strengthRun, "Strength", TODAY.plusDays(2)),
                ),
            )
        val missedProgram =
            projection(
                strengthRun,
                "Strength",
                listOf(
                    session(
                        strengthRun,
                        "Strength",
                        strengthPosition,
                        "missed-push",
                        "Push",
                        TODAY.minusDays(1),
                        null,
                        SessionStatus.MISSED,
                        0,
                    ),
                    session(
                        strengthRun,
                        "Strength",
                        strengthPosition.copy(dayNumber = 2),
                        "missed-pull",
                        "Pull",
                        TODAY.minusDays(1),
                        null,
                        SessionStatus.MISSED,
                        1,
                    ),
                    session(
                        strengthRun,
                        "Strength",
                        strengthPosition.copy(dayNumber = 3),
                        "today",
                        "Today",
                        TODAY,
                        null,
                        SessionStatus.TODAY,
                        2,
                    ),
                ),
            )

        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all

        private fun session(
            run: ProgramRun,
            programName: String,
            position: SessionPosition,
            id: String,
            name: String,
            date: LocalDate,
            timeOfDayMinutes: Int?,
            status: SessionStatus,
            planOrder: Int,
        ) = ProjectionEntry.Session(
            programId = run.programId,
            programName = programName,
            date = date,
            occurrence = OccurrenceKey(run.id, SlotKey("base", 0, "day-$id"), id),
            sessionId = id,
            name = name,
            timeOfDayMinutes = timeOfDayMinutes,
            status = status,
            position = position,
            planOrder = planOrder,
        )

        private fun projection(
            run: ProgramRun,
            name: String,
            entries: List<ProjectionEntry>,
        ) = Projection(
            programId = run.programId,
            programName = name,
            run = run,
            entries = entries,
            currentPhaseId = "base",
            endDate = TODAY.plusDays(5),
            isComplete = false,
        )

        private fun rest(
            run: ProgramRun,
            programName: String,
            date: LocalDate,
        ) = ProjectionEntry.Rest(run.programId, programName, date, "rest-${run.programId}-$date", "Base")
    }
}
