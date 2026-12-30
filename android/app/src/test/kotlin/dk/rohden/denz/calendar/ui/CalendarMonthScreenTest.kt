package dk.rohden.denz.calendar.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.data.schedule.ScheduleDay
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.designsystem.DETAIL_SHEET_TAG
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.RegionalSettings
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionPosition
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.screenshot.MatrixHost
import dk.rohden.denz.testing.memoryDevicePreferences
import dk.rohden.denz.testing.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class CalendarMonthScreenTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun weekdayHeadersFollowDanishUsAndTheUsersUsMondayOverride() {
        val today = LocalDate.of(2027, 1, 4)
        val viewModel = viewModel(today, oneProgram(today))
        val regional = mutableStateOf(regional("da-DK"))
        show(viewModel, regional)

        assertFirstWeekday(DayOfWeek.MONDAY, regional.value.locale)
        rule.runOnIdle { regional.value = regional("en-US") }
        rule.waitForIdle()
        assertFirstWeekday(DayOfWeek.SUNDAY, regional.value.locale)
        rule.runOnIdle { regional.value = regional("en-US-u-fw-mon") }
        rule.waitForIdle()
        assertFirstWeekday(DayOfWeek.MONDAY, regional.value.locale)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun tabletDayCellsShowTheirSessionNames() {
        val today = LocalDate.of(2027, 1, 4)
        show(viewModel(today, oneProgram(today)), mutableStateOf(regional("en-US")))

        rule.onAllNodesWithText("Push").get(1).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun tabletSessionNamesAreNotCutOffAtTheLargestFontSize() {
        RuntimeEnvironment.setFontScale(2f)
        val today = LocalDate.of(2027, 1, 4)
        show(viewModel(today, oneProgram(today)), mutableStateOf(regional("en-US")))

        // At twice the font size the line of labelSmall is 28dp, more than the 26dp the icons need.
        rule.onAllNodesWithText("Push", useUnmergedTree = true).get(1).assertHeightIsAtLeast(28.dp)
    }

    @Test
    fun previousNextSwipeAndTodayMoveTheVisibleMonth() {
        val today = LocalDate.of(2027, 1, 4)
        show(viewModel(today, oneProgram(today)), mutableStateOf(regional("en-US")))

        monthTitle("January 2027")
        rule.onNodeWithContentDescription(string(R.string.calendar_previous_month)).performClick()
        rule.waitForIdle()
        monthTitle("December 2026")
        rule.onNodeWithContentDescription(string(R.string.calendar_next_month)).performClick()
        rule.waitForIdle()
        monthTitle("January 2027")
        rule.onNodeWithContentDescription(string(R.string.calendar_next_month)).performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription(string(R.string.calendar_next_month)).performClick()
        rule.waitForIdle()
        monthTitle("March 2027")

        rule.onNodeWithTag("calendar_month_pager").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        monthTitle("April 2027")
        rule.onNodeWithText(string(R.string.calendar_today_action)).performClick()
        rule.waitForIdle()
        monthTitle("January 2027")
    }

    @Test
    fun fiveProgramsShowTheirOrderedRowsAndOverflowCount() {
        val today = LocalDate.of(2027, 1, 4)
        val projections = fivePrograms(today)
        show(viewModel(today, *projections.toTypedArray()), mutableStateOf(regional("en-US")))

        val dayTag = dayTag(today)
        rule
            .onNodeWithTag(dayTag)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
        rule.onNodeWithTag(moreTag(today), useUnmergedTree = true).assertTextEquals("+2")
        rule
            .onNodeWithTag(dayTag)
            .fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription]
            .joinToString(", ")
            .let { description ->
                val orderedNames = listOf("Alpha", "Bravo", "Charlie", "Delta", "Echo")
                assertThatInOrder(description, orderedNames)
            }
    }

    @Test
    fun largeFontKeepsTheDayCellOpenableAndShowsItsStatusAndOverflow() {
        RuntimeEnvironment.setFontScale(2f)
        val today = LocalDate.of(2027, 1, 4)
        show(viewModel(today, *fivePrograms(today).toTypedArray()), mutableStateOf(regional("en-US")))

        val dayTag = dayTag(today)
        rule
            .onNodeWithTag(dayTag)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
        rule.onNodeWithTag(moreTag(today), useUnmergedTree = true).assertIsDisplayed()
        rule
            .onNodeWithTag("calendar_status_today_${today.toEpochDay()}_alpha_2027-1", useUnmergedTree = true)
            .assertIsDisplayed()
        rule.onNodeWithTag(dayTag).performClick()
        rule.onNodeWithTag("calendar_day_sheet").assertIsDisplayed()
    }

    @Test
    fun daySheetListsEveryProgramsSessionWithStatusAndTimeAndRowsCallTheSelectionSeam() {
        val today = LocalDate.of(2027, 1, 4)
        val strength = run("strength", today.minusDays(10))
        val running = run("running", today.minusDays(3))
        val strengthProjection =
            projection(strength, session(strength, "run", "Run", today, 420, SessionStatus.TODAY, 0))
        val runningProjection =
            projection(running, session(running, "lift", "Lift", today, 1_110, SessionStatus.PLANNED, 1))
        val selectedSession = mutableStateOf<String?>(null)
        show(
            viewModel(today, strengthProjection, runningProjection),
            mutableStateOf(regional("en-US")),
            onSessionSelect = { selectedSession.value = it.sessionName },
        )

        rule.onNodeWithTag(dayTag(today)).performClick()
        rule.onNodeWithTag("calendar_day_sheet").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.calendar_session_heading, "Strength", "Run")).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.calendar_session_heading, "Running", "Lift")).assertIsDisplayed()
        rule.onNodeWithText("07:00").assertIsDisplayed()
        rule.onNodeWithText("18:30").assertIsDisplayed()
        rule.onAllNodesWithText(string(R.string.calendar_status_today)).get(1).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.calendar_status_planned)).assertIsDisplayed()

        val session = strengthProjection.sessions.single().toRow(strengthProjection)
        rule.onNodeWithTag("calendar_session_row_${session.occurrenceKey}").performClick()
        rule.waitForIdle()
        assertThatEquals("Run", selectedSession.value)
    }

    @Test
    fun skippedSessionOpensAStatusAndDateDetailPopup() {
        val today = LocalDate.of(2027, 1, 6)
        val skippedDate = today.minusDays(2)
        val run = run("strength", today.minusDays(10))
        val projection = projection(run, session(run, "push", "Push", skippedDate, null, SessionStatus.SKIPPED, 0))
        show(viewModel(today, projection), mutableStateOf(regional("en-US")))

        rule.onNodeWithTag(dayTag(skippedDate)).performClick()
        rule
            .onNodeWithTag("calendar_session_row_${projection.sessions.single().toRow(projection).occurrenceKey}")
            .performClick()

        rule.onNodeWithTag(DETAIL_SHEET_TAG).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.calendar_status_skipped)).assertIsDisplayed()
        rule.onNodeWithText("Monday, 4 January 2027").assertIsDisplayed()
    }

    @Test
    fun doneSessionWithoutALogDestinationShowsItsStatusAndDate() {
        val today = LocalDate.of(2027, 1, 6)
        val doneDate = today.minusDays(3)
        val run = run("strength", today.minusDays(10))
        val projection = projection(run, session(run, "push", "Push", doneDate, null, SessionStatus.DONE, 0))
        show(viewModel(today, projection), mutableStateOf(regional("en-US")))

        rule.onNodeWithTag(dayTag(doneDate)).performClick()
        rule
            .onNodeWithTag("calendar_session_row_${projection.sessions.single().toRow(projection).occurrenceKey}")
            .performClick()

        rule.onNodeWithTag(DETAIL_SHEET_TAG).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.calendar_status_done)).assertIsDisplayed()
        rule.onNodeWithText("Sunday, 3 January 2027").assertIsDisplayed()
    }

    @Test
    fun restDayOpensAStatusAndDateDetailPopup() {
        val today = LocalDate.of(2027, 1, 6)
        val restDate = today.minusDays(1)
        val run = run("strength", today.minusDays(10))
        val projection =
            projection(
                run,
                ProjectionEntry.Rest(run.programId, "Strength", restDate, "rest", "Base"),
            )
        show(viewModel(today, projection), mutableStateOf(regional("en-US")))

        rule.onNodeWithTag(dayTag(restDate)).performClick()
        rule.onNodeWithText(string(R.string.calendar_session_heading, "Strength", "Rest")).performClick()

        rule.onNodeWithTag(DETAIL_SHEET_TAG).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.calendar_status_rest)).assertIsDisplayed()
        rule.onNodeWithText("Tuesday, 5 January 2027").assertIsDisplayed()
    }

    @Test
    fun daysOutsideTheRunShowNoRestInTheCellItsDescriptionOrTheDaySheet() {
        val today = LocalDate.of(2027, 1, 6)
        val run = run("strength", today.plusDays(5))
        val projection = projection(run, session(run, "push", "Push", run.startDay, null, SessionStatus.PLANNED, 0))
        show(viewModel(today, projection), mutableStateOf(regional("en-US")))

        listOf(run.startDay.minusDays(1), run.startDay.plusDays(1)).forEach { date ->
            val description =
                rule
                    .onNodeWithTag(dayTag(date))
                    .fetchSemanticsNode()
                    .config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription]
                    .joinToString(", ")
            check(description.endsWith(string(R.string.calendar_day_no_sessions))) { description }
            check("Strength" !in description) { description }
            rule
                .onNodeWithTag(
                    "calendar_status_rest_${date.toEpochDay()}_strength_2027-1",
                    useUnmergedTree = true,
                ).assertDoesNotExist()
        }

        rule.onNodeWithTag(dayTag(run.startDay.minusDays(1))).performClick()
        rule.onNodeWithText(string(R.string.calendar_day_no_sessions)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.calendar_session_heading, "Strength", "Rest")).assertDoesNotExist()
    }

    @Test
    fun mergedDayCellAnnouncementIncludesItsDateProgramSessionAndStatusAndMissedLongPressNamesStatus() {
        val today = LocalDate.of(2027, 1, 6)
        val strength = run("strength", today.minusDays(10))
        val monday = LocalDate.of(2027, 1, 4)
        val projection =
            projection(
                strength,
                session(strength, "push", "Push", monday, null, SessionStatus.DONE, 0),
                session(strength, "pull", "Pull", monday.plusDays(1), null, SessionStatus.MISSED, 1),
            )
        show(viewModel(today, projection), mutableStateOf(regional("en-US")))

        val cell = rule.onNodeWithTag(dayTag(monday))
        check(
            cell.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription] ==
                listOf("Monday 4 January 2027, Strength, Push, done"),
        )
        rule
            .onNodeWithTag(
                "calendar_status_missed_${monday.plusDays(1).toEpochDay()}_strength_2027-1",
                useUnmergedTree = true,
            ).performTouchInput { longClick() }
        rule.onNodeWithText(string(R.string.calendar_status_missed), useUnmergedTree = true).assertIsDisplayed()
    }

    private fun assertFirstWeekday(
        weekday: DayOfWeek,
        locale: Locale,
    ) {
        val label = weekday.getDisplayName(TextStyle.SHORT, locale)
        rule.onNodeWithTag("calendar_weekday_2027-1_0").assertTextEquals(label)
    }

    private fun monthTitle(expected: String) {
        rule.onNodeWithTag("calendar_month_title").assertTextEquals(expected)
    }

    private fun show(
        viewModel: CalendarViewModel,
        regional: State<RegionalSettings>,
        onSessionSelect: (CalendarSessionRow) -> Unit = {},
    ) {
        rule.setContent {
            MatrixHost {
                CompositionLocalProvider(LocalRegionalSettings provides regional.value) {
                    CalendarRoute(
                        viewModel = viewModel,
                        contentPadding =
                            androidx.compose.foundation.layout
                                .PaddingValues(0.dp),
                        onGoToPrograms = {},
                        onSessionSelect = onSessionSelect,
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun viewModel(
        today: LocalDate,
        vararg projections: Projection,
    ): CalendarViewModel {
        val source =
            object : ScheduleSource {
                override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> =
                    flowOf(ScheduleSnapshot(ScheduleDay(today, ZoneId.of("UTC")), projections.toList()))
            }
        return CalendarViewModel(source, memoryDevicePreferences(), Dispatchers.Unconfined, clock = Clock.systemUTC())
    }

    private fun regional(tag: String): RegionalSettings =
        RegionalSettings.resolve(Locale.forLanguageTag(tag), is24Hour = true, zone = ZoneId.of("UTC"))

    private fun oneProgram(today: LocalDate): Projection {
        val run = run("strength", today.minusDays(3))
        return projection(run, session(run, "push", "Push", today, null, SessionStatus.TODAY, 0))
    }

    private fun fivePrograms(today: LocalDate): List<Projection> =
        listOf("alpha", "bravo", "charlie", "delta", "echo").mapIndexed { index, id ->
            val run = run(id, today.minusDays(10 - index.toLong()))
            projection(
                run,
                session(
                    run,
                    "session-$id",
                    "Session ${id.replaceFirstChar(Char::uppercase)}",
                    today,
                    null,
                    SessionStatus.TODAY,
                    index,
                ),
            )
        }

    private fun run(
        id: String,
        start: LocalDate,
    ) = ProgramRun("run-$id", id, Instant.EPOCH, start)

    private fun projection(
        run: ProgramRun,
        vararg entries: ProjectionEntry,
    ) = Projection(
        programId = run.programId,
        programName = run.programId.replaceFirstChar(Char::uppercase),
        run = run,
        entries = entries.toList(),
        currentPhaseId = "base",
        endDate = entries.maxOfOrNull(ProjectionEntry::date),
        isComplete = false,
    )

    private fun session(
        run: ProgramRun,
        id: String,
        name: String,
        date: LocalDate,
        timeOfDayMinutes: Int?,
        status: SessionStatus,
        planOrder: Int,
    ) = ProjectionEntry.Session(
        programId = run.programId,
        programName = run.programId.replaceFirstChar(Char::uppercase),
        date = date,
        occurrence = OccurrenceKey(run.id, SlotKey("base", 0, "day-$id"), id),
        sessionId = id,
        name = name,
        timeOfDayMinutes = timeOfDayMinutes,
        status = status,
        position = SessionPosition(run.programId, "base", "Base", 1, 1, 0, 1, 7),
        planOrder = planOrder,
    )

    private fun dayTag(date: LocalDate) = "calendar_day_${date.toEpochDay()}_${date.year}-${date.monthValue}"

    private fun moreTag(date: LocalDate) = "calendar_more_${date.toEpochDay()}_${date.year}-${date.monthValue}"

    private fun assertThatInOrder(
        description: String,
        names: List<String>,
    ) {
        val positions = names.map(description::indexOf)
        check(positions.all { it >= 0 } && positions.zipWithNext().all { (left, right) -> left < right }) {
            "Program names were not announced in their fixed order: $description"
        }
    }

    private fun assertThatEquals(
        expected: String,
        actual: String?,
    ) {
        check(expected == actual) { "Expected selected session '$expected', got '$actual'" }
    }
}
