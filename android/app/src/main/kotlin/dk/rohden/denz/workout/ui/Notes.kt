package dk.rohden.denz.workout.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.TextEditorSheet
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.program.NOTES_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.validateNotes
import dk.rohden.denz.domain.workout.WorkoutRules
import java.io.Serializable

// A long note shows only its start, so that with large text the current set stays in view below the notes.
private const val CARD_NOTE_LINES = 1
internal const val SET_NOTE_LINES = 2

enum class NoteKind { WORKOUT, EXERCISE, SET, MACHINE }

/** The note being edited. [id] is that of the set, or of the exercise entry, and empty for the workout. */
data class EditedNote(
    val kind: NoteKind,
    val id: String = "",
) : Serializable {
    private companion object {
        const val serialVersionUID = 1L
    }
}

/** The plan's note, the machine settings and the note of an exercise, those of them that there are. */
internal fun LazyListScope.notes(
    exercise: WorkoutExerciseModel,
    onOpenNote: (EditedNote) -> Unit,
) {
    val plan = exercise.planNote
    val machine = exercise.machineNote?.takeIf { it.isNotEmpty() }
    val own = exercise.note
    if (plan == null && machine == null && own == null) return
    item(key = "notes-${exercise.id}") {
        Column(Modifier.fillMaxWidth()) {
            plan?.let { PlanNote(it) }
            machine?.let {
                Note(stringResource(R.string.workout_machine_note), it) {
                    onOpenNote(EditedNote(NoteKind.MACHINE, exercise.id))
                }
            }
            own?.let {
                Note(stringResource(R.string.workout_exercise_note), it) {
                    onOpenNote(EditedNote(NoteKind.EXERCISE, exercise.id))
                }
            }
        }
    }
}

/** Read-only; a tap shows all of it. */
@Composable
private fun PlanNote(text: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Note(
        heading = stringResource(R.string.workout_plan_note),
        text = text,
        lines = if (expanded) Int.MAX_VALUE else CARD_NOTE_LINES,
        onClickLabel = stringResource(if (expanded) R.string.workout_show_less else R.string.workout_show_all),
    ) { expanded = !expanded }
}

@Composable
private fun Note(
    heading: String,
    text: String,
    lines: Int = CARD_NOTE_LINES,
    onClickLabel: String = stringResource(R.string.workout_edit_note),
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = onClickLabel, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 24.dp, vertical = 4.dp),
    ) {
        Text(heading, style = MaterialTheme.typography.labelMedium)
        Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = lines, overflow = TextOverflow.Ellipsis)
    }
}

/** The editor of [note]; every valid text is stored while it is typed. */
@Composable
internal fun NoteSheet(
    note: EditedNote,
    state: WorkoutUiState,
    onNote: (EditedNote, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val exercise = state.exercises.firstOrNull { it.id == note.id }
    // Null when what the note belongs to is not there.
    val text =
        when (note.kind) {
            NoteKind.WORKOUT -> {
                state.note.orEmpty()
            }

            NoteKind.EXERCISE -> {
                exercise?.let { it.note.orEmpty() }
            }

            NoteKind.SET -> {
                state.exercises
                    .flatMap { it.sets }
                    .firstOrNull { it.id == note.id }
                    ?.let { it.note.orEmpty() }
            }

            NoteKind.MACHINE -> {
                exercise?.machineNote
            }
        } ?: return
    val title =
        when (note.kind) {
            NoteKind.WORKOUT -> stringResource(R.string.workout_note)
            NoteKind.EXERCISE -> stringResource(R.string.workout_exercise_note)
            NoteKind.SET -> stringResource(R.string.workout_set_note)
            NoteKind.MACHINE -> stringResource(R.string.workout_machine_note_at, state.gym.name.orEmpty())
        }
    val max = if (note.kind == NoteKind.MACHINE) WorkoutRules.MACHINE_NOTE_MAX_CODE_POINTS else NOTES_MAX_CODE_POINTS
    TextEditorSheet(
        title = title,
        label = stringResource(R.string.program_notes),
        initialText = text,
        maxTypedLength = 4 * max,
        error = { noteError(it, max) },
        onTextChange = { onNote(note, it) },
        onDismiss = onDismiss,
        multiline = true,
    )
}

@Composable
private fun noteError(
    typed: String,
    max: Int,
): String? =
    when {
        (validateNotes(typed) as? NameResult.Invalid)?.error == NameError.INVALID_CHARACTERS -> {
            stringResource(R.string.program_notes_invalid)
        }

        typed.codePointCount(0, typed.length) > max -> {
            pluralStringResource(R.plurals.program_notes_too_long, max, max)
        }

        else -> {
            null
        }
    }
