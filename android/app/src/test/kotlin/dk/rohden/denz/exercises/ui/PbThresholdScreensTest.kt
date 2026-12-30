package dk.rohden.denz.exercises.ui

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.openPlanExercises
import dk.rohden.denz.settings.ui.SETTINGS_CONTENT_TAG
import dk.rohden.denz.settings.ui.SETTINGS_PB_MIN_REPS_ROW_TAG
import dk.rohden.denz.testing.AppHandles
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.starterBundle
import dk.rohden.denz.testing.string
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

private const val DEBOUNCE_MILLIS = 300L
private const val TIMEOUT_MILLIS = 10_000L

/** The PB qualifying threshold in the option sheet, and the default in Settings. */
@RunWith(RobolectricTestRunner::class)
class PbThresholdScreensTest {
    @get:Rule(order = 1)
    val rule = createComposeRule()

    @get:Rule(order = 0)
    val data = MasterDataFixture()
    private val barbell = optionId("chest_press", "barbell", "total_incl_bar")
    private val dumbbell = optionId("chest_press", "dumbbell", "per_hand")
    private val treadmill = optionId("running", "treadmill", "bodyweight")

    @Before
    fun seed() {
        data.seed(starterBundle())
        data.useDistanceUnit(DistanceUnit.KM)
    }

    private fun awaitNode(matcher: SemanticsMatcher) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun field(label: Int) = hasSetTextAction() and hasText(string(label))

    private fun row(id: String) = checkNotNull(data.optionRow(id))

    private fun showApp(): AppHandles = rule.showApp(masterData = data, settingsPreferences = data.settingsPreferences)

    private fun openExercise(
        name: String,
        app: AppHandles = showApp(),
    ): AppHandles {
        rule.openPlanExercises()
        awaitNode(hasContentDescription("Back Squat"))
        rule.onNode(field(R.string.exercise_search_label)).performTextReplacement(name)
        awaitNode(hasContentDescription(name))
        rule.onNode(hasContentDescription(name)).performSemanticsAction(SemanticsActions.OnClick)
        awaitNode(field(R.string.exercise_movement))
        return app
    }

    private fun click(matcher: SemanticsMatcher) {
        rule.onNode(matcher).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun openOption(fullName: String) = click(hasText(fullName) and hasClickAction())

    private fun closeSheet() {
        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .performSemanticsAction(SemanticsActions.Dismiss)
        rule.waitForIdle()
        data.awaitWrites()
    }

    private val minReps get() = hasContentDescription(string(R.string.pb_min_reps))

    private fun shownReps(text: String) {
        rule
            .onNode(minReps)
            .performScrollTo()
            .assertIsDisplayed()
            .assert(hasStateDescription(text))
    }

    private fun enterReps(reps: String) {
        click(minReps)
        rule.onNode(field(R.string.stepper_enter_number)).performTextReplacement(reps)
        rule.waitForIdle()
    }

    private fun confirm() {
        rule.onNodeWithText(string(R.string.stepper_confirm)).performClick()
        rule.waitForIdle()
        data.awaitWrites()
    }

    private val useDefault get() = hasText(string(R.string.pb_use_default)) and hasClickAction()

    private val distance get() = field(R.string.pb_min_distance)

    private fun typeDistance(text: String) {
        rule.onNode(distance).performScrollTo().performTextReplacement(text)
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DEBOUNCE_MILLIS))
        data.awaitWrites()
    }

    @Test
    fun anOptionWithoutItsOwnThresholdShowsTheDefault() {
        openExercise("Chest Press")

        openOption("Barbell Chest Press")

        shownReps("1 rep (default)")
        rule.onNode(useDefault).assertIsNotEnabled()
    }

    @Test
    fun anOwnThresholdIsPerOptionAndUseDefaultRemovesIt() {
        openExercise("Chest Press")
        openOption("Barbell Chest Press")

        enterReps("8")
        confirm()

        shownReps("8 reps")
        assertThat(row(barbell).pbMinReps).isEqualTo(8)
        closeSheet()
        openOption("Dumbbell Chest Press")
        shownReps("1 rep (default)")
        assertThat(row(dumbbell).pbMinReps).isNull()

        closeSheet()
        openOption("Barbell Chest Press")
        click(useDefault)
        data.awaitWrites()

        shownReps("1 rep (default)")
        assertThat(row(barbell).pbMinReps).isNull()
    }

    @Test
    fun theDefaultValueCanBeSetAsAnOwnThreshold() {
        openExercise("Chest Press")
        openOption("Barbell Chest Press")

        enterReps("1")
        confirm()

        shownReps("1 rep")
        assertThat(row(barbell).pbMinReps).isEqualTo(1)
    }

    @Test
    fun repsOutsideOneToFiftyShowTheRangeAndAreNotStored() {
        openExercise("Chest Press")
        openOption("Barbell Chest Press")
        val before = row(barbell)

        listOf("0", "51").forEach {
            if (it ==
                "0"
            ) {
                enterReps(it)
            } else {
                rule.onNode(field(R.string.stepper_enter_number)).performTextReplacement(it)
            }
            rule.onNodeWithText("Enter a value from 1 to 50").assertIsDisplayed()
            rule.onNodeWithText(string(R.string.stepper_confirm)).assertIsNotEnabled()
        }
        data.awaitWrites()

        assertThat(row(barbell)).isEqualTo(before)
    }

    @Test
    @Config(qualifiers = "da-rDK")
    fun fiveKilometresOnTheTreadmillIsStoredInMetres() {
        openExercise("Running")
        click(hasText("Treadmill") and hasClickAction())
        rule.onNodeWithText(string(R.string.pb_any_distance_default)).performScrollTo().assertIsDisplayed()

        typeDistance("5")

        assertThat(row(treadmill).pbMinDistanceM).isEqualTo(5000.0)
        rule.onNodeWithText("5 km").performScrollTo().assertIsDisplayed()
        closeSheet()
        click(hasText("Treadmill") and hasClickAction())
        rule.onNodeWithText("5 km").performScrollTo().assertIsDisplayed()
        rule.onNode(distance).assert(hasText("5"))

        click(useDefault)
        data.awaitWrites()

        assertThat(row(treadmill).pbMinDistanceM).isNull()
        rule.onNodeWithText(string(R.string.pb_any_distance_default)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aNegativeDistanceShowsTheRangeAndIsNotStored() {
        openExercise("Running")
        click(hasText("Treadmill") and hasClickAction())
        val before = row(treadmill)

        typeDistance("-5")
        closeSheet()

        assertThat(row(treadmill)).isEqualTo(before)
        click(hasText("Treadmill") and hasClickAction())
        typeDistance("-5")
        rule.onNodeWithText("Enter a value from 0.001 to 1,000").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun closingTheSheetStoresTheDistanceAtOnce() {
        openExercise("Running")
        click(hasText("Treadmill") and hasClickAction())

        rule.onNode(distance).performScrollTo().performTextReplacement("10")
        rule.waitForIdle()
        closeSheet()

        assertThat(row(treadmill).pbMinDistanceM).isEqualTo(10_000.0)
    }

    @Test
    fun aDurationExerciseShowsNoThreshold() {
        openExercise("Plank")

        rule.onNode(hasText("Plank") and hasText("Bodyweight") and hasClickAction()).assertDoesNotExist()
        rule.onNodeWithText("Bodyweight").performScrollTo().performClick()
        rule.waitForIdle()

        rule.onNodeWithText(string(R.string.pb_threshold_title)).assertDoesNotExist()
        rule.onNodeWithContentDescription(string(R.string.pb_min_reps)).assertDoesNotExist()
    }

    @Test
    fun anOptionThatALogRefersToKeepsItsThresholdEditable() {
        data.references.exercises.value = setOf(MasterDataFixture.exerciseId("chest_press"))
        data.references.options.value = setOf(barbell)
        openExercise("Chest Press")

        openOption("Barbell Chest Press")

        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) and hasText("Stack"))
            .assertDoesNotExist()
        enterReps("8")
        confirm()
        assertThat(row(barbell).pbMinReps).isEqualTo(8)
        assertThat(row(barbell).convention).isEqualTo("total_incl_bar")
    }

    @Test
    fun aNewDefaultInSettingsShowsAtOnceOnTheOptionsThatFollowIt() {
        data.update(row(dumbbell).copy(pbMinReps = 8))
        rule.showApp(masterData = data, settingsPreferences = data.settingsPreferences)
        rule.navigationItem(R.string.profile_title).performClick()
        rule.onNodeWithContentDescription("Settings").performClick()

        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasTestTag(SETTINGS_PB_MIN_REPS_ROW_TAG))
        rule
            .onNode(hasContentDescription(string(R.string.settings_pb_min_reps)))
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNode(field(R.string.stepper_enter_number)).performTextReplacement("5")
        confirm()
        rule.waitUntil(TIMEOUT_MILLIS) { data.preferencesRow()?.pbMinRepsDefault == 5 }
        rule.onNodeWithContentDescription("Navigate up").performClick()

        openExercise("Chest Press", AppHandles())
        openOption("Barbell Chest Press")
        shownReps("5 reps (default)")
        closeSheet()
        openOption("Dumbbell Chest Press")
        shownReps("8 reps")
    }
}
