package dk.rohden.denz.summary.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isLessThan
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.data.summary.SessionAchievement
import dk.rohden.denz.data.summary.SessionGoalProgress
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.PROGRESS_STRIP_TAG
import dk.rohden.denz.designsystem.RegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.comparison.Comparison
import dk.rohden.denz.domain.comparison.ComparisonCatalogue
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.records.ui.ShownRecord
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class WorkoutSummaryScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val called = mutableListOf<String>()
    private val callbacks =
        SummaryCallbacks(
            onDone = { called += "done" },
            onEditLog = { called += "edit" },
            onReview = { called += "review" },
            onDismissReview = { called += "dismiss" },
        )

    private val stats =
        SessionStats(
            durationMinutes = 65,
            exercisesDone = 5,
            statuses = List(5) { ExerciseStatus.COMPLETED } + ExerciseStatus.SKIPPED,
            setsDone = 18,
            sets = 20,
            anyCompleted = true,
        )
    private val plain =
        SummaryUiState(loaded = true, name = "Push", stats = stats, volume = Volume(kilograms = 5_000.0))

    private fun victory(
        id: String,
        name: String,
    ) = SummaryVictory(
        id,
        name,
        WeightConvention.Known.TOTAL_INCL_BAR,
        listOf(
            SummaryRecord(
                ShownRecord(RecordType.HEAVIEST, RecordValue(85.0, 5), 0),
                RecordValue(80.0, 5),
            ),
        ),
    )

    private var shown by mutableStateOf<SummaryUiState?>(null)

    private fun show(
        state: SummaryUiState,
        fontScale: Float = 1f,
        bodyCard: String = "",
    ) {
        val regional = RegionalSettings.resolve(Locale.US, true, ZoneId.of("Europe/Copenhagen"))
        shown = state
        rule.setContent {
            DenzTheme {
                CompositionLocalProvider(
                    LocalRegionalSettings provides regional,
                    LocalDensity provides Density(LocalDensity.current.density, fontScale),
                ) {
                    WorkoutSummaryScreen(checkNotNull(shown), callbacks, bodyCard = { Text(bodyCard) })
                }
            }
        }
    }

    private fun top(text: String) = rule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot().top

    private val volume = "Volume 5,000 kg"

    @Test
    fun victoriesComeFirstThenTheStatsAndThenTheVolume() {
        show(plain.copy(victories = listOf(victory("a", "Press"), victory("b", "Pull-up"))))

        rule.onNodeWithText("2 new PBs").assertIsDisplayed()
        rule.onNodeWithText("Press", useUnmergedTree = true).assertIsDisplayed()
        assertThat(top("2 new PBs")).isLessThan(top("Press"))
        assertThat(top("Press")).isLessThan(top("Pull-up"))
        assertThat(top("Pull-up")).isLessThan(top("Duration"))
        assertThat(top("Duration")).isLessThan(top(volume))
    }

    @Test
    fun aVictoryShowsWhatWasBeatenAndIsReadAsOne() {
        show(plain.copy(victories = listOf(victory("a", "Barbell Chest Press"))))

        rule.onNodeWithText("1 new PB").assertIsDisplayed()
        rule.onNodeWithText("New PB · Heaviest", useUnmergedTree = true).assertExists()
        rule
            .onNodeWithText("Heaviest 85 kg × 5, was 80 kg × 5", useUnmergedTree = true)
            .assertContentDescriptionEquals("heaviest 85 kilograms times 5, was 80 kilograms times 5")
        rule
            .onNode(hasText("Barbell Chest Press"))
            .assertContentDescriptionEquals(
                "New personal record, Barbell Chest Press",
                "heaviest 85 kilograms times 5, was 80 kilograms times 5",
            )
    }

    @Test
    fun aRepRecordReadsAsTheSetItWas() {
        val reps =
            victory("a", "Press").copy(
                records =
                    listOf(
                        SummaryRecord(
                            ShownRecord(RecordType.REPS_AT_WEIGHT, RecordValue(70.0, 9), 0),
                            RecordValue(70.0, 8),
                        ),
                    ),
            )

        show(plain.copy(victories = listOf(reps)))

        rule.onNodeWithText("70 kg × 9, was 70 kg × 8", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun whileRecordsAreWorkedOutAgainThePreviousOnesStayWithAnIndication() {
        show(plain.copy(victories = listOf(victory("a", "Press")), updatingRecords = 40))

        rule.onNodeWithText("Updating records 40%").assertIsDisplayed()
        rule.onNodeWithText("Heaviest 85 kg × 5, was 80 kg × 5", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun aRecalculationOfASummaryWithoutAPbIsToldToo() {
        show(plain.copy(updatingRecords = 40))

        rule.onNodeWithText("Updating records 40%").assertIsDisplayed()
        assertThat(top("Updating records 40%")).isLessThan(top(volume))
    }

    // Longer than the screen from the stats down, so that a list could keep them where they are.
    private val long = List(80) { "Weigh in" }.joinToString("\n")

    @Test
    fun victoriesThatArriveLaterAreInViewWhileTheListIsNotScrolled() {
        show(plain.copy(bodyCardDue = true), bodyCard = long)

        shown = plain.copy(bodyCardDue = true, victories = listOf(victory("a", "Press")))

        rule.onNodeWithText("1 new PB").assertIsDisplayed()
    }

    @Test
    fun anAchievementThatArrivesLaterIsInViewWhileTheListIsNotScrolled() {
        show(plain.copy(bodyCardDue = true), bodyCard = long)

        shown = plain.copy(bodyCardDue = true, achievements = listOf(earned))

        rule.onNodeWithText(earned.title, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun aScrolledListStaysWhereItIsWhenContentArrivesAboveIt() {
        show(plain.copy(bodyCardDue = true), bodyCard = long)
        // To the body card, the third entry.
        rule.onNodeWithTag(SUMMARY_LIST_TAG).performScrollToIndex(2)

        shown = plain.copy(bodyCardDue = true, victories = listOf(victory("a", "Press")))

        rule.onNodeWithText("1 new PB").assertIsNotDisplayed()
    }

    @Test
    fun theStatsShowDurationExercisesSetsAndTheStripWithItsDescription() {
        show(plain)

        rule.onNodeWithText("1:05", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("5/6", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("18/20", useUnmergedTree = true).assertIsDisplayed()
        rule
            .onNodeWithTag(PROGRESS_STRIP_TAG)
            .assertContentDescriptionEquals("5 of 6 exercises done, 1 skipped")
        rule
            .onNodeWithTag("progress_segment_5_SKIPPED", useUnmergedTree = true)
            .assertExists()
    }

    @Test
    fun withoutVictoriesItLeadsWithTheVolume() {
        show(plain)

        assertThat(top(volume)).isLessThan(top("Duration"))
        rule.onNodeWithText(string(R.string.summary_workout_done)).assertDoesNotExist()
        rule.onNodeWithText("new PB", substring = true).assertDoesNotExist()
    }

    private fun comparison(
        id: String,
        count: Double,
    ) = Comparison(ComparisonCatalogue.items.single { it.id == id }, count)

    private val cars = comparison("small_car", 8_450.0 / 1_300)

    @Test
    fun theVolumeIsShownWithItsComparison() {
        show(plain.copy(volume = Volume(kilograms = 8_450.0), volumeComparison = cars))

        rule.onNodeWithText("Volume 8,450 kg", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("≈ 6.5 small cars", useUnmergedTree = true).assertIsDisplayed()
        assertThat(top("Volume 8,450 kg")).isLessThan(top("Duration"))
    }

    @Test
    fun inPoundsTheVolumeReadsWholeWithTheSameCount() {
        show(
            plain.copy(
                volume = Volume(kilograms = 8_450.0),
                volumeComparison = cars,
                units = UnitDefaults(WeightUnit.LB, DistanceUnit.MI),
            ),
        )

        rule.onNodeWithText("Volume 18,629 lb", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("≈ 6.5 small cars", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun bodyweightRepsAreShownBesideTheVolume() {
        show(plain.copy(volume = Volume(kilograms = 1_440.0, bodyweightReps = 45)))

        rule.onNodeWithText("Volume 1,440 kg + 45 bodyweight reps", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun aDistanceIsShownWithItsComparisonAndNoVolumeLine() {
        show(
            plain.copy(
                volume = null,
                distanceM = 5_000.0,
                distanceComparison = comparison("running_track_lap", 12.5),
            ),
        )

        rule.onNodeWithText("Distance 5 km", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("≈ 12 laps of a running track", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Volume", substring = true).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.summary_workout_done)).assertDoesNotExist()
    }

    @Test
    fun aTotalDistanceInMilesHasAtMostTwoDecimals() {
        show(
            plain.copy(volume = null, distanceM = 5_000.0, units = UnitDefaults(WeightUnit.LB, DistanceUnit.MI)),
        )

        rule.onNodeWithText("Distance 3.11 mi", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun aVolumeWithoutAComparisonIsShownAlone() {
        show(plain.copy(volume = Volume(kilograms = 8.0)))

        rule.onNodeWithText("Volume 8 kg", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("≈", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aWorkoutWithoutVolumeIsHeadedWorkoutDone() {
        show(plain.copy(volume = null))

        rule.onNodeWithText("Workout done").assertIsDisplayed()
        assertThat(top("Workout done")).isLessThan(top("Duration"))
        rule.onNodeWithText("Volume", substring = true).assertDoesNotExist()
    }

    @Test
    fun aWorkoutWithNothingCompletedSaysSoWithItsStatsAndEditLog() {
        val nothing = SessionStats(statuses = List(2) { ExerciseStatus.SKIPPED }, sets = 6, durationMinutes = 1)
        show(SummaryUiState(loaded = true, name = "Push", stats = nothing))

        rule.onNodeWithText("No sets logged").assertIsDisplayed()
        rule.onNodeWithText("0/2", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("0/6", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Edit log").performClick()
        assertThat(called).containsExactly("edit")
    }

    @Test
    fun theReviewNoteIsAtTheTopWithReviewAndDismiss() {
        show(plain.copy(skippedByAutoFinish = 2, victories = listOf(victory("a", "Press"))))
        val note = "Auto-finished: 2 exercises marked skipped – review"

        assertThat(top(note)).isLessThan(top("1 new PB"))
        rule.onNodeWithText("Review").assertIsDisplayed().performClick()
        rule.onNodeWithText("Dismiss").performClick()

        assertThat(called).containsExactly("review", "dismiss")
    }

    @Test
    fun withoutAPendingReviewThereIsNoNote() {
        show(plain)

        rule.onNodeWithText("Auto-finished", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Dismiss").assertDoesNotExist()
    }

    @Test
    fun aDiscardedWorkoutSaysSoWithDoneOnly() {
        show(SummaryUiState(loaded = true, discarded = true))

        rule.onNodeWithText("This workout was discarded").assertIsDisplayed()
        rule.onNodeWithText("Edit log").assertDoesNotExist()
        rule.onNodeWithText("Done").performClick()
        assertThat(called).containsExactly("done")
    }

    private val many = plain.copy(victories = List(20) { victory("$it", "Exercise $it") })

    private fun assertActionsStayWhileScrolling() {
        show(many, fontScale = 2f)

        rule.onNodeWithTag(SUMMARY_LIST_TAG).performScrollToNode(hasContentDescription("5 of 6", substring = true))

        rule.onNodeWithText("Edit log").assertIsDisplayed()
        rule.onNodeWithText("Done").assertIsDisplayed()
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).assertExists()
    }

    @Test
    fun editLogAndDoneStayVisibleWhileScrollingAtTheLargestFont() = assertActionsStayWhileScrolling()

    @Test
    @Config(qualifiers = "w891dp-h363dp")
    fun editLogAndDoneStayVisibleAtTheLargestFontInLandscape() = assertActionsStayWhileScrolling()

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun onATabletTheContentIsCentredAtAReadableWidth() {
        show(plain)

        val list = rule.onNodeWithTag(SUMMARY_LIST_TAG).getUnclippedBoundsInRoot()
        assertThat(list.width).isLessThanOrEqualTo(600.dp)
        assertThat((list.left + list.right) / 2).isLessThanOrEqualTo(641.dp)
        assertThat(640.dp).isLessThanOrEqualTo((list.left + list.right) / 2 + 1.dp)
        rule.onNodeWithText("Done").assertIsDisplayed()
    }

    private val earned = SessionAchievement("achieved", "Barbell Chest Press 8RM ≥ 100 kg", "trophy")
    private val weekly = SessionGoalProgress("weekly", "4 sessions/week", 0.5f, 0.75f, false, "2/4", "3/4")

    private val weeklyText = "4 sessions/week 2/4 → 3/4"

    @Test
    fun beforeGoalsExistThereIsNoAchievementOrGoalArea() {
        show(plain.copy(victories = listOf(victory("a", "Press"))))

        rule.onNodeWithContentDescription("Achievement earned", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("Goal progress", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("→", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun anAchievementIsListedAfterTheNewPbs() {
        show(plain.copy(victories = listOf(victory("a", "Press")), achievements = listOf(earned)))

        assertThat(top("Press")).isLessThan(top(earned.title))
        assertThat(top(earned.title)).isLessThan(top("Duration"))
        rule.onNode(hasText(earned.title)).assertContentDescriptionEquals("Achievement earned")
    }

    @Test
    fun goalProgressIsListedAfterTheAchievementsWithItsValues() {
        show(
            plain.copy(
                victories = listOf(victory("a", "Press")),
                achievements = listOf(earned),
                goals = listOf(weekly),
            ),
        )

        assertThat(top(earned.title)).isLessThan(top(weeklyText))
        assertThat(top(weeklyText)).isLessThan(top("Duration"))
        rule
            .onNode(hasText(weeklyText))
            .assertContentDescriptionEquals("Goal progress", "4 sessions/week, from 2/4 to 3/4")
    }

    @Test
    fun goalProgressWithoutItsOwnTextsReadsInPercent() {
        show(plain.copy(goals = listOf(SessionGoalProgress("volume", "10 t/week", 0.6f, 0.75f, true))))

        rule.onNodeWithText("10 t/week 60% → 75%", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithContentDescription("Goal achieved", useUnmergedTree = true).assertExists()
    }

    @Test
    fun withoutPbsItLeadsWithTheGoalProgress() {
        show(plain.copy(goals = listOf(weekly)))

        assertThat(top(weeklyText)).isLessThan(top("Duration"))
        assertThat(top(weeklyText)).isLessThan(top(volume))
        rule.onNodeWithText("new PB", substring = true).assertDoesNotExist()
    }

    @Test
    fun aDueBodyCardIsShownAfterTheVolume() {
        show(plain.copy(bodyCardDue = true), bodyCard = "Log this week's weight?")

        rule.onNodeWithText("Log this week's weight?").assertIsDisplayed()
        assertThat(top(volume)).isLessThan(top("Log this week's weight?"))
    }

    @Test
    fun aBodyCardThatIsNotDueIsNotShown() {
        show(plain, bodyCard = "Log this week's weight?")

        rule.onNodeWithText("Log this week's weight?").assertDoesNotExist()
    }
}
