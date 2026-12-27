package dk.rohden.denz.programs.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.domain.program.PhaseLength

const val TIMELINE_TAG = "phase_timeline"
const val TIMELINE_PHASE_TAG = "timeline_phase"
const val TIMELINE_BREAK_TAG = "timeline_break"

private val MinSegmentWidth = 48.dp
private val BreakWidth = 24.dp
private val CurrentBorder = 3.dp

// A phase without an end has no length to be sized by, so it takes that of a four-week block.
private const val FOREVER_DAYS = 28
private const val OPEN_END_FADES_FROM = 0.6f

/** The phases in order, each as wide as it is long, with the breaks between them. */
@Composable
internal fun PhaseTimeline(
    phases: List<TimelinePhase>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val descriptions = phases.map { timelineDescription(it) }
    val actions =
        phases.map { phase ->
            val label = stringResource(R.string.program_show_phase, phaseName(phase.name, phase.number))
            CustomAccessibilityAction(label) {
                onSelect(phase.id)
                true
            }
        }
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        val breaks = phases.count { it.gapDays > 0 }
        val spare = (maxWidth - MinSegmentWidth * phases.size - BreakWidth * breaks).coerceAtLeast(0.dp)
        val total = phases.sumOf { it.weight }.coerceAtLeast(1)
        Row(
            Modifier
                .testTag(TIMELINE_TAG)
                .horizontalScroll(rememberScrollState())
                .semantics(mergeDescendants = true) {
                    contentDescription = descriptions.joinToString(". ")
                    customActions = actions
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            phases.forEach { phase ->
                Segment(phase, MinSegmentWidth + spare * (phase.weight.toFloat() / total), onSelect)
                if (phase.gapDays > 0) Break()
            }
        }
    }
}

private val TimelinePhase.weight: Int
    get() = if (length == PhaseLength.Forever) FOREVER_DAYS else days

@Composable
private fun timelineDescription(phase: TimelinePhase): String {
    val described =
        stringResource(
            if (phase.current) R.string.program_timeline_current else R.string.program_timeline_phase,
            phaseName(phase.name, phase.number),
            lengthSummary(phase.length, phase.days),
        )
    if (phase.gapDays <= 0) return described
    val gap = pluralStringResource(R.plurals.program_break_days, phase.gapDays, phase.gapDays)
    return "$described. $gap"
}

@Composable
private fun Segment(
    phase: TimelinePhase,
    width: Dp,
    onSelect: (String) -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    val fill = if (phase.current) colours.primary else colours.primaryContainer
    val forever = phase.length == PhaseLength.Forever
    val brush =
        if (forever) {
            Brush.horizontalGradient(OPEN_END_FADES_FROM to fill, 1f to fill.copy(alpha = 0f))
        } else {
            SolidColor(fill)
        }
    // An open end has no rounding.
    val shape =
        if (forever) {
            MaterialTheme.shapes.small.copy(topEnd = ZeroCornerSize, bottomEnd = ZeroCornerSize)
        } else {
            MaterialTheme.shapes.small
        }
    val name = phaseName(phase.name, phase.number)
    Box(
        Modifier
            .clearAndSetSemantics { testTag = TIMELINE_PHASE_TAG }
            .width(width)
            .heightIn(min = 48.dp)
            .background(brush, shape)
            .then(if (phase.current) Modifier.border(CurrentBorder, colours.onSurface, shape) else Modifier)
            .clickable { onSelect(phase.id) }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = if (forever) stringResource(R.string.program_timeline_open_ended, name) else name,
            style = MaterialTheme.typography.labelLarge,
            color = if (phase.current) colours.onPrimary else colours.onPrimaryContainer,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Break() {
    Box(Modifier.width(BreakWidth).testTag(TIMELINE_BREAK_TAG), contentAlignment = Alignment.Center) {
        HorizontalDivider(
            Modifier.padding(horizontal = 4.dp),
            thickness = 2.dp,
            color = MaterialTheme.colorScheme.outline,
        )
    }
}
