package dk.rohden.denz.home.ui

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.testing.FakeHomeSchedule
import dk.rohden.denz.testing.HOME_TODAY
import dk.rohden.denz.testing.TestHomeRoute
import dk.rohden.denz.testing.assertIsCutAfterLines
import dk.rohden.denz.testing.homeSchedule
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import dk.rohden.denz.testing.projectedSession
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
class HomeMissedScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val scope = newTestScope()
    private val legs = projectedSession("Legs", HOME_TODAY.plusDays(1))
    private val previews = mutableListOf<OccurrenceKey>()

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun twoMissedSessionsAreToldOnTheNextUpCardWithSkipAndPickUp() {
        show(missed("Push", 2), missed("Pull", 1), legs)

        rule.onNode(inCard("Legs", hasText(missedText(2, "Strength"))), useUnmergedTree = true).assertIsDisplayed()
        rule
            .onNode(
                inCard("Legs", hasText(string(R.string.schedule_missed_skip_all))),
                useUnmergedTree = true,
            ).assertIsDisplayed()
        rule
            .onNode(
                inCard("Legs", hasText(string(R.string.schedule_missed_pick_up))),
                useUnmergedTree = true,
            ).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.schedule_missed_push)).assertDoesNotExist()
    }

    @Test
    fun aMissOfYesterdayIsToldOnTodaysCardWithPushAndNotOnTheNextUpCard() {
        show(missed("Pull", 1), projectedSession("Run", program = "Endurance"), legs)

        listOf(R.string.schedule_missed_push, R.string.schedule_missed_skip_all, R.string.schedule_missed_pick_up)
            .forEach { rule.onNode(inCard("Run", hasText(string(it))), useUnmergedTree = true).assertIsDisplayed() }
        rule.onNode(inCard("Legs", hasTestTag("missed_prompt_Strength")), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun withoutAWorkoutCardThePromptStandsWhereTheCardsWouldBe() {
        show(missed("Pull", 1))

        rule.onNodeWithTag("missed_prompt_Strength").assertIsDisplayed()
        rule.onNodeWithText(missedText(1, "Strength")).assertIsDisplayed()
        rule.onNodeWithTag(WORKOUT_CARD_TAG).assertDoesNotExist()
    }

    @Test
    fun eachProgramHasItsOwnPromptOnTheNextWorkoutCard() {
        show(missed("Pull", 1), missed("Swim", 1, program = "Endurance"), legs)

        val tops =
            listOf("Endurance", "Strength").map { program ->
                rule.onNode(inCard("Legs", hasText(missedText(1, program))), useUnmergedTree = true).assertIsDisplayed()
                rule
                    .onNodeWithTag("missed_prompt_$program", useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .boundsInRoot.top
            }
        assertThat(tops.first()).isLessThan(tops.last())
    }

    @Test
    fun thePromptDoesNotStopACardFromOpening() {
        show(missed("Pull", 1), legs)

        rule.onNode(hasTestTag(WORKOUT_CARD_TAG) and hasText("Legs")).performClick()

        assertThat(previews).containsExactly(legs.occurrence)
        rule.onNodeWithTag("missed_prompt_Strength", useUnmergedTree = true).assertExists()
    }

    @Test
    fun aCardWithAPromptIsStillReadFromItsSessionsName() {
        show(missed("Pull", 1), legs)

        val read =
            rule
                .onNode(hasTestTag(WORKOUT_CARD_TAG) and hasText("Legs"))
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .map { it.text }

        assertThat(read.first()).isEqualTo("Legs")
        assertThat(read).doesNotContain(missedText(1, "Strength"))
        rule.onNodeWithText(missedText(1, "Strength")).assertIsDisplayed()
    }

    @Test
    fun anOverLongProgramNameIsCut() {
        val program = "Strength and conditioning block ".repeat(10)

        show(missed("Pull", 1, program), legs)

        rule.onNodeWithText(missedText(1, program), useUnmergedTree = true).assertIsCutAfterLines(3)
    }

    private fun missed(
        name: String,
        daysAgo: Long,
        program: String = "Strength",
    ) = projectedSession(name, HOME_TODAY.minusDays(daysAgo), program = program, status = SessionStatus.MISSED)

    private fun missedText(
        count: Int,
        program: String,
    ) = ApplicationProvider
        .getApplicationContext<Context>()
        .resources
        .getQuantityString(R.plurals.schedule_missed_prompt, count, count, program)

    private fun show(vararg sessions: dk.rohden.denz.domain.schedule.ProjectionEntry.Session) {
        val viewModel = newHomeViewModel(scope = scope, schedule = FakeHomeSchedule(homeSchedule(*sessions)))
        rule.setContent { DenzTheme { TestHomeRoute(viewModel, onOpenPreview = { previews += it }) } }
        rule.waitForIdle()
    }

    private fun inCard(
        name: String,
        matcher: SemanticsMatcher,
    ) = matcher and hasAnyAncestor(hasTestTag(WORKOUT_CARD_TAG) and hasAnyDescendant(hasText(name)))
}
