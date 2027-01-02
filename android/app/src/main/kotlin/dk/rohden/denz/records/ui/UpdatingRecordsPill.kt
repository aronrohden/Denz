package dk.rohden.denz.records.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.data.records.RecomputeStatus
import dk.rohden.denz.designsystem.theme.PillShape
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

private const val SHOW_AFTER_MILLIS = 300L

/** The percentage to show while a recalculation runs long, and null while there is nothing to tell. */
@OptIn(ExperimentalCoroutinesApi::class)
fun Flow<RecomputeStatus>.updatingPercent(): Flow<Int?> {
    val percent = map { (it as? RecomputeStatus.Running)?.let { running -> running.done * 100 / running.total } }
    return map { it is RecomputeStatus.Running }
        .distinctUntilChanged()
        .flatMapLatest { running ->
            if (running) {
                flow<Int?> {
                    delay(SHOW_AFTER_MILLIS)
                    emitAll(percent)
                }
            } else {
                flowOf(null)
            }
        }.onStart { emit(null) }
        .distinctUntilChanged()
}

/** Shown beside records that are being worked out again, which stay on screen. */
@Composable
fun UpdatingRecordsPill(
    percent: Int,
    modifier: Modifier = Modifier,
) {
    // Not a Surface, which would keep touches from what the pill lies over.
    Text(
        text = stringResource(R.string.record_updating, percent),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier =
            modifier
                .background(MaterialTheme.colorScheme.surfaceContainerHighest, PillShape)
                .padding(horizontal = 12.dp, vertical = 4.dp),
    )
}
