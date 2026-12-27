package dk.rohden.denz.screenshot

import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesCheckNames
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesElements
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.matcher.ElementMatchers.withText
import dk.rohden.denz.R
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.plan.ui.PlanScreen
import dk.rohden.denz.programs.ui.NewProgramContent
import dk.rohden.denz.programs.ui.NewProgramSheetState
import dk.rohden.denz.programs.ui.NewProgramStep
import dk.rohden.denz.programs.ui.ProgramGroup
import dk.rohden.denz.programs.ui.ProgramItem
import dk.rohden.denz.programs.ui.ProgramListRow
import dk.rohden.denz.programs.ui.ProgramScreen
import dk.rohden.denz.programs.ui.ProgramSection
import dk.rohden.denz.programs.ui.ProgramUiState
import dk.rohden.denz.programs.ui.ProgramsTab
import dk.rohden.denz.programs.ui.ProgramsUiState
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
class ProgramsScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun listMatchesItsGoldenAndIsAccessible() {
        showTab(
            listOf(
                section(ProgramGroup.ACTIVE, ProgramListRow("s", "Strength", ProgramGroup.ACTIVE, 1, 3)),
                section(
                    ProgramGroup.DRAFTS,
                    ProgramListRow("r", "Running towards the half marathon", ProgramGroup.DRAFTS, 1, 1),
                ),
                section(ProgramGroup.COMPLETED, ProgramListRow("b", "Base 2025", ProgramGroup.COMPLETED, 3, 21)),
            ),
        )

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Programs", case)
    }

    @Test
    fun emptyListMatchesItsGoldenAndIsAccessible() {
        showTab(emptyList())

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("ProgramsEmpty", case)
    }

    @Test
    fun nameEntryMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                Surface {
                    NewProgramContent(
                        NewProgramSheetState(NewProgramStep.NAME, "My split"),
                        onStartBlank = {},
                        onNameChange = {},
                        onCreate = {},
                    )
                }
            }
        }

        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast("Program name", "My split"))
        rule.captureMatrixScreenshot("NewProgramName", case)
    }

    @Test
    fun programMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                ProgramScreen(
                    ProgramUiState(
                        loaded = true,
                        title = "My split",
                        name = "My split",
                        items =
                            listOf(
                                ProgramItem.Day("d1", 1, rest = false),
                                ProgramItem.Session("s1", 1, "Push", 4),
                                ProgramItem.Day("d2", 2, rest = true),
                                ProgramItem.Day("d3", 3, rest = false),
                                ProgramItem.Session("s3", 1, null, 0),
                            ),
                    ),
                    onNavigateUp = {},
                    onNameChange = {},
                    onMessageDismiss = {},
                )
            }
        }

        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast("Program name", "My split"))
        rule.captureMatrixScreenshot("Program", case)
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

    private fun section(
        group: ProgramGroup,
        vararg rows: ProgramListRow,
    ) = ProgramSection(group, rows.toList())

    private fun showTab(sections: List<ProgramSection>) {
        rule.setContent {
            MatrixHost {
                PlanScreen(
                    onManageMuscleGroups = {},
                    onManageEquipment = {},
                    onManageVariations = {},
                    onNewExercise = {},
                    exercisesContent = {},
                    onNewGym = {},
                    gymsContent = {},
                    onNewProgram = {},
                    programsContent = {
                        ProgramsTab(ProgramsUiState(loaded = true, sections = sections), it, onOpen = {})
                    },
                )
            }
        }
        // Without a touch there is no ripple, which would still be fading when the screen is captured.
        rule.showPlanTab(R.string.plan_tab_programs).performSemanticsAction(SemanticsActions.OnClick)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
