package dk.rohden.denz.workout.ui

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.string
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf

private const val TIMEOUT_MILLIS = 5_000L

/** When Denz asks for the notification permission on its own. */
internal class WorkoutNotificationPermissionFlowTest : WorkoutFlowBase() {
    @Before
    fun mayNotPost() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
    }

    private val activity get() = view.context as Activity

    private fun request() = shadowOf(activity).lastRequestedPermission

    private fun awaitRequest() =
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.waitForIdle()
            request() != null
        }

    /** A workout whose sets have values, so that SET DONE logs. */
    private fun startWithSets() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        showPlan()
        rule.navigationItem(R.string.home_title).performClick()
        awaitText(string(R.string.workout_start_empty))
        rule.onNodeWithText(string(R.string.workout_start_empty)).performScrollTo().performClick()
        awaitText(string(R.string.workout_no_exercises))
        rule.runOnIdle { workouts.store.apply(AddExercise(restEntry("press", 90.0, 90.0))) }
        awaitExercise("Barbell Bench press")
    }

    @Test
    fun aFirstLaunchShowsNoPermissionDialog() {
        showPlan()
        rule.waitForIdle()

        assertThat(request()).isNull()
    }

    @Test
    fun theFirstWorkoutStartAsksOnceOverTheWorkoutWhichRunsWhateverTheAnswer() {
        startWithSets()
        awaitRequest()

        val asked = request()
        assertThat(asked.requestedPermissions.toList()).containsExactly(Manifest.permission.POST_NOTIFICATIONS)
        rule.runOnIdle {
            activity.onRequestPermissionsResult(
                asked.requestCode,
                asked.requestedPermissions,
                intArrayOf(PackageManager.PERMISSION_DENIED),
            )
        }
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        rule.waitForIdle()

        assertThat(request() === asked).isTrue()
        assertThat(statuses().first()).isEqualTo(SetStatus.Known.COMPLETED)
        assertThat(runBlocking { workouts.notificationPermission.observeRequested().first() }).isTrue()
    }

    @Test
    fun anotherWorkoutStartAfterTheRequestShowsNoDialog() {
        runBlocking { workouts.notificationPermission.markRequested() }

        startFromHome()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()

        assertThat(request()).isNull()
    }
}
