package dk.rohden.denz

import android.content.Intent
import android.content.res.Configuration.UI_MODE_NIGHT_MASK
import android.os.Bundle
import android.window.SplashScreenView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import dk.rohden.denz.data.device.ThemeApplier
import dk.rohden.denz.data.user.LocalDataWiper
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.designsystem.AppMessage
import dk.rohden.denz.designsystem.LocalAppMessage
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.DenzApp
import dk.rohden.denz.navigation.NotificationRouteParser
import dk.rohden.denz.navigation.ProvideWorkoutUndo
import dk.rohden.denz.navigation.RouteRequest
import dk.rohden.denz.portable.ui.importRequest
import dk.rohden.denz.sync.data.FirstFrame
import dk.rohden.denz.sync.data.SyncStatusRepository
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var themeApplier: ThemeApplier

    @Inject
    lateinit var localDataWiper: LocalDataWiper

    @Inject
    lateinit var syncStatus: SyncStatusRepository

    @Inject
    lateinit var firstFrame: FirstFrame

    @Inject
    lateinit var activeWorkout: ActiveWorkoutStore

    @Inject
    lateinit var closedWorkouts: ClosedWorkouts

    private var drawnNightMode: Int? = null

    // What a tapped notification asks for, until it is shown.
    private var requestedRoute by mutableStateOf<Any?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        splashScreen.setOnExitAnimationListener(::removeSplashWhenThemeIsReady)
        enableEdgeToEdge()
        val importRequest = importRequest(intent, savedInstanceState)
        // A recreated screen has opened it already.
        if (savedInstanceState == null) requestedRoute = NotificationRouteParser.parse(intent)
        firstFrame.reportAfterFirstDrawOf(window.decorView)
        setContent {
            // The stored active workout is read in the background, right after the first frame.
            LaunchedEffect(Unit) {
                firstFrame.await()
                activeWorkout.ensureLoaded()
            }
            DenzTheme {
                ProvideRegionalSettings {
                    val nightMode = LocalConfiguration.current.uiMode and UI_MODE_NIGHT_MASK
                    Box(
                        modifier =
                            Modifier.drawWithContent {
                                drawContent()
                                drawnNightMode = nightMode
                            },
                        propagateMinConstraints = true,
                    ) {
                        CompositionLocalProvider(
                            LocalAppMessage provides (delayedRemovalMessage() ?: workoutWriteFailedMessage()),
                        ) {
                            val syncNeedsAttention by syncStatus.attention.collectAsStateWithLifecycle()
                            ProvideWorkoutUndo(closedWorkouts) {
                                DenzApp(
                                    syncNeedsAttention = syncNeedsAttention,
                                    homeViewModelProvider = { hiltViewModel() },
                                    workoutEntryViewModelProvider = { hiltViewModel() },
                                    miniBarViewModelProvider = { hiltViewModel() },
                                    importRequest = importRequest,
                                    routeRequest = requestedRoute?.let { RouteRequest(it) { requestedRoute = null } },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        NotificationRouteParser.parse(intent)?.let { requestedRoute = it }
    }

    @Composable
    private fun delayedRemovalMessage(): AppMessage? {
        val delayed by localDataWiper.removalDelayed.collectAsStateWithLifecycle()
        return remember(delayed) {
            AppMessage(R.string.removal_delayed_message, localDataWiper::removalDelayShown).takeIf { delayed }
        }
    }

    @Composable
    private fun workoutWriteFailedMessage(): AppMessage? {
        val failed by activeWorkout.writeFailed.collectAsStateWithLifecycle()
        return remember(failed) {
            AppMessage(R.string.workout_write_failed, activeWorkout::writeFailureShown).takeIf { failed }
        }
    }

    private fun removeSplashWhenThemeIsReady(splashView: SplashScreenView) {
        val systemUiMode =
            android.content.res.Resources
                .getSystem()
                .configuration.uiMode
        val applicationUiMode = resources.configuration.uiMode
        // The configuration can change before Compose replaces the previously themed content.
        if (
            drawnNightMode == (applicationUiMode and UI_MODE_NIGHT_MASK) &&
            themeApplier.isReadyForConfiguration(applicationUiMode, systemUiMode)
        ) {
            splashView.remove()
        } else {
            window.decorView.postOnAnimation {
                removeSplashWhenThemeIsReady(splashView)
            }
        }
    }
}
