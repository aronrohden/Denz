package dk.rohden.denz.screenshot

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesCheckNames
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesElements
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.matcher.ElementMatchers.withText
import dk.rohden.denz.designsystem.DETAIL_SHEET_TAG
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
import dk.rohden.denz.recovery.ui.MOVE_DAY_SHEET_TAG
import dk.rohden.denz.recovery.ui.MoveDayPosition
import dk.rohden.denz.recovery.ui.MoveDaySheet
import dk.rohden.denz.recovery.ui.MoveDaySheetState
import dk.rohden.denz.recovery.ui.RecoveryConflictDetail
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.recovery.ui.RecoveryWarningPill
import dk.rohden.denz.testing.testWording
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.anyOf
import org.hamcrest.Matchers.equalTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import java.time.LocalDate
import java.time.LocalTime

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
                        todayInZone = { java.time.LocalDate.of(2026, 12, 29) },
                    )
                }
            }
        }

        rule.onNodeWithText("Chest 24h/48h +1").assertIsDisplayed()
        rule.onNodeWithText("2 recovery warnings").assertIsDisplayed()
        rule.checkAccessibility(exemptingSmallProgramTextContrast("Program name", "My split", "Add day"))
        settleCapture()
        rule.captureMatrixScreenshot("ProgramRecoveryPills", case)
    }

    @Test
    fun readOnlyRecoveryReasonMatchesItsGoldenAndIsAccessible() {
        val warning = RecoveryPillModel("Chest", 24, 48, 0, listOf(recoveryConflict()))
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    ProgramScreen(
                        ProgramUiState(
                            loaded = true,
                            title = "Template",
                            name = "Template",
                            readOnly = true,
                            recoveryCount = 1,
                            items =
                                listOf(
                                    ProgramItem.Day(
                                        key = "day-2",
                                        phaseId = "phase",
                                        number = 2,
                                        rest = false,
                                        sessions = listOf(session("push", 1, "Push", warning)),
                                        canMoveUp = false,
                                        canMoveDown = false,
                                        canDuplicate = false,
                                        canDelete = false,
                                        canAddSession = false,
                                    ),
                                ),
                        ),
                        onNavigateUp = {},
                        callbacks = ProgramCallbacks(),
                        todayInZone = { java.time.LocalDate.of(2026, 12, 29) },
                        onChangeRecovery = {},
                    )
                }
            }
        }

        rule.onNodeWithText("1 recovery warning").assertIsDisplayed()
        rule.onNodeWithText("Chest 24h/48h").openWithoutTouch()
        rule
            .onNodeWithText("Chest was trained in Day 1 · Upper 24 hours earlier and needs 48 hours.")
            .assertIsDisplayed()
        settleCapture()
        rule
            .onNodeWithText("Change recovery")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
            .checkAccessibility()
        rule.captureMatrixScreenshot("ReadOnlyRecoveryReason", case)
    }

    @Test
    fun threeRecoveryFixesMatchTheirGoldenAndAreAccessible() {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    RecoveryWarningPill(
                        RecoveryPillModel("Chest", 24, 48, 0, listOf(recoveryConflict())),
                        onMoveDay = {},
                        onSwapExercise = {},
                        onChangeRecovery = {},
                    )
                }
            }
        }

        rule.onNodeWithText("Chest 24h/48h").openWithoutTouch()
        rule
            .onNodeWithText("Chest was trained in Day 1 · Upper 24 hours earlier and needs 48 hours.")
            .assertIsDisplayed()
        settleCapture()
        listOf("Move day", "Swap exercise", "Change recovery").forEach { label ->
            rule
                .onNodeWithText(label)
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
        }
        rule.onNodeWithText("Change recovery").checkAccessibility()
        rule.captureMatrixScreenshot("ThreeRecoveryFixes", case)
    }

    @Test
    fun crossProgramReasonNamesTheOtherProgramDateAndOffersOnlyCrossProgramActions() {
        val conflict =
            recoveryConflict().copy(
                muscleId = "quads",
                muscleName = "Quads",
                earlierSessionName = "Intervals",
                laterSessionName = "Legs",
                elapsedHours = 11,
                crossProgram = true,
                otherProgramName = "Run plan",
                otherSessionName = "Intervals",
                otherDate = LocalDate.of(2026, 12, 22),
                otherTime = LocalTime.of(7, 0),
            )
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    RecoveryWarningPill(
                        RecoveryPillModel("Quads", 11, 48, 0, listOf(conflict)),
                        onMoveDay = {},
                        onSwapExercise = {},
                        onChangeRecovery = {},
                    )
                }
            }
        }

        rule.onNodeWithText("Quads 11h/48h").performClick()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule
            .onNodeWithText(
                "Quads was planned in Run plan · Intervals on Tuesday at 7:00 AM, 11 hours earlier and needs 48 hours.",
            ).assertIsDisplayed()
        rule.onNodeWithText("Swap exercise").assertIsDisplayed()
        rule.onNodeWithText("Change recovery").assertIsDisplayed()
        rule.onNodeWithText("Move day").assertDoesNotExist()
        settleCapture()
    }

    @Test
    fun multipleRecoveryReasonsMatchTheirGoldenAndAreAccessible() {
        val chest = recoveryConflict()
        val triceps = chest.copy(muscleId = "triceps", muscleName = "Triceps", requiredHours = 36)
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    RecoveryWarningPill(
                        RecoveryPillModel("Chest", 24, 48, 1, listOf(chest, triceps)),
                        onMoveDay = {},
                        onSwapExercise = {},
                        onChangeRecovery = {},
                    )
                }
            }
        }

        rule.onNodeWithText("Chest 24h/48h +1").performClick()
        rule
            .onNodeWithText("Chest was trained in Day 1 · Upper 24 hours earlier and needs 48 hours.")
            .assertIsDisplayed()
        rule
            .onNodeWithText("Triceps was trained in Day 1 · Upper 24 hours earlier and needs 36 hours.")
            .assertIsDisplayed()
        settleCapture()
        rule.captureMatrixScreenshot("MultipleRecoveryReasons", case)
        val actions = listOf("Move day", "Swap exercise", "Change recovery: Chest", "Change recovery: Triceps")
        if (case.fontScale >= 2f) {
            actions.forEachIndexed { index, label ->
                if (index > 0) rule.onNodeWithTag(DETAIL_SHEET_TAG).performTouchInput { swipeUp() }
                rule
                    .onNodeWithText(label)
                    .assertIsDisplayed()
                    .assertHeightIsAtLeast(48.dp)
                    .assertWidthIsAtLeast(48.dp)
            }
        } else {
            actions.forEach { label -> rule.onNodeWithText(label).assertIsDisplayed() }
            rule.onNodeWithTag(DETAIL_SHEET_TAG).checkAccessibility()
        }
        rule
            .onNodeWithText("Move day")
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun moveDayPositionsMatchTheirGoldenAndAreAccessible() {
        rule.setContent {
            MatrixHost {
                MoveDaySheet(
                    state =
                        MoveDaySheetState(
                            calculationId = 1,
                            dayId = "day-2",
                            dayNumber = 2,
                            positions =
                                listOf(
                                    MoveDayPosition(1, listOf("day-2", "day-1", "day-3")),
                                    MoveDayPosition(2, listOf("day-1", "day-2", "day-3"), false),
                                    MoveDayPosition(3, listOf("day-1", "day-3", "day-2"), true),
                                ),
                        ),
                    onDismiss = {},
                    onChoose = {},
                )
            }
        }

        rule.onNodeWithText("Move Day 2").assertIsDisplayed()
        listOf("Checking recovery", "Still conflicts", "Clears conflict").forEach {
            rule.onNodeWithText(it).assertIsDisplayed()
        }
        settleCapture()
        rule.onNodeWithTag(MOVE_DAY_SHEET_TAG).checkAccessibility()
        rule
            .onNode(hasContentDescription("Move to Day 1, Checking recovery") and hasClickAction())
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
            .assertIsNotEnabled()
        rule
            .onNode(hasContentDescription("Move to Day 3, Clears conflict") and hasClickAction())
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
        rule.captureMatrixScreenshot("MoveDayPositions", case)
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
        settleCapture()
        rule.captureMatrixScreenshot("SessionRecoveryPill", case)
    }

    // The platform draws the ripple of a touch, on a clock of its own that the test does not control.
    private fun SemanticsNodeInteraction.openWithoutTouch() = performSemanticsAction(SemanticsActions.OnClick)

    private fun settleCapture() {
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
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

    private fun recoveryConflict() =
        RecoveryConflictDetail(
            muscleId = "chest",
            muscleName = "Chest",
            earlierSessionId = "upper",
            earlierSessionName = "Upper",
            earlierSessionNumber = 1,
            earlierDayNumber = 1,
            earlierPhaseName = "Upper",
            earlierPhaseNumber = 1,
            laterSessionId = "push",
            laterSessionName = "Push",
            laterSessionNumber = 1,
            laterDayId = "day-2",
            laterDayNumber = 2,
            laterPhaseId = "phase",
            laterPhaseName = "Upper",
            laterPhaseNumber = 1,
            laterPhaseDayCount = 3,
            elapsedHours = 24,
            requiredHours = 48,
            previousRepetition = false,
            previousPhase = false,
        )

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
