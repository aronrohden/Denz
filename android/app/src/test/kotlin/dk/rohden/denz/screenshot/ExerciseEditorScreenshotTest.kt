package dk.rohden.denz.screenshot

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.github.takahirom.roborazzi.checkRoboAccessibility
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesCheckNames
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesElements
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.matcher.ElementMatchers.withText
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.SelectOption
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.exercises.ui.EditorOption
import dk.rohden.denz.exercises.ui.ExerciseEditorActions
import dk.rohden.denz.exercises.ui.ExerciseEditorScreen
import dk.rohden.denz.exercises.ui.ExerciseEditorUiState
import dk.rohden.denz.exercises.ui.OptionSheet
import dk.rohden.denz.testing.string
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.anyOf
import org.hamcrest.Matchers.equalTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

private val EDITED =
    ExerciseEditorUiState(
        isNew = false,
        loaded = true,
        name = ExerciseName("Incline", "Chest Press", "Incline Chest Press"),
        movement = "Chest Press",
        variations = listOf(SelectOption("incline", "Incline")),
        muscles = listOf(SelectOption("chest", "Chest"), SelectOption("triceps", "Triceps")),
        alternateNames = "Bench Press",
        options =
            listOf(
                EditorOption(
                    id = "barbell",
                    equipmentId = "barbell",
                    equipment = "Barbell",
                    convention = WeightConvention.Known.TOTAL_INCL_BAR,
                    qualifier = null,
                    fullName = "Incline Barbell Chest Press",
                ),
                EditorOption(
                    id = "dumbbell",
                    equipmentId = "dumbbell",
                    equipment = "Dumbbell",
                    convention = WeightConvention.Known.PER_HAND,
                    qualifier = null,
                    fullName = "Incline Dumbbell Chest Press",
                ),
            ),
    )

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
class ExerciseEditorScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun essentialsMatchTheirGoldenAndAreAccessible() {
        show()

        rule.onNodeWithContentDescription("Incline Chest Press").assertIsDisplayed()
        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast())
        rule.captureMatrixScreenshot("ExerciseEditor", case)
    }

    // The sheet is a window of its own, so it is checked on its own and captured with the screen.
    @Test
    fun theOptionSheetMatchesItsGoldenAndIsAccessible() {
        show(
            EDITED.copy(
                optionSheet =
                    OptionSheet(
                        equipment = "Barbell",
                        selected = WeightConvention.Known.TOTAL_INCL_BAR,
                        duplicate = false,
                        optionId = "barbell",
                        threshold = PbThreshold.MinReps(8, followsDefault = false),
                    ),
            ),
        )

        rule.onNodeWithText(string(R.string.pb_threshold_title)).assertExists()
        rule.onNode(isDialog()).checkRoboAccessibility(roborazziATFAccessibilityCheckOptions = strictAccessibility())
        captureScreenRoboImage("src/test/screenshots/ExerciseOptionSheet_${case.name}.png")
    }

    @Test
    fun theRestMatchesItsGoldenAndIsAccessible() {
        show()
        rule
            .onNodeWithText(string(R.string.exercise_more))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText(string(R.string.exercise_icon)).performScrollTo()

        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast())
        rule.captureMatrixScreenshot("ExerciseEditorMore", case)
    }

    private fun show(uiState: ExerciseEditorUiState = EDITED) {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    ExerciseEditorScreen(uiState, ExerciseEditorActions(), onNavigateUp = {})
                }
            }
        }
    }

    // At 85% and mdpi the thin glyphs of the fields' small texts are only anti-aliased pixels, so ATF estimates a
    // lighter colour than the one drawn. ColourContrastTest proves the theme's pairs.
    private fun exemptingTheSmallFieldTextsFromContrast() =
        RoborazziATFAccessibilityCheckOptions(
            checker =
                RoborazziATFAccessibilityChecker(
                    preset = AccessibilityCheckPreset.LATEST,
                    suppressions =
                        allOf(
                            matchesCheckNames(equalTo(TextContrastCheck::class.java.simpleName)),
                            matchesElements(
                                anyOf(
                                    listOf(
                                        string(R.string.exercise_movement),
                                        "Chest Press",
                                        string(R.string.exercise_alternate_names),
                                        "Bench Press",
                                        string(R.string.exercise_alternate_names_hint),
                                    ).map { withText(it) },
                                ),
                            ),
                        ),
                ),
            failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
        )

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
