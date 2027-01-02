package dk.rohden.denz.screenshot

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.github.takahirom.roborazzi.checkRoboAccessibility
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesCheckNames
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityViewCheckResult
import com.google.android.apps.common.testing.accessibility.framework.checks.DuplicateSpeakableTextCheck
import org.hamcrest.Description
import org.hamcrest.Matcher
import org.hamcrest.Matchers.anyOf
import org.hamcrest.Matchers.equalTo
import org.hamcrest.TypeSafeMatcher
import java.util.Locale

@OptIn(ExperimentalRoborazziApi::class)
fun ComposeTestRule.checkAccessibility(options: RoborazziATFAccessibilityCheckOptions = strictAccessibility()) {
    onRoot().checkAccessibility(options)
}

/** Check one selected Compose subtree when a modal exposes more than one semantics root. */
@OptIn(ExperimentalRoborazziApi::class)
fun SemanticsNodeInteraction.checkAccessibility(
    options: RoborazziATFAccessibilityCheckOptions = strictAccessibility(),
) {
    checkRoboAccessibility(roborazziATFAccessibilityCheckOptions = options)
}

/** The latest ATF checks, failing on warnings. */
@OptIn(ExperimentalRoborazziApi::class)
fun strictAccessibility(): RoborazziATFAccessibilityCheckOptions =
    RoborazziATFAccessibilityCheckOptions(
        checker = RoborazziATFAccessibilityChecker(preset = AccessibilityCheckPreset.LATEST),
        failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
    )

@OptIn(ExperimentalRoborazziApi::class)
fun exemptingTheNameOfADetail(name: String): RoborazziATFAccessibilityCheckOptions =
    RoborazziATFAccessibilityCheckOptions(
        checker =
            RoborazziATFAccessibilityChecker(
                preset = AccessibilityCheckPreset.LATEST,
                suppressions = theNameOfADetail(name),
            ),
        failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
    )

/**
 * Cards of sessions that work the same muscle each have a chip with its name. The chips do the same thing, so the
 * name says what each of them opens.
 */
@OptIn(ExperimentalRoborazziApi::class)
fun exemptingRepeatedChips(names: List<String>): RoborazziATFAccessibilityCheckOptions =
    RoborazziATFAccessibilityCheckOptions(
        checker =
            RoborazziATFAccessibilityChecker(
                preset = AccessibilityCheckPreset.LATEST,
                suppressions = anyOf(names.map(::theNameOfADetail)),
            ),
        failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
    )

/**
 * A list and the detail beside it name the selected item alike: the card picked in a session and the heading of
 * its editor both read the exercise's name. Matches only that report about [name].
 */
fun theNameOfADetail(name: String): Matcher<AccessibilityViewCheckResult> {
    val duplicate = matchesCheckNames(equalTo(DuplicateSpeakableTextCheck::class.java.simpleName))
    return object : TypeSafeMatcher<AccessibilityViewCheckResult>() {
        override fun matchesSafely(result: AccessibilityViewCheckResult) =
            duplicate.matches(result) && name in result.getMessage(Locale.ENGLISH)

        override fun describeTo(description: Description) {
            description.appendText("the name $name of a detail")
        }
    }
}
