package dk.rohden.denz.home.ui

import android.content.Context
import android.net.ConnectivityManager
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import assertk.assertFailure
import assertk.assertions.messageContains
import dk.rohden.denz.R
import dk.rohden.denz.data.workout.PendingReview
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.progress.ui.ProgressView
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.schedule.ui.MissedPromptModel
import dk.rohden.denz.screenshot.Device
import dk.rohden.denz.screenshot.MatrixCase
import dk.rohden.denz.screenshot.MatrixHost
import dk.rohden.denz.screenshot.captureMatrixScreenshot
import dk.rohden.denz.screenshot.checkAccessibility
import dk.rohden.denz.screenshot.exemptingRepeatedChips
import dk.rohden.denz.screenshot.theToggleAboveAScrolledCard
import dk.rohden.denz.testing.NoScheduleActions
import dk.rohden.denz.testing.NoWelcomeActions
import dk.rohden.denz.testing.busyWeek
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.Shadows.shadowOf
import java.time.Instant
import java.time.LocalDate

@RunWith(ParameterizedRobolectricTestRunner::class)
class HomeScreenScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun homeMatchesItsGoldenAndIsAccessible() {
        rule.setContent { MatrixHost { ScreenshotHome(HomeUiState(workoutLive = false)) } }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Home", case)
    }

    @Test
    fun anUnlabelledIconRegressionOnHomeFailsVerification() {
        rule.setContent {
            MatrixHost {
                Box {
                    ScreenshotHome(HomeUiState(workoutLive = false))
                    IconButton(onClick = {}, Modifier.align(Alignment.Center)) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = null)
                    }
                }
            }
        }

        assertFailure { rule.checkAccessibility() }.messageContains("SpeakableTextPresentCheck")
    }

    @Test
    fun homeOnTheProgressViewMatchesItsGoldenAndIsAccessible() {
        rule.setContent { MatrixHost { ProgressHome() } }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("HomeProgress", case)
    }

    @Test
    fun homeWithTheWelcomeCardMatchesItsGoldenAndIsAccessible() {
        rule.setContent { MatrixHost { WelcomeHomeScreen() } }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("HomeWelcome", case)
    }

    @Test
    fun homeWithTheWelcomeCardInAirplaneModeMatchesItsGoldenAndIsAccessible() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 1)
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        rule.setContent { MatrixHost { WelcomeHomeScreen() } }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("HomeWelcomeOffline", case)
    }

    @Test
    fun homeWithALiveWorkoutAndAReviewNoteMatchesItsGoldenAndIsAccessible() {
        val rest = RestTimer("rest", "live", "set", Instant.EPOCH, Instant.EPOCH.plusSeconds(90), 90)
        val workout =
            ActiveWorkoutModel(
                workoutId = "live",
                name = "Push",
                startedAt = Instant.EPOCH,
                statuses =
                    listOf(
                        ExerciseStatus.COMPLETED,
                        ExerciseStatus.PARTIAL,
                        ExerciseStatus.SKIPPED,
                        ExerciseStatus.CURRENT,
                        ExerciseStatus.PENDING,
                    ),
                exercise = ActiveExercise("Cable Row", setNumber = 2, workingSets = 3),
                rest = rest,
            )
        rule.setContent {
            MatrixHost {
                ScreenshotHome(
                    HomeUiState(
                        workoutLive = true,
                        current =
                            CurrentState.Loaded(
                                activeWorkout = workout,
                                reviewNotes = listOf(PendingReview("review", "Pull", 2)),
                            ),
                    ),
                )
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("HomeActiveWorkout", case)
    }

    @Test
    fun homeWithEveryKindOfWorkoutCardMatchesItsGoldenAndIsAccessible() {
        val cards =
            listOf(
                card(
                    "Push",
                    action = CardAction.START,
                    warning = RecoveryPillModel("Chest", 24, 48, 1, emptyList()),
                    targets = TARGETS,
                ),
                card("Pull", status = CardStatus.DONE),
                card("Mobility", status = CardStatus.SKIPPED, length = CardLength.NoExercises),
                card("Run", status = CardStatus.IN_PROGRESS),
            )
        val nextUp =
            card("Legs", action = CardAction.START_EARLY).copy(date = CardDate.Tomorrow)
        rule.setContent {
            MatrixHost {
                val loaded = CurrentState.Loaded(todayCards = cards, nextUp = nextUp)
                ScreenshotHome(HomeUiState(workoutLive = false, current = loaded))
            }
        }

        // On a tablet at the largest font, the pinned action cuts off the second card's duration, and the sliver that
        // is left is measured as text of the background's colour.
        val cut = if (case.device == Device.Tablet && case.fontScale > 1f) listOf("~45 min") else emptyList()
        rule.checkAccessibility(exemptingRepeatedChips(TARGETS.map { it.name }, cut))
        rule.captureMatrixScreenshot("HomeWorkoutCards", case)
    }

    @Test
    fun homeWithMissedSessionsOnTodaysCardMatchesItsGoldenAndIsAccessible() =
        missedSessions("HomeMissedToday", CurrentState.Loaded(todayCards = listOf(card("Pull").withMissed())))

    @Test
    fun homeWithMissedSessionsOnTheNextUpCardMatchesItsGoldenAndIsAccessible() =
        missedSessions(
            "HomeMissedNextUp",
            CurrentState.Loaded(nextUp = card("Legs", CardAction.START_EARLY).withMissed()),
        )

    @Test
    fun homeWithMissedSessionsOnTheirOwnMatchesItsGoldenAndIsAccessible() =
        missedSessions("HomeMissedStandalone", CurrentState.Loaded(standaloneMissed = MISSED))

    private fun missedSessions(
        name: String,
        loaded: CurrentState.Loaded,
    ) {
        rule.setContent { MatrixHost { ScreenshotHome(HomeUiState(workoutLive = false, current = loaded)) } }

        rule.checkAccessibility(exemptingRepeatedChips(TARGETS.map { it.name }))
        rule.captureMatrixScreenshot(name, case)
    }

    private fun WorkoutCardModel.withMissed() = copy(missedPrompts = MISSED)

    @Test
    fun homeWithoutAnActiveProgramMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                ScreenshotHome(
                    HomeUiState(workoutLive = false, current = CurrentState.Loaded(noActiveProgram = true)),
                )
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("HomeEmpty", case)
    }

    @Test
    fun homeWithAllOfItsContentInOrderMatchesItsGoldenAndIsAccessible() {
        val loaded =
            CurrentState.Loaded(
                activeWorkout =
                    ActiveWorkoutModel(
                        workoutId = "live",
                        name = "Arms",
                        startedAt = Instant.EPOCH,
                        statuses = listOf(ExerciseStatus.CURRENT),
                        exercise = ActiveExercise("Curl", setNumber = 1, workingSets = 3),
                    ),
                reviewNotes = listOf(PendingReview("review", "Push", 2)),
                todayCards = listOf(card("Pull")),
                nextUp = card("Legs").copy(date = CardDate.On("Thu, Jan 7, 2027")),
                otherCards = listOf(OtherCard.Welcome),
            )
        rule.setContent { MatrixHost { ScreenshotHome(HomeUiState(workoutLive = true, current = loaded)) } }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("HomeFullOrder", case)
    }

    @Composable
    private fun WelcomeHomeScreen() =
        ScreenshotHome(
            HomeUiState(workoutLive = false, current = CurrentState.Loaded(otherCards = listOf(OtherCard.Welcome))),
        )

    companion object {
        private val MISSED =
            listOf(
                MissedPromptModel(
                    programId = "strength",
                    programName = "Strength",
                    missedCount = 2,
                    earliestDate = LocalDate.of(2027, 1, 1),
                    pushOccurrence = OccurrenceKey("run", SlotKey("phase", 0, "day"), "missed"),
                    pushScopes = listOf(ScheduleScope.SESSION),
                ),
            )

        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}

/** Home on a phone on its side at twice the font size. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class HomeLandscapeScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun homeWithWorkoutCardsInLandscapeMatchesItsGoldenAndIsAccessible() {
        val loaded =
            CurrentState.Loaded(
                todayCards =
                    listOf(
                        card(
                            "Push",
                            action = CardAction.START,
                            warning = RecoveryPillModel("Chest", 24, 48, 1, emptyList()),
                        ),
                    ),
                nextUp = card("Legs", action = CardAction.START_EARLY).copy(date = CardDate.Tomorrow),
            )
        rule.setContent {
            MatrixHost { ScreenshotHome(HomeUiState(workoutLive = false, current = loaded)) }
        }

        // At this height the card's Start is below the first screen.
        rule
            .onNode(
                hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
            ).performScrollToNode(hasText(string(R.string.program_start)) and hasClickAction())
        // That can leave Start behind the pinned action, above which a further scroll takes it.
        val start = rule.onNode(hasText(string(R.string.program_start)) and hasClickAction())
        val pinned = rule.onNodeWithText(string(R.string.workout_start_empty))
        repeat(SCROLL_STEPS) {
            val covered = start.fetchSemanticsNode().boundsInRoot.bottom - pinned.fetchSemanticsNode().boundsInRoot.top
            if (covered > 0) {
                rule
                    .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
                    .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, covered) }
            }
        }

        val toggle = listOf(string(R.string.home_view_current), string(R.string.home_view_progress))
        rule.checkAccessibility(
            exemptingRepeatedChips(TARGETS.map { it.name }, extra = listOf(theToggleAboveAScrolledCard(toggle))),
        )
        rule.captureMatrixScreenshot("HomeWorkoutCardsLandscape", case)
    }

    @Test
    fun homeOnTheProgressViewMatchesItsGoldenAndIsAccessible() {
        rule.setContent { MatrixHost { ProgressHome() } }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("HomeProgress", case)
    }

    companion object {
        private const val SCROLL_STEPS = 3

        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.of(Device.Landscape).filter { it.fontScale == 2.0f }
    }
}

// Nine, so that the chips end in "+3", with one that has no region.
private val TARGETS =
    listOf(
        "chest" to Emphasis.STRONG,
        "front_delts" to Emphasis.STRONG,
        "triceps" to Emphasis.LIGHT,
        "side_delts" to Emphasis.LIGHT,
        "abs" to Emphasis.LIGHT,
        "quads" to Emphasis.LIGHT,
        "lats" to Emphasis.LIGHT,
        "traps" to Emphasis.LIGHT,
        "serratus" to Emphasis.LIGHT,
    ).map { (name, emphasis) ->
        TargetMuscle(name, name.replace('_', ' ').replaceFirstChar { it.uppercase() }, "muscle.$name", emphasis)
    }

private fun card(
    name: String,
    action: CardAction? = null,
    status: CardStatus? = null,
    length: CardLength = CardLength.Minutes(45),
    warning: RecoveryPillModel? = null,
    targets: List<TargetMuscle> = TARGETS.take(3),
) = WorkoutCardModel(
    key = name,
    occurrence = OccurrenceKey("run", SlotKey("phase", 0, "day"), name),
    sessionName = name,
    sessionNumber = 1,
    date = CardDate.Today,
    time = "18:00",
    length = length,
    targets = CardTargets(if (length == CardLength.NoExercises) emptyList() else targets),
    position = CardPosition("Strength", "Hypertrophy", 2, 3, 3, 7),
    action = action,
    status = status,
    logId = null,
    recoveryWarning = warning,
)

@Composable
private fun ProgressHome() =
    ScreenshotHome(HomeUiState(selectedView = HomeView.PROGRESS, workoutLive = false)) {
        ProgressView(busyWeek(), it, onOpenMuscleGroup = {})
    }

@Composable
private fun ScreenshotHome(
    uiState: HomeUiState,
    progressContent: @Composable (PaddingValues) -> Unit = {},
) = HomeScreen(
    progressContent = progressContent,
    uiState = uiState,
    onSelectView = {},
    onStartEmpty = {},
    welcomeActions = NoWelcomeActions,
    workoutActions =
        HomeWorkoutActions(
            onOpenWorkout = {},
            onReview = {},
            onDismissReview = {},
            onOpenCard = {},
            onStart = {},
            onStartAhead = {},
            onStartAheadDismiss = {},
            onGoToPrograms = {},
            onOpenMuscleGroup = {},
            elapsedMillis = { 1_920_000 },
            restMillisLeft = { 58_000 },
            schedule = NoScheduleActions,
        ),
)
