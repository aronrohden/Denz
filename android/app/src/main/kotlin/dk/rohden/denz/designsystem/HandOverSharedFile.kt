package dk.rohden.denz.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/** Passes a finished file on once. */
@Composable
fun HandOverSharedFile(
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
