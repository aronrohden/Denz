package dk.rohden.denz.settings.ui

import dk.rohden.denz.R
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.portable.data.DefaultContentControls
import dk.rohden.denz.portable.data.RestoredDefaults
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The Default content section of [state]: what it shows, and the restore that can still be taken back. */
class DefaultContentRequests internal constructor(
    private val content: DefaultContentControls?,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<SettingsUiState>,
) {
    private var restored: RestoredDefaults? = null
    private var restores = 0L

    // Counts down, so that it never meets the id of the screen's other message.
    private var lastFailureId = 0L

    init {
        scope.launch {
            content?.observeVisibility()?.collect { visibility ->
                state.update {
                    it.copy(showDefaultExercises = visibility.exercises, showDefaultPrograms = visibility.programs)
                }
            }
        }
    }

    fun showExercises(show: Boolean) {
        content?.setShowDefaultExercises(show)
    }

    fun showPrograms(show: Boolean) {
        content?.setShowDefaultPrograms(show)
    }

    fun restore() {
        val controls = content ?: return
        scope.launch {
            val done = controls.restore()
            if (done == null) {
                val failure = MessagePrompt(--lastFailureId, R.string.settings_restore_failed)
                state.update { it.copy(messagePrompt = failure) }
                return@launch
            }
            restored = done
            restores += 1
            val prompt = UndoPrompt(restores, R.string.settings_defaults_restored, "")
            state.update { it.copy(undoPrompt = prompt) }
        }
    }

    fun undoRestore(promptId: Long) {
        val taken = restored?.takeIf { state.value.undoPrompt?.id == promptId } ?: return
        content?.undo(taken)
        restorePromptHandled(promptId)
    }

    fun failureHandled(promptId: Long) =
        state.update { if (it.messagePrompt?.id == promptId) it.copy(messagePrompt = null) else it }

    fun restorePromptHandled(promptId: Long) =
        state.update { if (it.undoPrompt?.id == promptId) it.copy(undoPrompt = null) else it }
}
