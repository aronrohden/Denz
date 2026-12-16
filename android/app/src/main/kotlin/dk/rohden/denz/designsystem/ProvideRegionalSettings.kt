package dk.rohden.denz.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

// Design D14 requires the regional settings to reach every formatter through a composition local.
@Suppress("CompositionLocalAllowlist")
val LocalRegionalSettings =
    staticCompositionLocalOf<RegionalSettings> { error("RegionalSettings are provided by ProvideRegionalSettings") }

@Composable
fun ProvideRegionalSettings(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    var resumeCount by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeCount++ }
    val settings = remember(configuration, resumeCount) { RegionalSettings.from(context) }
    CompositionLocalProvider(LocalRegionalSettings provides settings, content = content)
}
