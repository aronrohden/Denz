package dk.rohden.denz.programs.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzBottomSheet
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.TimeOfDaySheet
import dk.rohden.denz.domain.program.PLAN_NAME_MAX_CODE_POINTS

@Composable
internal fun SessionRenameSheet(
    rename: SessionRename,
    callbacks: SessionCallbacks,
) {
    DenzBottomSheet(onDismiss = callbacks.onSheetClose) {
        SessionRenameContent(rename, callbacks)
    }
}

@Composable
internal fun SessionRenameContent(
    rename: SessionRename,
    callbacks: SessionCallbacks,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp),
    ) {
        TypedNameField(
            label = R.string.program_session_name,
            value = rename.name,
            resets = rename.nameResets,
            error = rename.nameError?.let { programNameError(it, PLAN_NAME_MAX_CODE_POINTS) },
            onValueChange = callbacks.onNameChange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            id = rename.sessionId,
        )
    }
}

@Composable
internal fun SessionTimeSheet(
    time: SessionTime,
    callbacks: SessionCallbacks,
) {
    val pattern = LocalRegionalSettings.current.timePattern
    TimeOfDaySheet(
        title = sessionName(time.name, time.number),
        minutes = time.minutes,
        is24Hour = 'H' in pattern || 'k' in pattern,
        onSet = { callbacks.onTimeChange(time.sessionId, it) },
        onClear = { callbacks.onTimeChange(time.sessionId, null) },
        onDismiss = callbacks.onSheetClose,
    )
}
