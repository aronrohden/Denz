package dk.rohden.denz.calendar.ui

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.R
import dk.rohden.denz.data.schedule.ScheduleDay
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.schedule.WorkoutLogDestination
import dk.rohden.denz.designsystem.DETAIL_SHEET_TAG
import dk.rohden.denz.designsystem.RegionalSettings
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
import dk.rohden.denz.testing.FakeWorkoutLoggingBridge
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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
