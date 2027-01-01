package dk.rohden.denz.logdetail.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.domain.workout.NoteTarget
import dk.rohden.denz.domain.workout.SetField
import java.util.Locale

/** What the log can be edited with. */
@Immutable
data class LogCallbacks(
    val onType: (String, SetField, String, Locale) -> Unit = { _, _, _, _ -> },
    val onToggleCompleted: (String) -> Unit = {},
    val onAddSet: (String) -> Unit = {},
    val onRemoveSet: (String, String) -> Unit = { _, _ -> },
    val onNote: (NoteTarget, String) -> Unit = { _, _ -> },
    val onDiscard: () -> Unit = {},
    val onSaveAsSession: () -> Unit = {},
    val onOpenProgram: (String) -> Unit = {},
    val onOpenSummary: () -> Unit = {},
    val onContinueHere: () -> Unit = {},
    val onDismissReview: () -> Unit = {},
    val onUndo: (Long) -> Unit = {},
    val onUndoPromptDismiss: (Long) -> Unit = {},
    val onMessageDismiss: (Long) -> Unit = {},
)
