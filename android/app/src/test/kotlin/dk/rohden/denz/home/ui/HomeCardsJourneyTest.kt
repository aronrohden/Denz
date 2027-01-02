package dk.rohden.denz.home.ui

import android.content.Context
import android.net.ConnectivityManager
import android.provider.Settings
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.data.program.start
import dk.rohden.denz.data.schedule.ScheduleRecoveryAdapter
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.Finish
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.navigation.LogDetailRoute
import dk.rohden.denz.navigation.MuscleGroupEditorRoute
import dk.rohden.denz.navigation.MuscleGroupsRoute
import dk.rohden.denz.navigation.SessionPreviewDestination
import dk.rohden.denz.navigation.WorkoutRoute
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
import dk.rohden.denz.testing.string
import dk.rohden.denz.workout.ui.WorkoutFlowBase
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.time.LocalDate

/** The workout cards over real storage, with the screens that they lead to. */
internal class HomeCardsJourneyTest : WorkoutFlowBase() {
    override val previewRecovery: ScheduleRecoveryAdapter by lazy { recoveryAdapter() }
    private var shown = false

    @Test
    fun startOnTodaysCardOpensTheWorkoutAndTheSessionIsThenOnlyTheActiveCard() {
        seedProgram("Pull", "Legs")
        openHome()

        awaitCard("Pull")
        rule.onNodeWithText(string(R.string.program_start)).performClick()

        awaitWorkoutScreen()
        assertThat(checkNotNull(workouts.store.workout.value).name).isEqualTo("Pull")
        rule.onNodeWithContentDescription(string(R.string.workout_minimise)).performClick()
        awaitTag(ACTIVE_WORKOUT_CARD_TAG)
        awaitStored { rule.onAllNodes(card("Pull")).fetchSemanticsNodes().isEmpty() }
        awaitCard("Legs")
        rule.onNodeWithText(string(R.string.schedule_start_early)).assertDoesNotExist()
    }

    @Test
    fun startEarlyOnARestDayMakesTheNextSessionTodays() {
        seedProgram(null, "Legs")
        openHome()

        awaitCard("Legs")
        rule.onNodeWithText(string(R.string.schedule_start_early)).performClick()

        awaitWorkoutScreen()
        val workout = checkNotNull(workouts.store.workout.value)
        assertThat(workout.occurrence?.sessionId).isEqualTo("Legs")
        finish()
        openHome()
        awaitStored { shows("Legs", string(R.string.calendar_status_done)) }
        assertThat(shows("Legs", string(R.string.home_card_today))).isEqualTo(true)
    }

    @Test
    fun startingPastTodaysSessionAsksWhatToDoWithIt() {
        seedProgram("Pull", "Legs")
        openHome()

        awaitCard("Legs")
        rule.onNodeWithText(string(R.string.schedule_start_early)).performClick()

        awaitTag("schedule_start_ahead_sheet")
        assertThat(workouts.store.workout.value).isEqualTo(null)
    }

    @Test
    fun aCardOpensTheSessionPreviewAndBackReturnsToHome() {
        seedProgram("Pull", "Legs")
        openHome()

        awaitCard("Legs")
        rule.onNode(card("Legs")).performClick()

        awaitStored { navController.currentDestination?.hasRoute<SessionPreviewDestination>() == true }
        awaitText(string(R.string.schedule_start_early))
        rule.navigationItem(R.string.home_title).assertIsSelected()
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()

        awaitCard("Legs")
        rule.navigationItem(R.string.home_title).assertIsSelected()
        rule.onNodeWithTag(HOME_VIEW_TOGGLE_TAG).assertIsDisplayed()
    }

    @Test
    fun aSessionDoneTodayOpensItsLog() {
        seedProgram("Pull", "Legs")
        openHome()
        awaitCard("Pull")
        rule.onNodeWithText(string(R.string.program_start)).performClick()
        awaitWorkoutScreen()
        finish()
        openHome()
        awaitStored { shows("Pull", string(R.string.calendar_status_done)) }

        rule.onNode(card("Pull")).performClick()

        awaitStored { navController.currentDestination?.hasRoute<LogDetailRoute>() == true }
    }

    @Test
    fun aPlanEditShowsTheNewLengthOnTheCard() {
        seedProgram("Pull", "Legs")
        openHome()
        awaitStored { shows("Pull", "~1 min") }

        data.insertSets(
            setRow("more-1", "strength", "Pull-block", position = 1),
            setRow("more-2", "strength", "Pull-block", position = 2),
        )

        awaitStored { !shows("Pull", "~1 min") && shows("Pull", " min") }
    }

    @Test
    fun theCardWarnsAsThePreviewDoesAndStartIsNotBlockedWhenRecoveryRefuses() {
        seedProgram("Pull", "Legs")
        trainChestYesterday()
        runBlocking { data.preferences.setRecoveryMode(RecoveryMode.REFUSE) }
        openHome()
        awaitStored { shows("Pull", "Chest 24h/48h") }

        rule.onNode(hasText("Chest 24h/48h") and inCard("Pull"), useUnmergedTree = true).performClick()
        awaitShown("24 hours ago and needs 48 hours", substring = true).assertIsDisplayed()
        rule.onNode(card("Pull")).performClick()

        awaitStored { navController.currentDestination?.hasRoute<SessionPreviewDestination>() == true }
        awaitText("Chest 24h/48h")
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        awaitCard("Pull")
        rule.onNodeWithText(string(R.string.program_start)).performClick()

        awaitWorkoutScreen()
        assertThat(checkNotNull(workouts.store.workout.value).name).isEqualTo("Pull")
    }

    @Test
    fun withRecoveryChecksOffNoPillIsShown() {
        seedProgram("Pull", "Legs")
        trainChestYesterday()
        runBlocking { data.preferences.setRecoveryMode(RecoveryMode.OFF) }
        openHome()

        awaitStored { shows("Pull", "~1 min") }

        // The chip names the muscle; only a pill tells of its 48 hours.
        rule.onNode(hasText("48h", substring = true) and inCard("Pull"), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun draftAndCompletedProgramsAloneLeaveHomeLeadingToThePrograms() {
        data.seed()
        data.insert(programRow("draft", "Draft"))
        data.insert(programRow("old", "Old", lifecycle = "completed"))
        openHome()

        awaitText(string(R.string.home_empty_title))
        awaitText(string(R.string.home_empty_programs))
        awaitText(string(R.string.workout_start_empty))
    }

    @Test
    fun aMuscleChipOpensTheGroupAndBackReturnsToHome() {
        seedProgram("Pull", "Legs")
        openHome()
        awaitStored { chips("Chest").fetchSemanticsNodes().size == 2 }

        chips("Chest")[0].performClick()

        awaitStored { navController.currentDestination?.hasRoute<MuscleGroupEditorRoute>() == true }
        awaitText(string(R.string.muscle_group_title))
        awaitText("Chest")
        rule.navigationItem(R.string.home_title).assertIsSelected()
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        awaitCard("Pull")
        rule.navigationItem(R.string.home_title).assertIsSelected()
        rule.onNodeWithTag(HOME_VIEW_TOGGLE_TAG).assertIsDisplayed()
    }

    @Test
    fun aGroupThatNoLongerExistsOpensTheListInstead() {
        seedProgram("Pull", "Legs")
        openHome()
        awaitCard("Pull")

        rule.runOnIdle { navController.navigate(MuscleGroupEditorRoute("gone")) }

        awaitStored { navController.currentDestination?.hasRoute<MuscleGroupsRoute>() == true }
        awaitText(string(R.string.muscle_groups_title))
        rule.navigationItem(R.string.home_title).assertIsSelected()
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        awaitCard("Pull")
    }

    @Test
    fun theChipsFollowTagChangesAndShowRenamedArchivedAndOwnGroupsButNoDeletedOne() {
        seedProgram("Pull", "Legs")
        data.repository.saveName("serratus", "Serratus", 48)
        data.repository.saveName("doomed", "Doomed", 48)
        data.awaitWrites()
        openHome()
        awaitStored { targets("Targets: Chest") }

        data.exerciseRepository.setMuscles("press", listOf("serratus", "doomed", MasterDataFixture.defaultId("quads")))
        awaitStored { targets("Targets: Serratus. Also: Doomed, Quads") }

        data.repository.saveName(MasterDataFixture.defaultId("quads"), "Quadriceps", 48)
        data.awaitWrites()
        data.archive("Serratus")
        data.delete("Doomed")

        // The tags that are left move up a role.
        awaitStored { targets("Targets: Serratus. Also: Quadriceps") }
        awaitStored { chips("Doomed").fetchSemanticsNodes().isEmpty() }
        assertThat(chips("Serratus").fetchSemanticsNodes().size).isEqualTo(2)
        assertThat(chips("Quadriceps").fetchSemanticsNodes().size).isEqualTo(2)
    }

    @Test
    fun inAirplaneModeAndSignedOutEveryActionWorksAndNothingAsksToSignIn() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 1)
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        seedProgram("Pull", "Legs")
        trainChestYesterday(reviewPending = true)
        openHome()
        awaitStored { shows("Pull", "Chest 24h/48h") }

        rule.onNodeWithText(string(R.string.workout_auto_finished_review_action)).performClick()
        awaitStored { navController.currentDestination?.hasRoute<LogDetailRoute>() == true }
        assertNothingAsksToSignIn()
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        awaitCard("Pull")
        rule.onNodeWithText(string(R.string.program_start)).performClick()
        awaitWorkoutScreen()
        rule.onNodeWithContentDescription(string(R.string.workout_minimise)).performClick()
        awaitTag(ACTIVE_WORKOUT_CARD_TAG)
        assertNothingAsksToSignIn()
        rule.onNodeWithText(string(R.string.home_active_resume)).performClick()
        awaitWorkoutScreen()
        // Finishing returns to Home by itself.
        logAndFinish()
        awaitStored { shows("Pull", string(R.string.calendar_status_done)) }
        rule.onNodeWithText(string(R.string.home_view_progress)).performClick()
        val placeholder = hasText(string(R.string.home_progress_placeholder))
        awaitStored { rule.onAllNodes(placeholder).fetchSemanticsNodes().isNotEmpty() }
        assertNothingAsksToSignIn()
        rule.onNodeWithText(string(R.string.workout_start_empty)).performClick()

        awaitText(string(R.string.workout_no_exercises))
        assertNothingAsksToSignIn()
    }

    private fun assertNothingAsksToSignIn() =
        rule.onNodeWithText("sign in", substring = true, ignoreCase = true).assertDoesNotExist()

    private fun chips(name: String) = rule.onAllNodes(hasText(name) and hasClickAction())

    private fun targets(description: String) =
        rule
            .onAllNodes(hasContentDescription(description), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .size == 2

    /** One set of the chest exercise in each session, on two days from today; a null [today] is a rest day. */
    private fun seedProgram(
        today: String?,
        tomorrow: String,
    ) {
        data.seed()
        data.addChestExercise("press", "Bench press")
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("base", "strength", name = "Base"))
        listOf(today, tomorrow, null).forEachIndexed { index, name ->
            data.insertDays(dayRow("day-$index", "strength", "base", position = index, rest = name == null))
            if (name != null) {
                data.insertSessions(sessionRow(name, "strength", "day-$index", name = name))
                data.insertBlocks(blockRow("$name-block", "strength", name, "press"))
                data.insertSets(setRow("$name-set", "strength", "$name-block"))
            }
        }
        // The walk starts at the first day, so a rest today is the program's first day.
        runBlocking { data.planWriter.start("strength", LocalDate.now(data.clock)).await() }
    }

    private fun trainChestYesterday(reviewPending: Boolean = false) {
        val startedAt = data.clock.instant() - Duration.ofHours(24)
        val entry = restEntry("press", 90.0)
        val workout =
            Workout(
                id = "yesterday",
                occurrence = null,
                programId = null,
                name = "Earlier",
                programName = null,
                phaseName = null,
                dayLabel = null,
                startedAt = startedAt,
                zoneId = "UTC",
                state = if (reviewPending) WorkoutState.Known.AUTO_FINISHED else WorkoutState.Known.COMPLETED,
                finishedAt = startedAt,
                reviewPending = reviewPending,
                reviewCount = if (reviewPending) 1 else 0,
                lastActivityAt = startedAt,
                ownerInstallId = "phone",
                exercises = listOf(entry.copy(sets = entry.sets.map { it.copy(status = SetStatus.Known.COMPLETED) })),
            )
        check(workouts.await { workouts.writer.insert(workout, workouts.writer.nextSequence()).await() })
    }

    private fun openHome() {
        if (!shown) showPlan()
        shown = true
        rule.navigationItem(R.string.home_title).performClick()
    }

    private fun finish() {
        logAndFinish()
        awaitStored { navController.currentDestination?.hasRoute<WorkoutRoute>() == false }
        rule.runOnIdle { navController.popBackStack(navController.graph.startDestinationId, inclusive = false) }
    }

    private fun logAndFinish() {
        rule.runOnIdle {
            val set =
                checkNotNull(workouts.store.workout.value)
                    .exercises
                    .first()
                    .sets
                    .first()
            workouts.store.apply(CompleteSet(set.id, SetValues(reps = 8, weightKg = 60.0)))
            workouts.store.apply(Finish(data.clock.instant()))
        }
        data.awaitWrites()
    }

    private fun card(name: String): SemanticsMatcher = hasTestTag(WORKOUT_CARD_TAG) and hasText(name)

    private fun inCard(name: String) = hasAnyAncestor(hasTestTag(WORKOUT_CARD_TAG) and hasAnyDescendant(hasText(name)))

    private fun shows(
        name: String,
        text: String,
    ) = rule
        .onAllNodes(hasText(text, substring = true) and inCard(name), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .isNotEmpty()

    private fun awaitCard(name: String) = awaitStored { rule.onAllNodes(card(name)).fetchSemanticsNodes().isNotEmpty() }
}
