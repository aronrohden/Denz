package dk.rohden.denz.navigation

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowAccessibilityManager

private val shadowAccessibilityManager: ShadowAccessibilityManager
    get() =
        Shadows.shadowOf(
            ApplicationProvider.getApplicationContext<Context>().getSystemService(AccessibilityManager::class.java),
        )

/** TalkBack: touch exploration with spoken feedback. */
fun turnOnTalkBack() {
    shadowAccessibilityManager.setTouchExplorationEnabled(true)
}

/** Switch Access: an enabled service with generic feedback and no touch exploration. */
fun turnOnSwitchAccess() {
    val service = AccessibilityServiceInfo().apply { feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC }
    shadowAccessibilityManager.setEnabledAccessibilityServiceList(listOf(service))
    shadowAccessibilityManager.setEnabled(true)
}
