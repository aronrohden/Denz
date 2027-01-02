package dk.rohden.denz.progress.ui

import android.content.Context
import android.os.Looper
import android.os.StrictMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import dk.rohden.denz.MainActivity
import dk.rohden.denz.R
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.DataStoreModule
import dk.rohden.denz.di.DeviceState
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.testing.LoggedExercise
import dk.rohden.denz.testing.MemoryDataStore
import dk.rohden.denz.testing.WorkoutLog
import dk.rohden.denz.testing.loggedWorkout
import dk.rohden.denz.testing.string
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import javax.inject.Inject

private const val WAIT_MILLIS = 20_000L

/** All exercises as the app wires it, from the phone's Progress view to a resized window, for an archived exercise. */
@HiltAndroidTest
@UninstallModules(DataStoreModule::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, qualifiers = "en-rUS-w411dp-h891dp")
class AllExercisesNavigationTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val rule = createEmptyComposeRule()

    @BindValue
    @DeviceState
    @JvmField
    val deviceState: DataStore<Preferences> = MemoryDataStore()

    @BindValue
    @JvmField
    val devicePreferences: DataStore<Preferences> = MemoryDataStore()

    @Inject
    lateinit var database: DenzDatabase

    @Inject
    lateinit var exercises: ExerciseRepository

    @Inject
    lateinit var queue: LocalUserWriteQueue

    @Inject
    lateinit var clock: Clock

    @Inject
    @ApplicationScope
    lateinit var scope: CoroutineScope

    @Before
    fun inject() {
        hiltRule.inject()
        // StrictMode can be left on by an earlier test of this JVM, and setting up WorkManager writes a file.
        val policy = StrictMode.allowThreadDiskWrites()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            ApplicationProvider.getApplicationContext<Context>(),
            androidx.work.Configuration
                .Builder()
                .setExecutor(SynchronousExecutor())
                .setTaskExecutor(SynchronousExecutor())
                .build(),
        )
        StrictMode.setThreadPolicy(policy)
        exercises.saveMovement("press", "Chest Press", NewExercise())
        exercises.setArchived("press", true)
        val seeded =
            scope.async {
                queue.submit {}
                WorkoutLog(database, queue, clock).store(
                    loggedWorkout("one", clock.instant(), LoggedExercise("press", listOf(SetValues(10, 100.0)))),
                )
            }
        await { seeded.isCompleted }
        runBlocking { seeded.await() }
    }

    @After
    fun stop() = checkNotNull(scope.coroutineContext[Job]).cancel()

    private fun await(condition: () -> Boolean) {
        val until = System.currentTimeMillis() + WAIT_MILLIS
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Nothing happened" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun shown(text: String) =
        rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun awaitShown(text: String) = await { shown(text) }

    private fun awaitGone(text: String) = await { !shown(text) }

    private fun resize(
        scenario: ActivityScenario<MainActivity>,
        qualifiers: String,
    ) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        scenario.recreate()
        rule.waitForIdle()
    }

    @Test
    fun aPickedTrendKeepsItsPlaceWhenTheWindowChanges() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitShown(string(R.string.home_view_progress))
            rule.onNodeWithText(string(R.string.home_view_progress)).performClick()
            awaitShown(string(R.string.progress_all_exercises))
            rule.onNodeWithText(string(R.string.progress_all_exercises)).performScrollTo().performClick()
            awaitGone(string(R.string.home_view_progress))
            awaitShown("Last trained")
            rule.onNode(hasText("Chest Press") and hasText("Last trained", substring = true)).performClick()
            awaitShown("Estimated 1RM")
            rule.onNode(hasSetTextAction()).assertDoesNotExist()

            resize(scenario, "w840dp-h900dp-port")

            awaitShown("Estimated 1RM")
            awaitShown("Last trained")
            rule.onNode(hasText("Estimated 1RM")).assertIsDisplayed()
            rule.onNode(hasText("Chest Press") and hasText("Last trained", substring = true)).assertIsSelected()

            resize(scenario, "w839dp-h900dp-port")

            awaitShown("Estimated 1RM")
            rule.onNode(hasSetTextAction()).assertDoesNotExist()
            rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
            awaitShown("Last trained")
            awaitGone("Estimated 1RM")
            rule.onNode(hasSetTextAction()).assertIsDisplayed()
        }
    }
}
