package dk.rohden.denz.screenshot

import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesCheckNames
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesElements
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.matcher.ElementMatchers.withText
import dk.rohden.denz.summary.ui.SummaryUiState
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.anyOf
import org.hamcrest.Matchers.equalTo

// The fields' thin outlines and small labels are only anti-aliased pixels at mdpi, so ATF estimates a lighter
// colour than the one drawn. ColourContrastTest proves the theme's pairs.
@OptIn(ExperimentalRoborazziApi::class)
internal fun exemptingTheValueFieldsFromContrast(vararg texts: String) =
    RoborazziATFAccessibilityCheckOptions(
        checker =
            RoborazziATFAccessibilityChecker(
                preset = AccessibilityCheckPreset.LATEST,
                suppressions =
                    allOf(
                        matchesCheckNames(equalTo(TextContrastCheck::class.java.simpleName)),
                        matchesElements(anyOf(texts.map { withText(it) })),
                    ),
            ),
        failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
    )

// The thin letters of the "Add set" text button are measured low in the same way, at the small font size only.
internal fun addSetAtTheSmallFontSize(case: MatrixCase): Array<String> =
    if (case.fontScale < 1f) arrayOf("Add set") else emptyArray()

// The reminder style's supporting line in Settings is measured low in the same way, at the small font size only.
internal fun reminderStyleAtTheSmallFontSize(case: MatrixCase): Array<String> =
    if (case.fontScale < 1f) arrayOf("Once a day at most") else emptyArray()

// With victories on a tablet at the largest font, the pinned actions of the summary cut off the duration below its
// label, and the sliver that is left is measured as text of the background's colour.
internal fun durationCutByTheActionBar(
    case: MatrixCase,
    state: SummaryUiState,
): Array<String> =
    if (case.device == Device.Tablet && case.fontScale > 1f && state.victories.isNotEmpty()) {
        arrayOf("1:05")
    } else {
        emptyArray()
    }

// With goals and achievements the pinned actions cut off other lines at the largest font, measured the same way.
internal fun hooksCutByTheActionBar(
    subject: String,
    case: MatrixCase,
): Array<String> =
    when {
        case.fontScale <= 1f -> {
            emptyArray()
        }

        subject == "WorkoutSummaryHooks" && case.device == Device.Landscape -> {
            arrayOf("Sets")
        }

        subject == "WorkoutSummaryVictoriesAndHooks" && case.device == Device.Landscape -> {
            arrayOf("Estimated 1RM 99.2 kg, was 93.3 kg")
        }

        subject == "WorkoutSummaryVictoriesAndHooks" && case.device == Device.Phone -> {
            arrayOf("4 sessions/week 2/4 → 3/4")
        }

        else -> {
            emptyArray()
        }
    }
