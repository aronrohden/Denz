package dk.rohden.denz.programs.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.program.PROGRAM_NAME_MAX_CODE_POINTS

/** More than any valid name needs, so that a huge paste is not kept. */
internal const val MAX_RETAINED_PROGRAM_NAME_LENGTH = 4 * PROGRAM_NAME_MAX_CODE_POINTS

@Composable
internal fun programNameError(
    error: NameError,
    maxCodePoints: Int = PROGRAM_NAME_MAX_CODE_POINTS,
): String =
    when (error) {
        NameError.EMPTY -> {
            stringResource(R.string.program_name_empty)
        }

        NameError.TOO_LONG -> {
            pluralStringResource(
                R.plurals.program_name_too_long,
                maxCodePoints,
                maxCodePoints,
            )
        }

        else -> {
            stringResource(R.string.program_name_invalid)
        }
    }
