package dk.rohden.denz.progress.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.R
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.progress.Consistency
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.screenshot.MatrixHost
import dk.rohden.denz.testing.SQUAT
import dk.rohden.denz.testing.busyWeek
import dk.rohden.denz.testing.dumbbellRow
import dk.rohden.denz.testing.mixedStrip
import dk.rohden.denz.testing.muscle
import dk.rohden.denz.testing.squatRow
import dk.rohden.denz.testing.string
import dk.rohden.denz.testing.strip
import dk.rohden.denz.testing.thisWeek
import dk.rohden.denz.testing.trendsState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class ProgressViewTest {
    @get:Rule
    val rule = createComposeRule()

    private val opened = mutableListOf<String>()

    private val links = mutableListOf<ProgressLink>()
    private var openedAll = 0

    private fun show(state: ProgressUiState) =
        rule.setContent {
            MatrixHost {
                ProgressView(
                    state,
                    PaddingValues(),
                    onOpenMuscleGroup = { opened += it },
                    onOpenTrend = { links += it },
                    onOpenAllExercises = { openedAll++ },
                )
            }
        }

    private fun row(name: String) = rule.onNode(hasText(name))

    private fun map(description: String) = rule.onNodeWithContentDescription(description)

    @Test
    fun theListNamesTheMusclesWithVolumeAndSetsHighestFirst() {
        show(
            thisWeek(
                muscle("Chest", 4200.0, 9, Emphasis.STRONG),
                muscle("Triceps", 1050.0, 9, Emphasis.LIGHT),
            ),
        )

        rule.onNodeWithText(string(R.string.progress_this_week)).assertIsDisplayed()
        row("Chest").assertTextContains("4,200 kg · 9 sets")
        row("Triceps").assertTextContains("1,050 kg · 9 sets")
        assertThat(row("Chest").getBoundsInRoot().top.value).isLessThan(row("Triceps").getBoundsInRoot().top.value)
        map("This week's volume. High: Chest. Low: Triceps.").assertIsDisplayed()
    }

    @Test
    fun theBodyMapTellsTheMusclesOfEachLevel() {
        show(
            thisWeek(
                muscle("Chest", 4200.0, 9, Emphasis.STRONG),
                muscle("Quads", 4000.0, 9, Emphasis.STRONG),
                muscle("Triceps", 1000.0, 3, Emphasis.LIGHT),
            ),
        )

        map("This week's volume. High: Chest, Quads. Low: Triceps.").assertIsDisplayed()
    }

    @Test
    fun aGroupWithoutVolumeShowsItsSetCountAndNoKilograms() {
        show(thisWeek(muscle("Abs", 0.0, 1, Emphasis.LIGHT)))

        row("Abs").assertTextContains("1 set")
        rule.onNode(hasText("kg", substring = true)).assertDoesNotExist()
        map("This week's volume. Low: Abs.").assertExists()
    }

    @Test
    fun poundsAreShownWhole() {
        show(thisWeek(muscle("Chest", 100.0, 2, Emphasis.STRONG), unit = WeightUnit.LB))

        row("Chest").assertTextContains("220 lb · 2 sets")
    }

    @Test
    fun nothingTrainedThisWeekShowsAnUnshadedMapAndSaysSo() {
        show(thisWeek(workouts = 0))

        rule.onNodeWithText(string(R.string.progress_no_workouts_this_week)).assertIsDisplayed()
        map("This week's volume. Nothing trained.").assertIsDisplayed()
    }

    @Test
    fun theBodyweightNoteIsShownOnlyWhenSomeSetsAreNotCounted() {
        show(thisWeek(muscle("Lats", 0.0, 3, Emphasis.LIGHT), needsBodyweight = true))

        rule.onNodeWithText(string(R.string.progress_bodyweight_note)).assertIsDisplayed()
        row("Lats").assertTextContains("3 sets")
    }

    @Test
    fun noNoteWithoutUncountedSetsAndNoWorkoutTextWithWorkouts() {
        show(thisWeek(muscle("Chest", 100.0, 1, Emphasis.STRONG)))

        rule.onNodeWithText(string(R.string.progress_bodyweight_note)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.progress_no_workouts_this_week)).assertDoesNotExist()
    }

    @Test
    fun aRowOpensItsMuscleGroup() {
        show(thisWeek(muscle("Chest", 100.0, 1, Emphasis.STRONG)))

        row("Chest").performClick()

        assertThat(opened).containsExactly("Chest")
    }

    @Test
    fun theFiveHighestAreListedAndTheRestInASheetThatOpensAGroup() {
        show(busyWeek())
        val list = rule.onNode(hasScrollToNodeAction())

        rule.onNodeWithText("Abs").assertDoesNotExist()
        list.performScrollToNode(hasContentDescription("1 more muscle group"))
        rule.onNodeWithContentDescription("1 more muscle group").performClick()
        rule
            .onNodeWithText("Abs")
            .performScrollTo()
            .assertTextContains("4 sets")
            .performClick()

        assertThat(opened).containsExactly("Abs")
    }

    @Test
    fun theFirstUseMessageStandsAloneBeforeTheFirstWorkout() {
        show(ProgressUiState(ProgressUiState.sections(SectionState.Hidden), firstUse = true))

        rule.onNodeWithText(string(R.string.progress_first_use)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.progress_this_week)).assertDoesNotExist()
    }

    @Test
    fun nothingWaitsOnScreenWhileTheWeekIsRead() {
        show(ProgressUiState())

        rule.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertDoesNotExist()
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.progress_first_use)).assertDoesNotExist()
        rule.onNode(hasScrollToNodeAction()).assertExists()
    }

    private fun segments(status: SessionStatus) =
        rule.onAllNodes(hasTestTag("segment_${status.name}"), useUnmergedTree = true)

    private fun showStrip(consistency: Consistency) = show(thisWeek(consistency = consistency))

    @Test
    fun threeOfFourShowsThreeDoneSegmentsAndOnePlanned() {
        showStrip(strip(SessionStatus.DONE, SessionStatus.DONE, SessionStatus.DONE, SessionStatus.PLANNED))

        rule.onNodeWithText("3/4").assertIsDisplayed()
        segments(SessionStatus.DONE).assertCountEquals(3)
        segments(SessionStatus.PLANNED).assertCountEquals(1)
        rule.onNode(hasText("extra", substring = true)).assertDoesNotExist()
    }

    @Test
    fun missedAndSkippedSessionsHaveSegmentsOfTheirOwn() {
        showStrip(strip(SessionStatus.DONE, SessionStatus.DONE, SessionStatus.MISSED, SessionStatus.SKIPPED))

        rule.onNodeWithText("2/3").assertIsDisplayed()
        segments(SessionStatus.DONE).assertCountEquals(2)
        segments(SessionStatus.MISSED).assertCountEquals(1)
        segments(SessionStatus.SKIPPED).assertCountEquals(1)
    }

    @Test
    fun aQuickWorkoutShowsAsAnExtra() {
        showStrip(strip(SessionStatus.DONE, SessionStatus.DONE, SessionStatus.DONE, extra = 1))

        rule.onNodeWithText("3/3").assertIsDisplayed()
        rule.onNodeWithText("+1 extra").assertIsDisplayed()
    }

    @Test
    fun withoutAProgramTheWorkoutsAreCountedWithoutARatio() {
        showStrip(Consistency.WorkoutsOnly(2))

        rule.onNodeWithText("2 workouts this week").assertIsDisplayed()
        rule.onNode(hasText("/", substring = true)).assertDoesNotExist()
    }

    @Test
    fun theStripIsAnnouncedWithTheRatioAndEachSessionsDayAndStatus() {
        showStrip(strip(SessionStatus.DONE, SessionStatus.DONE, SessionStatus.DONE, SessionStatus.PLANNED))

        rule.onNodeWithText("3/4").assert(
            hasContentDescription(
                "3 of 4 planned sessions done this week. Monday, done. Tuesday, done. Wednesday, done. " +
                    "Thursday, planned.",
            ),
        )
    }

    @Test
    fun beforeTheFirstWorkoutTheStripStandsUnderTheMessageWithoutAMap() {
        val week =
            ThisWeekModel(
                emptyList(),
                0,
                false,
                WeightUnit.KG,
                strip(SessionStatus.PLANNED),
                showsVolume = false,
            )
        show(ProgressUiState(ProgressUiState.sections(SectionState.Ready(week)), firstUse = true))

        rule.onNodeWithText(string(R.string.progress_first_use)).assertIsDisplayed()
        rule.onNodeWithText("0/1").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.progress_no_workouts_this_week)).assertDoesNotExist()
        rule.onNode(hasContentDescription("This week's volume", substring = true)).assertDoesNotExist()
    }

    @Test
    fun theStripIsReachableAtTwiceTheFontSize() {
        RuntimeEnvironment.setFontScale(2f)
        showStrip(mixedStrip())

        rule.onNodeWithText("1/4").assertIsDisplayed()
        rule.onNodeWithText("+1 extra").assertIsDisplayed()
        SessionStatus.entries.forEach { segments(it).assertCountEquals(1) }
    }

    @Test
    @Config(qualifiers = "en-rUS-w891dp-h363dp")
    fun everyRowIsReachableOnAPhoneOnItsSideAtTwiceTheFontSize() {
        RuntimeEnvironment.setFontScale(2f)
        show(busyWeek())
        val list = rule.onNode(hasScrollToNodeAction())

        listOf("Chest", "Quads", "Upper back", "Triceps", "Grip").forEach {
            list.performScrollToNode(hasText(it))
            row(it).assertIsDisplayed()
        }
        list.performScrollToNode(hasContentDescription("1 more muscle group"))
        rule.onNodeWithContentDescription("1 more muscle group").assertIsDisplayed()
    }

    @Test
    fun trendsListsRowsWithRecordAndDateNewestFirstAndOpensTheirTrend() {
        show(trendsState(squatRow(), dumbbellRow()))
        val list = rule.onNode(hasScrollToNodeAction())
        list.performScrollToNode(hasText(string(R.string.progress_all_exercises)))

        val squat = rule.onNode(hasText("Barbell Squat"))
        squat.assertTextContains("Heaviest 105 kg × 5")
        squat.assertTextContains("Last trained Jan 1, 2027")
        val press = rule.onNode(hasText("Dumbbell Chest Press"))
        press.assertTextContains("Last trained Dec 26, 2026")
        assertThat(squat.getBoundsInRoot().top.value).isLessThan(press.getBoundsInRoot().top.value)
        squat.performClick()
        rule.onNodeWithText(string(R.string.progress_all_exercises)).performClick()

        assertThat(links).containsExactly(ProgressLink.Trend(SQUAT))
        assertThat(openedAll).isEqualTo(1)
    }

    @Test
    fun trendsWithoutAnyExerciseShowsAPrompt() {
        show(trendsState())

        rule.onNodeWithText(string(R.string.progress_trends_empty)).assertIsDisplayed()
    }

    @Test
    fun trendsRowsAreReachableAtTwiceTheFontSize() {
        RuntimeEnvironment.setFontScale(2f)
        show(trendsState(squatRow(), dumbbellRow()))
        val list = rule.onNode(hasScrollToNodeAction())

        listOf("Barbell Squat", "Dumbbell Chest Press", string(R.string.progress_all_exercises)).forEach {
            list.performScrollToNode(hasText(it))
            rule.onNodeWithText(it).assertIsDisplayed()
        }
    }
}
