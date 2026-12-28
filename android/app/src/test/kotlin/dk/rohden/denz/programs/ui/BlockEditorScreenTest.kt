package dk.rohden.denz.programs.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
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
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.data.program.ProgramSetEntity
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.navigation.turnOnTalkBack
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
import dk.rohden.denz.testing.string
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The block editor, reached from a session, over real storage. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS")
class BlockEditorScreenTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    @Before
    fun program() {
        data.seed()
        data.useWeightUnit(WeightUnit.KG)
        data.useDistanceUnit(DistanceUnit.KM)
        data.insert(programRow("p", "Split"))
        data.insertPhases(phaseRow("ph", "p"))
        data.insertDays(dayRow("d", "p", "ph"))
        data.insertSessions(sessionRow("push", "p", "d", name = "Push"))
    }

    private fun block(
        exercise: String = "chest_press",
        equipment: String = "barbell",
        convention: String = "total_incl_bar",
        sets: Int = 3,
        change: (ProgramSetEntity) -> ProgramSetEntity = { it },
    ) {
        data.insertBlocks(
            blockRow("b", "p", "push", exerciseId(exercise))
                .copy(optionId = optionId(exercise, equipment, convention)),
        )
        data.insertSets(*Array(sets) { change(setRow("s$it", "p", "b", it)) })
    }

    private fun emptyTargets(set: ProgramSetEntity) = set.copy(reps = null, weightKg = null)

    private fun click(matcher: SemanticsMatcher) {
        rule.onNode(matcher).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun open(name: String = "Barbell Chest Press") {
        rule.openProgram(data, "Split")
        rule.showItem(hasText("Push"))
        click(hasText("Push"))
        rule.await(isHeading() and hasText("Push"))
        openBlock(name)
    }

    private fun openBlock(name: String) {
        val title = hasContentDescription(name) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)
        rule.await(title)
        click(title)
        rule.await(hasTestTag(BLOCK_EDITOR_ITEMS_TAG))
    }

    private fun show(matcher: SemanticsMatcher) {
        rule.onNodeWithTag(BLOCK_EDITOR_ITEMS_TAG).performScrollToNode(matcher)
        rule.waitForIdle()
    }

    private fun row(setId: String?) = hasTestTag(setRowTag(setId))

    private fun field(
        setId: String?,
        label: String,
    ) = hasSetTextAction() and hasText(label) and hasAnyAncestor(row(setId))

    private fun type(
        setId: String?,
        label: String,
        text: String,
    ) {
        show(row(setId))
        rule.onNode(field(setId, label)).performScrollTo().performTextReplacement(text)
        rule.onNode(field(setId, label)).performImeAction()
        rule.waitForIdle()
    }

    private fun button(action: Int) {
        show(hasText(string(action)))
        rule.onNodeWithText(string(action)).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun stored(): Block =
        data
            .storedPlan()
            .phases
            .single()
            .days
            .single()
            .sessions
            .single()
            .blocks
            .single()

    private fun back() = click(hasContentDescription(string(R.string.action_navigate_up)))

    private val reps get() = string(R.string.program_reps)
    private val weight get() = string(R.string.program_weight_in, string(R.string.unit_kg))

    @Test
    fun theEditorShowsExerciseEquipmentNotesWarmupsAndOneRowForAllSets() {
        block()
        open()

        rule.onNode(hasContentDescription("Barbell Chest Press") and isHeading()).assertIsDisplayed()
        rule
            .onNode(hasText("Barbell ${string(R.string.program_dot)} ${string(R.string.convention_total_incl_bar)}"))
            .assertIsSelected()
        rule.onNode(hasText(string(R.string.program_notes)) and hasSetTextAction()).assertIsDisplayed()
        show(hasText(string(R.string.program_warmup_sets)))
        show(row(null))
        rule.onNode(field(null, reps)).assert(hasText("8"))
        rule.onNode(field(null, weight)).assert(hasText("60"))
        show(hasText(string(R.string.program_customise)))
    }

    @Test
    fun repsAreStoredWithoutAWeight() {
        block(change = ::emptyTargets)
        open()

        type(null, reps, "8")

        assertThat(stored().sets.map { it.reps }).containsExactly(8, 8, 8)
        assertThat(stored().sets.map { it.weightKg }).containsExactly(null, null, null)
    }

    @Test
    fun anAssistedPullUpStoresTheAssistance() {
        block("pull_up", "machine", "assisted", change = ::emptyTargets)
        open("Assisted Machine Pull-Up")

        type(null, string(R.string.program_assistance_in, string(R.string.unit_kg)), "20")

        assertThat(stored().sets.map { it.weightKg }).containsExactly(20.0, 20.0, 20.0)
    }

    @Test
    fun runningTargetsAreStoredInMetresAndSeconds() {
        block("running", "bodyweight", "bodyweight", sets = 1, change = ::emptyTargets)
        open("Running")

        type(null, string(R.string.program_distance_in, string(R.string.unit_km)), "5")
        type(null, string(R.string.program_time), "25:00")

        val set = stored().sets.single()
        assertThat(set.distanceM).isEqualTo(5_000.0)
        assertThat(set.durationSeconds).isEqualTo(1_500.0)
        rule.onNode(field(null, weight)).assertDoesNotExist()
        rule.onNode(field(null, reps)).assertDoesNotExist()
    }

    @Test
    fun aValueOutsideTheRulesShowsAnErrorAndIsNotStored() {
        block()
        open()

        type(null, reps, "1001")

        val error = string(R.string.decimal_error_out_of_range, "1", "1,000")
        rule.onNode(field(null, reps)).assert(hasText(error))
        rule.onNode(field(null, reps)).assert(hasText("1001"))
        assertThat(stored().sets.map { it.reps }).containsExactly(8, 8, 8)
    }

    @Test
    fun aWarmupIsAddedAboveTheWorkingSetsAndMarkedAndCountedInTheSummary() {
        block()
        open()

        button(R.string.program_add_warmup)
        val first = stored().sets.first()
        assertThat(first.kind.code).isEqualTo("warmup")
        type(first.id, reps, "10")
        type(first.id, weight, "20")
        button(R.string.program_add_warmup)
        val second = stored().sets[1]
        type(second.id, reps, "5")
        type(second.id, weight, "40")

        val sets = stored().sets
        assertThat(sets.map { it.kind.code }).containsExactly("warmup", "warmup", "working", "working", "working")
        assertThat(sets.map { it.reps to it.weightKg }.take(2)).containsExactly(10 to 20.0, 5 to 40.0)
        show(row(first.id))
        rule.onNode(isHeading() and hasText(string(R.string.program_warmup_number, 1))).assertExists()
        show(row(second.id))
        rule.onNode(isHeading() and hasText(string(R.string.program_warmup_number, 2))).assertExists()
        back()
        rule.await(hasContentDescription("3 × 8 @ 60 kg · +2 warm-up"))
    }

    @Test
    fun theLastWorkingSetCannotBeRemovedButAWarmupCan() {
        block(sets = 1)
        open()
        button(R.string.program_add_warmup)
        button(R.string.program_customise)
        val warmup = stored().sets.first().id

        show(row(warmup))
        val remove = string(R.string.program_remove_set, string(R.string.program_warmup_number, 1))
        rule.onNodeWithContentDescription(remove).assertExists()
        show(row("s0"))
        rule
            .onNodeWithContentDescription(
                string(R.string.program_remove_set, string(R.string.program_set_number, 1)),
            ).assertDoesNotExist()
    }

    @Test
    fun aWeightInTheSharedRowIsGivenToAllWorkingSets() {
        block()
        open()

        type(null, weight, "62.5")

        assertThat(stored().sets.map { it.weightKg }).containsExactly(62.5, 62.5, 62.5)
    }

    @Test
    fun aPyramidShowsInTheSessionSummaryAndSameForAllSetsCanBeUndone() {
        block()
        open()
        button(R.string.program_customise)
        button(R.string.program_add_set)
        val ids = stored().sets.map { it.id }
        ids.zip(listOf("10" to "60", "8" to "65", "8" to "65", "6" to "70")).forEach { (id, target) ->
            type(id, reps, target.first)
            type(id, weight, target.second)
        }
        back()
        val pyramid = "4 sets · 10/8/8/6 @ 60–70 kg"
        rule.await(hasText(pyramid))

        openBlock("Barbell Chest Press")
        button(R.string.program_same_for_all)

        assertThat(stored().sets.map { it.reps to it.weightKg }).containsExactly(*Array(4) { 10 to 60.0 })
        rule.await(hasText(string(R.string.action_undo)))
        click(hasText(string(R.string.action_undo)))
        rule.waitUntil { stored().customised }
        assertThat(stored().sets.map { it.reps }).containsExactly(10, 8, 8, 6)
    }

    @Test
    fun anotherEquipmentKeepsTheWeightAsAWeightPerHand() {
        block()
        open()
        val dumbbell = "Dumbbell ${string(R.string.program_dot)} ${string(R.string.convention_per_hand)}"

        click(hasText(dumbbell))

        rule.await(hasContentDescription("Dumbbell Chest Press"))
        rule.onNode(hasText(dumbbell)).assertIsSelected()
        show(row(null))
        rule
            .onNode(field(null, string(R.string.program_weight_per_hand_in, string(R.string.unit_kg))))
            .assert(hasText("60"))
        assertThat(stored().optionId).isEqualTo(optionId("chest_press", "dumbbell", "per_hand"))
        assertThat(stored().sets.map { it.weightKg }).containsExactly(60.0, 60.0, 60.0)
    }

    @Test
    fun oneSetsCooldownIsOverriddenAndGoesBackToTheExercisesCooldown() {
        block()
        open()
        button(R.string.program_customise)
        val cooldown = string(R.string.program_cooldown_of, string(R.string.program_set_number, 3))
        show(row("s2"))
        rule
            .onNode(hasContentDescription(cooldown) and hasAnyAncestor(row("s2")))
            .assert(hasStateContaining(string(R.string.program_cooldown_default)))

        // Twice the step of five seconds.
        repeat(2) {
            show(row("s2"))
            click(hasContentDescription(string(R.string.stepper_increase, cooldown)))
        }

        assertThat(stored().sets.map { it.cooldownSeconds }).containsExactly(null, null, 100.0)
        show(row("s2"))
        rule
            .onNode(hasContentDescription(cooldown) and hasAnyAncestor(row("s2")))
            .assert(hasStateContaining(string(R.string.program_cooldown_overridden)))
        button(R.string.program_cooldown_use_default)
        assertThat(stored().sets.map { it.cooldownSeconds }).containsExactly(null, null, null)
    }

    @Test
    fun aTypedCooldownInTheSharedRowOverridesEveryWorkingSet() {
        block()
        open()
        val cooldown = string(R.string.exercise_cooldown)
        show(row(null))
        rule
            .onNode(hasContentDescription(cooldown) and hasAnyAncestor(row(null)))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)

        rule
            .onNode(hasSetTextAction() and hasText(string(R.string.stepper_enter_minutes_seconds)))
            .performTextReplacement("2:00")
        click(hasText(string(R.string.stepper_confirm)))

        assertThat(stored().sets.map { it.cooldownSeconds }).containsExactly(120.0, 120.0, 120.0)
        show(row(null))
        rule
            .onNode(hasContentDescription(cooldown) and hasAnyAncestor(row(null)))
            .assert(hasStateContaining(string(R.string.program_cooldown_overridden)))
    }

    @Test
    fun notesAreStoredAsPlainTextWithoutLinks() {
        block()
        open()
        val notes = hasSetTextAction() and hasText(string(R.string.program_notes))
        val text = "Watch https://example.com/form\n**slowly**"

        rule.onNode(notes).performTextReplacement(text)
        back()

        rule.await(hasContentDescription("3 × 8 @ 60 kg"))
        assertThat(stored().notes).isEqualTo(text)
        openBlock("Barbell Chest Press")
        val shown =
            rule
                .onNode(notes)
                .fetchSemanticsNode()
                .config[SemanticsProperties.EditableText]
        assertThat(shown.text).isEqualTo(text)
        assertThat(shown.getLinkAnnotations(0, shown.length)).isEmpty()
        assertThat(shown.spanStyles).isEmpty()
    }

    @Test
    fun notesWithAControlCharacterAreRefused() {
        block()
        open()

        rule
            .onNode(hasSetTextAction() and hasText(string(R.string.program_notes)))
            .performTextReplacement("a\u0007")
        rule.waitForIdle()

        rule.onNode(hasText(string(R.string.program_notes_invalid))).assertExists()
        assertThat(stored().notes).isNull()
    }

    @Test
    fun aSetOfAnUnknownKindIsShownAndLeftAsItIs() {
        block()
        data.insertSets(setRow("x", "p", "b", 3).copy(kind = "drop"))
        open()

        type(null, reps, "5")

        show(hasText("1 set from a newer version of Denz is not changed here."))
        show(hasTestTag(setRowTag("x")))
        rule.onNode(hasTestTag(setRowTag("x")) and hasAnyDescendant(hasText("8", substring = true))).assertExists()
        rule.onAllNodes(hasAnyAncestor(hasTestTag(setRowTag("x"))) and hasClickAction()).assertCountEquals(0)
        assertThat(stored().sets.map { it.kind.code to it.reps })
            .containsExactly("working" to 5, "working" to 5, "working" to 5, "drop" to 8)
    }

    @Test
    fun everyStepperAndIconIsNamedAndBigEnoughWithTalkBack() {
        turnOnTalkBack()
        block()
        open()
        button(R.string.program_customise)

        show(row("s0"))
        val set = string(R.string.program_set_number, 1)
        val cooldown = string(R.string.program_cooldown_of, set)
        listOf(
            string(R.string.program_remove_set, set),
            string(R.string.stepper_increase, cooldown),
            string(R.string.stepper_decrease, cooldown),
            cooldown,
        ).forEach {
            rule
                .onNode(hasContentDescription(it) and hasAnyAncestor(row("s0")))
                .assertTouchTarget()
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp")
    fun atTwiceTheFontSizeEveryValueAndActionIsReached() {
        RuntimeEnvironment.setFontScale(2f)
        block()
        open()

        show(row(null))
        rule.onNode(field(null, reps)).performScrollTo().assertIsDisplayed()
        rule.onNode(field(null, weight)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription(string(R.string.exercise_cooldown)).performScrollTo().assertIsDisplayed()
        listOf(R.string.program_add_warmup, R.string.program_customise).forEach {
            show(hasText(string(it)))
            rule.onNodeWithText(string(it)).assertIsDisplayed()
        }
        back()
        rule.await(hasContentDescription("3 × 8 @ 60 kg"))
        rule.onNodeWithTag(SESSION_ITEMS_TAG).performScrollToNode(hasText(string(R.string.program_add_exercise)))
    }

    // What can be tapped, which is larger than what is drawn for an icon button.
    private fun SemanticsNodeInteraction.assertTouchTarget() {
        val bounds = fetchSemanticsNode().touchBoundsInRoot
        val min = with(rule.density) { 48.dp.toPx() } - 1f
        assertThat(bounds.height).isGreaterThanOrEqualTo(min)
        assertThat(bounds.width).isGreaterThanOrEqualTo(min)
    }

    private fun hasStateContaining(text: String) =
        SemanticsMatcher("state contains $text") {
            it.config.getOrElse(SemanticsProperties.StateDescription) { "" }.contains(text)
        }
}
