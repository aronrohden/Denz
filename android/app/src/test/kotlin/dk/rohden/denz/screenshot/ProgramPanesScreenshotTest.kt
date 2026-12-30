package dk.rohden.denz.screenshot

import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesCheckNames
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesElements
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.matcher.ElementMatchers.withText
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ListDetailExtraPanes
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.BlockSummary
import dk.rohden.denz.domain.program.SummaryWeight
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.program.WeightSuffix
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.exercises.ui.labelResourceId
import dk.rohden.denz.programs.ui.BlockEditorNavigation
import dk.rohden.denz.programs.ui.BlockEditorScreen
import dk.rohden.denz.programs.ui.BlockEditorUiState
import dk.rohden.denz.programs.ui.BlockItem
import dk.rohden.denz.programs.ui.OptionItem
import dk.rohden.denz.programs.ui.ProgramCallbacks
import dk.rohden.denz.programs.ui.ProgramItem
import dk.rohden.denz.programs.ui.ProgramScreen
import dk.rohden.denz.programs.ui.ProgramUiState
import dk.rohden.denz.programs.ui.SessionItem
import dk.rohden.denz.programs.ui.SessionNavigation
import dk.rohden.denz.programs.ui.SessionScreen
import dk.rohden.denz.programs.ui.SessionUiState
import dk.rohden.denz.programs.ui.SetRowItem
import dk.rohden.denz.programs.ui.TargetItem
import dk.rohden.denz.testing.testWording
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.anyOf
import org.hamcrest.Matchers.equalTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

private val PRESS = ExerciseName("Incline Dumbbell", "Chest Press", "Incline Dumbbell Chest Press")

/** A program's editor with a session and a block open, in two panes and in three. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
class ProgramPanesScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun panesWithASessionOpenMatchTheirGoldenAndAreAccessible() {
        show(openBlock = false)

        rule.checkAccessibility(exempting("Program name", "My split", "Add day", "+ Exercise"))
        rule.captureMatrixScreenshot("ProgramPanesSession", case)
    }

    @Test
    fun panesWithABlockOpenMatchTheirGoldenAndAreAccessible() {
        show(openBlock = true)

        rule.checkAccessibility(
            exempting(
                "Program name",
                "My split",
                "Add day",
                "+ Exercise",
                "Notes",
                "Reps",
                "Weight per hand (kg)",
                "8",
                "22.5",
            ),
        )
        rule.captureMatrixScreenshot("ProgramPanesBlock", case)
    }

    private fun show(openBlock: Boolean) {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    Surface {
                        ListDetailExtraPanes(
                            emptyDetail = "Pick a session",
                            emptyExtra = "Pick an exercise",
                            onLeave = {},
                            listPane = { pane ->
                                LaunchedEffect(Unit) { pane.open("push") }
                                ProgramScreen(
                                    programState,
                                    onNavigateUp = {},
                                    callbacks = ProgramCallbacks(),
                                    todayInZone = { java.time.LocalDate.of(2026, 12, 29) },
                                )
                            },
                            detailPane = { id, pane ->
                                if (openBlock) LaunchedEffect(Unit) { pane.open("press") }
                                SessionScreen(
                                    id,
                                    sessionState,
                                    SessionNavigation(onNavigateUp = pane.onBack),
                                    ProgramCallbacks(),
                                    exerciseTitle = { ExerciseTitle(it) },
                                )
                            },
                            extraPane = { _, pane ->
                                BlockEditorScreen(
                                    blockState,
                                    BlockEditorNavigation(
                                        onNavigateUp = pane.onBack,
                                        upLabel = R.string.program_pane_back_to_session,
                                    ),
                                    ProgramCallbacks(),
                                    exerciseTitle = { ExerciseTitle(it) },
                                    conventionLabel = { stringResource(it.labelResourceId) },
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    // ATF estimates the colour of thin glyphs too light (see ProgramsScreenshotTest).
    private fun exempting(vararg texts: String) =
        RoborazziATFAccessibilityCheckOptions(
            checker =
                RoborazziATFAccessibilityChecker(
                    preset = AccessibilityCheckPreset.LATEST,
                    suppressions =
                        anyOf(
                            allOf(
                                matchesCheckNames(equalTo(TextContrastCheck::class.java.simpleName)),
                                matchesElements(anyOf(texts.map { withText(it) })),
                            ),
                            theNameOfADetail("Incline Dumbbell Chest Press"),
                        ),
                ),
            failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
        )

    private val programState =
        ProgramUiState(
            loaded = true,
            title = "My split",
            name = "My split",
            items =
                listOf(
                    ProgramItem.Day(
                        key = "d1",
                        phaseId = "base",
                        number = 1,
                        rest = false,
                        sessions =
                            listOf(SessionItem("push", 1, "Push", null, 1, 45, false, false, true, false))
                                .map { it.copy(texts = testWording().of(1, it, null)) },
                        canMoveUp = false,
                        canMoveDown = false,
                        canDuplicate = true,
                        canDelete = false,
                        canAddSession = true,
                    ),
                    ProgramItem.AddDay("base", phaseNumber = null, phaseName = null),
                ),
        )

    private val sessionState =
        SessionUiState(
            loaded = true,
            number = 1,
            name = "Push",
            estimateMinutes = 45,
            blocks =
                listOf(
                    BlockItem(
                        id = "press",
                        name = PRESS,
                        summary =
                            BlockSummary(
                                sets = 3,
                                differ = false,
                                warmups = 0,
                                reps = "8",
                                weight = SummaryWeight("22.5", WeightUnit.KG, WeightSuffix.PER_HAND),
                            ),
                        customised = false,
                        canMoveUp = false,
                        canMoveDown = false,
                        canDuplicate = true,
                    ),
                ),
            canAddBlock = true,
        )

    private val blockState =
        BlockEditorUiState(
            loaded = true,
            blockId = "press",
            name = PRESS,
            options = listOf(OptionItem("dumbbell", "Dumbbell", WeightConvention.Known.PER_HAND, selected = true)),
            convention = WeightConvention.Known.PER_HAND,
            shared =
                SetRowItem(
                    setId = null,
                    number = 0,
                    warmup = false,
                    targets =
                        listOf(TargetItem(TargetField.REPS, "8", null), TargetItem(TargetField.WEIGHT, "22.5", null)),
                    cooldownSeconds = 90,
                    followsExercise = true,
                    canRemove = false,
                ),
            setCount = 3,
            maxSetCount = 49,
            canAddSet = true,
        )

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.of(Device.Unfolded, Device.Tablet)
    }
}
