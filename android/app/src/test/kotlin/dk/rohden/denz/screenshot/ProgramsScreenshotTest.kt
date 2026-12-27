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
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.program.BlockSummary
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.SummaryWeight
import dk.rohden.denz.domain.program.WeightSuffix
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.plan.ui.PlanScreen
import dk.rohden.denz.programs.ui.BlockItem
import dk.rohden.denz.programs.ui.NewProgramContent
import dk.rohden.denz.programs.ui.NewProgramSheetState
import dk.rohden.denz.programs.ui.NewProgramStep
import dk.rohden.denz.programs.ui.PhaseCallbacks
import dk.rohden.denz.programs.ui.PhaseSettings
import dk.rohden.denz.programs.ui.PhaseSettingsContent
import dk.rohden.denz.programs.ui.ProgramCallbacks
import dk.rohden.denz.programs.ui.ProgramGroup
import dk.rohden.denz.programs.ui.ProgramItem
import dk.rohden.denz.programs.ui.ProgramListRow
import dk.rohden.denz.programs.ui.ProgramScreen
import dk.rohden.denz.programs.ui.ProgramSection
import dk.rohden.denz.programs.ui.ProgramUiState
import dk.rohden.denz.programs.ui.ProgramsTab
import dk.rohden.denz.programs.ui.ProgramsUiState
import dk.rohden.denz.programs.ui.SessionItem
import dk.rohden.denz.programs.ui.SessionNavigation
import dk.rohden.denz.programs.ui.SessionScreen
import dk.rohden.denz.programs.ui.SessionUiState
import dk.rohden.denz.programs.ui.TimelinePhase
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
                ProvideRegionalSettings {
                    ProgramScreen(
                        ProgramUiState(
                            loaded = true,
                            title = "My split",
                            name = "My split",
                            items =
                                listOf(
                                    day(
                                        1,
                                        session("run", 1, "Run", 420, 0, only = false),
                                        session("s1", 2, "Push", null, 4, only = false),
                                    ),
                                    day(2, rest = true),
                                    day(3, session("s3", 1, null, null, 0, only = true)),
                                    ProgramItem.AddDay("only", phaseNumber = null, phaseName = null),
                                ),
                        ),
                        onNavigateUp = {},
                        callbacks = ProgramCallbacks(),
                    )
                }
            }
        }
        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast("Program name", "My split", "Add day"))
        rule.captureMatrixScreenshot("Program", case)
    }

    @Test
    fun phasesMatchTheirGoldenAndAreAccessible() {
        rule.setContent {
            MatrixHost {
                ProgramScreen(
                    ProgramUiState(
                        loaded = true,
                        title = "Strength",
                        name = "Strength",
                        timeline =
                            listOf(
                                TimelinePhase("base", 1, "Base", PhaseLength.Repeat(4), 28, 7, current = true),
                                TimelinePhase("build", 2, "Build", PhaseLength.Repeat(3), 21, 0, current = false),
                                TimelinePhase("peak", 3, "Peak", PhaseLength.Forever, 7, 0, current = false),
                            ),
                        items =
                            listOf(
                                header("base", 1, "Base", PhaseLength.Repeat(4), 28, 7, open = true),
                                day(1, session("s1", 1, "Push", null, 4, only = true)),
                                ProgramItem.AddDay("base", phaseNumber = 1, phaseName = "Base"),
                                header("build", 2, "Build", PhaseLength.Repeat(3), 21, 0, open = false),
                                header("peak", 3, null, PhaseLength.Forever, 7, 0, open = false),
                            ),
                        canAddPhase = true,
                    ),
                    onNavigateUp = {},
                    callbacks = ProgramCallbacks(),
                )
            }
        }

        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast("Program name", "Strength", "Add day"))
        rule.captureMatrixScreenshot("ProgramPhases", case)
    }

    @Test
    fun phaseSettingsMatchTheirGoldenAndAreAccessible() {
        rule.setContent {
            MatrixHost {
                Surface {
                    PhaseSettingsContent(
                        PhaseSettings(
                            phaseId = "peak",
                            number = 2,
                            single = false,
                            name = "Peak",
                            nameError = null,
                            nameResets = 0,
                            length = PhaseLength.Repeat(4),
                            gapDays = 7,
                            foreverAllowed = true,
                        ),
                        PhaseCallbacks(),
                    )
                }
            }
        }

        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast("Phase name", "Peak"))
        rule.captureMatrixScreenshot("PhaseSettings", case)
    }

    @Test
    fun sessionMatchesItsGoldenAndIsAccessible() {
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
                                    block(
                                        "press",
                                        ExerciseName("Incline Dumbbell", "Chest Press", "Incline Dumbbell Chest Press"),
                                        BlockSummary(
                                            sets = 3,
                                            differ = false,
                                            warmups = 1,
                                            reps = "8",
                                            weight = SummaryWeight("22.5", WeightUnit.KG, WeightSuffix.PER_HAND),
                                        ),
                                    ),
                                    block(
                                        "squat",
                                        ExerciseName("Barbell Back", "Squat", "Barbell Back Squat"),
                                        BlockSummary(
                                            sets = 4,
                                            differ = true,
                                            warmups = 0,
                                            reps = "10/8/8/6",
                                            weight = SummaryWeight("60–70", WeightUnit.KG, null),
                                        ),
                                        customised = true,
                                    ),
                                    block("gone", null, BlockSummary(sets = 3, differ = false, warmups = 0)),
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

        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast("+ Exercise"))
        rule.captureMatrixScreenshot("Session", case)
    }

    private fun block(
        id: String,
        name: ExerciseName?,
        summary: BlockSummary,
        customised: Boolean = false,
    ) = BlockItem(
        id = id,
        name = name,
        summary = summary,
        customised = customised,
        canMoveUp = id != "press",
        canMoveDown = id != "gone",
        canDuplicate = true,
    )

    private fun day(
        number: Int,
        vararg sessions: SessionItem,
        rest: Boolean = false,
    ) = ProgramItem.Day(
        key = "d$number",
        phaseId = "base",
        number = number,
        rest = rest,
        sessions = sessions.toList(),
        canMoveUp = number > 1,
        canMoveDown = true,
        canDuplicate = true,
        canDelete = true,
        canAddSession = !rest,
    )

    private fun session(
        id: String,
        number: Int,
        name: String?,
        minutes: Int?,
        exercises: Int,
        only: Boolean,
    ) = SessionItem(
        id = id,
        number = number,
        name = name,
        timeOfDayMinutes = minutes,
        exercises = exercises,
        estimateMinutes = 45.takeIf { exercises > 0 },
        canMoveUp = number > 1,
        canMoveDown = !only,
        canDuplicate = true,
        canDelete = !only,
    )

    private fun header(
        id: String,
        number: Int,
        name: String?,
        length: PhaseLength,
        days: Int,
        gapDays: Int,
        open: Boolean,
    ) = ProgramItem.PhaseHeader(
        key = id,
        number = number,
        name = name,
        length = length,
        days = days,
        trainingDays = 5,
        gapDays = gapDays,
        open = open,
        canMoveUp = number > 1,
        canMoveDown = number < 3,
        canDuplicate = true,
        canDelete = true,
    )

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
