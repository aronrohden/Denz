package dk.rohden.denz.workout.ui

import android.view.HapticFeedbackConstants
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.testing.string
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.robolectric.Shadows.shadowOf

private const val TIMEOUT_MILLIS = 5_000L

/** How the device behaves during a workout. */
internal class WorkoutDeviceBehaviourTest : WorkoutFlowBase() {
    private fun startOneExercise() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        startQuickWithSets(2)
    }

    private fun enterValuesAndComplete() {
        rule.onNodeWithText("Reps").performTextReplacement("8")
        rule.onNodeWithText("Weight (lb)").performTextReplacement("100")
        rule.waitUntil(TIMEOUT_MILLIS) { isEnabled(string(R.string.workout_set_done)) }
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { statuses().first() == SetStatus.Known.COMPLETED }
    }

    private fun haptic() = shadowOf(view).lastHapticFeedbackPerformed()

    @Test
    fun theScreenStaysOnWhileTheWorkoutScreenShows() {
        startOneExercise()
        rule.waitUntil(TIMEOUT_MILLIS) { view.keepScreenOn }

        rule.onNodeWithContentDescription(string(R.string.workout_minimise)).performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { !view.keepScreenOn }
    }

    @Test
    fun theScreenMaySleepWhenThatSettingIsOff() {
        runBlocking { workouts.device.setKeepScreenOnDuringWorkouts(false) }

        startOneExercise()
        rule.waitForIdle()

        assertThat(view.keepScreenOn).isFalse()
    }

    @Test
    fun settingASetDoneVibrates() {
        startOneExercise()
        assertThat(haptic()).isNotEqualTo(HapticFeedbackConstants.CONFIRM)

        enterValuesAndComplete()

        assertThat(haptic()).isEqualTo(HapticFeedbackConstants.CONFIRM)
    }

    @Test
    fun settingASetDoneIsStillWhenHapticsAreOff() {
        runBlocking { workouts.device.setSetDoneHaptics(false) }
        startOneExercise()

        enterValuesAndComplete()

        assertThat(haptic()).isNotEqualTo(HapticFeedbackConstants.CONFIRM)
    }
}
