package dk.rohden.denz.home.ui

import android.content.Context
import android.net.ConnectivityManager
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.data.program.start
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
import dk.rohden.denz.testing.string
import dk.rohden.denz.workout.ui.WorkoutFlowBase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.time.ZoneOffset

private const val DONE_SESSION = "Squat"

/** Missed sessions resolved from Home, over real storage. */
internal class HomeMissedJourneyTest : WorkoutFlowBase() {
    private var seeded = false

    @Test
    fun skipResolvesThePromptAndUndoBringsItBack() {
        seedStrength(listOf("Pull"), emptyList(), listOf("Legs"), missedYesterday = true)
        openHome()
        awaitPromptOn("Legs")

        rule.onNodeWithText(string(R.string.schedule_missed_skip_all)).performClick()

        awaitText(string(R.string.schedule_applied_skip_missed))
        awaitStored { noPrompt() && decisions().size == 1 }
        // The missed session is gone for good, and the next one keeps its day.
        awaitStored { shows("Legs", string(R.string.home_card_tomorrow)) }
        rule.onNodeWithText("Pull").assertDoesNotExist()
        assertSnackbarAboveThePinnedAction()
        rule.onNodeWithText(string(R.string.action_undo)).performClick()

        awaitPromptOn("Legs")
        awaitStored { decisions().isEmpty() }
    }

    @Test
    fun aPushShowsTheCardsOfTheScheduleAfterIt() {
        seedStrength(listOf("Pull"), emptyList(), listOf("Legs"), missedYesterday = true)
        openHome()
        awaitPromptOn("Legs")

        rule.onNodeWithText(string(R.string.schedule_missed_push)).performClick()

        awaitStored { noPrompt() && shows("Pull", string(R.string.home_card_today)) }
        awaitText(string(R.string.schedule_applied_push))
        awaitStored { decisions().size == 1 }
    }

    @Test
    fun pickingUpTheSlackShowsTheCardsOfTheScheduleAfterIt() {
        seedStrength(listOf("Pull"), emptyList(), listOf("Legs"), missedYesterday = true)
        openHome()
        awaitPromptOn("Legs")

        rule.onNodeWithText(string(R.string.schedule_missed_pick_up)).performClick()

        awaitStored { noPrompt() && shows("Pull", string(R.string.home_card_today)) }
        awaitText(string(R.string.schedule_applied_pick_up))
    }

    @Test
    fun aPushOfADayWithTwoSessionsAsksWhatToMove() {
        seedStrength(listOf("Pull", "Row"), emptyList(), listOf("Legs"), missedYesterday = true)
        openHome()
        awaitPromptOn("Legs")

        rule.onNodeWithText(string(R.string.schedule_missed_push)).performClick()
        awaitTag("schedule_push_scope_sheet")
        assertThat(decisions()).isEmpty()
        rule.onNodeWithTag("schedule_scope_day").performClick()

        awaitStored {
            noPrompt() &&
                shows("Pull", string(R.string.home_card_today)) &&
                shows("Row", string(R.string.home_card_today))
        }
    }

    @Test
    fun startEarlyFollowsTheSchedulingRulesAndThePromptStays() {
        seedStrength(listOf("Pull"), emptyList(), listOf("Legs"), missedYesterday = true)
        openHome()
        awaitPromptOn("Legs")

        rule.onNodeWithText(string(R.string.schedule_start_early)).performClick()

        awaitWorkoutScreen()
        assertThat(checkNotNull(workouts.store.workout.value).name).isEqualTo("Legs")
        minimise()
        awaitText(string(R.string.schedule_missed_skip_all))
        assertThat(decisions()).isEmpty()
    }

    @Test
    fun aStartAheadChoiceFromHomeCanBeUndoneOnHome() {
        seedStrength(listOf("Pull"), listOf("Legs"), missedYesterday = false)
        openHome()
        awaitStored { shows("Legs", string(R.string.schedule_start_early)) }

        rule.onNodeWithText(string(R.string.schedule_start_early)).performClick()
        awaitTag("schedule_start_ahead_sheet")
        rule
            .onNode(
                hasText(string(R.string.schedule_start_early)) and
                    hasAnyAncestor(hasTestTag("schedule_start_ahead_sheet")),
            ).performClick()
        awaitWorkoutScreen()
        awaitStored { decisions().isNotEmpty() }
        minimise()

        awaitText(string(R.string.schedule_applied_start_early))
        rule.onNodeWithText(string(R.string.action_undo)).performClick()

        awaitStored { decisions().isEmpty() }
    }

    @Test
    fun skippingAndAnEmptyWorkoutWorkInAirplaneModeAndSignedOut() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 1)
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        seedStrength(listOf("Pull"), emptyList(), listOf("Legs"), missedYesterday = true)
        openHome()
        awaitPromptOn("Legs")

        rule.onNodeWithText(string(R.string.schedule_missed_skip_all)).performClick()
        awaitStored { noPrompt() && decisions().size == 1 }
        rule.onNodeWithText(string(R.string.workout_start_empty)).performClick()

        awaitText(string(R.string.workout_no_exercises))
        rule.onNodeWithText("sign in", substring = true, ignoreCase = true).assertDoesNotExist()
    }

    private fun assertSnackbarAboveThePinnedAction() {
        val undo = rule.onNodeWithText(string(R.string.action_undo)).assertIsDisplayed()
        val pinned = rule.onNodeWithText(string(R.string.workout_start_empty)).assertIsDisplayed()
        assertThat(undo.fetchSemanticsNode().boundsInRoot.bottom)
            .isLessThanOrEqualTo(pinned.fetchSemanticsNode().boundsInRoot.top)
    }

    /**
     * One list of sessions for each day of the plan from today, where an empty day is a rest day. With
     * [missedYesterday], the first list is yesterday's, and the plan began the day before with a session that was done,
     * without which nothing of it counts as missed.
     */
    private fun seedStrength(
        vararg planned: List<String>,
        missedYesterday: Boolean,
    ) {
        check(!seeded)
        seeded = true
        val days = if (missedYesterday) listOf(listOf(DONE_SESSION)) + planned else planned.toList()
        val today = LocalDate.now(data.clock)
        val startDay = if (missedYesterday) today.minusDays(2) else today
        val createdAt = startDay.atStartOfDay(ZoneOffset.UTC).toInstant()
        data.seed()
        data.addChestExercise("press", "Bench press")
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("base", "strength", name = "Base"))
        days.forEachIndexed { index, sessions ->
            val day = dayRow("day-$index", "strength", "base", position = index, rest = sessions.isEmpty())
            data.insertDays(day.copy(createdAt = createdAt))
            sessions.forEachIndexed { position, name ->
                data.insertSessions(sessionRow(name, "strength", "day-$index", name = name, position = position))
                data.insertBlocks(blockRow("$name-block", "strength", name, "press"))
                data.insertSets(setRow("$name-set", "strength", "$name-block"))
            }
        }
        val run =
            runBlocking {
                data.planWriter.start("strength", today).await()
                val run =
                    data.database
                        .programRunDao()
                        .findLiveForProgram("strength")
                        .single()
                        .copy(createdAt = createdAt, startDay = startDay.toEpochDay())
                data.database.programRunDao().update(run.copy(startDayChangedAt = data.clock.instant()))
                run
            }
        if (missedYesterday) train(run.id, startDay)
    }

    private fun train(
        runId: String,
        day: LocalDate,
    ) {
        val startedAt = day.atTime(12, 0).toInstant(ZoneOffset.UTC)
        val entry = restEntry("press", 90.0)
        val workout =
            Workout(
                id = "done",
                occurrence = OccurrenceKey(runId, SlotKey("base", 0, "day-0"), DONE_SESSION),
                programId = "strength",
                name = DONE_SESSION,
                programName = "Strength",
                phaseName = null,
                dayLabel = null,
                startedAt = startedAt,
                zoneId = "UTC",
                state = WorkoutState.Known.COMPLETED,
                finishedAt = startedAt,
                lastActivityAt = startedAt,
                ownerInstallId = "phone",
                exercises = listOf(entry.copy(sets = entry.sets.map { it.copy(status = SetStatus.Known.COMPLETED) })),
            )
        check(workouts.await { workouts.writer.insert(workout, workouts.writer.nextSequence()).await() })
    }

    private fun decisions() = runBlocking { data.database.scheduleDecisionDao().findLiveForProgram("strength") }

    private fun openHome() {
        showPlan()
        rule.navigationItem(R.string.home_title).performClick()
    }

    private fun minimise() {
        rule.onNodeWithContentDescription(string(R.string.workout_minimise)).performClick()
        awaitTag(ACTIVE_WORKOUT_CARD_TAG)
    }

    private fun inCard(name: String) = hasAnyAncestor(hasTestTag(WORKOUT_CARD_TAG) and hasAnyDescendant(hasText(name)))

    private fun shows(
        name: String,
        text: String,
    ) = rule
        .onAllNodes(hasText(text) and inCard(name), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .isNotEmpty()

    private fun awaitPromptOn(name: String) = awaitStored { shows(name, string(R.string.schedule_missed_skip_all)) }

    private fun noPrompt() =
        rule
            .onAllNodes(hasText(string(R.string.schedule_missed_skip_all)))
            .fetchSemanticsNodes()
            .isEmpty()
}
