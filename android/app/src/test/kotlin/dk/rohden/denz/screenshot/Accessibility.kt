package dk.rohden.denz.screenshot

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.github.takahirom.roborazzi.checkRoboAccessibility
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset

@OptIn(ExperimentalRoborazziApi::class)
fun ComposeTestRule.checkAccessibility(options: RoborazziATFAccessibilityCheckOptions = strictAccessibility()) {
    onRoot().checkRoboAccessibility(roborazziATFAccessibilityCheckOptions = options)
}

/** The latest ATF checks, failing on warnings. */
@OptIn(ExperimentalRoborazziApi::class)
fun strictAccessibility(): RoborazziATFAccessibilityCheckOptions =
    RoborazziATFAccessibilityCheckOptions(
        checker = RoborazziATFAccessibilityChecker(preset = AccessibilityCheckPreset.LATEST),
        failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
    )
