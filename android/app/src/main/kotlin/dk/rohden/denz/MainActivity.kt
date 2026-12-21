package dk.rohden.denz

import android.content.res.Configuration.UI_MODE_NIGHT_MASK
import android.os.Bundle
import android.window.SplashScreenView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import dagger.hilt.android.AndroidEntryPoint
import dk.rohden.denz.data.device.ThemeApplier
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.DenzApp
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var themeApplier: ThemeApplier

    private var drawnNightMode: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        splashScreen.setOnExitAnimationListener(::removeSplashWhenThemeIsReady)
        enableEdgeToEdge()
        setContent {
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
                        DenzApp(homeViewModelProvider = { hiltViewModel() })
                    }
                }
            }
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
