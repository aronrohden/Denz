package dk.rohden.denz.exercises.ui

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.AppHandles
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.variationId
import dk.rohden.denz.testing.screenTitle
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
import java.time.Duration

private const val DEBOUNCE_MILLIS = 300L
private const val TIMEOUT_MILLIS = 10_000L

@RunWith(RobolectricTestRunner::class)
class ExerciseEditorScreensTest {
    @get:Rule(order = 1)
    val rule = createComposeRule()

    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @Before
    fun seed() = data.seed(starterBundle())

    private fun openExercises(): AppHandles {
        val app = rule.showApp(masterData = data)
        rule.navigationItem(R.string.plan_title).performClick()
        awaitNode(hasContentDescription("Back Squat"))
        return app
    }

    private fun awaitNode(matcher: SemanticsMatcher) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun awaitText(text: String) = awaitNode(hasText(text))

    private fun awaitName(name: String) = awaitNode(hasContentDescription(name))

    private fun field(label: Int) = hasSetTextAction() and hasText(string(label))

    private val movementField get() = field(R.string.exercise_movement)

    private fun newExercise() {
        openExercises()
        rule.onNodeWithText(string(R.string.exercise_new)).performClick()
        awaitNode(movementField)
    }

    private fun search(text: String) = rule.onNode(field(R.string.exercise_search_label)).performTextReplacement(text)

    private fun open(
        name: String,
        app: Boolean = true,
    ) {
        if (app) openExercises()
        search(name)
        awaitName(name)
        rule.onNode(hasContentDescription(name)).performClick()
        awaitNode(movementField)
    }

    // A value is stored a short while after typing stops.
    private fun type(
        label: Int,
        text: String,
    ) {
        rule.onNode(field(label)).performScrollTo().performTextReplacement(text)
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DEBOUNCE_MILLIS))
        data.awaitWrites()
    }

    private fun tap(text: String) {
        rule.onNodeWithText(text).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun tap(label: Int) = tap(string(label))

    private fun back(app: AppHandles) = rule.runOnIdle { app.backDispatcher.onBackPressed() }

    private fun pickVariation(name: String) {
        tap(R.string.variation_add)
        pickInSheet(R.string.exercise_variation_search, name)
    }

    private fun pickInSheet(
        searchLabel: Int,
        name: String,
    ) {
        rule.onNode(field(searchLabel)).performTextReplacement(name)
        rule.onNode(hasText(name) and !hasSetTextAction()).performClick()
        data.awaitWrites()
    }

    private fun dismissSheet() {
        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .performSemanticsAction(SemanticsActions.Dismiss)
        rule.waitForIdle()
    }

    private fun own() = data.storedExercises().filter { it.defaultKey == null }

    private fun row(slug: String) = checkNotNull(data.exerciseRow(exerciseId(slug)))

    @Test
    fun newExerciseIsPinnedAndTheTypedExerciseIsStoredAndListedAsIncomplete() {
        val app = rule.showApp(masterData = data)
        rule.navigationItem(R.string.plan_title).performClick()
        awaitName("Back Squat")
        val pinned = rule.onNodeWithText(string(R.string.exercise_new)).assertIsDisplayed()
        assertThat(pinned.getBoundsInRoot().top.value).isGreaterThan(
            rule
                .onRoot()
                .getBoundsInRoot()
                .bottom.value * 0.6f,
        )
        pinned.performClick()
        awaitNode(movementField)
        rule.screenTitle(R.string.exercise_new_title).assertIsDisplayed()

        type(R.string.exercise_movement, "Landmine Press")

        assertThat(own().map { it.movement }).containsExactly("Landmine Press")
        rule.onNodeWithContentDescription("Landmine Press").assertIsDisplayed()
        back(app)
        search("landmine")
        awaitName("Landmine Press")
        rule.onNodeWithText(string(R.string.exercise_incomplete)).assertIsDisplayed()
    }

    @Test
    fun leavingWithoutAMovementStoresNothing() {
        val app = openExercises()
        rule.onNodeWithText(string(R.string.exercise_new)).performClick()
        awaitNode(movementField)

        back(app)
        data.awaitWrites()

        rule.screenTitle(R.string.plan_title).assertIsDisplayed()
        assertThat(own()).isEmpty()
    }

    @Test
    fun theNameBuildsUpFromTheMovementAndAVariation() {
        newExercise()
        type(R.string.exercise_movement, "Chest Press")

        pickVariation("Incline")

        awaitName("Incline Chest Press")
        rule.onNodeWithContentDescription("Incline Chest Press").assertIsDisplayed()
        assertThat(own().single().variation1Id).isEqualTo(variationId("incline"))
    }

    @Test
    fun invalidMovementsShowAnInlineErrorAndAreNotStored() {
        newExercise()
        val resources = RuntimeEnvironment.getApplication().resources

        listOf(
            "   " to string(R.string.exercise_movement_error_empty),
            "a".repeat(61) to resources.getQuantityString(R.plurals.exercise_movement_error_too_long, 60, 60),
            "Two\nlines" to string(R.string.exercise_movement_error_invalid_characters),
        ).forEach { (input, error) ->
            type(R.string.exercise_movement, input)

            rule.onNodeWithText(error).assertIsDisplayed()
            assertThat(own(), name = input).isEmpty()
        }
    }

    @Test
    fun aMovementOfAnotherExerciseIsStoredWithAHint() {
        data.exerciseRepository.saveMovement("curl", "Curl", NewExercise())
        data.awaitWrites()
        newExercise()

        type(R.string.exercise_movement, "curl")

        awaitText(string(R.string.exercise_hint_same_name))
        assertThat(own().map { it.movement }).containsExactly("Curl", "curl")
    }

    @Test
    fun theSameMovementWithAnotherVariationShowsNoHint() {
        newExercise()
        pickVariation("Decline")

        type(R.string.exercise_movement, "Chest Press")

        awaitName("Decline Chest Press")
        rule.onNodeWithText(string(R.string.exercise_hint_same_name)).assertDoesNotExist()
        assertThat(own().single().movement).isEqualTo("Chest Press")
    }

    @Test
    fun aMovementKnownUnderAnotherNameIsStoredWithAHint() {
        newExercise()

        type(R.string.exercise_movement, "Bench Press")

        awaitText(string(R.string.exercise_hint_known_as, "Chest Press", "Bench Press"))
        assertThat(own().single().movement).isEqualTo("Bench Press")
    }

    @Test
    fun aWholeNameTypedAsTheMovementIsStoredWithAHint() {
        newExercise()

        type(R.string.exercise_movement, "Incline Dumbbell Chest Press")

        awaitText(string(R.string.exercise_hint_variation, "Incline"))
        assertThat(own().single().movement).isEqualTo("Incline Dumbbell Chest Press")
    }

    @Test
    fun thePickerAddsANewVariationThatOtherExercisesAreOfferedToo() {
        val app = openExercises()
        open("Deadlift", app = false)
        tap(R.string.variation_add)
        rule.onNode(field(R.string.exercise_variation_search)).performTextReplacement("Deficit")

        rule.onNodeWithText(string(R.string.exercise_picker_add, "Deficit")).performClick()
        data.awaitWrites()

        awaitName("Deficit Deadlift")
        assertThat(row("deadlift").variation1Id).isEqualTo(checkNotNull(data.variationNamed("Deficit")).id)
        back(app)
        open("Back Squat", app = false)
        tap(R.string.variation_add)
        rule.onNode(field(R.string.exercise_variation_search)).performTextReplacement("Defi")
        rule.onNode(hasText("Deficit") and !hasSetTextAction()).assertIsDisplayed()
    }

    @Test
    fun aFullExerciseOffersNoThirdVariationAndNeitherOfItsTwoAgain() {
        newExercise()
        type(R.string.exercise_movement, "Row")
        pickVariation("Seated")
        pickVariation("Single-Arm")
        awaitName("Seated Single-Arm Row")
        val stored = own().single()

        tap(R.string.variation_add)

        rule.onNodeWithText(string(R.string.exercise_variations_full)).assertIsDisplayed()
        listOf("Seated", "Single-Arm", "Close-Grip").forEach {
            rule.onNode(field(R.string.exercise_variation_search)).performTextReplacement(it)
            val inSheet = rule.onAllNodes(hasText(it) and !hasSetTextAction())
            inSheet[inSheet.fetchSemanticsNodes().lastIndex].assertIsNotEnabled()
        }
        rule.onNode(field(R.string.exercise_variation_search)).performTextReplacement("Deficit")
        rule.onNodeWithText(string(R.string.exercise_picker_add, "Deficit")).assertDoesNotExist()
        data.awaitWrites()
        assertThat(own().single()).isEqualTo(stored)
    }

    @Test
    fun removingTheFirstVariationMakesTheSecondTheFirst() {
        newExercise()
        type(R.string.exercise_movement, "Row")
        pickVariation("Seated")
        pickVariation("Single-Arm")
        awaitName("Seated Single-Arm Row")

        rule.onNodeWithContentDescription(string(R.string.exercise_remove, "Seated")).performScrollTo().performClick()
        data.awaitWrites()

        awaitName("Single-Arm Row")
        assertThat(own().single().variation1Id).isEqualTo(variationId("single_arm"))
    }

    @Test
    fun alternateNamesAreFoundBySearchButAreNotPartOfTheName() {
        val app = openExercises()
        open("Deadlift", app = false)
        tap(R.string.exercise_more)

        type(R.string.exercise_alternate_names, "Floor Pull, , Ground Lift, floor pull")

        assertThat(row("deadlift").alsoKnownAs).isEqualTo("Floor Pull, Ground Lift")
        back(app)
        search("floor")
        awaitText(string(R.string.exercise_also_known_as, "Floor Pull"))
        rule.onNodeWithContentDescription("Deadlift").assertIsDisplayed()
    }

    @Test
    fun alternateNamesOverTheLimitsShowTheLimitAndAreNotStored() {
        open("Chest Press")
        tap(R.string.exercise_more)
        val resources = RuntimeEnvironment.getApplication().resources

        listOf(
            "a, b, c, d, e, f" to
                resources.getQuantityString(R.plurals.exercise_alternate_names_error_too_many, 5, 5),
            "a".repeat(61) to
                resources.getQuantityString(R.plurals.exercise_alternate_names_error_name_too_long, 60, 60),
            listOf('a', 'b', 'c', 'd').joinToString(",") { it.toString().repeat(55) } to
                resources.getQuantityString(R.plurals.exercise_alternate_names_error_total_too_long, 200, 200),
        ).forEach { (input, error) ->
            type(R.string.exercise_alternate_names, input)

            rule.onNodeWithText(error).performScrollTo().assertIsDisplayed()
            assertThat(row("chest_press").alsoKnownAs, name = input).isEqualTo("Bench Press")
        }
    }

    private fun tagMuscle(
        role: Int,
        name: String,
    ) {
        tap(role)
        pickInSheet(R.string.exercise_muscle_search, name)
    }

    @Test
    fun threeMusclesAreTaggedInTheirRolesAndThereIsNoFourthOrRepeat() {
        newExercise()
        type(R.string.exercise_movement, "Fly")
        rule.onNodeWithText(string(R.string.exercise_no_muscles_hint)).performScrollTo().assertIsDisplayed()

        tagMuscle(R.string.exercise_muscle_primary, "Chest")
        tap(R.string.exercise_more)
        tagMuscle(R.string.exercise_muscle_secondary, "Triceps")
        tagMuscle(R.string.exercise_muscle_tertiary, "Front delts")

        rule.onNodeWithText(string(R.string.exercise_no_muscles_hint)).assertDoesNotExist()
        val tops =
            listOf("Chest", "Triceps", "Front delts").map {
                rule
                    .onNodeWithContentDescription(string(R.string.exercise_remove, it))
                    .fetchSemanticsNode()
                    .positionInRoot.y
            }
        assertThat(tops).isEqualTo(tops.sorted())
        val stored = own().single()
        assertThat(listOf(stored.primaryMuscleId, stored.secondaryMuscleId, stored.tertiaryMuscleId))
            .containsExactly(defaultId("chest"), defaultId("triceps"), defaultId("front_delts"))

        // The three roles are all there is: choosing again replaces one, and a tagged group cannot be picked.
        tap(R.string.exercise_muscle_tertiary)
        rule.onNode(field(R.string.exercise_muscle_search)).performTextReplacement("Chest")
        val inSheet = rule.onAllNodes(hasText("Chest") and !hasSetTextAction())
        inSheet[inSheet.fetchSemanticsNodes().lastIndex].assertIsNotEnabled()
        dismissSheet()
        data.awaitWrites()
        assertThat(own().single()).isEqualTo(stored)
    }

    @Test
    fun removingThePrimaryMovesTheOthersUp() {
        open("Chest Press")

        rule.onNodeWithContentDescription(string(R.string.exercise_remove, "Chest")).performScrollTo().performClick()
        data.awaitWrites()

        val stored = row("chest_press")
        assertThat(stored.primaryMuscleId).isEqualTo(defaultId("triceps"))
        assertThat(stored.secondaryMuscleId).isEqualTo(defaultId("front_delts"))
        assertThat(stored.tertiaryMuscleId).isEqualTo(null)
    }

    @Test
    fun aMuscleGroupAddedFromThePickerIsCreatedAndTagged() {
        open("Push-Up")
        rule.onNodeWithContentDescription(string(R.string.exercise_remove, "Chest")).performScrollTo().performClick()
        tap(R.string.exercise_muscle_primary)
        rule.onNode(field(R.string.exercise_muscle_search)).performTextReplacement("Serratus")

        rule.onNodeWithText(string(R.string.exercise_picker_add, "Serratus")).performClick()
        data.awaitWrites()

        val group = checkNotNull(data.storedNamed("Serratus"))
        assertThat(group.recoverySeconds).isEqualTo(48 * 3600.0)
        assertThat(row("push_up").primaryMuscleId).isEqualTo(group.id)
        awaitText("Serratus")
    }

    @Test
    fun aGroupAddedInTheManagementScreenIsOfferedAsAMuscleTag() {
        data.repository.saveName("serratus", "Serratus", 48)
        data.awaitWrites()
        open("Deadlift")

        tap(R.string.exercise_muscle_primary)

        rule
            .onNode(hasScrollToIndexAction() and !hasSetTextAction())
            .performScrollToNode(hasText("Serratus"))
        rule.onNodeWithText("Serratus").assertIsDisplayed()
    }
}
