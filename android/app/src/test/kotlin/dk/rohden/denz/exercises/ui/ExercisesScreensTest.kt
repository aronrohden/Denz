package dk.rohden.denz.exercises.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.NewEquipment
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.planTab
import dk.rohden.denz.testing.AppHandles
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.generatedLibrary
import dk.rohden.denz.testing.generatedName
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.starterBundle
import dk.rohden.denz.testing.string
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val TIMEOUT_MILLIS = 10_000L
private const val SCROLLED_INDEX = 4

@RunWith(RobolectricTestRunner::class)
class ExercisesScreensTest {
    @get:Rule(order = 1)
    val rule = createComposeRule()

    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @Before
    fun seed() = data.seed(starterBundle())

    private fun openExercises(setContent: StateRestorationTester? = null): AppHandles {
        val app =
            if (setContent == null) {
                rule.showApp(masterData = data)
            } else {
                rule.showApp(setContent::setContent, masterData = data)
            }
        rule.navigationItem(R.string.plan_title).performClick()
        awaitExercise("Back Squat")
        return app
    }

    private fun list() = rule.onNodeWithTag(EXERCISES_LIST_TAG)

    private fun shown(name: String) = rule.onAllNodes(hasContentDescription(name)).fetchSemanticsNodes().isNotEmpty()

    private fun awaitExercise(name: String) = rule.waitUntil(TIMEOUT_MILLIS) { shown(name) }

    private fun awaitGone(name: String) = rule.waitUntil(TIMEOUT_MILLIS) { !shown(name) }

    private fun awaitText(text: String) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun exercise(name: String) = rule.onNodeWithContentDescription(name)

    private fun searchField() = rule.onNode(hasSetTextAction() and hasText(string(R.string.exercise_search_label)))

    private fun search(text: String) = searchField().performTextReplacement(text)

    private fun chip(label: Int) = rule.onNodeWithText(string(label))

    private fun choose(
        chip: Int,
        item: String,
    ) {
        chip(chip).performScrollTo().performClick()
        rule
            .onNode(hasSetTextAction() and hasText(string(R.string.exercise_filter_search_label)))
            .performTextReplacement(item)
        rule.onNode(hasText(item) and isToggleable()).performClick()
        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .performSemanticsAction(SemanticsActions.Dismiss)
        rule.waitForIdle()
    }

    private fun chosenChip(label: Int) = rule.onNodeWithText(string(R.string.exercise_filter_count, string(label), 1))

    @Test
    fun aRowShowsItsIconNameMusclesAndEquipment() {
        openExercises()

        search("pull-up")
        awaitGone("Back Squat")

        exercise("Pull-Up").assertIsDisplayed()
        rule.onNodeWithContentDescription(string(R.string.exercise_icon_reps_weight)).assertIsDisplayed()
        rule.onNodeWithText("Lats, Biceps, Upper back").assertIsDisplayed()
        rule.onNodeWithText("Bodyweight, Machine, Resistance Band").assertIsDisplayed()
    }

    @Test
    fun theStarterSetIsListedOfflineAndSignedOutInOrder() {
        openExercises()

        listOf("Back Squat", "Chest Press", "Incline Chest Press", "Crunch", "Walking").forEach {
            list().performScrollToNode(hasContentDescription(it))
            exercise(it).assertIsDisplayed()
        }
    }

    @Test
    fun aRenamedEquipmentTypeShowsInTheList() {
        openExercises()
        search("incline")
        awaitGone("Back Squat")

        data.equipmentRepository.saveName(equipmentId("dumbbell"), "DB", NewEquipment())
        data.awaitWrites()

        awaitText("Barbell, DB, Smith Machine")
    }

    @Test
    fun anIncompleteExerciseHasAPillThatExplainsIt() {
        data.storedOptions().filter { it.exerciseId == exerciseId("back_squat") }.forEach {
            data.update(it.copy(deletedAt = MasterDataFixture.NOW))
        }
        openExercises()

        rule.onNodeWithText(string(R.string.exercise_incomplete)).assertIsDisplayed().performClick()

        rule.onNodeWithText(string(R.string.exercise_incomplete_reason)).assertIsDisplayed()
    }

    // A phone's height, so that the whole row is above the pinned action.
    @Config(qualifiers = "h800dp")
    @Test
    fun anUnknownTrackingTypeHasAPillThatSaysToUpdateTheApp() {
        val row = checkNotNull(data.exerciseRow(exerciseId("back_squat")))
        data.update(row.copy(trackingType = "tempo"))
        openExercises()

        rule.onNodeWithText(string(R.string.exercise_unsupported)).assertIsDisplayed().performClick()

        rule.onNodeWithText(string(R.string.exercise_unsupported_reason)).assertIsDisplayed()
    }

    @Test
    fun showArchivedListsTheArchivedExerciseWithItsPill() {
        data.update(checkNotNull(data.exerciseRow(exerciseId("back_squat"))).copy(archived = true))
        rule.showApp(masterData = data)
        rule.navigationItem(R.string.plan_title).performClick()
        awaitExercise("Biceps Curl")
        exercise("Back Squat").assertDoesNotExist()

        chip(R.string.exercise_filter_archived).performScrollTo().performClick()

        awaitExercise("Back Squat")
        rule.onNodeWithText(string(R.string.exercise_archived)).assertIsDisplayed()
    }

    @Test
    fun aWordFoundOnlyInAnAlternateNameShowsThatName() {
        openExercises()

        search("incline bench")
        awaitGone("Chest Press")

        exercise("Incline Chest Press").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.exercise_also_known_as, "Bench Press")).assertIsDisplayed()
    }

    @Test
    fun theSearchFieldAndFiltersStayAboveTheScrolledList() {
        openExercises()

        list().performScrollToNode(hasContentDescription("Walking"))

        exercise("Back Squat").assertDoesNotExist()
        searchField().assertIsDisplayed()
        chip(R.string.exercise_filter_muscle).assertIsDisplayed()
    }

    @Test
    fun aSearchWithoutResultsSaysSoAndCanBeCleared() {
        openExercises()
        chip(R.string.exercise_filter_archived).performScrollTo().performClick()

        search("zzz")
        awaitText(string(R.string.exercise_no_matches))
        rule.onNodeWithText(string(R.string.exercise_no_matches_clear)).performClick()

        awaitExercise("Back Squat")
        rule.onNodeWithText(string(R.string.exercise_no_matches)).assertDoesNotExist()
        rule.onNodeWithText("zzz").assertDoesNotExist()
        rule.onNodeWithText(string(R.string.exercise_filter_clear)).assertDoesNotExist()
    }

    @Test
    fun clearingTheSearchShowsTheWholeListAgain() {
        openExercises()
        search("pull-up")
        awaitGone("Back Squat")

        rule.onNodeWithContentDescription(string(R.string.exercise_search_clear)).performClick()

        awaitExercise("Back Squat")
    }

    // The rows of a search arrive some frames after it was typed.
    @Test
    fun anotherResultIsReadFromItsStartWhenItsRowsArriveLater() {
        val index = indexLibrary(generatedLibrary(50))
        val none = ExerciseFilters()
        val names = index.matching("", none).rows.map { it.name.full }
        var uiState by mutableStateOf(index.matching(names[30], none))
        rule.setContent { DenzTheme { ExercisesTab(uiState, {}, {}, PaddingValues()) } }
        exercise(names[30]).assertIsDisplayed()

        uiState = index.matching("", none)
        rule.waitForIdle()

        assertThat(scrollPosition()).isEqualTo(0f)
        exercise(names.first()).assertIsDisplayed()

        list().performScrollToIndex(SCROLLED_INDEX)
        val position = scrollPosition()
        uiState = uiState.copy(rows = uiState.rows.map { it.copy(incomplete = !it.incomplete) })
        rule.waitForIdle()

        assertThat(scrollPosition()).isEqualTo(position)
    }

    @Test
    fun theMuscleSheetFiltersByTheChosenGroups() {
        openExercises()

        choose(R.string.exercise_filter_muscle, "Triceps")

        awaitGone("Back Squat")
        chosenChip(R.string.exercise_filter_muscle).assertIsSelected()
        list().performScrollToNode(hasContentDescription("Chest Press"))
        exercise("Chest Press").assertIsDisplayed()
        list().performScrollToNode(hasContentDescription("Triceps Pushdown"))
        exercise("Triceps Pushdown").assertIsDisplayed()
    }

    @Test
    fun theEquipmentAndVariationSheetsFilterToo() {
        // Incline, but without a dumbbell.
        data.addChestExercise("incline-fly", "Fly", variation = "incline")
        openExercises()

        choose(R.string.exercise_filter_variation, "Incline")
        awaitGone("Chest Press")
        exercise("Incline Fly").assertIsDisplayed()
        choose(R.string.exercise_filter_equipment, "Dumbbell")

        awaitGone("Incline Fly")
        exercise("Chest Press").assertDoesNotExist()
        exercise("Incline Chest Press").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.exercise_filter_clear)).performScrollTo().performClick()
        awaitExercise("Back Squat")
    }

    @Test
    fun searchFiltersAndScrollAreKeptAcrossDestinationsTabsAndProcessDeath() {
        val restoration = StateRestorationTester(rule)
        openExercises(restoration)
        val position = leaveSearchedFilteredAndScrolled()

        rule.navigationItem(R.string.home_title).performClick()
        rule.navigationItem(R.string.plan_title).performClick()
        assertStateKept(position)
        rule.planTab(R.string.plan_tab_programs).performClick()
        rule.planTab(R.string.plan_tab_exercises).performClick()
        assertStateKept(position)

        restoration.emulateSavedInstanceStateRestore()

        assertStateKept(position)
    }

    @Test
    fun backFromAManagementScreenReturnsToTheListAsItWasLeft() {
        val app = openExercises()
        val position = leaveSearchedFilteredAndScrolled()

        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        rule.onNodeWithText(string(R.string.plan_manage_muscle_groups)).performClick()
        rule.screenTitle(R.string.muscle_groups_title).assertIsDisplayed()
        rule.runOnIdle { app.backDispatcher.onBackPressed() }

        assertStateKept(position)
    }

    private fun scrollPosition() =
        list()
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
            .value()

    private fun leaveSearchedFilteredAndScrolled(): Float {
        search("a")
        choose(R.string.exercise_filter_equipment, "Barbell")
        awaitGone("Walking")
        list().performScrollToIndex(SCROLLED_INDEX)
        rule.waitForIdle()
        return scrollPosition().also { assertThat(it).isGreaterThan(0f) }
    }

    private fun assertStateKept(position: Float) {
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.onAllNodes(hasContentDescription("Deadlift", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNode(hasSetTextAction() and hasText("a")).assertIsDisplayed()
        chosenChip(R.string.exercise_filter_equipment).assertIsSelected()
        assertThat(scrollPosition()).isEqualTo(position)
    }

    @Test
    fun everyOneOfAThousandExercisesIsShownInOrder() {
        val state = indexLibrary(generatedLibrary(1_000)).matching("", ExerciseFilters())
        rule.setContent {
            DenzTheme {
                ExercisesTab(
                    state,
                    {},
                    {},
                    PaddingValues(),
                )
            }
        }
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertDoesNotExist()
        val seen = linkedSetOf<String>()

        for (index in 0 until 1_000 step 3) {
            list().performScrollToIndex(index)
            seen +=
                rule
                    // The rows, not the action button beside each of them.
                    .onAllNodes(
                        hasContentDescription("Movement", substring = true) and
                            !hasContentDescription("Actions for", substring = true),
                    ).fetchSemanticsNodes()
                    .sortedBy { it.boundsInRoot.top }
                    .map { it.config[SemanticsProperties.ContentDescription].single() }
        }

        assertThat(seen.toList()).isEqualTo((0 until 1_000).map(::generatedName))
    }
}
