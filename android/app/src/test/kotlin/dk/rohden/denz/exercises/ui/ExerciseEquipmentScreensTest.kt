package dk.rohden.denz.exercises.ui

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.NewEquipment
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.openPlanExercises
import dk.rohden.denz.navigation.turnOnTalkBack
import dk.rohden.denz.testing.AppHandles
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.starterBundle
import dk.rohden.denz.testing.string
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

private const val DEBOUNCE_MILLIS = 300L
private const val TIMEOUT_MILLIS = 10_000L

/** Equipment options, tracking type, icon, cooldown and unsupported exercises in the editor. */
@RunWith(RobolectricTestRunner::class)
class ExerciseEquipmentScreensTest {
    @get:Rule(order = 1)
    val rule = createComposeRule()

    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @Before
    fun seed() = data.seed(starterBundle())

    private fun openExercises(): AppHandles {
        val app = rule.showApp(masterData = data)
        rule.openPlanExercises()
        awaitNode(hasContentDescription("Back Squat"))
        return app
    }

    private fun awaitNode(matcher: SemanticsMatcher) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun field(label: Int) = hasSetTextAction() and hasText(string(label))

    private val movementField get() = field(R.string.exercise_movement)

    private fun newExercise(movement: String? = null): AppHandles {
        val app = openExercises()
        rule.onNodeWithText(string(R.string.exercise_new)).performClick()
        awaitNode(movementField)
        if (movement != null) type(movement)
        return app
    }

    private fun open(name: String): AppHandles {
        val app = openExercises()
        rule.onNode(field(R.string.exercise_search_label)).performTextReplacement(name)
        awaitNode(hasContentDescription(name))
        rule.onNode(hasContentDescription(name)).performSemanticsAction(SemanticsActions.OnClick)
        awaitNode(movementField)
        return app
    }

    private fun type(movement: String) {
        rule.onNode(movementField).performScrollTo().performTextReplacement(movement)
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DEBOUNCE_MILLIS))
        data.awaitWrites()
    }

    // Not a touch: a node scrolled to the top edge lies under the top bar.
    private fun tap(text: String) {
        rule.onNodeWithText(text).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun tap(label: Int) = tap(string(label))

    // A sheet's content comes after the screen's.
    private fun last(matcher: SemanticsMatcher) =
        rule.onAllNodes(matcher).let { it[it.fetchSemanticsNodes().lastIndex] }

    private fun addEquipment(name: String) {
        tap(R.string.equipment_add)
        rule.onNode(field(R.string.exercise_equipment_search)).performTextReplacement(name)
        last(hasText(name) and !hasSetTextAction()).performClick()
        rule.waitForIdle()
        data.awaitWrites()
    }

    private val isRadio = SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)

    private fun choose(option: Int) {
        rule.onNode(hasText(string(option)) and isRadio).performScrollTo().performClick()
        rule.waitForIdle()
        data.awaitWrites()
    }

    private fun dismissSheet() {
        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .performSemanticsAction(SemanticsActions.Dismiss)
        rule.waitForIdle()
    }

    private fun removeOption(label: String) {
        rule.onNodeWithContentDescription(string(R.string.exercise_remove, label)).performScrollTo().performClick()
        rule.waitForIdle()
        data.awaitWrites()
    }

    private fun own() = data.storedExercises().single { it.defaultKey == null }

    private fun ownOptions() =
        data
            .storedOptions()
            .filter { it.defaultKey == null }
            .sortedBy { it.position }

    private fun row(slug: String) = checkNotNull(data.exerciseRow(exerciseId(slug)))

    private fun shown(text: String) = rule.onNodeWithText(text).performScrollTo().assertIsDisplayed()

    @Test
    fun theNameBuildsUpAndEachOptionShowsItsFullName() {
        newExercise("Chest Press")

        tap(R.string.variation_add)
        rule.onNode(field(R.string.exercise_variation_search)).performTextReplacement("Incline")
        last(hasText("Incline") and !hasSetTextAction()).performClick()
        addEquipment("Barbell")
        addEquipment("Dumbbell")

        rule.onNodeWithContentDescription("Incline Chest Press").performScrollTo().assertIsDisplayed()
        shown("Incline Barbell Chest Press")
        shown("Incline Dumbbell Chest Press")
    }

    @Test
    fun anAddedOptionGetsTheDefaultConventionAndCompletesTheExercise() {
        newExercise("Landmine Press")
        shown(string(R.string.exercise_incomplete))

        addEquipment("Barbell")

        rule.onNodeWithText(string(R.string.exercise_incomplete)).assertDoesNotExist()
        shown(string(R.string.convention_total_incl_bar))
        val stored = ownOptions().single()
        assertThat(stored.exerciseId).isEqualTo(own().id)
        assertThat(stored.equipmentId).isEqualTo(equipmentId("barbell"))
        assertThat(stored.convention).isEqualTo("total_incl_bar")
    }

    @Test
    fun aDumbbellStartsPerHand() {
        newExercise("Landmine Press")

        addEquipment("Dumbbell")

        assertThat(ownOptions().single().convention).isEqualTo("per_hand")
    }

    @Test
    fun removingTheLastOptionMakesTheExerciseIncompleteAgain() {
        newExercise("Landmine Press")
        addEquipment("Barbell")

        removeOption("Barbell")

        shown(string(R.string.exercise_incomplete))
        assertThat(ownOptions()).isEqualTo(emptyList())
    }

    @Test
    fun theSameEquipmentWithAnotherConventionIsAddedAndBothAreLabelledApart() {
        newExercise("Row")
        addEquipment("Dumbbell")

        addEquipment("Dumbbell")
        shown(string(R.string.exercise_option_exists))
        assertThat(ownOptions().size).isEqualTo(1)
        choose(R.string.convention_single)

        shown("Dumbbell (pair)")
        shown("Dumbbell (single)")
        shown("Dumbbell Row (pair)")
        shown("Dumbbell Row (single)")
        assertThat(ownOptions().map { it.convention }).containsExactly("per_hand", "single")
    }

    @Test
    fun aDuplicateConventionShowsAnInlineMessageAndIsNotStored() {
        newExercise("Row")
        addEquipment("Dumbbell")
        addEquipment("Dumbbell")
        choose(R.string.convention_single)
        val before = ownOptions()

        tap("Dumbbell (single)")
        choose(R.string.convention_per_hand)

        shown(string(R.string.exercise_option_exists))
        assertThat(ownOptions()).isEqualTo(before)

        // Another one can still be picked in the same sheet.
        choose(R.string.convention_stack)
        assertThat(ownOptions().map { it.convention }).containsExactly("per_hand", "stack")
    }

    @Test
    fun changingAnOptionToAnArchivedPairShowsAnInlineMessageAndStoresNothing() {
        data.optionRepository.add(
            exerciseId("chest_press"),
            NewOption("single", equipmentId("dumbbell"), WeightConvention.Known.SINGLE, 3),
        )
        data.optionRepository.archive("single")
        data.awaitWrites()
        val before = data.storedOptions()
        open("Chest Press")

        tap("Dumbbell Chest Press")
        choose(R.string.convention_single)

        shown(string(R.string.exercise_option_archived_exists))
        assertThat(data.storedOptions()).isEqualTo(before)
        val perHand = checkNotNull(data.optionRow(optionId("chest_press", "dumbbell", "per_hand")))
        assertThat(perHand.convention).isEqualTo("per_hand")
        assertThat(checkNotNull(data.optionRow("single")).archived).isEqualTo(true)
    }

    @Test
    fun archivedTypesAreNotOfferedAndAddedOnesAre() {
        data.update(checkNotNull(data.equipmentNamed("Smith Machine")).copy(archived = true))
        data.equipmentRepository.saveName("safety", "Safety squat bar", NewEquipment())
        data.awaitWrites()
        newExercise("Squat")

        tap(R.string.equipment_add)
        rule.onNode(field(R.string.exercise_equipment_search)).performTextReplacement("Smith")
        rule.onNodeWithText("Smith Machine").assertDoesNotExist()
        rule.onNode(field(R.string.exercise_equipment_search)).performTextReplacement("Safety")

        rule.onNodeWithText("Safety squat bar").assertIsDisplayed()
    }

    @Test
    fun withoutWeightNoConventionIsShownAndATypeCannotBeAddedTwice() {
        open("Plank")

        rule.onNode(hasText("Bodyweight") and hasClickAction()).assertDoesNotExist()
        rule.onNodeWithText("Bodyweight").performScrollTo().assertIsDisplayed()
        // The type's name only: the convention of the same name is not shown under it.
        rule.onAllNodes(hasText("Bodyweight"), useUnmergedTree = true).assertCountEquals(1)
        tap(R.string.equipment_add)
        rule.onNode(field(R.string.exercise_equipment_search)).performTextReplacement("Bodyweight")

        last(hasText("Bodyweight") and !hasSetTextAction()).assertIsNotEnabled()
    }

    @Test
    fun aConventionIsKeptWhenTheTrackingTypeChangesAndBack() {
        newExercise("Raise")
        addEquipment("Dumbbell")

        tap(R.string.exercise_tracking)
        choose(R.string.exercise_tracking_reps)
        rule.onNodeWithText(string(R.string.convention_per_hand)).assertDoesNotExist()
        tap(R.string.exercise_tracking)
        choose(R.string.exercise_tracking_reps_weight)

        shown(string(R.string.convention_per_hand))
        assertThat(ownOptions().single().convention).isEqualTo("per_hand")
    }

    @Test
    fun theTrackingTypeOfAnUnusedExerciseCanBeChanged() {
        open("Back Squat")

        tap(R.string.exercise_tracking)
        choose(R.string.exercise_tracking_duration)

        shown(string(R.string.exercise_tracking_duration))
        assertThat(row("back_squat").trackingType).isEqualTo("duration")
    }

    @Test
    fun theEssentialsAreShownWithoutExpandingAnything() {
        open("Chest Press")

        rule.onNodeWithContentDescription("Chest Press").assertIsDisplayed()
        rule.onNode(movementField).assertExists()
        listOf(
            R.string.exercise_variations,
            R.string.exercise_equipment,
            R.string.exercise_tracking,
            R.string.exercise_muscle_primary,
        ).forEach { shown(string(it)) }
        shown("Barbell Chest Press")
        listOf(R.string.exercise_alternate_names, R.string.exercise_muscle_secondary, R.string.exercise_icon)
            .forEach { rule.onNodeWithText(string(it)).assertDoesNotExist() }
        rule.onNodeWithContentDescription(string(R.string.exercise_cooldown)).assertDoesNotExist()
    }

    @Test
    fun undoBringsARemovedOptionBackWithItsConventionThresholdAndPlace() {
        val id = optionId("chest_press", "dumbbell", "per_hand")
        data.update(checkNotNull(data.optionRow(id)).copy(convention = "single", pbMinReps = 8))
        val before = checkNotNull(data.optionRow(id))
        open("Chest Press")

        removeOption("Dumbbell")
        rule.onNodeWithText("Dumbbell Chest Press").assertDoesNotExist()
        rule.onNodeWithText(string(R.string.action_undo)).performClick()
        rule.waitForIdle()
        data.awaitWrites()

        val restored = checkNotNull(data.optionRow(id))
        assertThat(restored.deletedAt).isNull()
        assertThat(restored.convention).isEqualTo("single")
        assertThat(restored.pbMinReps).isEqualTo(8)
        assertThat(restored.position).isEqualTo(before.position)
        val tops =
            listOf("Barbell Chest Press", "Dumbbell Chest Press", "Smith Machine Chest Press").map {
                rule
                    .onNodeWithText(it)
                    .fetchSemanticsNode()
                    .positionInRoot.y
            }
        assertThat(tops).isEqualTo(tops.sorted())
    }

    private fun iconCell(icon: ExerciseIcon) = hasContentDescription(string(icon.labelResourceId)) and isRadio

    private fun more() = tap(R.string.exercise_more)

    @Test
    fun theIconFollowsTheTrackingTypeUntilOneIsPicked() {
        newExercise("Sled Push")
        more()
        shown(string(R.string.exercise_icon_reps_weight))

        tap(R.string.exercise_tracking)
        choose(R.string.exercise_tracking_distance_duration)
        shown(string(R.string.exercise_icon_distance_duration))
        assertThat(own().icon).isNull()

        tap(R.string.exercise_icon)
        ExerciseIcon.entries.forEach { rule.onNode(iconCell(it)).assertExists() }
        rule.onNode(iconCell(ExerciseIcon.ROWING)).performClick()
        data.awaitWrites()
        tap(R.string.exercise_tracking)
        choose(R.string.exercise_tracking_duration)

        shown(string(R.string.exercise_icon_rowing))
        assertThat(own().icon).isEqualTo("rowing")
    }

    @Test
    fun aLongPressOnAnIconShowsItsName() {
        open("Deadlift")
        more()
        tap(R.string.exercise_icon)

        rule.onNode(iconCell(ExerciseIcon.KETTLEBELL)).performTouchInput { longClick() }

        rule.onNodeWithText(string(R.string.exercise_icon_kettlebell)).assertIsDisplayed()
    }

    private val cooldown get() = hasContentDescription(string(R.string.exercise_cooldown))

    private fun spoken(
        minutes: Int,
        seconds: Int,
    ): SemanticsMatcher {
        val resources = RuntimeEnvironment.getApplication().resources
        return SemanticsMatcher.expectValue(
            SemanticsProperties.StateDescription,
            string(
                R.string.exercise_cooldown_spoken,
                resources.getQuantityString(R.plurals.exercise_cooldown_minutes, minutes, minutes),
                resources.getQuantityString(R.plurals.exercise_cooldown_seconds, seconds, seconds),
            ),
        )
    }

    private fun stepButton(label: Int) =
        rule.onNodeWithContentDescription(string(label, string(R.string.exercise_cooldown)))

    private fun enterCooldown(text: String) {
        rule.onNode(cooldown).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        rule.onNode(field(R.string.stepper_enter_minutes_seconds)).performTextReplacement(text)
        rule.onNodeWithText(string(R.string.stepper_confirm)).performClick()
        rule.waitForIdle()
        data.awaitWrites()
    }

    @Test
    fun aNewExerciseHasACooldownOfOneAndAHalfMinutesWhichChangesInFiveSecondSteps() {
        newExercise("Sled Push")
        assertThat(own().cooldownSeconds).isEqualTo(90.0)
        more()
        rule.onNode(cooldown).performScrollTo().assert(spoken(1, 30))

        stepButton(R.string.stepper_increase).performScrollTo().performClick()
        data.awaitWrites()
        assertThat(own().cooldownSeconds).isEqualTo(95.0)

        enterCooldown("2:00")
        assertThat(own().cooldownSeconds).isEqualTo(120.0)
        rule.onNode(cooldown).assert(spoken(2, 0)).performSemanticsAction(SemanticsActions.OnClick)
        rule.onNode(field(R.string.stepper_enter_minutes_seconds)).assert(hasText("2:00"))
    }

    @Test
    fun theCooldownStopsAtZeroAndAtTenMinutes() {
        open("Deadlift")
        more()

        enterCooldown("0:00")
        stepButton(R.string.stepper_decrease).assertIsNotEnabled()
        assertThat(row("deadlift").cooldownSeconds).isEqualTo(0.0)

        enterCooldown("12:00")
        stepButton(R.string.stepper_increase).assertIsNotEnabled()
        assertThat(row("deadlift").cooldownSeconds).isEqualTo(600.0)
    }

    @Test
    fun anUnknownTrackingTypeIsMarkedReadOnlyAndKeptWhenTheMovementChanges() {
        data.update(row("back_squat").copy(trackingType = "carry_time"))
        val app = openExercises()
        awaitNode(hasText(string(R.string.exercise_unsupported)))
        rule.onNode(hasContentDescription("Back Squat")).performSemanticsAction(SemanticsActions.OnClick)
        awaitNode(movementField)

        shown(string(R.string.exercise_unsupported))
        shown(string(R.string.exercise_tracking_unknown))
        rule.onNode(hasText(string(R.string.exercise_tracking)) and hasClickAction()).assertIsNotEnabled()
        rule.onNodeWithText(string(R.string.equipment_add)).assertDoesNotExist()
        rule.onNodeWithContentDescription(string(R.string.exercise_remove, "Barbell")).assertDoesNotExist()
        type("Box Squat")

        assertThat(row("back_squat").movement).isEqualTo("Box Squat")
        assertThat(row("back_squat").trackingType).isEqualTo("carry_time")
        rule.runOnIdle { app.backDispatcher.onBackPressed() }
        awaitNode(hasContentDescription("Box Squat"))
        rule.onNodeWithText(string(R.string.exercise_unsupported)).performSemanticsAction(SemanticsActions.OnClick)
        awaitNode(hasText(string(R.string.exercise_unsupported_reason), substring = true))
    }

    @Test
    fun anUnknownConventionIsMarkedReadOnly() {
        val id = optionId("back_squat", "barbell", "total_incl_bar")
        data.update(checkNotNull(data.optionRow(id)).copy(convention = "per_side"))

        open("Back Squat")

        shown(string(R.string.exercise_unsupported))
        shown(string(R.string.convention_unknown))
        rule.onNodeWithText(string(R.string.equipment_add)).assertDoesNotExist()
        rule.onNode(hasText(string(R.string.exercise_tracking)) and hasClickAction()).assertIsNotEnabled()
        assertThat(checkNotNull(data.optionRow(id)).convention).isEqualTo("per_side")
    }

    @Test
    fun atTwiceTheFontSizeAScreenReaderReachesEveryFieldWithItsNameAndValue() {
        RuntimeEnvironment.setFontScale(2f)
        turnOnTalkBack()
        open("Chest Press")

        rule.onNode(movementField).performScrollTo().assertIsDisplayed()
        shown("Barbell")
        rule
            .onNode(hasText("Barbell Chest Press") and hasText(string(R.string.convention_total_incl_bar)))
            .performScrollTo()
            .assertIsDisplayed()
            .assert(hasClickAction())
        assertTheOptionSheetIsReachable()
        rule
            .onNode(
                hasText(string(R.string.exercise_tracking)) and hasText(string(R.string.exercise_tracking_reps_weight)),
            ).performScrollTo()
            .assertIsDisplayed()
        rule
            .onNode(hasText(string(R.string.exercise_muscle_primary)) and hasText("Chest"))
            .performScrollTo()
            .assertIsDisplayed()
        more()
        rule
            .onNode(field(R.string.exercise_alternate_names) and hasText("Bench Press"))
            .performScrollTo()
            .assertIsDisplayed()
        listOf(
            R.string.exercise_muscle_secondary to "Triceps",
            R.string.exercise_muscle_tertiary to "Front delts",
            R.string.exercise_icon to string(R.string.exercise_icon_reps_weight),
        ).forEach { (name, value) ->
            rule.onNode(hasText(string(name)) and hasText(value)).performScrollTo().assertIsDisplayed()
        }
        rule
            .onNode(cooldown)
            .performScrollTo()
            .assertIsDisplayed()
            .assert(spoken(1, 30))
    }

    private fun assertTheOptionSheetIsReachable() {
        rule
            .onNode(hasText("Barbell Chest Press") and hasClickAction())
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()

        WeightConvention.Known.entries.forEach {
            val convention =
                rule.onNode(
                    hasText(string(it.labelResourceId)) and hasText(string(it.explanationResourceId)) and isRadio,
                )
            convention.performScrollTo().assertIsDisplayed().assert(hasClickAction())
            if (it == WeightConvention.Known.TOTAL_INCL_BAR) {
                convention.assertIsSelected()
            } else {
                convention.assertIsNotSelected()
            }
        }
        shown(string(R.string.pb_threshold_title))
        rule
            .onNode(hasContentDescription(string(R.string.pb_min_reps)))
            .performScrollTo()
            .assertIsDisplayed()
            .assert(hasStateDescription("1 rep (default)"))
        val useDefault = rule.onNode(hasText(string(R.string.pb_use_default)) and hasClickAction())
        useDefault.performScrollTo().assertIsDisplayed().assertIsNotEnabled()
        rule
            .onNodeWithContentDescription(string(R.string.stepper_increase, string(R.string.pb_min_reps)))
            .performScrollTo()
            .performClick()
        rule.waitForIdle()
        useDefault.performScrollTo().assertIsDisplayed().assertIsEnabled()
        dismissSheet()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun onATabletTheEditorIsACappedColumnBesideTheRail() {
        open("Chest Press")

        val bounds = rule.onNode(movementField).getBoundsInRoot()

        assertThat(bounds.right - bounds.left).isLessThanOrEqualTo(600.dp)
        assertThat(bounds.left > 80.dp).isEqualTo(true)
    }
}
