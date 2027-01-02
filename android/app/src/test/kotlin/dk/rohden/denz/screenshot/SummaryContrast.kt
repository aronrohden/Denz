package dk.rohden.denz.screenshot

import dk.rohden.denz.summary.ui.SummaryUiState

// What the summary exempts from contrast besides the value fields' exemption.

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
