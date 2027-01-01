package dk.rohden.denz.workout.ui

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.records.ui.ShownRecord
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val TIMEOUT_MILLIS = 5_000L

/** A record on the last set of the press, while the fly is the current exercise. */
internal class BriefBadgeScreen(
    private val rule: ComposeContentTestRule,
) {
    val ended = mutableListOf<Long>()
    val done = mutableListOf<String>()
    lateinit var view: View
    private var state by mutableStateOf(state())

    private fun state(): WorkoutUiState {
        fun exercise(
            id: String,
            movement: String,
            status: SetProgress,
        ) = WorkoutExerciseModel(
            id = id,
            name = ExerciseName("Barbell", movement, "Barbell $movement"),
            sets =
                listOf(
                    WorkoutSetModel(
                        id = "$id-set",
                        number = 1,
                        status = status,
                        values = SetValues(reps = 5, weightKg = 82.5),
                        fields = listOf(SetField.REPS, SetField.WEIGHT),
                    ),
                ),
        )
        return WorkoutUiState(
            loaded = true,
            name = "Push",
            exercises =
                listOf(
                    exercise("press", "Bench press", SetProgress.COMPLETED),
                    exercise("fly", "Chest fly", SetProgress.CURRENT),
                ),
            currentExerciseId = "fly",
            primary = PrimaryAction.SetDone("fly-set"),
            gym = WorkoutGymModel(choices = listOf(GymChoice("home", "Home"))),
            setDoneHaptics = true,
        )
    }

    /** Shows the screen and then celebrates, and returns once the brief badge is there. */
    fun celebrate() {
        rule.setContent {
            view = LocalView.current
            DenzTheme {
                ProvideRegionalSettings {
                    WorkoutScreen(
                        state,
                        WorkoutCallbacks(
                            onSetDone = { done += it },
                            onCelebrationShown = {
                                ended += it
                                state = state.copy(pbCelebration = null)
                            },
                        ),
                        exerciseTitle = { ExerciseTitle(it) },
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val record = ShownRecord(RecordType.HEAVIEST, RecordValue(weightKg = 82.5, reps = 5), 0)
        state =
            state.copy(
                pbCelebration =
                    PbCelebration(
                        1,
                        "press-set",
                        record,
                        WeightConvention.Known.TOTAL_INCL_BAR,
                        "Barbell Bench press",
                    ),
            )
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.mainClock.advanceTimeByFrame()
            badge().fetchSemanticsNodes().isNotEmpty()
        }
    }

    fun badge() = rule.onAllNodesWithTag(BRIEF_BADGE_TAG)

    fun bounds() = rule.onNodeWithTag(BRIEF_BADGE_TAG).getBoundsInRoot()

    fun haptic() = shadowOf(view).lastHapticFeedbackPerformed()
}

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class WorkoutBriefBadgeScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val screen by lazy { BriefBadgeScreen(rule) }

    @Test
    fun theBadgeHasNothingForATouchOrAScreenReaderToFind() {
        screen.celebrate()

        val config =
            rule
                .onNodeWithTag(BRIEF_BADGE_TAG)
                .fetchSemanticsNode()
                .config
        assertThat(config.getOrNull(SemanticsProperties.Text)).isNull()
        assertThat(config.getOrNull(SemanticsProperties.ContentDescription)).isNull()
        assertThat(config.getOrNull(SemanticsActions.OnClick)).isNull()
        assertThat(config.getOrNull(SemanticsProperties.LiveRegion)).isNull()
    }

    @Test
    fun aTapOnTheBadgeReachesWhatIsBeneathIt() {
        screen.celebrate()
        val badge = screen.bounds()
        val chip = rule.onNodeWithText("Training at: Everything available").getBoundsInRoot()
        val x = (maxOf(badge.left, chip.left) + minOf(badge.right, chip.right)) / 2
        val y = (maxOf(badge.top, chip.top) + minOf(badge.bottom, chip.bottom)) / 2
        assertThat(x in badge.left..badge.right && x in chip.left..chip.right).isEqualTo(true)
        assertThat(y in badge.top..badge.bottom && y in chip.top..chip.bottom).isEqualTo(true)

        rule.onRoot().performTouchInput {
            click(
                androidx.compose.ui.geometry
                    .Offset(x.toPx(), y.toPx()),
            )
        }
        rule.mainClock.autoAdvance = true

        rule.onNodeWithText(string(R.string.workout_gym_title)).assertExists()
    }

    @Test
    fun setDoneWorksWhileTheBadgeIsShown() {
        screen.celebrate()

        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        rule.mainClock.advanceTimeByFrame()

        assertThat(screen.done).containsExactly("fly-set")
        screen.badge().assertCountEquals(1)
    }

    @Test
    fun oneHapticIsGivenAndTheCelebrationEndsOnce() {
        screen.celebrate()
        assertThat(screen.haptic()).isEqualTo(HapticFeedbackConstants.LONG_PRESS)
        rule.runOnUiThread { screen.view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }

        rule.mainClock.advanceTimeBy(3_000)

        assertThat(screen.haptic()).isEqualTo(HapticFeedbackConstants.CLOCK_TICK)
        assertThat(screen.ended).containsExactly(1L)
        screen.badge().assertCountEquals(0)
    }

    @Test
    fun theBadgeNamesTheRecordAndTheExercise() {
        screen.celebrate()

        rule.onAllNodesWithText("New PB · Heaviest", useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithText("Barbell Bench press", useUnmergedTree = true).assertCountEquals(1)
    }
}

/** The scale that "Remove animations" gives; see `AnimationsRemovedTest`. */
private object WithoutAnimations : MotionDurationScale {
    override val scaleFactor = 0f
}

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class WorkoutBriefBadgeWithoutAnimationsTest {
    @get:Rule
    val rule = createComposeRule(effectContext = WithoutAnimations)

    private val screen by lazy { BriefBadgeScreen(rule) }

    private fun badgeWidth() =
        rule
            .onNodeWithText("New PB · Heaviest", useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot.width

    @Test
    fun theBadgeAppearsAtOnceAndStaysAsLongAsWithAnimations() {
        screen.celebrate()
        rule.mainClock.advanceTimeByFrame()
        val atOnce = badgeWidth()

        rule.mainClock.advanceTimeBy(1_800)

        assertThat(badgeWidth()).isEqualTo(atOnce)
        rule.mainClock.advanceTimeBy(400)
        screen.badge().assertCountEquals(0)
    }
}
