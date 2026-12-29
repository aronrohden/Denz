package dk.rohden.denz.programs.ui

import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.effectiveOption
import dk.rohden.denz.domain.program.exerciseName
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.navigation.turnOnTalkBack
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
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

/** The session screen with its exercise blocks, over real storage. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class SessionScreenTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private val chestPress = exerciseId("chest_press")
    private val barbell = optionId("chest_press", "barbell", "total_incl_bar")
    private val dumbbell = optionId("chest_press", "dumbbell", "per_hand")

    @Before
    fun program() {
        data.seed(starterBundle())
        data.useWeightUnit(WeightUnit.KG)
        data.insert(programRow("p", "Split"))
        data.insertPhases(phaseRow("ph", "p"))
        data.insertDays(dayRow("d", "p", "ph"))
        data.insertSessions(sessionRow("push", "p", "d", name = "Push"))
    }

    /** A block of an exercise of the user's own, with three sets of 8 x 60 kg. */
    private fun block(
        id: String,
        movement: String,
        position: Int = 0,
        sets: Int = 3,
    ) {
        if (data.exerciseRow("$id-e") == null) data.addChestExercise("$id-e", movement)
        data.insertBlocks(blockRow(id, "p", "push", "$id-e", position))
        data.insertSets(*Array(sets) { setRow("$id-$it", "p", id, it) })
    }

    private fun open() {
        rule.openProgram(data, "Split")
        rule.showItem(hasText("Push"))
        click(hasText("Push"))
        rule.await(isHeading() and hasText("Push"))
    }

    private fun click(matcher: SemanticsMatcher) {
        rule.onNode(matcher).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun show(matcher: SemanticsMatcher) = rule.onNodeWithTag(SESSION_ITEMS_TAG).performScrollToNode(matcher)

    private fun line(text: String) = hasContentDescription(text)

    private fun number(
        field: Int,
        value: String,
    ) = hasContentDescription("${string(field)}: $value", substring = true)

    private fun field(label: String) = hasSetTextAction() and hasText(label)

    private fun blocks(): List<Block> =
        data
            .storedPlan()
            .phases
            .single()
            .days
            .single()
            .sessions
            .single()
            .blocks

    private fun names() = blocks().map { it.exerciseName?.full }

    private fun choose(
        name: String,
        action: Int,
    ) {
        show(itemActions(name))
        click(itemActions(name))
        rule.await(hasText(string(action)))
        rule.onNodeWithText(string(action)).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun undo() {
        rule.await(hasText(string(R.string.action_undo)))
        click(hasText(string(R.string.action_undo)))
    }

    private fun pick(name: String) {
        rule.await(hasText(string(R.string.exercise_search_label)) and hasSetTextAction())
        rule.onNode(field(string(R.string.exercise_search_label))).performTextReplacement(name)
        rule.await(hasContentDescription(name))
        click(hasContentDescription(name))
    }

    private fun add() {
        rule.await(hasText(string(R.string.program_add_exercise)))
        rule
            .onAllNodes(hasText(string(R.string.program_add_exercise)))[0]
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    @Test
    fun anExerciseIsSearchedForAndAddedAtTheEndWithThreeSets() {
        block("a", "Press")
        open()

        add()
        rule.await(field(string(R.string.exercise_search_label)))
        rule.onNode(field(string(R.string.exercise_search_label))).performTextReplacement("bench")
        rule.await(hasContentDescription("Dumbbell Chest Press"))
        click(hasContentDescription("Dumbbell Chest Press"))

        rule.await(line("3 sets"))
        rule.onNode(hasContentDescription("Dumbbell Chest Press")).assertExists()
        assertThat(names()).containsExactly("Barbell Press", "Dumbbell Chest Press")
        val stored = blocks().last()
        assertThat(stored.exerciseId).isEqualTo(chestPress)
        assertThat(stored.optionId).isEqualTo(dumbbell)
        assertThat(stored.sets.size).isEqualTo(3)
    }

    @Test
    fun hiddenDefaultExercisesAreNotedInThePickerAndCanBeShown() {
        data.defaultContent.setShowDefaultExercises(false)
        data.addChestExercise("landmine", "Landmine Press")
        open()

        add()
        rule.await(hasText(string(R.string.exercise_defaults_hidden)))
        rule.await(hasContentDescription("Barbell Landmine Press"))
        rule.onNode(hasContentDescription("Dumbbell Chest Press")).assertDoesNotExist()
        click(hasText(string(R.string.exercise_defaults_show)))
        rule.onNode(field(string(R.string.exercise_search_label))).performTextReplacement("Barbell Chest Press")

        rule.await(hasContentDescription("Barbell Chest Press"))
    }

    @Test
    fun anExerciseCreatedFromThePickerIsAddedAsABlock() {
        open()
        add()
        rule.await(field(string(R.string.exercise_search_label)))
        rule.onNode(field(string(R.string.exercise_search_label))).performTextReplacement("Landmine Press")

        click(hasText(string(R.string.exercise_new)))
        rule.await(field(string(R.string.exercise_movement)) and hasText("Landmine Press"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DEBOUNCE_MILLIS))
        data.awaitWrites()
        rule
            .onNodeWithText(string(R.string.equipment_add))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.onNode(field(string(R.string.exercise_equipment_search))).performTextReplacement("Barbell")
        val matches = rule.onAllNodes(hasText("Barbell") and !hasSetTextAction())
        matches[matches.fetchSemanticsNodes().lastIndex].performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        data.awaitWrites()
        click(hasContentDescription(string(R.string.action_navigate_up)))

        // The picker lists the new exercise too, before it hands it to the session; only a block has a line of sets.
        rule.await(line("3 sets"))
        rule.await(hasContentDescription("Barbell Landmine Press"))
        assertThat(names()).containsExactly("Barbell Landmine Press")
        assertThat(blocks().single().sets.size).isEqualTo(3)
        assertThat(
            blocks()
                .single()
                .effectiveOption
                ?.name
                ?.full,
        ).isEqualTo("Barbell Landmine Press")
    }

    @Test
    fun theLineShowsEqualSetsWithTheirWarmups() {
        block("b", "Press")
        data.insertSets(setRow("w", "p", "b", 0).copy(kind = "warmup", reps = 10, weightKg = 20.0))

        open()

        rule.await(line("3 × 8 @ 60 kg · +1 warm-up"))
    }

    @Test
    fun aCustomisedLineShowsTheRangeAndOpensTheBlockEditor() {
        data.addChestExercise("press", "Press")
        data.insertBlocks(blockRow("b", "p", "push", "press").copy(customised = true))
        val targets = listOf(10 to 60.0, 8 to 65.0, 8 to 65.0, 6 to 70.0)
        data.insertSets(
            *targets
                .mapIndexed { at, (reps, weight) -> setRow("s$at", "p", "b", at).copy(reps = reps, weightKg = weight) }
                .toTypedArray(),
        )
        open()

        val line = hasText("4 sets · 10/8/8/6 @ 60–70 kg")
        rule.await(line)
        click(line)

        rule.await(isHeading() and hasText(string(R.string.program_block_editor)))
    }

    @Test
    fun theNumbersOfTheLineAreEditedInPlace() {
        block("b", "Press")
        open()
        rule.await(line("3 × 8 @ 60 kg"))

        click(number(R.string.program_sets, "3"))
        rule.await(field(string(R.string.program_sets)))
        rule.onNode(field(string(R.string.program_sets))).assertIsFocused().performTextReplacement("4")
        click(number(R.string.program_reps, "8"))
        rule.await(field(string(R.string.program_reps)))
        rule.onNode(field(string(R.string.program_reps))).performTextReplacement("10")
        rule.onNode(field(string(R.string.program_reps))).performImeAction()
        rule.waitForIdle()

        rule.await(line("4 × 10 @ 60 kg"))
        val sets = blocks().single().sets
        assertThat(sets.map { it.reps }).containsExactly(10, 10, 10, 10)
        assertThat(sets.map { it.weightKg }).containsExactly(60.0, 60.0, 60.0, 60.0)
    }

    @Test
    @Config(qualifiers = "da-rDK-w411dp-h891dp")
    fun aWeightIsTypedAndSteppedAsTheRegionWritesIt() {
        block("b", "Press")
        open()

        click(number(R.string.program_weight, "60 kg"))
        val label = string(R.string.program_weight_in, string(R.string.unit_kg))
        rule.await(field(label))
        rule.onNode(field(label)).performTextReplacement("62,5")
        rule.await(line("3 × 8 @ 62,5 kg"))
        click(hasContentDescription(string(R.string.stepper_increase, label)))

        rule.await(line("3 × 8 @ 65 kg"))
        rule.onNode(field(label)).performImeAction()
        rule.waitForIdle()
        assertThat(blocks().single().sets.map { it.weightKg }).containsExactly(65.0, 65.0, 65.0)
    }

    @Test
    fun anOutOfRangeValueShowsAnErrorAndStoresNothing() {
        block("b", "Press")
        open()

        click(number(R.string.program_reps, "8"))
        rule.await(field(string(R.string.program_reps)))
        rule.onNode(field(string(R.string.program_reps))).performTextReplacement("1001")

        rule.await(hasText("1000", substring = true) or hasText("1,000", substring = true))
        rule.onNode(field(string(R.string.program_reps))).performImeAction()
        rule.waitForIdle()
        assertThat(blocks().single().sets.map { it.reps }).containsExactly(8, 8, 8)
    }

    @Test
    fun theEstimateFollowsTheSetsAndShowsOnTheProgramScreenToo() {
        block("b", "Press")
        open()
        rule.await(hasText("~5 min"))

        click(number(R.string.program_sets, "3"))
        rule.await(field(string(R.string.program_sets)))
        rule.onNode(field(string(R.string.program_sets))).performTextReplacement("4")

        rule.await(hasText("~8 min"))
        rule.onNode(field(string(R.string.program_sets))).performImeAction()
        click(hasContentDescription(string(R.string.action_navigate_up)))
        rule.await(hasText("~8 min", substring = true))
    }

    @Test
    fun aSwapKeepsTheSetsAndCanBeUndone() {
        block("b", "Press")
        open()
        rule.await(line("3 × 8 @ 60 kg"))

        choose("Barbell Press", R.string.program_swap_exercise)
        pick("Plank")

        rule.await(line("3 sets"))
        val swapped = blocks().single()
        assertThat(swapped.exerciseId).isEqualTo(exerciseId("plank"))
        assertThat(swapped.sets.size).isEqualTo(3)
        assertThat(swapped.sets.map { listOf(it.reps, it.weightKg, it.durationSeconds) }.distinct())
            .containsExactly(listOf(null, null, null))

        undo()

        rule.await(line("3 × 8 @ 60 kg"))
        assertThat(blocks().single().exerciseId).isEqualTo("b-e")
        assertThat(blocks().single().sets.map { it.reps }).containsExactly(8, 8, 8)
    }

    @Test
    fun aBlockIsDuplicatedAfterItselfAndRemovedWithUndo() {
        block("a", "Press")
        block("b", "Fly", position = 1)
        open()

        choose("Barbell Press", R.string.action_duplicate)
        rule.awaitTrue { names().size == 3 }
        assertThat(names()).containsExactly("Barbell Press", "Barbell Press", "Barbell Fly")
        assertThat(blocks()[1].sets.map { it.reps }).containsExactly(8, 8, 8)

        choose("Barbell Fly", R.string.action_remove)
        // The undo of the duplication can still show, so wait for the removal itself.
        rule.awaitGone(hasContentDescription("Barbell Fly"))
        rule.await(hasText(string(R.string.action_undo)))
        assertThat(names()).containsExactly("Barbell Press", "Barbell Press")

        undo()

        rule.await(hasContentDescription("Barbell Fly"))
        assertThat(names()).containsExactly("Barbell Press", "Barbell Press", "Barbell Fly")
        assertThat(blocks()[2].sets.map { it.id }).containsExactly("b-0", "b-1", "b-2")
    }

    @Test
    fun blocksMoveWithTheirActionsAndByDragging() {
        block("a", "Press")
        block("b", "Fly", position = 1)
        open()

        val handle = hasContentDescription(string(R.string.program_reorder, "Barbell Press"))
        val other = hasContentDescription(string(R.string.program_reorder, "Barbell Fly"))
        choose("Barbell Fly", R.string.action_move_up)
        rule.awaitTrue { top(other) < top(handle) }
        assertThat(names()).containsExactly("Barbell Fly", "Barbell Press")

        val distance = top(handle) - top(other)
        rule.onNode(handle).performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, -(distance + height) / 10)) }
            up()
        }
        rule.waitForIdle()

        assertThat(names()).containsExactly("Barbell Press", "Barbell Fly")
    }

    private fun top(matcher: SemanticsMatcher) =
        rule
            .onNode(matcher)
            .fetchSemanticsNode()
            .boundsInRoot.top

    @Test
    fun aBlockWhoseExerciseIsMissingOffersASwap() {
        data.insertBlocks(blockRow("b", "p", "push", "gone"))
        data.insertSets(setRow("s", "p", "b"))
        open()

        rule.await(hasText(string(R.string.program_missing_exercise)))
        rule.onNode(hasText(string(R.string.program_swap_exercise))).performSemanticsAction(SemanticsActions.OnClick)
        pick("Barbell Chest Press")

        rule.await(line("1 × 8 @ 60 kg"))
        assertThat(blocks().single().optionId).isEqualTo(barbell)
    }

    @Test
    fun aRemovedOptionShowsTheFirstOneAndStoresNothing() {
        data.insertBlocks(blockRow("b", "p", "push", chestPress).copy(optionId = dumbbell))
        data.insertSets(setRow("s", "p", "b"))
        data.update(checkNotNull(data.optionRow(dumbbell)).copy(deletedAt = MasterDataFixture.NOW))

        open()

        rule.await(hasContentDescription("Barbell Chest Press"))
        assertThat(blocks().single().optionId).isEqualTo(dumbbell)
        assertThat(data.storedOptions().filter { it.equipmentId == equipmentId("dumbbell") && it.id == dumbbell })
            .isEmpty()
    }

    @Test
    fun aBlockReadsItsExerciseWithEquipmentAndItsSets() {
        data.insertBlocks(blockRow("b", "p", "push", chestPress).copy(optionId = barbell))
        data.insertSets(setRow("w", "p", "b", 0).copy(kind = "warmup", reps = 10, weightKg = 20.0))
        data.insertSets(*Array(3) { setRow("s$it", "p", "b", it + 1) })

        open()

        rule.await(line("3 × 8 @ 60 kg · +1 warm-up"))
        rule.onNode(hasContentDescription("Barbell Chest Press")).assertExists()
    }

    @Test
    fun aTimedExerciseReadsItsTime() {
        data.insertBlocks(blockRow("b", "p", "push", exerciseId("plank")))
        data.insertSets(
            *Array(3) { setRow("s$it", "p", "b", it).copy(reps = null, weightKg = null, durationSeconds = 45.0) },
        )

        open()

        rule.await(line("3 × 0:45"))
    }

    @Test
    @Config(qualifiers = "da-rDK-w411dp-h891dp")
    fun poundsAreWrittenAsTheRegionWritesThem() {
        data.useWeightUnit(WeightUnit.LB)
        data.addChestExercise("press", "Press")
        data.insertBlocks(blockRow("b", "p", "push", "press"))
        val weight = WeightUnit.LB.toCanonical(102.5)
        data.insertSets(*Array(3) { setRow("s$it", "p", "b", it).copy(reps = 5, weightKg = weight) })

        open()

        rule.await(line("3 × 5 @ 102,5 lb"))
    }

    @Test
    fun aValueTypedJustBeforeLeavingIsStored() {
        block("b", "Press")
        open()

        click(number(R.string.program_weight, "60 kg"))
        val label = string(R.string.program_weight_in, string(R.string.unit_kg))
        rule.await(field(label))
        rule.onNode(field(label)).performTextReplacement("70")
        click(hasContentDescription(string(R.string.action_navigate_up)))

        assertThat(blocks().single().sets.map { it.weightKg }).containsExactly(70.0, 70.0, 70.0)
    }

    @Test
    fun aBlockIsMovedWithAScreenReaderAction() {
        turnOnTalkBack()
        block("a", "Press")
        block("b", "Fly", position = 1)
        open()

        val title = isHeading() and hasContentDescription("Barbell Fly")
        val actions = rule.onNode(title).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertThat(actions.map { it.label }).containsExactly(string(R.string.action_move_up))
        rule.runOnUiThread { actions.single().action() }
        rule.waitForIdle()

        rule.await(hasText(string(R.string.action_undo)))
        assertThat(names()).containsExactly("Barbell Fly", "Barbell Press")
        undo()
        rule.waitForIdle()
        assertThat(names()).containsExactly("Barbell Press", "Barbell Fly")
    }

    @Test
    fun aSessionWithoutExercisesSaysSoAndHasNoEstimate() {
        open()

        rule.await(hasText(string(R.string.program_no_exercises)))
        rule.onNode(hasText("min", substring = true)).assertDoesNotExist()
    }

    @Test
    fun atTwiceTheFontSizeEveryActionIsReachable() {
        RuntimeEnvironment.setFontScale(2f)
        block("b", "Press")
        open()

        show(number(R.string.program_reps, "8"))
        click(number(R.string.program_reps, "8"))
        rule.await(field(string(R.string.program_reps)))
        rule.onNode(field(string(R.string.program_reps))).assertIsDisplayed()
        rule
            .onNodeWithContentDescription(string(R.string.stepper_increase, string(R.string.program_reps)))
            .assertIsDisplayed()
        click(hasContentDescription(string(R.string.stepper_increase, string(R.string.program_reps))))
        rule.await(line("3 × 9 @ 60 kg"))
        rule.onNode(field(string(R.string.program_reps))).performImeAction()

        show(itemActions("Barbell Press"))
        rule.onNode(itemActions("Barbell Press")).assertIsDisplayed()
        rule.onAllNodes(hasText(string(R.string.program_add_exercise)))[0].assertIsDisplayed()
        assertThat(
            blocks()
                .single()
                .sets
                .first()
                .reps,
        ).isEqualTo(9)
        assertThat(blocks().single().notes).isNull()
    }
}
