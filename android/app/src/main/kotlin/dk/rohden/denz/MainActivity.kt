package dk.rohden.denz

import android.os.Bundle
import android.window.SplashScreenView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        splashScreen.setOnExitAnimationListener(::removeSplashWhenThemeIsReady)
        enableEdgeToEdge()
        setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    DenzApp(homeViewModelProvider = { hiltViewModel() })
                }
            }
        }
    }

    private fun removeSplashWhenThemeIsReady(splashView: SplashScreenView) {
        val systemUiMode =
            android.content.res.Resources
                .getSystem()
                .configuration.uiMode
        if (themeApplier.isReadyForConfiguration(resources.configuration.uiMode, systemUiMode)) {
            splashView.remove()
        } else {
            window.decorView.postOnAnimation {
                removeSplashWhenThemeIsReady(splashView)
            }
        }
    }
}
