package dk.rohden.denz.workout.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DetailPopup
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.SetStatusIcon
import dk.rohden.denz.designsystem.SetValueField
import dk.rohden.denz.designsystem.setValuesText
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.records.ui.PbBadge
import dk.rohden.denz.records.ui.RecordsDetailContent
import dk.rohden.denz.records.ui.UpdatingRecordsPill
import dk.rohden.denz.records.ui.recordText
import java.util.Locale

private const val MAX_TOOLTIP_RECORDS = 3

/** What the value fields of a set do. */
@Immutable
internal data class ValueInput(
    val onType: (String, SetField, String, Locale) -> Unit,
    val onStep: (String, SetField, Boolean) -> Unit,
)

/** What can be done with a set besides its values. */
@Immutable
internal data class SetActions(
    val onSkip: (String) -> Unit,
    val onReopen: (String) -> Unit,
    val onNote: (String) -> Unit,
    val onRemove: (String) -> Unit,
)

/**
 * One set with its status and values. The current set has value fields; a completed one opens them on a tap while
 * [onToggle] is given. A long press offers to skip or remove a pending one and to note something on any, and a skipped
 * one is reopened. A screen reader reads the set as one, with what it is compared with.
 */
@Composable
internal fun SetRow(
    set: WorkoutSetModel,
    assisted: Boolean,
    units: UnitDefaults,
    editing: Boolean,
    onToggle: () -> Unit,
    input: ValueInput,
    actions: SetActions,
    modifier: Modifier = Modifier,
    fieldsModifier: Modifier = Modifier,
    /** Whether the set's new record is being celebrated. */
    celebrating: Boolean = false,
    /** The percentage of a records recalculation to show on the PB line. */
    updatingRecords: Int? = null,
) {
    val editable = set.status == SetProgress.COMPLETED && set.fields.isNotEmpty()
    val current = set.status == SetProgress.CURRENT
    val label =
        set.number?.let { stringResource(R.string.workout_set_number, it) } ?: stringResource(R.string.workout_warmup)
    var details by rememberSaveable { mutableStateOf(false) }
    val menu = setActions(set, actions)
    val readAsOne = Modifier.setSemantics(set, onDetails = { details = true }, menu)
    val references: @Composable (Modifier) -> Unit = { placed ->
        set.references?.let {
            ReferenceLine(
                label,
                it,
                assisted,
                units,
                details,
                { open -> details = open },
                placed,
                celebrating,
                updatingRecords,
            )
        }
    }
    // The fields of the current set come before the comparison, so that large text never pushes them down.
    Column(modifier.fillMaxWidth().then(if (current) readAsOne else Modifier)) {
        SetMenu(menu, onClick = onToggle.takeIf { editable }) { press ->
            SetSummary(
                set = set,
                label = label,
                assisted = assisted,
                units = units,
                modifier = press.then(if (current) Modifier else readAsOne),
            ) { if (!current) references(Modifier) }
        }
        ReopenButton(set.canReopen) { actions.onReopen(set.id) }
        val showsFields = current || (editable && editing)
        if (set.fields.isNotEmpty() && showsFields) ValueFields(set, assisted, units, input, fieldsModifier)
        if (current) references(Modifier.padding(start = 60.dp, end = 24.dp))
    }
}

/** The status, number and values of a set, with [comparison] below them. */
@Composable
private fun SetSummary(
    set: WorkoutSetModel,
    label: String,
    assisted: Boolean,
    units: UnitDefaults,
    modifier: Modifier = Modifier,
    comparison: @Composable () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(modifier)
                .heightIn(min = 48.dp)
                .padding(horizontal = 24.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SetStatusIcon(set.status, Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            val values = setValuesText(set.values, units, assisted)
            if (values.isNotEmpty()) Text(values, style = MaterialTheme.typography.bodyLarge)
            set.note?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = SET_NOTE_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            comparison()
        }
    }
}

/** One field per line, or side by side on a low and wide window, where lines would not all fit. */
@Composable
private fun ValueFields(
    set: WorkoutSetModel,
    assisted: Boolean,
    units: UnitDefaults,
    input: ValueInput,
    modifier: Modifier = Modifier,
) {
    val window = currentWindowAdaptiveInfoV2().windowSizeClass
    val sideBySide =
        !window.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND) &&
            window.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val field: @Composable (SetField, Modifier) -> Unit = { field, placed ->
        SetValueField(
            setId = set.id,
            field = field,
            values = set.values,
            draft = set.drafts[field],
            assisted = assisted,
            units = units,
            onType = { text, locale -> input.onType(set.id, field, text, locale) },
            modifier = placed,
            steps = set.steps[field],
            onStep = { up -> input.onStep(set.id, field, up) },
        )
    }
    val placed = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
    if (sideBySide) {
        Row(placed, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            set.fields.forEach { field(it, Modifier.weight(1f)) }
        }
    } else {
        Column(placed, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            set.fields.forEach { field(it, Modifier) }
        }
    }
}

/** The target, last result and PB of a set, with what each means on a tap. */
@Composable
private fun ReferenceLine(
    title: String,
    references: SetReferences,
    assisted: Boolean,
    units: UnitDefaults,
    detailsVisible: Boolean,
    onShowDetails: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    celebrating: Boolean = false,
    updatingRecords: Int? = null,
) {
    val entries =
        listOfNotNull(
            references.target?.let {
                Triple(R.string.workout_reference_target, R.string.workout_reference_target_detail, it)
            },
            references.last?.let {
                Triple(R.string.workout_reference_last, R.string.workout_reference_last_detail, it)
            },
        ).map { (short, long, values) ->
            val text = setValuesText(values, units, assisted)
            stringResource(short, text) to stringResource(long, text)
        }
    val records = references.pb
    val pb =
        records?.main?.let {
            stringResource(R.string.workout_reference_pb, recordText(it, records.convention, units))
        }
    val beaten = references.beaten
    val recordDetails: (@Composable () -> Unit)? =
        records?.let { { RecordsDetailContent(it, units, beaten = beaten) } }
    val show by rememberUpdatedState(onShowDetails)
    DetailPopup(
        detail = PillDetail(title, entries.joinToString("\n") { it.second }),
        visible = detailsVisible,
        onDismiss = { onShowDetails(false) },
        modifier = modifier,
        forceSheet = records != null && records.all.size + beaten.size > MAX_TOOLTIP_RECORDS,
        details = recordDetails,
    ) {
        // A tap without its own semantics keeps the line part of the set for a screen reader.
        FlowRow(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .pointerInput(Unit) { detectTapGestures { show(true) } },
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            val named = beaten.firstOrNull()
            if (records != null && named != null) PbBadge(named.type, records.convention, celebrating)
            (entries.map { it.first } + listOfNotNull(pb)).forEach { short ->
                Text(
                    text = short,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
            updatingRecords?.let { UpdatingRecordsPill(it, Modifier.align(Alignment.CenterVertically)) }
        }
    }
}
