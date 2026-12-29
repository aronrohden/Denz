package dk.rohden.denz.programs.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.turnOnTalkBack
import dk.rohden.denz.recovery.ui.MOVE_DAY_SHEET_TAG
import dk.rohden.denz.recovery.ui.MoveDayPosition
import dk.rohden.denz.recovery.ui.MoveDaySheet
import dk.rohden.denz.recovery.ui.MoveDaySheetState
import dk.rohden.denz.recovery.ui.RecoveryConflictDetail
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.recovery.ui.RecoveryWarningPill
import dk.rohden.denz.recovery.ui.RecoveryWarningRow
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.string
import dk.rohden.denz.testing.tapOutsideOpenPopups
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class RecoveryPillScreenTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    @After
    fun resetFontScale() {
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test
    fun programAndBlockRowsShowRecoveryWarningsAtDoubleFontScale() {
        RuntimeEnvironment.setFontScale(2f)
        data.seed()
        data.addChestExercise("press", "Chest Press")
        data.insert(programRow("p", "Strength"))
        data.insertPhases(phaseRow("phase", "p"))
        data.insertDays(dayRow("day-1", "p", "phase"), dayRow("day-2", "p", "phase", 1))
        data.insertSessions(
            sessionRow("upper", "p", "day-1", name = "Upper"),
            sessionRow("push", "p", "day-2", name = "Push"),
        )
        data.insertBlocks(
            blockRow("upper-block", "p", "upper", "press"),
            blockRow("push-block", "p", "push", "press"),
        )

        rule.openProgram(data, "Strength")

        val sessionPill = hasContentDescription("Recovery warning: Chest, 24 of 48 hours") and hasClickAction()
        rule.onNodeWithTag(PROGRAM_ITEMS_TAG).performScrollToNode(hasText("Push"))
        rule.await(sessionPill)
        rule
            .onNode(sessionPill)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)

        rule.onNode(hasText("Push") and hasClickAction()).performClick()
        rule.await(hasTestTag(SESSION_ITEMS_TAG))
        rule.await(sessionPill)
        rule
            .onNode(sessionPill)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun programHeaderShowsAnAccessibleWarningCountAtDoubleFontScale() {
        RuntimeEnvironment.setFontScale(2f)
        rule.setContent {
            DenzTheme {
                GymSupportRow(gyms = emptyList(), recoveryCount = 2)
            }
        }

        rule.onNodeWithText("2 recovery warnings").assertIsDisplayed()
        rule
            .onNode(hasContentDescription("2 recovery warnings") and hasClickAction())
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun conflictListOpensItsPhaseAndScrollsToTheSelectedSession() {
        data.seed()
        data.addChestExercise("press", "Chest Press")
        data.insert(programRow("p", "Strength"))
        data.insertPhases(
            phaseRow("base", "p", name = "Base"),
            phaseRow("build", "p", position = 1, name = "Build"),
        )
        data.insertDays(dayRow("day-1", "p", "base"), dayRow("day-2", "p", "build"))
        data.insertSessions(
            sessionRow("upper", "p", "day-1", name = "Upper"),
            sessionRow("push", "p", "day-2", name = "Push"),
            sessionRow("pull", "p", "day-2", position = 1, name = "Pull"),
        )
        data.insertBlocks(
            blockRow("upper-block", "p", "upper", "press"),
            blockRow("push-block", "p", "push", "press"),
            blockRow("pull-block", "p", "pull", "press"),
        )
        rule.openProgram(data, "Strength")

        rule.await(hasText("2 recovery warnings"))
        rule.onNodeWithText("Push").assertDoesNotExist()
        rule.onNodeWithText("2 recovery warnings").performClick()
        rule.onNodeWithText("Push · Day 1 · Build").assertIsDisplayed()
        rule.onNodeWithText("Pull · Day 1 · Build").assertIsDisplayed()
        rule.onNodeWithText("Push · Day 1 · Build").performClick()

        rule.await(isHeading() and hasText("Strength"))
        rule.await(hasText("Build") and isHeading())
        rule.await(hasText("Push") and hasClickAction())
        rule.onNode(hasText("Push") and hasClickAction()).assertIsDisplayed()
    }

    @Test
    fun sessionPillOpensConflictingBlocksAndBlockPillOpensExerciseSwap() {
        data.seed()
        data.addChestExercise("press", "Chest Press")
        data.addChestExercise("pushup", "Push-Up")
        data.insert(programRow("p", "Strength"))
        data.insertPhases(phaseRow("phase", "p"))
        data.insertDays(dayRow("day-1", "p", "phase"), dayRow("day-2", "p", "phase", 1))
        data.insertSessions(
            sessionRow("upper", "p", "day-1", name = "Upper"),
            sessionRow("push", "p", "day-2", name = "Push"),
        )
        data.insertBlocks(
            blockRow("upper-block", "p", "upper", "press"),
            blockRow("press-block", "p", "push", "press"),
            blockRow("pushup-block", "p", "push", "pushup", position = 1),
        )
        rule.openProgram(data, "Strength")

        rule.await(hasText("Chest 24h/48h"))
        rule.onNodeWithText("Chest 24h/48h").performClick()
        rule.onNodeWithText("Swap exercise").performClick()
        rule.await(hasTestTag(SESSION_ITEMS_TAG))
        val warning = hasContentDescription("Recovery warning: Chest, 24 of 48 hours")
        rule.await(warning)
        rule.onAllNodes(warning).assertCountEquals(2)

        rule.onAllNodes(warning)[0].performClick()
        rule.onNodeWithText("Swap exercise").performClick()
        rule.await(hasSetTextAction())
    }

    @Test
    fun changeRecoveryReturnsToTheProgramAndClearsItsWarning() {
        data.seed()
        data.addChestExercise("press", "Chest Press")
        data.insert(programRow("p", "Strength"))
        data.insertPhases(phaseRow("phase", "p"))
        data.insertDays(dayRow("day-1", "p", "phase"), dayRow("day-2", "p", "phase", 1))
        data.insertSessions(
            sessionRow("upper", "p", "day-1", name = "Upper"),
            sessionRow("push", "p", "day-2", name = "Push"),
        )
        data.insertBlocks(
            blockRow("upper-block", "p", "upper", "press"),
            blockRow("push-block", "p", "push", "press"),
        )
        rule.openProgram(data, "Strength")

        rule.await(hasText("Chest 24h/48h"))
        rule.onNodeWithText("Chest 24h/48h").performClick()
        rule.onNodeWithText("Change recovery").performClick()
        val recoveryValue = hasContentDescription(string(R.string.muscle_group_recovery))
        rule.await(recoveryValue)
        rule.onNode(recoveryValue).performSemanticsAction(SemanticsActions.SetProgress) { setProgress ->
            check(setProgress(24f))
        }
        data.awaitWrites()
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()

        rule.await(isHeading() and hasText("Strength"))
        rule.await(hasText("Push") and hasClickAction())
        rule.awaitGone(hasContentDescription("Recovery warning: Chest, 24 of 48 hours"))
        assertThat(checkNotNull(data.storedNamed("Chest")).recoverySeconds).isEqualTo(24.0 * 60 * 60)
    }

    @Test
    fun oneConflictShowsItsEarlierLocationAndAllThreeFixesInARichTooltip() {
        var moved = 0
        var swapped = 0
        var changedGroup: String? = null
        val model = RecoveryPillModel("Chest", 24, 48, 0, listOf(conflict()))
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    RecoveryWarningPill(
                        model,
                        onMoveDay = { moved++ },
                        onSwapExercise = { swapped++ },
                        onChangeRecovery = { changedGroup = it },
                    )
                }
            }
        }

        rule.onNodeWithText("Chest 24h/48h").performClick()

        rule
            .onNodeWithText("Chest was trained in Day 1 · Upper 24 hours earlier and needs 48 hours.")
            .assertIsDisplayed()
        listOf("Move day", "Swap exercise", "Change recovery").forEach {
            rule.onNodeWithText(it).assertIsDisplayed()
        }

        rule.onNodeWithText("Move day").performClick()
        rule.runOnIdle { assertThat(moved).isEqualTo(1) }
        rule.onNodeWithText("Chest 24h/48h").performClick()
        rule.onNodeWithText("Swap exercise").performClick()
        rule.runOnIdle { assertThat(swapped).isEqualTo(1) }
        rule.onNodeWithText("Chest 24h/48h").performClick()
        rule.onNodeWithText("Change recovery").performClick()
        rule.runOnIdle { assertThat(changedGroup).isEqualTo("chest") }
    }

    @Test
    fun severalConflictsUseOneSheetWithEachGroupAndSharedFixesOnce() {
        var changedGroup: String? = null
        val triceps = conflict().copy(muscleId = "triceps", muscleName = "Triceps", requiredHours = 36)
        val model = RecoveryPillModel("Chest", 24, 48, 1, listOf(conflict(), triceps))
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    RecoveryWarningPill(
                        model,
                        onMoveDay = {},
                        onSwapExercise = {},
                        onChangeRecovery = { changedGroup = it },
                    )
                }
            }
        }

        rule.onNodeWithText("Chest 24h/48h +1").performClick()

        rule.onNodeWithText("Recovery warning").assertIsDisplayed()
        rule
            .onNodeWithText("Chest was trained in Day 1 · Upper 24 hours earlier and needs 48 hours.")
            .assertIsDisplayed()
        rule
            .onNodeWithText("Triceps was trained in Day 1 · Upper 24 hours earlier and needs 36 hours.")
            .assertIsDisplayed()
        listOf("Move day", "Swap exercise", "Change recovery: Chest", "Change recovery: Triceps").forEach {
            rule.onNodeWithText(it).assertIsDisplayed()
        }
        rule.onNodeWithText("Move day").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("Change recovery: Triceps").performClick()
        rule.runOnIdle { assertThat(changedGroup).isEqualTo("triceps") }
    }

    @Test
    fun previousRepetitionReasonNamesTheEarlierDayAndDismissalDoesNotRunAnAction() {
        var actionCount = 0
        val model =
            RecoveryPillModel(
                "Quads",
                24,
                48,
                0,
                listOf(
                    conflict().copy(
                        muscleId = "quads",
                        muscleName = "Quads",
                        earlierDayNumber = 7,
                        previousRepetition = true,
                    ),
                ),
            )
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    RecoveryWarningPill(
                        model,
                        onMoveDay = { actionCount++ },
                        onSwapExercise = { actionCount++ },
                        onChangeRecovery = { actionCount++ },
                    )
                }
            }
        }

        rule.onNodeWithText("Quads 24h/48h").performClick()
        rule.onNodeWithText("previous repetition", substring = true).assertIsDisplayed()
        rule.runOnUiThread { tapOutsideOpenPopups() }
        rule.waitForIdle()

        rule.onNodeWithText("previous repetition", substring = true).assertDoesNotExist()
        rule.runOnIdle { assertThat(actionCount).isEqualTo(0) }
    }

    @Test
    fun previousPhaseReasonNamesTheEarlierPhase() {
        val earlierPhase =
            conflict().copy(
                earlierPhaseName = "Base",
                earlierPhaseCount = 2,
                previousPhase = true,
            )
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    RecoveryWarningPill(
                        RecoveryPillModel("Chest", 24, 48, 0, listOf(earlierPhase)),
                        onMoveDay = {},
                        onSwapExercise = {},
                        onChangeRecovery = {},
                    )
                }
            }
        }

        rule.onNodeWithText("Chest 24h/48h").performClick()

        rule
            .onNodeWithText(
                "Chest was trained in Day 1 · Base · Upper of an earlier phase 24 hours earlier and needs 48 hours.",
            ).assertIsDisplayed()
    }

    @Test
    fun longPressShowsOnlyThePillNameAndRunsNoAction() {
        var actions = 0
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    RecoveryWarningPill(
                        RecoveryPillModel("Chest", 24, 48, 0, listOf(conflict())),
                        readOnly = true,
                        onMoveDay = { actions++ },
                        onSwapExercise = { actions++ },
                        onChangeRecovery = { actions++ },
                    )
                }
            }
        }
        rule
            .onNodeWithContentDescription("Recovery warning: Chest, 24 of 48 hours")
            .performTouchInput { longClick() }
        rule.onNodeWithText("Recovery warning").assertIsDisplayed()
        rule.runOnUiThread { tapOutsideOpenPopups() }
        rule.waitForIdle()
        rule.onNodeWithText("Recovery warning").assertDoesNotExist()
        rule.runOnIdle { assertThat(actions).isEqualTo(0) }
    }

    @Test
    fun readOnlyPreviewOffersOnlyChangeRecovery() {
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    RecoveryWarningPill(
                        RecoveryPillModel("Chest", 24, 48, 0, listOf(conflict())),
                        readOnly = true,
                        onMoveDay = {},
                        onSwapExercise = {},
                        onChangeRecovery = {},
                    )
                }
            }
        }

        rule.onNodeWithText("Chest 24h/48h").performClick()
        rule
            .onNodeWithText("Chest was trained in Day 1 · Upper 24 hours earlier and needs 48 hours.")
            .assertIsDisplayed()
        rule.onNodeWithText("Change recovery").assertIsDisplayed()
        rule.onNodeWithText("Move day").assertDoesNotExist()
        rule.onNodeWithText("Swap exercise").assertDoesNotExist()
    }

    @Test
    fun readOnlyProgramPreviewShowsWarningCountReasonAndOnlyChangeRecovery() {
        var changedGroup: String? = null
        val pill = RecoveryPillModel("Chest", 24, 48, 0, listOf(conflict()))
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    ProgramScreen(
                        uiState = readOnlyProgramState(pill),
                        onNavigateUp = {},
                        callbacks = ProgramCallbacks(),
                        onChangeRecovery = { changedGroup = it },
                    )
                }
            }
        }

        rule.onNodeWithText("1 recovery warning").assertIsDisplayed()
        rule.onNodeWithText("Chest 24h/48h").performClick()
        rule
            .onNodeWithText("Chest was trained in Day 1 · Upper 24 hours earlier and needs 48 hours.")
            .assertIsDisplayed()
        rule.onNodeWithText("Change recovery").performClick()

        rule.runOnIdle { assertThat(changedGroup).isEqualTo("chest") }
    }

    @Test
    fun oneDayPhaseDoesNotOfferMoveDay() {
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    RecoveryWarningPill(
                        RecoveryPillModel(
                            "Chest",
                            24,
                            48,
                            0,
                            listOf(conflict().copy(laterPhaseDayCount = 1)),
                        ),
                        onMoveDay = {},
                        onSwapExercise = {},
                        onChangeRecovery = {},
                    )
                }
            }
        }

        rule.onNodeWithText("Chest 24h/48h").performClick()

        rule.onNodeWithText("Move day").assertDoesNotExist()
        rule.onNodeWithText("Swap exercise").assertIsDisplayed()
        rule.onNodeWithText("Change recovery").assertIsDisplayed()
    }

    @Test
    fun oversizedPhaseDoesNotOfferMoveDay() {
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    RecoveryWarningPill(
                        RecoveryPillModel(
                            "Chest",
                            24,
                            48,
                            0,
                            listOf(conflict().copy(laterPhaseDayCount = 61)),
                        ),
                        onMoveDay = {},
                        onSwapExercise = {},
                        onChangeRecovery = {},
                    )
                }
            }
        }

        rule.onNodeWithText("Chest 24h/48h").performClick()

        rule.onNodeWithText("Move day").assertDoesNotExist()
        rule.onNodeWithText("Swap exercise").assertIsDisplayed()
        rule.onNodeWithText("Change recovery").assertIsDisplayed()
    }

    @Test
    fun moveDaySheetExposesCheckingClearsAndStillConflictsForEachPosition() {
        var chosen: MoveDayPosition? = null
        rule.setContent {
            DenzTheme {
                MoveDaySheet(
                    MoveDaySheetState(
                        calculationId = 4,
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
                    onChoose = { chosen = it },
                )
            }
        }

        rule.onNodeWithTag("recovery_move_day_sheet").assertIsDisplayed()
        rule.onNodeWithText("Move Day 2").assertIsDisplayed()
        rule.onNodeWithText("Checking recovery").assertIsDisplayed()
        rule.onNodeWithText("Still conflicts").assertIsDisplayed()
        rule.onNodeWithText("Clears conflict").assertIsDisplayed()
        rule.onNodeWithContentDescription("Move to Day 1, Checking recovery").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Move to Day 2, Still conflicts").assertIsEnabled()
        rule.onNodeWithContentDescription("Move to Day 3, Clears conflict").performClick()
        rule.runOnIdle { assertThat(chosen?.orderedDayIds).isEqualTo(listOf("day-1", "day-3", "day-2")) }
    }

    @Test
    fun movingDayFromItsRecoveryPillReordersAndUndoRestoresTheWarning() {
        data.seed()
        data.addChestExercise("press", "Chest Press")
        data.insert(programRow("p", "Strength"))
        data.insertPhases(phaseRow("phase", "p"))
        data.insertDays(
            dayRow("day-1", "p", "phase"),
            dayRow("day-2", "p", "phase", 1),
            dayRow("day-3", "p", "phase", 2, rest = true),
        )
        data.insertSessions(
            sessionRow("upper", "p", "day-1", name = "Upper"),
            sessionRow("push", "p", "day-2", name = "Push"),
        )
        data.insertBlocks(
            blockRow("upper-block", "p", "upper", "press"),
            blockRow("push-block", "p", "push", "press"),
        )
        rule.openProgram(data, "Strength")

        rule.showItem(hasText("Push"))
        rule.await(hasText("Chest 24h/48h"))
        rule.onNodeWithText("Chest 24h/48h").performClick()
        rule.onNodeWithText("Move day").performClick()
        rule.await(hasTestTag(MOVE_DAY_SHEET_TAG))
        val clearsConflict = hasContentDescription("Move to Day 3, Clears conflict")
        rule.await(clearsConflict)
        rule.onNode(clearsConflict).assertIsEnabled()
        rule.onNode(clearsConflict).performClick()
        rule.awaitGone(hasTestTag(MOVE_DAY_SHEET_TAG))
        awaitDayOrder(listOf("day-1", "day-3", "day-2"))

        assertThat(
            data
                .storedPlan()
                .phases
                .single()
                .days
                .map { it.id },
        ).isEqualTo(listOf("day-1", "day-3", "day-2"))
        rule.awaitGone(hasContentDescription("Recovery warning: Chest, 24 of 48 hours"))
        val undo = string(R.string.action_undo)
        rule.await(hasText(undo))
        rule.onNodeWithText(undo).assertIsDisplayed().performClick()
        awaitDayOrder(listOf("day-1", "day-2", "day-3"))

        assertThat(
            data
                .storedPlan()
                .phases
                .single()
                .days
                .map { it.id },
        ).isEqualTo(listOf("day-1", "day-2", "day-3"))
        rule.await(hasContentDescription("Recovery warning: Chest, 24 of 48 hours"))
    }

    private fun awaitDayOrder(expected: List<String>) {
        rule.awaitTrue {
            data
                .storedPlan()
                .phases
                .single()
                .days
                .map { it.id } == expected
        }
    }

    @Test
    fun talkBackAndDoubleFontScaleKeepTooltipActionsReachable() {
        RuntimeEnvironment.setFontScale(2f)
        turnOnTalkBack()
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    RecoveryWarningPill(
                        RecoveryPillModel("Chest", 24, 48, 0, listOf(conflict())),
                        onMoveDay = {},
                        onSwapExercise = {},
                        onChangeRecovery = {},
                    )
                }
            }
        }

        rule
            .onNodeWithContentDescription("Recovery warning: Chest, 24 of 48 hours")
            .performClick()

        listOf("Move day", "Swap exercise", "Change recovery").forEach { action ->
            rule.onNodeWithText(action).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        }
    }

    private fun conflict() =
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

    private fun readOnlyProgramState(pill: RecoveryPillModel): ProgramUiState {
        val conflict = pill.conflicts.first()
        val session =
            SessionItem(
                id = conflict.laterSessionId,
                number = conflict.laterSessionNumber,
                name = conflict.laterSessionName,
                timeOfDayMinutes = null,
                exercises = 2,
                estimateMinutes = 45,
                canMoveUp = false,
                canMoveDown = false,
                canDuplicate = false,
                canDelete = false,
                texts = SessionTexts(title = "Push", description = "Push"),
                recoveryPill = pill,
            )
        return ProgramUiState(
            loaded = true,
            title = "Template",
            name = "Template",
            readOnly = true,
            recoveryCount = 1,
            recoveryWarnings =
                listOf(
                    RecoveryWarningRow(
                        sessionId = conflict.laterSessionId,
                        sessionName = conflict.laterSessionName,
                        sessionNumber = conflict.laterSessionNumber,
                        dayNumber = conflict.laterDayNumber,
                        phaseId = conflict.laterPhaseId,
                        phaseName = conflict.laterPhaseName,
                        phaseNumber = conflict.laterPhaseNumber,
                        conflicts = pill.conflicts,
                    ),
                ),
            items =
                listOf(
                    ProgramItem.Day(
                        key = conflict.laterDayId,
                        phaseId = conflict.laterPhaseId,
                        number = conflict.laterDayNumber,
                        rest = false,
                        sessions = listOf(session),
                        canMoveUp = false,
                        canMoveDown = false,
                        canDuplicate = false,
                        canDelete = false,
                        canAddSession = false,
                    ),
                ),
        )
    }
}
