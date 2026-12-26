package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.unlessWriteFails
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.portable.data.ExerciseShare
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class ShareState(
    val file: String? = null,
    val failed: MessagePrompt? = null,
)

/** Makes the files to share, for the screen to hand to the share sheet. */
internal class ShareRequests(
    private val sharing: ExerciseShare,
    private val scope: CoroutineScope,
    private val changed: () -> Unit = {},
) {
    private val mutableState = MutableStateFlow(ShareState())
    val state: StateFlow<ShareState> = mutableState.asStateFlow()

    // Counts down, so that it never meets the id of another prompt in the same message slot.
    private var lastId = 0L

    fun share(exerciseId: String) {
        scope.launch {
            val file = unlessWriteFails { sharing.share(exerciseId) }
            mutableState.value =
                if (file != null) {
                    ShareState(file = file)
                } else {
                    ShareState(failed = MessagePrompt(--lastId, R.string.exercise_share_failed))
                }
            changed()
        }
    }

    fun fileHandled() {
        mutableState.update { it.copy(file = null) }
        changed()
    }

    fun failureHandled(promptId: Long) {
        mutableState.update { if (it.failed?.id == promptId) it.copy(failed = null) else it }
        changed()
    }
}

/** Passes a finished file on once. */
@Composable
internal fun HandOverSharedFile(
    file: String?,
    onShare: (String) -> Unit,
    onHandOver: () -> Unit,
) {
    val share by rememberUpdatedState(onShare)
    val handOver by rememberUpdatedState(onHandOver)
    LaunchedEffect(file) {
        if (file != null) {
            share(file)
            handOver()
        }
    }
}
