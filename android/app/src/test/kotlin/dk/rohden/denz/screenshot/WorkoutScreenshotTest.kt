package dk.rohden.denz.screenshot

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DETAIL_SHEET_TAG
import dk.rohden.denz.designsystem.PROGRESS_STRIP_TAG
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.gym.PlateLoad
import dk.rohden.denz.domain.gym.PlateResult
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Steps
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.home.ui.ResumableWorkout
import dk.rohden.denz.home.ui.WorkoutEntryCard
import dk.rohden.denz.home.ui.WorkoutEntryUiState
import dk.rohden.denz.logdetail.ui.LogDetailScreen
import dk.rohden.denz.logdetail.ui.LogDetailUiState
import dk.rohden.denz.logdetail.ui.LogExerciseModel
import dk.rohden.denz.logdetail.ui.LogSetModel
import dk.rohden.denz.records.ui.ShownRecord
import dk.rohden.denz.records.ui.ShownRecords
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.testing.string
import dk.rohden.denz.workout.ui.ChangeModel
import dk.rohden.denz.workout.ui.EXERCISE_LIST_TAG
import dk.rohden.denz.workout.ui.EquipmentChoice
import dk.rohden.denz.workout.ui.GymChoice
import dk.rohden.denz.workout.ui.MiniBarExercise
import dk.rohden.denz.workout.ui.MiniBarUiState
import dk.rohden.denz.workout.ui.MiniWorkoutBar
import dk.rohden.denz.workout.ui.MissingEquipmentModel
import dk.rohden.denz.workout.ui.PlateModel
import dk.rohden.denz.workout.ui.PrimaryAction
import dk.rohden.denz.workout.ui.RestModel
import dk.rohden.denz.workout.ui.RestNext
import dk.rohden.denz.workout.ui.RestSlot
import dk.rohden.denz.workout.ui.SetReferences
import dk.rohden.denz.workout.ui.SuggestionModel
import dk.rohden.denz.workout.ui.WORKOUT_CONTENT_TAG
import dk.rohden.denz.workout.ui.WorkoutCallbacks
import dk.rohden.denz.workout.ui.WorkoutExerciseModel
import dk.rohden.denz.workout.ui.WorkoutGymModel
import dk.rohden.denz.workout.ui.WorkoutScreen
import dk.rohden.denz.workout.ui.WorkoutSetModel
import dk.rohden.denz.workout.ui.WorkoutUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import java.time.Instant

@RunWith(ParameterizedRobolectricTestRunner::class)
@OptIn(ExperimentalRoborazziApi::class)
class WorkoutScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theWorkoutMatchesItsGoldenAndIsAccessible() = assertWorkout("Workout", greyscale = false)

    /** Every exercise and set status, told apart without colour, on the progress strip and in the list. */
    @Test
    fun theStatusesInGreyscaleMatchTheirGoldenAndAreAccessible() = assertWorkout("WorkoutGreyscale", greyscale = true)

    /** The gym, the step buttons, the missing-equipment pill and the plate calculator. */
    @Test
    fun theGymOfAWorkoutMatchesItsGoldenAndIsAccessible() {
        showAtGym()

        rule.onNodeWithText("Training at: Home").assertIsDisplayed()
        rule.onNodeWithText("Barbell not at Home").assertIsDisplayed()
        rule.checkAccessibility(exemptingTheValueFieldsFromContrast("8", "62.5", "Reps", "Weight (kg)"))
        rule.captureMatrixScreenshot("WorkoutGym", case)
    }

    /** Targets, last results and PBs of the sets, with the suggestion pill. */
    @Test
    fun theHistoryOfAWorkoutMatchesItsGoldenAndIsAccessible() {
        showComparedWith(
            SetReferences(
                target = SetValues(reps = 8, weightKg = 60.0),
                last = SetValues(reps = 8, weightKg = 60.0),
                pb = records(),
            ),
            suggestion = SuggestionModel(weightKg = 62.5, changeKg = 2.5),
        )

        rule.onNodeWithText("+2.5 kg  62.5 kg").assertExists()
        rule.checkAccessibility(exemptingTheValueFieldsFromContrast("8", "60", "Reps", "Weight (kg)"))
        rule.captureMatrixScreenshot("WorkoutHistory", case)
    }

    /** The records of a set, in the sheet its comparison opens. */
    @Test
    fun theRecordsOfASetMatchTheirGolden() {
        showComparedWith(SetReferences(target = SetValues(reps = 8, weightKg = 60.0), pb = records()))

        rule.onAllNodesWithText("PB 70 kg × 5", useUnmergedTree = true)[0].performScrollTo().performTouchInput {
            click()
        }

        rule.onNodeWithTag(DETAIL_SHEET_TAG).assertIsDisplayed()
        rule.onNodeWithText("Estimated 1RM 81.7 kg", substring = true).assertExists()
        captureScreenRoboImage("src/test/screenshots/WorkoutRecords_${case.name}.png")
    }

    @Test
    fun anExerciseNeverDoneMatchesItsGoldenAndIsAccessible() {
        showComparedWith(SetReferences(target = SetValues(reps = 8, weightKg = 60.0)), firstTime = true)

        rule.onNodeWithText(string(R.string.workout_first_time)).assertExists()
        rule.checkAccessibility(exemptingTheValueFieldsFromContrast("8", "60", "Reps", "Weight (kg)"))
        rule.captureMatrixScreenshot("WorkoutFirstTime", case)
    }

    /** The Change and add actions, the recovery warning and a skipped set that can be reopened. */
    @Test
    fun theChangeActionsMatchTheirGoldenAndAreAccessible() {
        showChangeable()

        rule.onNodeWithText("Chest 20h/48h").assertExists()
        val addSet = addSetAtTheSmallFontSize(case)
        rule.checkAccessibility(exemptingTheValueFieldsFromContrast("8", "60", "Reps", "Weight (kg)", *addSet))
        rule.captureMatrixScreenshot("WorkoutChange", case)
    }

    @Test
    fun theChangeSheetMatchesItsGolden() {
        showChangeable()

        rule.onNodeWithText(string(R.string.workout_change)).performClick()

        rule.onNodeWithText("Dumbbell").assertIsDisplayed()
        captureScreenRoboImage("src/test/screenshots/WorkoutChangeSheet_${case.name}.png")
    }

    @Test
    fun theNotesOfAWorkoutMatchTheirGoldenAndAreAccessible() {
        val press =
            exercise(
                "press",
                "Bench press",
                ExerciseStatus.CURRENT,
                set("one", 1, SetProgress.COMPLETED).copy(note = "knee felt off", canNote = true),
                set("two", 2, SetProgress.CURRENT).copy(canNote = true),
            ).copy(planNote = "pause at bottom", machineNote = "seat 4", note = "elbows in", canNote = true)
        val noted = state.copy(exercises = listOf(press), primary = PrimaryAction.SetDone("two"))
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    WorkoutScreen(noted, WorkoutCallbacks(), exerciseTitle = { ExerciseTitle(it) })
                }
            }
        }

        rule.onNodeWithText("seat 4").assertExists()
        rule.checkAccessibility(exemptingTheValueFieldsFromContrast("8", "60", "Reps", "Weight (kg)"))
        rule.captureMatrixScreenshot("WorkoutNotes", case)
    }

    /** A performed workout with a set opened to be edited. */
    @Test
    fun theLogOfAWorkoutMatchesItsGoldenAndIsAccessible() {
        val log =
            LogDetailUiState(
                loaded = true,
                name = "Push",
                planNames = listOf("Strength", "Day 1"),
                startedAtMillis = 1_799_101_800_000,
                zoneId = "Europe/Copenhagen",
                durationSeconds = 3_900.0,
                outcome = WorkoutState.Known.COMPLETED,
                gymName = "Home",
                volume = Volume(kilograms = 1_440.0, bodyweightReps = 45),
                editable = true,
                canSaveAsSession = true,
                exercises =
                    listOf(
                        LogExerciseModel(
                            id = "press",
                            name = ExerciseName("Barbell", "Bench press", "Barbell Bench press"),
                            assisted = false,
                            status = ExerciseStatus.PARTIAL,
                            editable = true,
                            canAddSet = true,
                            sets =
                                listOf(
                                    loggedSet("one", 1, SetProgress.COMPLETED),
                                    loggedSet("two", 2, SetProgress.SKIPPED),
                                ),
                        ),
                    ),
            )
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    LogDetailScreen(log, onNavigateUp = {}, exerciseTitle = { ExerciseTitle(it) })
                }
            }
        }

        // Without a touch, whose ripple would be in the golden.
        rule.onNodeWithText("Set 1").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText(string(R.string.workout_mark_skipped)).assertExists()
        val addSet = addSetAtTheSmallFontSize(case)
        rule.checkAccessibility(exemptingTheValueFieldsFromContrast("8", "60", "Reps", "Weight (kg)", *addSet))
        rule.captureMatrixScreenshot("WorkoutLogDetail", case)
    }

    private fun loggedSet(
        id: String,
        number: Int,
        status: SetProgress,
    ) = LogSetModel(
        id = id,
        number = number,
        status = status,
        values = SetValues(reps = 8, weightKg = 60.0),
        editable = true,
        fields = listOf(SetField.REPS, SetField.WEIGHT),
    )

    private fun showChangeable() {
        val press =
            exercise(
                "press",
                "Bench press",
                ExerciseStatus.CURRENT,
                set("one", 1, SetProgress.SKIPPED).copy(canReopen = true),
                set("two", 2, SetProgress.CURRENT).copy(canSkip = true),
            ).copy(
                hasPending = true,
                canAddSet = true,
                change = ChangeModel(listOf(EquipmentChoice("dumbbells", "Dumbbell", available = false))),
                recovery = RecoveryPillModel("Chest", 20, 48, 0),
            )
        val changeable =
            state.copy(
                exercises = listOf(press),
                primary = PrimaryAction.SetDone("two"),
                gym = WorkoutGymModel("Home"),
                canAddExercise = true,
            )
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    WorkoutScreen(changeable, WorkoutCallbacks(), exerciseTitle = { ExerciseTitle(it) })
                }
            }
        }
    }

    private fun records(): ShownRecords {
        val setAt = Instant.parse("2027-01-05T09:00:00Z").toEpochMilli()
        val all =
            listOf(
                ShownRecord(RecordType.HEAVIEST, RecordValue(weightKg = 70.0, reps = 5), setAt),
                ShownRecord(RecordType.E1RM, RecordValue(70.0, 5, estimatedKg = 81.7), setAt),
                ShownRecord(RecordType.REPS_AT_WEIGHT, RecordValue(weightKg = 70.0, reps = 5), setAt),
                ShownRecord(RecordType.REPS_AT_WEIGHT, RecordValue(weightKg = 60.0, reps = 10), setAt),
            )
        return ShownRecords(WeightConvention.Known.TOTAL_INCL_BAR, all.first(), all)
    }

    private fun showComparedWith(
        references: SetReferences,
        firstTime: Boolean = false,
        suggestion: SuggestionModel? = null,
    ) {
        val press =
            exercise(
                "press",
                "Bench press",
                ExerciseStatus.CURRENT,
                set("one", 1, SetProgress.COMPLETED).copy(references = references),
                set("two", 2, SetProgress.CURRENT).copy(references = references),
            ).copy(firstTime = firstTime, suggestion = suggestion)
        val compared = state.copy(exercises = listOf(press), primary = PrimaryAction.SetDone("two"))
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    WorkoutScreen(compared, WorkoutCallbacks(), exerciseTitle = { ExerciseTitle(it) })
                }
            }
        }
    }

    @Test
    fun thePlateSheetMatchesItsGolden() {
        showAtGym()

        rule.onNodeWithText(string(R.string.workout_plates)).performScrollTo().performClick()

        rule.onNodeWithText("Use 60 kg").assertIsDisplayed()
        captureScreenRoboImage("src/test/screenshots/WorkoutPlateSheet_${case.name}.png")
    }

    private fun showAtGym() {
        val current =
            set("one", 1, SetProgress.CURRENT).copy(
                values = SetValues(reps = 8, weightKg = 62.5),
                steps =
                    mapOf(
                        SetField.REPS to Steps(down = 7.0, up = 9.0),
                        SetField.WEIGHT to Steps(down = 60.0, up = null),
                    ),
            )
        val press =
            exercise("press", "Bench press", ExerciseStatus.CURRENT, current).copy(
                plates =
                    PlateModel(
                        "one",
                        62.5,
                        20.0,
                        PlateResult.Nearest(PlateLoad(60.0, listOf(20.0)), PlateLoad(70.0, listOf(20.0, 5.0))),
                    ),
                missingEquipment = MissingEquipmentModel("Barbell", emptyList(), canChange = true),
            )
        val atGym =
            state.copy(
                exercises = listOf(press),
                primary = PrimaryAction.SetDone("one"),
                gym = WorkoutGymModel("Home", "home", listOf(GymChoice("home", "Home"))),
            )
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    WorkoutScreen(atGym, WorkoutCallbacks(), exerciseTitle = { ExerciseTitle(it) })
                }
            }
        }
    }

    private fun assertWorkout(
        subject: String,
        greyscale: Boolean,
    ) {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    val colours =
                        if (greyscale) {
                            Modifier.graphicsLayer {
                                colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
                            }
                        } else {
                            Modifier
                        }
                    WorkoutScreen(
                        state = state,
                        callbacks = WorkoutCallbacks(),
                        exerciseTitle = { ExerciseTitle(it) },
                        modifier = colours,
                    )
                }
            }
        }

        rule.onNodeWithText("Push").assertIsDisplayed()
        // Focus mode: the pinned action shows at once, and no navigation bar or rail.
        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.home_title)).assertDoesNotExist()
        rule.checkAccessibility(exemptingTheValueFieldsFromContrast("8", "60", "Reps", "Weight (kg)"))
        rule.captureMatrixScreenshot(subject, case)
        // The list is beside the current exercise on the tablet and behind the strip on the phone.
        if (case.device == Device.Phone) {
            // Without a touch, whose ripple would be in the golden.
            rule.onNodeWithTag(PROGRESS_STRIP_TAG).performSemanticsAction(SemanticsActions.OnClick)
            rule.checkAccessibility(exemptingTheValueFieldsFromContrast("8", "60", "Reps", "Weight (kg)"))
            rule.captureMatrixScreenshot("${subject}List", case)
        }
        // TalkBack names every status.
        listOf(
            R.string.workout_status_pending,
            R.string.workout_status_current,
            R.string.workout_status_completed,
            R.string.workout_status_partial,
            R.string.workout_status_skipped,
        ).forEach { status ->
            rule.onNodeWithTag(EXERCISE_LIST_TAG).performScrollToNode(hasContentDescription(string(status)))
        }
    }

    private val state =
        WorkoutUiState(
            loaded = true,
            name = "Push",
            exercises =
                listOf(
                    exercise(
                        "press",
                        "Bench press",
                        ExerciseStatus.CURRENT,
                        set("warm-up", null, SetProgress.COMPLETED),
                        set("one", 1, SetProgress.SKIPPED),
                        set("two", 2, SetProgress.CURRENT),
                        set("three", 3, SetProgress.PENDING),
                    ),
                    exercise("fly", "Chest fly", ExerciseStatus.COMPLETED),
                    exercise("rows", "Row", ExerciseStatus.PARTIAL),
                    exercise("curls", "Curl", ExerciseStatus.SKIPPED),
                    exercise("dips", "Dip", ExerciseStatus.PENDING),
                ),
            currentExerciseId = "press",
            primary = PrimaryAction.SetDone("two"),
            canUndoSet = true,
        )

    private fun exercise(
        id: String,
        movement: String,
        status: ExerciseStatus,
        vararg sets: WorkoutSetModel,
    ) = WorkoutExerciseModel(
        id = id,
        name = ExerciseName("Barbell", movement, "Barbell $movement"),
        sets = sets.toList(),
        status = status,
        completedSets = 1,
        workingSets = 3,
        hasPending = status == ExerciseStatus.CURRENT || status == ExerciseStatus.PENDING,
    )

    private fun set(
        id: String,
        number: Int?,
        status: SetProgress,
    ) = WorkoutSetModel(
        id = id,
        number = number,
        status = status,
        values = SetValues(reps = 8, weightKg = 60.0),
        fields = listOf(SetField.REPS, SetField.WEIGHT),
    )

    /** The ring, what comes next and the buttons, in the current exercise pane on the tablet. */
    @Test
    fun aRestMatchesItsGoldenAndIsAccessible() {
        val resting = state.copy(rest = RestModel(restTimer(), RestNext("Barbell Bench press", 2, 3, NEXT, false)))
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    WorkoutScreen(
                        resting,
                        WorkoutCallbacks(restMillisLeft = { 72_000 }),
                        exerciseTitle = { ExerciseTitle(it) },
                    )
                }
            }
        }

        rule.onNodeWithText("1:12", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsDisplayed()
        rule.checkAccessibility(exemptingTheValueFieldsFromContrast("8", "60", "Reps", "Weight (kg)"))
        rule.captureMatrixScreenshot("WorkoutRest", case)
    }

    @Test
    fun theMiniWorkoutBarWithARestMatchesItsGoldenAndIsAccessible() {
        val workout =
            MiniBarUiState("log", "Push", 0, MiniBarExercise("Barbell Bench press", 2, 3), rest = restTimer())
        rule.setContent {
            MatrixHost {
                MiniWorkoutBar(workout, elapsedSeconds = { 754 }, onOpen = {}, cooldown = {
                    RestSlot(restTimer(), millisLeft = { 58_000 })
                })
            }
        }

        rule.onNodeWithText("Rest 0:58", useUnmergedTree = true).assertIsDisplayed()
        rule.checkAccessibility()
        rule.captureMatrixScreenshot("MiniWorkoutBarRest", case)
    }

    @Test
    fun theMiniWorkoutBarMatchesItsGoldenAndIsAccessible() {
        val workout = MiniBarUiState("log", "Push", 0, MiniBarExercise("Barbell Bench press", 2, 3))
        rule.setContent {
            MatrixHost { MiniWorkoutBar(workout, elapsedSeconds = { 754 }, onOpen = {}) }
        }

        rule.onNodeWithText("12:34", useUnmergedTree = true).assertIsDisplayed()
        rule.checkAccessibility()
        rule.captureMatrixScreenshot("MiniWorkoutBar", case)
    }

    @Test
    fun theOfferToResumeMatchesItsGoldenAndIsAccessible() =
        assertEntry(
            "WorkoutResume",
            WorkoutEntryUiState(loaded = true, resume = ResumableWorkout("log", "Push", "Cable Row")),
            string(R.string.workout_resume, "Push · Cable Row"),
        )

    @Test
    fun theOfferToStartMatchesItsGoldenAndIsAccessible() =
        assertEntry("WorkoutStart", WorkoutEntryUiState(loaded = true), string(R.string.workout_start_empty))

    private fun assertEntry(
        subject: String,
        state: WorkoutEntryUiState,
        offer: String,
    ) {
        rule.setContent {
            MatrixHost { WorkoutEntryCard(state, onStartEmpty = {}, onResume = {}) }
        }

        rule.onNodeWithText(offer).assertIsDisplayed()
        rule.checkAccessibility()
        rule.captureMatrixScreenshot(subject, case)
    }

    private fun restTimer() = RestTimer("one", "log", "one", Instant.EPOCH, Instant.EPOCH.plusSeconds(90), 90)

    companion object {
        private val NEXT = SetValues(reps = 8, weightKg = 60.0)

        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
