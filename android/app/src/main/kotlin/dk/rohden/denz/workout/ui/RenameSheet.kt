package dk.rohden.denz.workout.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.TextEditorSheet
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.program.PROGRAM_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.workout.WorkoutRules

private const val MAX_TYPED_LENGTH = 4 * PROGRAM_NAME_MAX_CODE_POINTS

/** Every valid name is stored while it is typed. */
@Composable
internal fun RenameSheet(
    name: String,
    onRename: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    TextEditorSheet(
        title = stringResource(R.string.workout_rename_title),
        label = stringResource(R.string.name_editor_label),
        initialText = name,
        maxTypedLength = MAX_TYPED_LENGTH,
        error = { typed -> (WorkoutRules.validateName(typed) as? NameResult.Invalid)?.let { errorText(it.error) } },
        onTextChange = onRename,
        onDismiss = onDismiss,
    )
}

@Composable
private fun errorText(error: NameError): String =
    when (error) {
        NameError.EMPTY -> {
            stringResource(R.string.program_name_empty)
        }

        NameError.TOO_LONG -> {
            pluralStringResource(
                R.plurals.program_name_too_long,
                PROGRAM_NAME_MAX_CODE_POINTS,
                PROGRAM_NAME_MAX_CODE_POINTS,
            )
        }

        else -> {
            stringResource(R.string.program_name_invalid)
        }
    }
