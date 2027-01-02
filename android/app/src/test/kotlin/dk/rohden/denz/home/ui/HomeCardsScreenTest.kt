package dk.rohden.denz.home.ui

import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.R
import dk.rohden.denz.data.workout.PendingReview
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.SessionPosition
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.testing.FakeHomeSchedule
import dk.rohden.denz.testing.FakeHomeStores
import dk.rohden.denz.testing.FakeHomeWorkouts
import dk.rohden.denz.testing.HOME_TODAY
import dk.rohden.denz.testing.TestHomeRoute
import dk.rohden.denz.testing.emptyPlan
import dk.rohden.denz.testing.homeSchedule
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import dk.rohden.denz.testing.performedWorkout
import dk.rohden.denz.testing.plannedPlan
import dk.rohden.denz.testing.projectedSession
import dk.rohden.denz.testing.scrollCurrentViewToEnd
import dk.rohden.denz.testing.string
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h1600dp")
class HomeCardsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val scope = newTestScope()
    private val pull = projectedSession("Pull")
    private val legs = projectedSession("Legs", HOME_TODAY.plusDays(1))
    private val schedule = FakeHomeSchedule(homeSchedule(pull, legs))
    private val workouts = FakeHomeWorkouts()
    private var stores = FakeHomeStores(welcomeHandled = true)
    private val logs = mutableListOf<String>()
    private val previews = mutableListOf<OccurrenceKey>()
    private var programsOpened = 0

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun aCardShowsTheSessionAtAGlanceAndIsReadAsOneWithItsStartAfterIt() {
        val push =
            projectedSession(
                "Push",
                HOME_TODAY.plusDays(1),
                timeOfDayMinutes = 18 * 60,
                position = SessionPosition("Strength", "hypertrophy", "Hypertrophy", 2, 3, 0, 3, 7),
            )
        schedule.snapshot.value = homeSchedule(push)
        schedule.sessions.value = mapOf("Push" to plannedPlan("Push", 45))
        show()

        listOf("Push", "Tomorrow", "~45 min", "Strength", "Hypertrophy", "Phase 2 of 3 · Day 3 of 7")
            .forEach { rule.onNode(inCard("Push", hasText(it)), useUnmergedTree = true).assertExists() }
        rule.onNode(inCard("Push", hasText("6:00", substring = true)), useUnmergedTree = true).assertExists()
        val spoken = card("Push").fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
        assertThat(spoken.first()).isEqualTo("Push")
        assertThat(spoken.last()).isEqualTo("Phase 2 of 3 · Day 3 of 7")
        button(R.string.schedule_start_early).assertIsDisplayed()
    }

    @Test
    fun aSinglePhaseCardShowsTheDayOnlyAndASessionWithoutExercisesSaysSo() {
        schedule.snapshot.value = homeSchedule(projectedSession("Push"))
        schedule.sessions.value = mapOf("Push" to emptyPlan("Push"))
        show()

        rule.onNode(inCard("Push", hasText("Day 1 of 3")), useUnmergedTree = true).assertExists()
        rule.onNode(inCard("Push", hasText("Phase", substring = true)), useUnmergedTree = true).assertDoesNotExist()
        rule.onNode(inCard("Push", hasText("Base")), useUnmergedTree = true).assertDoesNotExist()
        rule
            .onNode(
                inCard("Push", hasText(string(R.string.home_card_no_exercises))),
                useUnmergedTree = true,
            ).assertExists()
        rule.onNode(inCard("Push", hasText("min", substring = true)), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "da-rDK-w411dp-h1600dp")
    fun aDanishDeviceShowsTheDateInDanish() {
        schedule.snapshot.value = homeSchedule(projectedSession("Legs", HOME_TODAY.plusDays(4)))
        show()

        rule.onNode(inCard("Legs", hasText("ons. 6. jan. 2027")), useUnmergedTree = true).assertExists()
    }

    @Test
    fun doneSkippedAndInProgressCardsShowTheirStatusWithIconAndTextAndNoStart() {
        val done = projectedSession("Done one", status = SessionStatus.DONE)
        val skipped = projectedSession("Skipped one", status = SessionStatus.SKIPPED, planOrder = 1)
        val elsewhere = projectedSession("Elsewhere one", status = SessionStatus.DONE, planOrder = 2)
        schedule.snapshot.value = homeSchedule(done, skipped, elsewhere)
        schedule.performed.value =
            listOf(
                performedWorkout(done, PerformedState.COMPLETED),
                performedWorkout(elsewhere, PerformedState.STARTED),
            )
        show()

        mapOf(
            "Done one" to R.string.calendar_status_done,
            "Skipped one" to R.string.calendar_status_skipped,
            "Elsewhere one" to R.string.workout_in_progress,
        ).forEach { (name, status) ->
            rule.onNode(inCard(name, hasText(string(status))), useUnmergedTree = true).assertIsDisplayed()
        }
        button(R.string.program_start).assertDoesNotExist()
        button(R.string.schedule_start_early).assertDoesNotExist()

        card("Done one").performClick()
        card("Elsewhere one").performClick()
        card("Skipped one").performClick()

        assertThat(logs).containsExactly("log-Done one", "log-Elsewhere one")
        assertThat(previews).containsExactly(skipped.occurrence)
    }

    @Test
    fun tappingACardOutsideItsButtonOpensThePreviewAndTheButtonStarts() {
        show()

        card("Legs").performClick()
        assertThat(previews).containsExactly(legs.occurrence)

        button(R.string.program_start).performClick()

        assertThat(schedule.starts).containsExactly(pull.occurrence to null)
        assertThat(previews).containsExactly(legs.occurrence)
    }

    @Test
    fun noCardOffersAStartWhileAWorkoutIsLive() {
        workouts.live.value = true
        show()

        card("Pull").assertIsDisplayed()
        card("Legs").assertIsDisplayed()
        button(R.string.program_start).assertDoesNotExist()
        button(R.string.schedule_start_early).assertDoesNotExist()
    }

    @Test
    fun theWarningSitsBesideStartAndNeverDisablesIt() {
        schedule.warning = { if (it.sessionId == "Pull") RecoveryPillModel("Chest", 24, 48, 0, emptyList()) else null }
        show()

        val pill = rule.onNode(inCard("Pull", hasText("Chest 24h/48h")), useUnmergedTree = true).assertIsDisplayed()
        val start = button(R.string.program_start).assertIsEnabled()
        assertThat(pill.fetchSemanticsNode().boundsInRoot.right)
            .isLessThan(start.fetchSemanticsNode().boundsInRoot.left)
        rule.onNode(inCard("Legs", hasText("Chest", substring = true)), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun whileLoadingThereIsNoCardNoEmptyMessageAndNoSpinnerAndThenTheCardAppears() {
        schedule.snapshot.value = null
        show()
        val spinner = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)

        rule.onNodeWithTag(HOME_VIEW_TOGGLE_TAG).assertIsDisplayed()
        rule.onNode(spinner).assertDoesNotExist()
        rule.onNodeWithTag(WORKOUT_CARD_TAG).assertDoesNotExist()
        emptyMessage().assertDoesNotExist()

        schedule.snapshot.value = homeSchedule(pull)

        card("Pull").assertIsDisplayed()
        emptyMessage().assertDoesNotExist()
        rule.onNode(spinner).assertDoesNotExist()
    }

    @Test
    fun withoutAnActiveProgramItLeadsToProgramsAndStillOffersAnEmptyWorkout() {
        schedule.snapshot.value = homeSchedule()
        show()

        emptyMessage().assertIsDisplayed()
        rule.onNodeWithText(string(R.string.workout_start_empty)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.home_empty_programs)).performClick()

        assertThat(programsOpened).isEqualTo(1)
    }

    @Test
    fun theCurrentViewHasItsContentInAFixedOrder() {
        workouts.live.value = true
        workouts.reviews.value = listOf(PendingReview("review", "Push", 2))
        stores = FakeHomeStores()
        show()

        val tops =
            listOf(
                rule.onNodeWithTag(ACTIVE_WORKOUT_CARD_TAG),
                rule.onNodeWithText(string(R.string.workout_auto_finished_review_action)),
                card("Pull"),
                card("Legs"),
                rule.onNodeWithText(string(R.string.home_welcome_title)),
            ).map {
                it
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                    .boundsInRoot.top
            }

        tops.zipWithNext().forEach { (above, below) -> assertThat(above).isLessThan(below) }
    }

    @Test
    fun withNothingLiveAndNoNoteTodaysCardsAreTheFirstContent() {
        show()

        rule.onNodeWithTag(ACTIVE_WORKOUT_CARD_TAG).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.workout_auto_finished_review_action)).assertDoesNotExist()
        val toggle = rule.onNodeWithTag(HOME_VIEW_TOGGLE_TAG).fetchSemanticsNode().boundsInRoot
        val first = card("Pull").fetchSemanticsNode().boundsInRoot
        assertThat(first.top - toggle.bottom).isLessThan(first.height / 2)
    }

    @Test
    @Config(qualifiers = "w411dp-h600dp")
    fun anUpdateOfTodaysCardsKeepsTheScrollPosition() {
        val today = (1..4).map { projectedSession("Session $it", planOrder = it) }
        schedule.snapshot.value = homeSchedule(*today.toTypedArray(), legs)
        show()
        rule
            .onNode(
                hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
            ).performScrollToNode(hasText("Legs"))
        rule.scrollCurrentViewToEnd()
        val before = card("Legs").fetchSemanticsNode().boundsInRoot

        schedule.snapshot.value =
            homeSchedule(*(today.dropLast(1) + today.last().copy(status = SessionStatus.SKIPPED)).toTypedArray(), legs)
        rule.waitForIdle()

        assertThat(card("Legs").fetchSemanticsNode().boundsInRoot.bottom).isEqualTo(before.bottom)
        rule.onNodeWithTag(HOME_VIEW_TOGGLE_TAG).assertIsDisplayed()
    }

    @Test
    fun theStatusIconsAreLeftToTheirText() {
        schedule.snapshot.value = homeSchedule(projectedSession("Pull", status = SessionStatus.SKIPPED))
        show()

        val descriptions =
            rule
                .onAllNodes(
                    hasContentDescription("skipped") and hasAnyAncestor(hasTestTag(WORKOUT_CARD_TAG)),
                    useUnmergedTree = true,
                ).fetchSemanticsNodes()

        assertThat(descriptions).isEmpty()
    }

    private fun show() {
        val viewModel = newHomeViewModel(stores, scope, workouts, schedule = schedule)
        rule.setContent {
            DenzTheme {
                TestHomeRoute(
                    viewModel,
                    onOpenLog = { logs += it },
                    onOpenPreview = { previews += it },
                    onGoToPrograms = { programsOpened++ },
                )
            }
        }
        rule.waitForIdle()
    }

    private fun card(name: String) = rule.onNode(hasTestTag(WORKOUT_CARD_TAG) and hasText(name))

    private fun inCard(
        name: String,
        matcher: SemanticsMatcher,
    ) = matcher and hasAnyAncestor(hasTestTag(WORKOUT_CARD_TAG) and hasAnyDescendant(hasText(name)))

    private fun button(label: Int) = rule.onNodeWithText(string(label))

    private fun emptyMessage() = rule.onNodeWithText(string(R.string.home_empty_title))
}
