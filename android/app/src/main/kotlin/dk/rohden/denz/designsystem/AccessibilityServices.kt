package dk.rohden.denz.designsystem

import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

private const val SPOKEN_OR_SWITCH_FEEDBACK =
    AccessibilityServiceInfo.FEEDBACK_SPOKEN or AccessibilityServiceInfo.FEEDBACK_GENERIC

@Composable
internal fun rememberSpokenOrSwitchServiceOn(): State<Boolean> {
    val manager = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    val serviceOn = remember(manager) { mutableStateOf(manager.hasSpokenOrSwitchService()) }
    DisposableEffect(manager) {
        val refresh = { serviceOn.value = manager.hasSpokenOrSwitchService() }
        val stateListener = AccessibilityManager.AccessibilityStateChangeListener { refresh() }
        val touchListener = AccessibilityManager.TouchExplorationStateChangeListener { refresh() }
        val servicesListener = AccessibilityManager.AccessibilityServicesStateChangeListener { refresh() }
        manager.addAccessibilityStateChangeListener(stateListener)
        manager.addTouchExplorationStateChangeListener(touchListener)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            manager.addAccessibilityServicesStateChangeListener(servicesListener)
        }
        onDispose {
            manager.removeAccessibilityStateChangeListener(stateListener)
            manager.removeTouchExplorationStateChangeListener(touchListener)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                manager.removeAccessibilityServicesStateChangeListener(servicesListener)
            }
        }
    }
    return serviceOn
}

private fun AccessibilityManager.hasSpokenOrSwitchService(): Boolean =
    isTouchExplorationEnabled ||
        getEnabledAccessibilityServiceList(SPOKEN_OR_SWITCH_FEEDBACK).isNotEmpty()
