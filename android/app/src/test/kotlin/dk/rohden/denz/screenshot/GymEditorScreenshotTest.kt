package dk.rohden.denz.screenshot

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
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
import dk.rohden.denz.domain.gym.DetailKind
import dk.rohden.denz.domain.gym.Plate
import dk.rohden.denz.domain.gym.WeightRange
import dk.rohden.denz.gyms.ui.EquipmentSummary
import dk.rohden.denz.gyms.ui.GYM_EDITOR_TAG
import dk.rohden.denz.gyms.ui.GymDetailSheet
import dk.rohden.denz.gyms.ui.GymEditorActions
import dk.rohden.denz.gyms.ui.GymEditorScreen
import dk.rohden.denz.gyms.ui.GymEditorUiState
import dk.rohden.denz.gyms.ui.GymEquipmentUiRow
import dk.rohden.denz.gyms.ui.GymInventoryUiState
import dk.rohden.denz.testing.string
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.anyOf
import org.hamcrest.Matchers.equalTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

private val INVENTORY =
    GymInventoryUiState(
        everythingAvailable = false,
        platesUnlimited = false,
        equipment =
            listOf(
                GymEquipmentUiRow("barbell", "Barbell", EquipmentSummary.Bar(20.0), opensDetail = true),
                GymEquipmentUiRow(
                    "dumbbell",
                    "Dumbbell",
                    EquipmentSummary.Range(WeightRange(2.0, 40.0, 2.0)),
                    opensDetail = true,
                ),
                GymEquipmentUiRow("kettlebell", "Kettlebell", EquipmentSummary.DefaultStep(4.0), opensDetail = true),
                GymEquipmentUiRow("cable", "Cable", summary = null, opensDetail = false),
            ),
        plates = listOf(Plate(20.0, 2), Plate(10.0, 1), Plate(1.25, 1)),
    )

private val EDITED =
    GymEditorUiState(isNew = false, loaded = true, stored = true, name = "Home", inventory = INVENTORY)

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
class GymEditorScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theEditorMatchesItsGoldenAndIsAccessible() {
        show(EDITED)

        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast("Name", "Home"))
        rule.captureMatrixScreenshot("GymEditor", case)
    }

    @Test
    fun thePlatesMatchTheirGoldenAndAreAccessible() {
        show(EDITED)
        rule.onNodeWithTag(GYM_EDITOR_TAG).performScrollToNode(hasText(string(R.string.gym_add_plate)))

        rule.onNodeWithText(string(R.string.gym_add_plate)).assertIsDisplayed()
        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast("Name", "Home"))
        rule.captureMatrixScreenshot("GymEditorPlates", case)
    }

    // A sheet is a window of its own, so it is checked on its own and captured with the screen.
    @Test
    fun theRangeSheetWithAnErrorMatchesItsGoldenAndIsAccessible() {
        show(
            EDITED.withSheet(
                GymDetailSheet("dumbbell", "Dumbbell", DetailKind.RANGE, WeightRange(40.0, 20.0, 2.0), null, 20.0),
            ),
        )

        rule.onNodeWithText(string(R.string.gym_range_from_above_to)).assertExists()
        checkSheet("From", "40", "To", "20", "Step", "2", "kg", string(R.string.gym_range_from_above_to))
        captureScreenRoboImage("src/test/screenshots/GymRangeSheet_${case.name}.png")
    }

    @Test
    fun theBarWeightSheetMatchesItsGoldenAndIsAccessible() {
        show(EDITED.withSheet(GymDetailSheet("barbell", "Barbell", DetailKind.BAR, null, null, 20.0)))

        checkSheet(string(R.string.gym_bar_weight), "kg", "Default: 20 kg")
        captureScreenRoboImage("src/test/screenshots/GymBarSheet_${case.name}.png")
    }

    @Test
    fun thePlateSheetMatchesItsGoldenAndIsAccessible() {
        show(EDITED.copy(inventory = INVENTORY.copy(addingPlate = true)))

        checkSheet(
            string(R.string.gym_plate_weight),
            "kg",
            string(R.string.gym_plate_weight_empty),
            string(R.string.gym_add),
        )
        captureScreenRoboImage("src/test/screenshots/GymPlateSheet_${case.name}.png")
    }

    private fun GymEditorUiState.withSheet(sheet: GymDetailSheet) = copy(inventory = inventory.copy(detail = sheet))

    private fun checkSheet(vararg smallTexts: String) =
        rule
            .onNode(isDialog())
            .checkRoboAccessibility(
                roborazziATFAccessibilityCheckOptions = exemptingTheSmallFieldTextsFromContrast(*smallTexts),
            )

    private fun show(uiState: GymEditorUiState) {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    GymEditorScreen(uiState, GymEditorActions(), onNavigateUp = {})
                }
            }
        }
    }

    // At 85% and mdpi the thin glyphs of the fields' small texts are only anti-aliased pixels, so ATF estimates a
    // lighter colour than the one drawn. The disabled Add button is exempt from contrast rules.
    // ColourContrastTest proves the theme's pairs.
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
