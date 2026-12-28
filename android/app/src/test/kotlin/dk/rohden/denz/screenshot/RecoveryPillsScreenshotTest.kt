package dk.rohden.denz.screenshot

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesCheckNames
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesElements
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.matcher.ElementMatchers.withText
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.program.BlockSummary
import dk.rohden.denz.domain.program.SummaryWeight
import dk.rohden.denz.domain.program.WeightSuffix
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.programs.ui.BlockItem
import dk.rohden.denz.programs.ui.ProgramCallbacks
import dk.rohden.denz.programs.ui.ProgramItem
import dk.rohden.denz.programs.ui.ProgramScreen
import dk.rohden.denz.programs.ui.ProgramUiState
import dk.rohden.denz.programs.ui.SessionItem
import dk.rohden.denz.programs.ui.SessionNavigation
import dk.rohden.denz.programs.ui.SessionScreen
import dk.rohden.denz.programs.ui.SessionUiState
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.testing.testWording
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
class RecoveryPillsScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun programRecoveryPillsMatchTheirGoldenAndAreAccessible() {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    ProgramScreen(
                        ProgramUiState(
                            loaded = true,
                            title = "My split",
                            name = "My split",
                            recoveryCount = 2,
                            items =
                                listOf(
                                    ProgramItem.Day(
                                        key = "day-1",
                                        phaseId = "base",
                                        number = 1,
                                        rest = false,
                                        sessions =
                                            listOf(
                                                session("push", 1, "Push", RecoveryPillModel("Chest", 24, 48, 1)),
                                                session("pull", 2, "Pull", RecoveryPillModel("Triceps", 18, 36, 0)),
                                            ),
                                        canMoveUp = false,
                                        canMoveDown = true,
                                        canDuplicate = true,
                                        canDelete = true,
                                        canAddSession = true,
                                    ),
                                    ProgramItem.AddDay("base", phaseNumber = null, phaseName = null),
                                ),
                        ),
                        onNavigateUp = {},
                        callbacks = ProgramCallbacks(),
                    )
                }
            }
        }

        rule.onNodeWithText("Chest 24h/48h +1").assertIsDisplayed()
        rule.onNodeWithText("2 recovery warnings").assertIsDisplayed()
        rule.checkAccessibility(exemptingSmallProgramTextContrast("Program name", "My split", "Add day"))
        rule.captureMatrixScreenshot("ProgramRecoveryPills", case)
    }

    @Test
    fun sessionRecoveryPillMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    SessionScreen(
                        "push",
                        SessionUiState(
                            loaded = true,
                            number = 1,
                            name = "Push",
                            timeOfDayMinutes = 420,
                            estimateMinutes = 45,
                            blocks =
                                listOf(
                                    BlockItem(
                                        id = "press",
                                        name =
                                            ExerciseName(
                                                "Incline Dumbbell",
                                                "Chest Press",
                                                "Incline Dumbbell Chest Press",
                                            ),
                                        summary =
                                            BlockSummary(
                                                sets = 3,
                                                differ = false,
                                                warmups = 1,
                                                reps = "8",
                                                weight = SummaryWeight("22.5", WeightUnit.KG, WeightSuffix.PER_HAND),
                                            ),
                                        customised = false,
                                        canMoveUp = false,
                                        canMoveDown = false,
                                        canDuplicate = true,
                                        recoveryPill = RecoveryPillModel("Chest", 24, 48, 0),
                                    ),
                                ),
                            canAddBlock = true,
                        ),
                        SessionNavigation(),
                        ProgramCallbacks(),
                        exerciseTitle = { ExerciseTitle(it) },
                    )
                }
            }
        }

        rule.onNodeWithText("Chest 24h/48h").assertIsDisplayed()
        rule.checkAccessibility(exemptingSmallProgramTextContrast("+ Exercise"))
        rule.captureMatrixScreenshot("SessionRecoveryPill", case)
    }

    private fun session(
        id: String,
        number: Int,
        name: String,
        recoveryPill: RecoveryPillModel,
    ): SessionItem {
        val item =
            SessionItem(
                id = id,
                number = number,
                name = name,
                timeOfDayMinutes = null,
                exercises = 3,
                estimateMinutes = 45,
                canMoveUp = number > 1,
                canMoveDown = number < 2,
                canDuplicate = true,
                canDelete = true,
                recoveryPill = recoveryPill,
            )
        return item.copy(texts = testWording().of(1, item, null))
    }

    // Keep the program-editor screenshots' narrow ATF exception for text-field contrast at small scales.
    private fun exemptingSmallProgramTextContrast(vararg texts: String) =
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
