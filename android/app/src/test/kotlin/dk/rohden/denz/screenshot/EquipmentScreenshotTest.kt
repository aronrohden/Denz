package dk.rohden.denz.screenshot

import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesCheckNames
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesElements
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.matcher.ElementMatchers.withText
import dk.rohden.denz.data.masterdata.Equipment
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.exercises.ui.EquipmentEditorScreen
import dk.rohden.denz.exercises.ui.EquipmentEditorUiState
import dk.rohden.denz.exercises.ui.EquipmentListScreen
import dk.rohden.denz.exercises.ui.EquipmentListUiState
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.anyOf
import org.hamcrest.Matchers.equalTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
class EquipmentScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun listMatchesItsGoldenAndIsAccessible() {
        val equipment =
            listOf(
                Triple("Barbell", WeightConvention.Known.TOTAL_INCL_BAR, 2.5),
                Triple("Dumbbell", WeightConvention.Known.PER_HAND, 2.0),
                Triple("Machine", WeightConvention.Known.STACK, 5.0),
                Triple("Treadmill", WeightConvention.Known.BODYWEIGHT, null),
            ).map { (name, convention, increment) ->
                Equipment(name, name, convention, increment, showInName = true, archived = false)
            }
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    EquipmentListScreen(EquipmentListUiState(equipment), onNavigateUp = {}, onAdd = {}, onOpen = {})
                }
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Equipment", case)
    }

    @Test
    fun editorMatchesItsGoldenAndIsAccessible() {
        showEditor(
            EquipmentEditorUiState(isNew = false, loaded = true, name = "Barbell", incrementKg = 2.5),
        )

        rule.checkAccessibility(
            exemptingTheSmallFieldTextsFromContrast("Name", "Barbell", "Default increment", "2.5", "kg"),
        )
        rule.captureMatrixScreenshot("EquipmentEditor", case)
    }

    @Test
    fun editorWithAnIncrementOutOfRangeMatchesItsGoldenAndIsAccessible() {
        showEditor(
            EquipmentEditorUiState(
                isNew = false,
                loaded = true,
                name = "Barbell",
                incrementKg = 2.5,
                incrementText = "60",
            ),
        )

        rule.checkAccessibility(
            exemptingTheSmallFieldTextsFromContrast(
                "Name",
                "Barbell",
                "Default increment",
                "60",
                "kg",
                "Enter a value from 0.01 to 50",
            ),
        )
        rule.captureMatrixScreenshot("EquipmentEditorError", case)
    }

    private fun showEditor(uiState: EquipmentEditorUiState) {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    EquipmentEditorScreen(
                        uiState = uiState,
                        onNameChange = {},
                        onConventionChange = {},
                        onIncrementChange = { _, _ -> },
                        onShowInNameChange = {},
                        onNavigateUp = {},
                    )
                }
            }
        }
    }

    // At 85% and mdpi the thin glyphs of the field's small texts are only anti-aliased pixels, so ATF estimates a
    // lighter colour than the one drawn. ColourContrastTest proves the theme's pairs.
    private fun exemptingTheSmallFieldTextsFromContrast(vararg texts: String) =
        RoborazziATFAccessibilityCheckOptions(
            checker =
                RoborazziATFAccessibilityChecker(
                    preset = AccessibilityCheckPreset.LATEST,
                    suppressions =
                        allOf(
                            matchesCheckNames(equalTo(TextContrastCheck::class.java.simpleName)),
                            matchesElements(anyOf(texts.map { withText(it) })),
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
