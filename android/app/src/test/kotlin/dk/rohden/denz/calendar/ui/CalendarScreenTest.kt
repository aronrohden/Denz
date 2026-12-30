package dk.rohden.denz.calendar.ui

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.R
import dk.rohden.denz.data.device.CalendarViewPreference
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.schedule.ScheduleDay
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.schedule.WorkoutLogDestination
import dk.rohden.denz.designsystem.DETAIL_SHEET_TAG
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.RegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.recovery.RecoveryWarningDirection
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionPosition
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.recovery.ui.RecoveryConflictDetail
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.testing.FakeWorkoutLoggingBridge
import dk.rohden.denz.testing.memoryDevicePreferences
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

@RunWith(RobolectricTestRunner::class)
class CalendarScreenTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun agendaShowsSessionDetailsStatusesAndGroupedRestDays() {
        rule.showApp(calendarSource = agendaSchedule)
        rule.navigationItem(R.string.plan_title).performClick()
        rule.onNodeWithTag("calendar_view_list").performClick()

        val regional = RegionalSettings.from(ApplicationProvider.getApplicationContext<Context>())
        val datePattern = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", regional.locale)
        val weekPattern = DateTimeFormatter.ofPattern("d MMM", regional.locale)
        val previousHeading = string(R.string.calendar_session_heading, "Strength", "Previous")
        rule.onNodeWithText(previousHeading).assertDoesNotExist()
        rule.onNodeWithText(TODAY.format(datePattern)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.calendar_session_heading, "Strength", "Run")).assertIsDisplayed()
        val time = LocalTime.of(7, 0).format(DateTimeFormatter.ofPattern(regional.timePattern, regional.locale))
        rule.onNodeWithText(time).assertIsDisplayed()
        rule
            .onAllNodes(hasText(string(R.string.calendar_phase_day, "Base", 1, 3)))
            .assertCountEquals(2)
        rule.onNodeWithText(string(R.string.calendar_status_today)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.calendar_session_heading, "Strength", "Lift")).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.calendar_status_planned)).assertIsDisplayed()
        rule.onNodeWithText("Rest", substring = true).assertIsDisplayed()

        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        val weekStart = TODAY.with(TemporalAdjusters.previousOrSame(regional.firstDayOfWeek))
        rule.onNodeWithText(string(R.string.calendar_week_of, weekStart.format(weekPattern))).assertIsDisplayed()
        rule.onNodeWithText(previousHeading).assertIsDisplayed()
        rule.onNodeWithTag("calendar_view_month").assertIsDisplayed()
        rule.onNodeWithTag("calendar_view_list").assertIsDisplayed()

        rule.onNodeWithText(previousHeading).performClick()
        rule.onNodeWithTag(DETAIL_SHEET_TAG).assertIsDisplayed()
        rule.onAllNodesWithText(string(R.string.calendar_status_done)).assertCountEquals(2)
    }

    @Test
    fun tappingDoneSessionPassesTheBridgeLogDestinationToNavigation() {
        val occurrence = OccurrenceKey(RUN.id, SlotKey("base", 0, "day-push"), "push")
        val performed =
            Performed(
                occurrence = occurrence,
                programId = RUN.programId,
                logId = "log-push",
                startedAt = TODAY.atTime(8, 0).atZone(ZoneId.of("UTC")).toInstant(),
                zoneId = "UTC",
                state = PerformedState.COMPLETED,
                displayName = "Push from log",
                programName = "Strength snapshot",
            )
        val source =
            object : ScheduleSource {
                override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> =
                    flowOf(
                        ScheduleSnapshot(
                            ScheduleDay(TODAY, ZoneId.of("UTC")),
                            listOf(projection(session("push", "Push", TODAY, null, SessionStatus.DONE, 0))),
                        ),
                    )
            }
        val bridge = FakeWorkoutLoggingBridge(listOf(performed)) { WorkoutLogDestination(it) }
        var opened: WorkoutLogDestination? = null
        rule.showApp(
            calendarSource = source,
            workoutLoggingBridge = bridge,
            onOpenWorkoutLog = { opened = it },
        )
        rule.navigationItem(R.string.plan_title).performClick()
        val occurrenceKey = "${RUN.id}:base:0:day-push:push"
        rule.onNodeWithTag("calendar_day_${TODAY.toEpochDay()}_2026-12").performClick()
        rule.onNodeWithTag("calendar_session_row_$occurrenceKey").performClick()

        rule.runOnIdle { assertEquals(WorkoutLogDestination("log-push"), opened) }
    }

    @Test
    fun tappingMissedSessionShowsItsResolutionSheetAndScopeChoice() {
        val viewModel =
            CalendarViewModel(
                missedSchedule,
                memoryDevicePreferences(),
                Dispatchers.Unconfined,
                clock = Clock.systemUTC(),
            )
        viewModel.setViewMode(CalendarViewMode.LIST)
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    CalendarRoute(viewModel, PaddingValues(0.dp), onGoToPrograms = {})
                }
            }
        }
        rule.onNodeWithTag("calendar_view_list").assertIsDisplayed()
        rule
            .onNodeWithText(string(R.string.calendar_session_heading, "Strength", "Push"))
            .performScrollTo()
            .performClick()

        rule.onNodeWithTag("calendar_missed_session_sheet").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.schedule_missed_session_title, "Strength", "Push")).assertIsDisplayed()
        rule.onNodeWithTag("calendar_missed_session_push").performClick()
        rule.onNodeWithTag("schedule_push_scope_sheet").assertIsDisplayed()
        rule.onNodeWithTag("schedule_scope_day").performClick()

        rule.onNodeWithTag("schedule_push_scope_sheet").assertDoesNotExist()
        rule.onNodeWithTag("calendar_missed_session_sheet").assertDoesNotExist()
    }

    @Test
    fun beforeTheScheduleLoadsAnEmptyGridOfThisMonthShowsInsteadOfTheEmptyState() {
        val snapshots = MutableSharedFlow<ScheduleSnapshot>(replay = 1)
        val source =
            object : ScheduleSource {
                override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> = snapshots
            }
        val clock = Clock.fixed(TODAY.atStartOfDay(ZoneId.of("UTC")).toInstant(), ZoneId.of("UTC"))
        val viewModel = CalendarViewModel(source, memoryDevicePreferences(), Dispatchers.Unconfined, clock = clock)
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    CalendarRoute(viewModel, PaddingValues(0.dp), onGoToPrograms = {})
                }
            }
        }

        rule.onNodeWithText(string(R.string.calendar_empty_message)).assertDoesNotExist()
        rule.onNodeWithTag("calendar_view_month").assertIsDisplayed()
        rule.onNodeWithText("December 2026").assertIsDisplayed()
        rule.onNodeWithTag("calendar_day_${TODAY.toEpochDay()}_2026-12").assertIsDisplayed()

        snapshots.tryEmit(ScheduleSnapshot(ScheduleDay(TODAY, ZoneId.of("UTC")), emptyList()))

        rule.onNodeWithText(string(R.string.calendar_empty_message)).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun severalMissedPromptsLeaveTheMonthReachableAtTheLargestFontSize() {
        RuntimeEnvironment.setFontScale(2f)
        val source =
            object : ScheduleSource {
                override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> =
                    flowOf(
                        ScheduleSnapshot(
                            ScheduleDay(TODAY, ZoneId.of("UTC")),
                            listOf("Alpha", "Bravo", "Charlie").map { name ->
                                val missed =
                                    session("push", "Push", TODAY.minusDays(1), null, SessionStatus.MISSED, 0)
                                projection(missed).copy(programId = name, programName = name)
                            },
                        ),
                    )
            }
        val viewModel =
            CalendarViewModel(source, memoryDevicePreferences(), Dispatchers.Unconfined, clock = Clock.systemUTC())
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    CalendarRoute(viewModel, PaddingValues(0.dp), onGoToPrograms = {})
                }
            }
        }

        rule.onNodeWithTag("calendar_month_pager").assertIsDisplayed().assertHeightIsAtLeast(150.dp)
        rule
            .onNodeWithTag("missed_prompt_Charlie")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun agendaShowsRecoveryWarningPillAndItsReason() {
        val otherDate = TODAY.plusDays(1)
        val session = recoveryWarningRow(otherDate)
        val expectedReason = recoveryWarningReason(otherDate)

        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    AgendaList(
                        state =
                            CalendarUiState(
                                today = TODAY,
                                agenda = listOf(CalendarAgendaRow.Day(TODAY, listOf(session))),
                                viewMode = CalendarViewMode.LIST,
                            ),
                        contentPadding = PaddingValues(),
                        onExtendHorizon = {},
                        onSessionSelect = {},
                        onRestSelect = { _, _ -> },
                    )
                }
            }
        }

        val pillText = string(R.string.recovery_pill_text, "Chest", 24, 48)
        rule.onNodeWithText(pillText).assertIsDisplayed().performClick()
        rule.onNodeWithText(expectedReason).assertIsDisplayed()
    }

    @Test
    fun theListOpensOnTheFirstRowAfterTodayWhenTodayHasNone() {
        val history = (40L downTo 1L).map { row("Old $it", TODAY.minusDays(it)) }
        showAgenda(history + row("Upcoming", TODAY.plusDays(3)))

        rule.onNodeWithText(string(R.string.calendar_session_heading, "Strength", "Upcoming")).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.calendar_session_heading, "Strength", "Old 40")).assertDoesNotExist()
    }

    @Test
    fun theListWithOnlyHistoryOpensOnTheNewestRow() {
        showAgenda((40L downTo 1L).map { row("Old $it", TODAY.minusDays(it)) })

        rule.onNodeWithText(string(R.string.calendar_session_heading, "Strength", "Old 1")).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.calendar_session_heading, "Strength", "Old 40")).assertDoesNotExist()
    }

    @Test
    fun aStoredListChoiceShowsAPlaceholderAndNeverTheMonthWhileTheScheduleLoads() {
        val snapshots = MutableSharedFlow<ScheduleSnapshot>(replay = 1)
        val source =
            object : ScheduleSource {
                override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> = snapshots
            }
        val preferences = memoryDevicePreferences()
        runBlocking { preferences.setCalendarView(CalendarViewPreference.LIST) }
        val viewModel = CalendarViewModel(source, preferences, Dispatchers.Unconfined, clock = Clock.systemUTC())
        showRoute(viewModel)

        rule.onNodeWithTag("calendar_placeholder").assertIsDisplayed()
        rule.onNodeWithTag("calendar_month_pager").assertDoesNotExist()
        rule.onNodeWithTag("calendar_view_list").assertIsSelected()

        snapshots.tryEmit(ScheduleSnapshot(ScheduleDay(TODAY, ZoneId.of("UTC")), listOf(unnamedProjection())))

        rule.onNodeWithTag("calendar_placeholder").assertDoesNotExist()
        rule.onNodeWithTag("calendar_month_pager").assertDoesNotExist()
    }

    @Test
    fun beforeTheStoredViewIsKnownNeitherViewIsShownOrSelected() {
        showRoute(
            CalendarViewModel(
                missedSchedule,
                DevicePreferencesRepository(
                    object : DataStore<Preferences> {
                        override val data: Flow<Preferences> = MutableSharedFlow()

                        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) =
                            transform(emptyPreferences())
                    },
                ),
                Dispatchers.Unconfined,
                clock = Clock.systemUTC(),
            ),
        )

        rule.onNodeWithTag("calendar_placeholder").assertIsDisplayed()
        rule.onNodeWithTag("calendar_month_pager").assertDoesNotExist()
        rule.onNodeWithTag("calendar_view_month").assertIsNotSelected()
        rule.onNodeWithTag("calendar_view_list").assertIsNotSelected()
    }

    @Test
    fun unnamedSessionsPhasesAndLogsAreNamedFromResources() {
        val preferences = memoryDevicePreferences()
        runBlocking { preferences.setCalendarView(CalendarViewPreference.LIST) }
        val record =
            Performed(
                occurrence = null,
                programId = "gone",
                logId = "log-loose",
                startedAt = TODAY.atTime(8, 0).atZone(ZoneId.of("UTC")).toInstant(),
                zoneId = "UTC",
                state = PerformedState.COMPLETED,
                displayName = "",
                programName = "",
            )
        val source =
            object : ScheduleSource {
                override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> =
                    flowOf(
                        ScheduleSnapshot(ScheduleDay(TODAY, ZoneId.of("UTC")), listOf(unnamedProjection())),
                    )
            }
        showRoute(
            CalendarViewModel(
                source,
                preferences,
                Dispatchers.Unconfined,
                FakeWorkoutLoggingBridge(listOf(record)),
                clock = Clock.systemUTC(),
            ),
        )

        val numbered = string(R.string.program_session, 1)
        rule.onNodeWithText(string(R.string.calendar_session_heading, "Strength", numbered)).assertIsDisplayed()
        rule
            .onNodeWithText(string(R.string.calendar_phase_day, string(R.string.program_phase, 1), 1, 3))
            .assertIsDisplayed()
        rule
            .onNodeWithText(
                string(
                    R.string.calendar_session_heading,
                    string(R.string.calendar_other_program),
                    string(R.string.calendar_workout),
                ),
            ).assertIsDisplayed()
    }

    private fun unnamedProjection() =
        projection(
            session("push", "Push", TODAY, null, SessionStatus.TODAY, 0).copy(
                name = null,
                position = SessionPosition("Strength", "base", null, 1, 1, 0, 1, 3),
            ),
        )

    private fun row(
        name: String,
        date: LocalDate,
    ) = CalendarAgendaRow.Day(
        date,
        listOf(recoveryWarningRow(date).copy(occurrenceKey = name, date = date, sessionName = name)),
    )

    private fun showAgenda(rows: List<CalendarAgendaRow>) {
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    AgendaList(
                        state = CalendarUiState(today = TODAY, agenda = rows, viewMode = CalendarViewMode.LIST),
                        contentPadding = PaddingValues(),
                        onExtendHorizon = {},
                        onSessionSelect = {},
                        onRestSelect = { _, _ -> },
                    )
                }
            }
        }
    }

    private fun showRoute(viewModel: CalendarViewModel) {
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    CalendarRoute(viewModel, PaddingValues(0.dp), onGoToPrograms = {})
                }
            }
        }
    }

    private fun recoveryWarningRow(otherDate: LocalDate): CalendarSessionRow {
        val warning =
            RecoveryPillModel(
                muscleName = "Chest",
                elapsedHours = 24,
                requiredHours = 48,
                furtherGroups = 0,
                conflicts = listOf(recoveryWarningConflict(otherDate)),
            )
        return CalendarSessionRow(
            occurrenceKey = "recovery-warning-row",
            programId = "strength",
            date = TODAY,
            programName = "Strength",
            sessionName = "Push",
            timeOfDayMinutes = null,
            status = SessionStatus.TODAY,
            logId = null,
            phaseName = "Base",
            dayNumber = 1,
            dayCount = 3,
            planOrder = 0,
            programStartDay = TODAY,
            recoveryWarning = warning,
        )
    }

    private fun recoveryWarningConflict(otherDate: LocalDate) =
        RecoveryConflictDetail(
            muscleId = "chest",
            muscleName = "Chest",
            earlierSessionId = "push",
            earlierSessionName = "Push",
            earlierSessionNumber = 1,
            earlierDayNumber = 1,
            earlierPhaseName = "Base",
            earlierPhaseNumber = 1,
            laterSessionId = "pull",
            laterSessionName = "Pull",
            laterSessionNumber = 1,
            laterDayId = "day-pull",
            laterDayNumber = 2,
            laterPhaseId = "base",
            laterPhaseName = "Base",
            laterPhaseNumber = 1,
            laterPhaseDayCount = 3,
            elapsedHours = 24,
            requiredHours = 48,
            previousRepetition = false,
            previousPhase = false,
            crossProgram = true,
            otherProgramName = "Running",
            otherSessionName = "Pull",
            otherDate = otherDate,
            direction = RecoveryWarningDirection.AFTER,
        )

    private fun recoveryWarningReason(otherDate: LocalDate): String {
        val regional = RegionalSettings.from(ApplicationProvider.getApplicationContext<Context>())
        val otherDay = otherDate.format(DateTimeFormatter.ofPattern("EEEE", regional.locale))
        return string(
            R.string.recovery_detail_execution_after_date,
            "Chest",
            "Running",
            "Pull",
            otherDay,
            "24",
            "48",
        )
    }

    @Test
    fun missedPromptDoesNotBlockSelectingAPlannedSession() {
        val viewModel =
            CalendarViewModel(
                missedSchedule,
                memoryDevicePreferences(),
                Dispatchers.Unconfined,
                clock = Clock.systemUTC(),
            )
        viewModel.setViewMode(CalendarViewMode.LIST)
        var selected: CalendarSessionRow? = null
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    CalendarRoute(
                        viewModel = viewModel,
                        contentPadding = PaddingValues(0.dp),
                        onGoToPrograms = {},
                        onSessionSelect = { selected = it },
                    )
                }
            }
        }

        rule.onNodeWithTag("missed_prompt_strength").assertIsDisplayed()
        rule
            .onNodeWithText(
                string(R.string.calendar_session_heading, "Strength", "Next"),
            ).performScrollTo()
            .performClick()

        rule.runOnIdle { assertEquals("next", selected?.sessionName?.lowercase()) }
        rule.onNodeWithTag("missed_prompt_strength").assertIsDisplayed()
    }

    private companion object {
        val TODAY = LocalDate.of(2026, 12, 29)
        val RUN = ProgramRun("run-strength", "strength", Instant.EPOCH, TODAY)
        val POSITION = SessionPosition("Strength", "base", "Base", 1, 1, 0, 1, 3)

        private val agendaSchedule =
            object : ScheduleSource {
                override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> =
                    flowOf(
                        ScheduleSnapshot(
                            ScheduleDay(TODAY, ZoneId.of("UTC")),
                            listOf(
                                Projection(
                                    programId = RUN.programId,
                                    programName = "Strength",
                                    run = RUN,
                                    entries =
                                        listOf(
                                            session(
                                                "previous",
                                                "Previous",
                                                TODAY.minusDays(7),
                                                420,
                                                SessionStatus.DONE,
                                                -1,
                                            ),
                                            session("run", "Run", TODAY, 420, SessionStatus.TODAY, 0),
                                            ProjectionEntry.Rest(
                                                RUN.programId,
                                                "Strength",
                                                TODAY.plusDays(1),
                                                "rest-one",
                                                "Base",
                                            ),
                                            ProjectionEntry.Rest(
                                                RUN.programId,
                                                "Strength",
                                                TODAY.plusDays(2),
                                                "rest-two",
                                                "Base",
                                            ),
                                            session("lift", "Lift", TODAY.plusDays(3), null, SessionStatus.PLANNED, 1),
                                        ),
                                    currentPhaseId = "base",
                                    endDate = TODAY.plusDays(3),
                                    isComplete = false,
                                ),
                            ),
                        ),
                    )
            }

        private val missedSchedule =
            object : ScheduleSource {
                override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> {
                    val missedSlot = SlotKey("base", 0, "yesterday")
                    val push =
                        session("push", "Push", TODAY.minusDays(1), null, SessionStatus.MISSED, 0)
                            .copy(occurrence = OccurrenceKey(RUN.id, missedSlot, "push"))
                    val pull =
                        session("pull", "Pull", TODAY.minusDays(1), null, SessionStatus.MISSED, 1)
                            .copy(occurrence = OccurrenceKey(RUN.id, missedSlot, "pull"))
                    val next = session("next", "Next", TODAY.plusDays(1), null, SessionStatus.PLANNED, 2)
                    return flowOf(
                        ScheduleSnapshot(
                            ScheduleDay(TODAY, ZoneId.of("UTC")),
                            listOf(
                                projection(
                                    push,
                                    pull,
                                    next,
                                ),
                            ),
                        ),
                    )
                }
            }

        private fun projection(vararg sessions: ProjectionEntry.Session) =
            Projection(
                programId = RUN.programId,
                programName = "Strength",
                run = RUN,
                entries = sessions.toList(),
                currentPhaseId = "base",
                endDate = sessions.maxOfOrNull(ProjectionEntry.Session::date),
                isComplete = false,
            )

        private fun session(
            id: String,
            name: String,
            date: LocalDate,
            timeOfDayMinutes: Int?,
            status: SessionStatus,
            planOrder: Int,
        ) = ProjectionEntry.Session(
            programId = RUN.programId,
            programName = "Strength",
            date = date,
            occurrence = OccurrenceKey(RUN.id, SlotKey("base", 0, "day-$id"), id),
            sessionId = id,
            name = name,
            timeOfDayMinutes = timeOfDayMinutes,
            status = status,
            position = POSITION,
            planOrder = planOrder,
        )

        private fun projection(session: ProjectionEntry.Session) =
            Projection(
                programId = RUN.programId,
                programName = "Strength",
                run = RUN,
                entries = listOf(session),
                currentPhaseId = "base",
                endDate = session.date,
                isComplete = false,
            )
    }
}
