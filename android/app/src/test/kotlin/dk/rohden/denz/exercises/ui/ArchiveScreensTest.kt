package dk.rohden.denz.exercises.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import assertk.assertThat
import assertk.assertions.isFalse
import assertk.assertions.isNotEmpty
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.NewEquipment
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.domain.exercise.WeightConvention.Known
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.openPlanExercises
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val TIMEOUT_MILLIS = 10_000L

// Names that sort first, so that their rows are on screen without scrolling.
private const val GROUP = "Aaa Group"
private const val TYPE = "Aaa Bar"
private const val VARIATION = "Aaa Style"
private const val EXERCISE = "Aaa Press"

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "h900dp")
class ArchiveScreensTest {
    @get:Rule(order = 1)
    val rule = createComposeRule()

    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @Before
    fun seed() {
        data.seed()
        data.repository.saveName("own_group", GROUP, 48)
        data.equipmentRepository.saveName("own_type", TYPE, NewEquipment())
        data.variationRepository.saveName("own_style", VARIATION)
        data.awaitWrites()
    }

    private fun exercise(
        id: String,
        name: String,
        used: Boolean = true,
    ) {
        data.exerciseRepository.saveMovement(
            id,
            name,
            NewExercise(
                muscleIds = if (used) listOf("own_group") else emptyList(),
                variationIds = if (used) listOf("own_style") else emptyList(),
                options =
                    listOf(
                        NewOption("$id-own", "own_type", Known.TOTAL_INCL_BAR, 0),
                        NewOption("$id-bell", MasterDataFixture.equipmentId("dumbbell"), Known.PER_HAND, 1),
                    ).drop(if (used) 0 else 1),
            ),
        )
        data.awaitWrites()
    }

    private fun await(matcher: SemanticsMatcher) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun awaitGone(matcher: SemanticsMatcher) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }

    private fun click(matcher: SemanticsMatcher) {
        rule.onNode(matcher).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        data.awaitWrites()
    }

    private fun click(label: Int) = click(hasText(string(label)))

    private fun openPlan() {
        rule.showApp(masterData = data)
        rule.openPlanExercises()
    }

    private fun openList(
        item: Int,
        row: String,
    ) {
        openPlan()
        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        rule.onNodeWithText(string(item)).performClick()
        await(rowText(row))
    }

    private fun rowText(name: String) = hasText(name) or hasContentDescription("$name, ", substring = true)

    private fun actionsButton(name: String) = hasContentDescription(string(R.string.item_actions, name))

    private fun openActions(name: String) {
        await(actionsButton(name))
        click(actionsButton(name))
        await(hasText(string(R.string.action_archive)) or hasText(string(R.string.action_restore)))
    }

    private fun assertArchivedMarker() {
        rule.onNodeWithTag(ARCHIVED_ICON_TAG, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.exercise_archived), useUnmergedTree = true).assertIsDisplayed()
    }

    private fun showArchived() = click(R.string.exercise_filter_archived)

    private fun assertDeleteOffered() {
        rule.onNodeWithText(string(R.string.action_archive)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.action_delete)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.item_delete_unavailable)).assertDoesNotExist()
    }

    private fun assertArchiveOnly() {
        rule.onNodeWithText(string(R.string.action_archive)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.item_delete_unavailable)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.action_delete)).assertDoesNotExist()
    }

    /** Archives [name], sees it leave the list, finds it under Show archived and restores it. */
    private fun archiveAndRestore(
        name: String,
        archived: () -> Boolean,
    ) {
        openActions(name)
        click(R.string.action_archive)
        awaitGone(actionsButton(name))
        assertThat(archived()).isTrue()
        rule.onNodeWithText(string(R.string.item_archived, name)).assertIsDisplayed()

        showArchived()
        await(actionsButton(name))
        assertArchivedMarker()

        openActions(name)
        click(R.string.action_restore)
        awaitGone(hasText(string(R.string.exercise_archived)))
        assertThat(archived()).isFalse()
    }

    private fun deleteAndUndo(
        name: String,
        deleted: () -> Boolean,
    ) {
        openActions(name)
        assertDeleteOffered()
        click(R.string.action_delete)
        awaitGone(actionsButton(name))
        assertThat(deleted()).isTrue()
        rule.onNodeWithText(string(R.string.item_deleted, name)).assertIsDisplayed()

        click(R.string.action_undo)
        await(actionsButton(name))
        assertThat(deleted()).isFalse()
    }

    private fun groupRow() = checkNotNull(data.row("own_group"))

    private fun typeRow() = checkNotNull(data.equipmentRow("own_type"))

    private fun variationRow() = checkNotNull(data.variationRow("own_style"))

    @Test
    fun aUsedGroupCanOnlyBeArchivedAndComesBackFromShowArchived() {
        exercise("press", EXERCISE)
        openList(R.string.plan_manage_muscle_groups, GROUP)
        openActions(GROUP)
        assertArchiveOnly()
        click(R.string.action_archive)
        await(hasText(string(R.string.item_archived, GROUP)))

        showArchived()
        await(actionsButton(GROUP))
        // What is read out says that the group is archived, not only what is drawn.
        val spoken = string(R.string.item_archived_description, "")
        rule
            .onNode(hasContentDescription(GROUP, substring = true) and hasContentDescription(spoken, substring = true))
            .assertExists()
        assertArchivedMarker()
        openActions(GROUP)
        click(R.string.action_restore)
        awaitGone(hasText(string(R.string.exercise_archived)))
        assertThat(groupRow().archived).isFalse()
    }

    @Test
    fun anUnusedGroupIsDeletedAndUndone() {
        openList(R.string.plan_manage_muscle_groups, GROUP)

        deleteAndUndo(GROUP) { groupRow().deletedAt != null }
    }

    @Test
    fun aGroupIsArchivedUndoneAndFoundUnderShowArchived() {
        openList(R.string.plan_manage_muscle_groups, GROUP)
        openActions(GROUP)
        click(R.string.action_archive)
        click(R.string.action_undo)
        await(actionsButton(GROUP))
        assertThat(groupRow().archived).isFalse()
    }

    @Test
    fun aLongPressOnARowOpensItsActions() {
        openList(R.string.plan_manage_variations, VARIATION)

        rule.onNodeWithText(VARIATION).performTouchInput { longClick() }

        await(hasText(string(R.string.action_archive)))
        rule.onNodeWithText(string(R.string.action_delete)).assertIsDisplayed()
    }

    @Test
    fun aTypeThatIsNotUsedIsArchivedRestoredAndDeleted() {
        openList(R.string.plan_manage_equipment, TYPE)

        archiveAndRestore(TYPE) { typeRow().archived }
        deleteAndUndo(TYPE) { typeRow().deletedAt != null }
    }

    @Test
    fun aUsedTypeCanOnlyBeArchived() {
        exercise("press", EXERCISE)
        openList(R.string.plan_manage_equipment, TYPE)

        openActions(TYPE)

        assertArchiveOnly()
    }

    @Test
    fun aVariationThatIsNotUsedIsArchivedRestoredAndDeleted() {
        openList(R.string.plan_manage_variations, VARIATION)

        archiveAndRestore(VARIATION) { variationRow().archived }
        deleteAndUndo(VARIATION) { variationRow().deletedAt != null }
    }

    @Test
    fun aUsedVariationCanOnlyBeArchived() {
        exercise("press", EXERCISE)
        openList(R.string.plan_manage_variations, VARIATION)

        openActions(VARIATION)

        assertArchiveOnly()
    }

    private fun usedBy(count: Int) =
        RuntimeEnvironment.getApplication().resources.getQuantityString(R.plurals.item_used_by, count, count)

    @Test
    fun theGroupEditorShowsHowManyExercisesUseIt() {
        openList(R.string.plan_manage_muscle_groups, GROUP)
        click(hasContentDescription("$GROUP, ", substring = true) and !actionsButton(GROUP))
        await(hasText(string(R.string.item_unused)))

        exercise("press", EXERCISE)

        await(hasText(usedBy(1)))
        exercise("fly", "Aaa Fly")
        await(hasText(usedBy(2)))
    }

    @Test
    fun theEquipmentEditorShowsHowManyExercisesUseIt() {
        openList(R.string.plan_manage_equipment, TYPE)
        click(hasText(TYPE))
        await(hasText(string(R.string.item_unused)))

        exercise("press", EXERCISE)
        exercise("fly", "Aaa Fly")

        await(hasText(usedBy(2)))
    }

    @Test
    fun theVariationEditorShowsHowManyExercisesUseIt() {
        openList(R.string.plan_manage_variations, VARIATION)
        click(hasText(VARIATION))
        await(hasText(string(R.string.item_unused)))

        exercise("press", EXERCISE)

        await(hasText(usedBy(1)))
    }

    private fun openExercises(row: String) {
        openPlan()
        await(hasContentDescription(row))
    }

    private fun openEditor(name: String) {
        openExercises(name)
        click(hasContentDescription(name))
        await(hasText(string(R.string.exercise_movement)) and hasSetTextAction())
    }

    // A row that comes back above the first visible one is scrolled to.
    private fun awaitListed(name: String) =
        rule.waitUntil(TIMEOUT_MILLIS) {
            runCatching {
                rule.onNodeWithTag(EXERCISES_LIST_TAG).performScrollToNode(hasContentDescription(name))
            }.isSuccess
        }

    private fun exerciseRow() = checkNotNull(data.exerciseRow("press"))

    @Test
    fun anExerciseThatAProgramPlansIsArchivedOnlyWithItsTrackingTypeLocked() {
        exercise("press", EXERCISE, used = false)
        data.insert(programRow("p", "Strength"))
        data.insertPhases(phaseRow("ph", "p"))
        data.insertDays(dayRow("d", "p", "ph"))
        data.insertSessions(sessionRow("push", "p", "d"))
        data.insertBlocks(blockRow("b", "p", "push", "press"))
        openExercises(EXERCISE)

        openActions(EXERCISE)
        assertArchiveOnly()
        click(R.string.action_archive)
        awaitGone(hasContentDescription(EXERCISE))
        showArchived()
        awaitListed(EXERCISE)
        click(hasContentDescription(EXERCISE))
        await(hasText(string(R.string.exercise_movement)) and hasSetTextAction())
        await(hasContentDescription(string(R.string.exercise_locked)))
        rule.onNode(hasText(string(R.string.exercise_tracking))).assertIsNotEnabled()
    }

    @Test
    fun anExerciseThatNothingRefersToIsDeletedFromTheListAndUndone() {
        exercise("press", EXERCISE, used = false)
        openExercises(EXERCISE)

        openActions(EXERCISE)
        assertDeleteOffered()
        click(R.string.action_delete)
        awaitGone(hasContentDescription(EXERCISE))
        assertThat(exerciseRow().deletedAt).isNotNull()

        click(R.string.action_undo)
        awaitListed(EXERCISE)
        assertThat(exerciseRow().deletedAt).isNull()
        assertThat(checkNotNull(data.optionRow("press-bell")).deletedAt).isNull()
    }

    @Test
    fun aReferencedExerciseIsArchivedOnlyAndRestoredFromShowArchived() {
        exercise("press", EXERCISE, used = false)
        data.references.exercises.value = setOf("press")
        openExercises(EXERCISE)

        openActions(EXERCISE)
        assertArchiveOnly()
        click(R.string.action_archive)
        awaitGone(hasContentDescription(EXERCISE))
        assertThat(exerciseRow().archived).isTrue()

        showArchived()
        awaitListed(EXERCISE)
        openActions(EXERCISE)
        click(R.string.action_restore)
        rule.waitUntil(TIMEOUT_MILLIS) { !exerciseRow().archived }
        showArchived()
        awaitListed(EXERCISE)
        val picker = indexLibrary(data.library(), perOption = true).matching("", ExerciseFilters())
        assertThat(picker.rows.filter { it.id == "press" }).isNotEmpty()
    }

    @Test
    fun theTrackingTypeAndUsedOptionOfAReferencedExerciseAreLockedWithTheReason() {
        exercise("press", EXERCISE)
        data.references.options.value = setOf("press-bell")
        data.references.exercises.value = setOf("press")
        openEditor("$VARIATION $EXERCISE")
        val locked = string(R.string.exercise_locked)
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.onAllNodes(hasContentDescription(locked)).fetchSemanticsNodes().size == 2
        }

        rule.onAllNodesWithContentDescription(locked).assertCountEquals(2)
        rule.onNode(hasText(string(R.string.exercise_tracking))).assertIsNotEnabled()
        // The equipment options come before the tracking type.
        val pills = rule.onAllNodesWithContentDescription(locked)
        pills[0].performSemanticsAction(SemanticsActions.OnClick)
        await(hasText(string(R.string.exercise_convention_locked_reason)))
        pills[1].performSemanticsAction(SemanticsActions.OnClick)
        await(hasText(string(R.string.exercise_tracking_locked_reason)))

        rule.onNodeWithText(string(R.string.exercise_option_in_use)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription(string(R.string.exercise_remove, "Dumbbell")).assertDoesNotExist()
        rule.onNodeWithContentDescription(string(R.string.item_archive, "Dumbbell")).assertExists()
        rule.onNodeWithContentDescription(string(R.string.exercise_remove, TYPE)).assertExists()
    }

    @Test
    fun anExerciseThatNothingRefersToHasNoLocks() {
        exercise("press", EXERCISE, used = false)
        openEditor(EXERCISE)

        rule.onAllNodesWithContentDescription(string(R.string.exercise_locked)).assertCountEquals(0)
        rule.onNodeWithContentDescription(string(R.string.exercise_remove, "Dumbbell")).assertExists()
    }

    @Test
    fun anArchivedOptionIsUndoneFromTheEditor() {
        exercise("press", EXERCISE, used = false)
        openEditor(EXERCISE)

        rule
            .onNodeWithContentDescription(string(R.string.item_archive, "Dumbbell"))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        data.awaitWrites()
        assertThat(checkNotNull(data.optionRow("press-bell")).archived).isTrue()
        click(R.string.action_undo)

        rule.waitUntil(TIMEOUT_MILLIS) { !checkNotNull(data.optionRow("press-bell")).archived }
    }

    @Test
    fun searchKeepsTheArchivedExerciseOutUntilShowArchived() {
        exercise("press", EXERCISE, used = false)
        data.exerciseRepository.setArchived("press", true)
        data.awaitWrites()
        openPlan()
        rule
            .onNode(hasText(string(R.string.exercise_search_label)) and hasSetTextAction())
            .performTextReplacement(EXERCISE)
        await(hasText(string(R.string.exercise_no_matches)))

        rule.onNodeWithText(string(R.string.exercise_filter_archived)).performScrollTo().performClick()

        awaitListed(EXERCISE)
    }
}
