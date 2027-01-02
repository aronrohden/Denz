package dk.rohden.denz.home.ui

import android.content.Context
import android.net.ConnectivityManager
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import assertk.assertFailure
import assertk.assertions.messageContains
import dk.rohden.denz.R
import dk.rohden.denz.data.workout.PendingReview
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.screenshot.Device
import dk.rohden.denz.screenshot.MatrixCase
import dk.rohden.denz.screenshot.MatrixHost
import dk.rohden.denz.screenshot.captureMatrixScreenshot
import dk.rohden.denz.screenshot.checkAccessibility
import dk.rohden.denz.testing.NoWelcomeActions
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.Shadows.shadowOf
import java.time.Instant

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
        rule.setContent { MatrixHost { Home(HomeUiState(workoutLive = false)) } }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Home", case)
    }

    @Test
    fun anUnlabelledIconRegressionOnHomeFailsVerification() {
        rule.setContent {
            MatrixHost {
                Box {
                    Home(HomeUiState(workoutLive = false))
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
        rule.setContent {
            MatrixHost { Home(HomeUiState(selectedView = HomeView.PROGRESS, workoutLive = false)) }
        }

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
                Home(
                    HomeUiState(
                        workoutLive = true,
                        activeWorkout = workout,
                        reviewNotes = listOf(PendingReview("review", "Pull", 2)),
                    ),
                )
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("HomeActiveWorkout", case)
    }

    @Composable
    private fun WelcomeHomeScreen() =
        Home(HomeUiState(workoutLive = false, welcome = WelcomeUiState(cardVisible = true)))

    @Composable
    private fun Home(uiState: HomeUiState) =
        HomeScreen(
            uiState = uiState,
            expanded = case.device == Device.Tablet,
            onSelectView = {},
            onStartEmpty = {},
            welcomeActions = NoWelcomeActions,
            workoutActions =
                HomeWorkoutActions(
                    onOpenWorkout = {},
                    onReview = {},
                    onDismissReview = {},
                    elapsedMillis = { 1_920_000 },
                    restMillisLeft = { 58_000 },
                ),
        )

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
