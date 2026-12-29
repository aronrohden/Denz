package dk.rohden.denz.screenshot

import androidx.compose.material3.Surface
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesCheckNames
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesElements
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityViewCheckResult
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.checks.TouchTargetSizeCheck
import com.google.android.apps.common.testing.accessibility.framework.matcher.ElementMatchers.withText
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.TimeOfDayContent
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.BlockSummary
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.SummaryWeight
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.program.WeightSuffix
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.exercises.ui.labelResourceId
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.plan.ui.PlanScreen
import dk.rohden.denz.programs.ui.BlockEditorNavigation
import dk.rohden.denz.programs.ui.BlockEditorScreen
import dk.rohden.denz.programs.ui.BlockEditorUiState
import dk.rohden.denz.programs.ui.BlockItem
import dk.rohden.denz.programs.ui.CatalogueRow
import dk.rohden.denz.programs.ui.GymItem
import dk.rohden.denz.programs.ui.NewProgramCallbacks
import dk.rohden.denz.programs.ui.NewProgramContent
import dk.rohden.denz.programs.ui.NewProgramSheetState
import dk.rohden.denz.programs.ui.NewProgramStep
import dk.rohden.denz.programs.ui.OptionItem
import dk.rohden.denz.programs.ui.PhaseCallbacks
import dk.rohden.denz.programs.ui.PhaseSettings
import dk.rohden.denz.programs.ui.PhaseSettingsContent
import dk.rohden.denz.programs.ui.ProgramAction
import dk.rohden.denz.programs.ui.ProgramCallbacks
import dk.rohden.denz.programs.ui.ProgramGroup
import dk.rohden.denz.programs.ui.ProgramItem
import dk.rohden.denz.programs.ui.ProgramListRow
import dk.rohden.denz.programs.ui.ProgramScreen
import dk.rohden.denz.programs.ui.ProgramSection
import dk.rohden.denz.programs.ui.ProgramUiState
import dk.rohden.denz.programs.ui.ProgramsTab
import dk.rohden.denz.programs.ui.ProgramsUiState
import dk.rohden.denz.programs.ui.SessionCallbacks
import dk.rohden.denz.programs.ui.SessionItem
import dk.rohden.denz.programs.ui.SessionNavigation
import dk.rohden.denz.programs.ui.SessionRename
import dk.rohden.denz.programs.ui.SessionRenameContent
import dk.rohden.denz.programs.ui.SessionScreen
import dk.rohden.denz.programs.ui.SessionUiState
import dk.rohden.denz.programs.ui.SetRowItem
import dk.rohden.denz.programs.ui.TargetItem
import dk.rohden.denz.programs.ui.TimelinePhase
import dk.rohden.denz.testing.testWording
import org.hamcrest.Description
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.anyOf
import org.hamcrest.Matchers.equalTo
import org.hamcrest.TypeSafeMatcher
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
    fun emptyListWithTheCatalogueMatchesItsGoldenAndIsAccessible() {
        showTab(emptyList(), catalogue)

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("ProgramsEmptyCatalogue", case)
    }

    @Test
    fun theWaysToANewProgramMatchTheirGoldenAndAreAccessible() {
        rule.setContent {
            MatrixHost {
                Surface {
                    NewProgramContent(
                        NewProgramSheetState(NewProgramStep.CHOOSE),
                        NewProgramCallbacks(),
                        catalogue = catalogue,
                        own = listOf(ProgramListRow("s", "Strength", ProgramGroup.ACTIVE, 1, 3)),
                    )
                }
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("NewProgramChoices", case)
    }

    @Test
    fun aDefaultProgramMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    ProgramScreen(
                        ProgramUiState(
                            loaded = true,
                            readOnly = true,
                            title = "Full body",
                            name = "Full body",
                            credit = "Denz team",
                            action = ProgramAction.CHOOSE,
                            items =
                                listOf(
                                    day(1, session("s1", 1, "Push", 420, 4, only = true)),
                                    day(2, rest = true),
                                ),
                        ),
                        onNavigateUp = {},
                        callbacks = ProgramCallbacks(),
                        todayInZone = { java.time.LocalDate.of(2026, 12, 29) },
                    )
                }
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("ProgramPreview", case)
    }

    @Test
    fun nameEntryMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                Surface {
                    NewProgramContent(
                        NewProgramSheetState(NewProgramStep.NAME, "My split"),
                        NewProgramCallbacks(),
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
                            action = ProgramAction.START,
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
                        todayInZone = { java.time.LocalDate.of(2026, 12, 29) },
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
                ProvideRegionalSettings {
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
                                    header("peak", 3, "Peak", PhaseLength.Forever, 7, 0, open = false),
                                ),
                            canAddPhase = true,
                        ),
                        onNavigateUp = {},
                        callbacks = ProgramCallbacks(),
                        todayInZone = { java.time.LocalDate.of(2026, 12, 29) },
                    )
                }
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

    @Test
    fun blockEditorWithOneRowForAllSetsMatchesItsGoldenAndIsAccessible() {
        showBlockEditor(
            blockEditorState(
                warmups = listOf(setRow("w", 1, "10", "20", warmup = true)),
                shared = setRow(null, 0, "8", "22.5"),
                notes = "Slow on the way down",
            ),
        )

        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast(*editorFieldTexts("10", "20", "8", "22.5")))
        rule.captureMatrixScreenshot("BlockEditor", case)
    }

    @Test
    fun customisedBlockEditorMatchesItsGoldenAndIsAccessible() {
        showBlockEditor(
            blockEditorState(
                working = listOf(setRow("a", 1, "10", "20"), setRow("b", 2, "8", "22.5", followsExercise = false)),
            ),
        )

        // "Add set" lies at the edge of the smallest screen, where it is only half drawn.
        val texts = editorFieldTexts("10", "20", "8", "22.5", "Add set")
        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast(*texts))
        rule.captureMatrixScreenshot("BlockEditorCustomised", case)
    }

    @Test
    fun gymSupportMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    ProgramScreen(
                        ProgramUiState(
                            loaded = true,
                            title = "My split",
                            name = "My split",
                            gyms =
                                listOf(
                                    GymItem("c", "Central", emptyList()),
                                    GymItem("h", "Home", listOf("Barbell", "Cable")),
                                ),
                            items = listOf(day(1, session("s1", 1, "Push", null, 4, only = true))),
                        ),
                        onNavigateUp = {},
                        callbacks = ProgramCallbacks(),
                        todayInZone = { java.time.LocalDate.of(2026, 12, 29) },
                    )
                }
            }
        }

        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast("Program name", "My split"))
        rule.captureMatrixScreenshot("ProgramGymSupport", case)
    }

    @Test
    fun renamingASessionMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                Surface {
                    SessionRenameContent(SessionRename("push", "Push", null, 0), SessionCallbacks())
                }
            }
        }

        rule.checkAccessibility(exemptingTheSmallFieldTextsFromContrast("Session name", "Push"))
        rule.captureMatrixScreenshot("SessionRename", case)
    }

    @Test
    fun theTimeOfASessionMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                Surface {
                    TimeOfDayContent("Push", 7 * 60, is24Hour = true, onSet = {}, onClear = {})
                }
            }
        }

        // The numbers on the dial of Material's time picker are smaller than 48 dp, which is the library's layout.
        rule.checkAccessibility(exemptingTheClockDialFromTargetSize())
        rule.captureMatrixScreenshot("SessionTime", case)
    }

    private fun exemptingTheClockDialFromTargetSize() =
        RoborazziATFAccessibilityCheckOptions(
            checker =
                RoborazziATFAccessibilityChecker(
                    preset = AccessibilityCheckPreset.LATEST,
                    suppressions =
                        allOf(
                            matchesCheckNames(equalTo(TouchTargetSizeCheck::class.java.simpleName)),
                            theClockDial(),
                        ),
                ),
            failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
        )

    private fun theClockDial() =
        object : TypeSafeMatcher<AccessibilityViewCheckResult>() {
            // What can be tapped is the wrapper around the number that carries the name.
            override fun matchesSafely(result: AccessibilityViewCheckResult): Boolean {
                val element = result.element ?: return false
                return (0 until element.childViewCount).any {
                    element
                        .getChildView(it)
                        .contentDescription
                        ?.toString()
                        ?.endsWith(" hours") == true
                }
            }

            override fun describeTo(description: Description) {
                description.appendText("a number on the clock dial")
            }
        }

    private fun editorFieldTexts(vararg values: String) =
        arrayOf("Notes", "Reps", "Weight per hand (kg)", "Slow on the way down", *values)

    private fun showBlockEditor(uiState: BlockEditorUiState) {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    BlockEditorScreen(
                        uiState,
                        BlockEditorNavigation(),
                        ProgramCallbacks(),
                        exerciseTitle = { ExerciseTitle(it) },
                        conventionLabel = { stringResource(it.labelResourceId) },
                    )
                }
            }
        }
    }

    private fun blockEditorState(
        warmups: List<SetRowItem> = emptyList(),
        shared: SetRowItem? = null,
        working: List<SetRowItem> = emptyList(),
        notes: String = "",
    ) = BlockEditorUiState(
        loaded = true,
        blockId = "press",
        name = ExerciseName("Incline Dumbbell", "Chest Press", "Incline Dumbbell Chest Press"),
        options =
            listOf(
                OptionItem("barbell", "Barbell", WeightConvention.Known.TOTAL_INCL_BAR, selected = false),
                OptionItem("dumbbell", "Dumbbell", WeightConvention.Known.PER_HAND, selected = true),
            ),
        convention = WeightConvention.Known.PER_HAND,
        notes = notes,
        customised = shared == null,
        warmups = warmups,
        shared = shared,
        working = working,
        setCount = maxOf(working.size, 3),
        maxSetCount = 49,
        canAddSet = true,
    )

    private fun setRow(
        id: String?,
        number: Int,
        reps: String,
        weight: String,
        warmup: Boolean = false,
        followsExercise: Boolean = true,
    ) = SetRowItem(
        setId = id,
        number = number,
        warmup = warmup,
        targets = listOf(TargetItem(TargetField.REPS, reps, null), TargetItem(TargetField.WEIGHT, weight, null)),
        cooldownSeconds = if (followsExercise) 90 else 180,
        followsExercise = followsExercise,
        canRemove = id != null,
    )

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
        sessions = sessions.map { it.copy(texts = testWording().of(number, it, null)) },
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

    private val catalogue = listOf(CatalogueRow("f", "Full body for beginners", 1, 3))

    private fun showTab(
        sections: List<ProgramSection>,
        catalogue: List<CatalogueRow> = emptyList(),
    ) {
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
                        val state = ProgramsUiState(loaded = true, sections = sections, catalogue = catalogue)
                        ProgramsTab(state, it, onOpen = {})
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
