package dk.rohden.denz.programs.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.InlineNumberField
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.decimalErrorMessage
import dk.rohden.denz.domain.program.BlockSummary
import dk.rohden.denz.domain.program.DistanceLabel
import dk.rohden.denz.domain.program.SummaryWeight
import dk.rohden.denz.domain.program.WeightSuffix
import dk.rohden.denz.domain.units.WeightUnit

/** A piece of a summary line. One with a [field] is a number that can be edited. */
private data class Part(
    val text: String,
    val field: InlineField? = null,
)

/**
 * The working sets of a block in one line. In a block whose sets are the same, a number is edited where it is; a
 * customised block opens its editor instead.
 */
@Composable
internal fun BlockSummaryLine(
    block: BlockItem,
    inline: InlineEdit?,
    callbacks: BlockCallbacks,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
) {
    val parts = summaryParts(block.summary)
    val name = block.name?.full ?: stringResource(R.string.program_missing_exercise)
    val line = parts.joinToString(" ") { it.text }
    if (block.customised || readOnly) {
        Text(
            text = line,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier =
                modifier
                    .fillMaxWidth()
                    .clickable(onClickLabel = stringResource(R.string.program_open_block), onClick = onOpen)
                    .heightIn(min = 48.dp)
                    .wrapContentHeight(Alignment.CenterVertically),
        )
        return
    }
    FlowRow(
        modifier = modifier.fillMaxWidth().semantics { contentDescription = line },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        parts.forEachIndexed { index, part ->
            key(part.field ?: index) {
                when {
                    part.field == null -> {
                        Text(
                            text = part.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }

                    inline?.field == part.field -> {
                        InlineField(inline, callbacks)
                    }

                    else -> {
                        NumberButton(part.text, part.field, name) { callbacks.onInlineOpen(block.id, part.field) }
                    }
                }
            }
        }
    }
}

/** The same summary as a session row, without edit affordances. */
@Composable
internal fun ReadOnlyBlockSummaryLine(
    summary: BlockSummary,
    modifier: Modifier = Modifier,
) {
    Text(
        text = summaryParts(summary).joinToString(" ") { it.text },
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically),
    )
}

@Composable
private fun NumberButton(
    text: String,
    field: InlineField,
    exercise: String,
    onClick: () -> Unit,
) {
    // The exercise is named, as every block has numbers like these.
    val description = stringResource(R.string.program_number_of, fieldName(field), text, exercise)
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.small,
        modifier =
            Modifier
                .padding(vertical = 2.dp)
                .clickable(onClickLabel = stringResource(R.string.program_edit_number), role = Role.Button) {
                    onClick()
                }.semantics { contentDescription = description },
    ) {
        Box(Modifier.defaultMinSize(48.dp, 48.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}

@Composable
private fun InlineField(
    inline: InlineEdit,
    callbacks: BlockCallbacks,
) {
    val locale = LocalRegionalSettings.current.locale
    val label =
        if (inline.field == InlineField.WEIGHT) {
            stringResource(R.string.program_weight_in, unitName(inline.weightUnit))
        } else {
            fieldName(inline.field)
        }
    InlineNumberField(
        label = label,
        text = inline.text,
        revision = inline.revision,
        error =
            inline.error?.let {
                decimalErrorMessage(it.reason, locale, it.min..it.max, it.fractionDigits)
            },
        keyboardType = if (inline.field == InlineField.WEIGHT) KeyboardType.Decimal else KeyboardType.Number,
        onTextChange = callbacks.onInlineChange,
        onStep = callbacks.onInlineStep,
        onDone = callbacks.onInlineClose,
    )
}

@Composable
private fun fieldName(field: InlineField): String =
    stringResource(
        when (field) {
            InlineField.SETS -> R.string.program_sets
            InlineField.REPS -> R.string.program_reps
            InlineField.WEIGHT -> R.string.program_weight
        },
    )

@Composable
private fun unitName(unit: WeightUnit): String =
    stringResource(if (unit == WeightUnit.KG) R.string.unit_kg else R.string.unit_lb)

@Composable
private fun weightText(weight: SummaryWeight): String {
    val value = stringResource(R.string.program_measure, weight.value, unitName(weight.unit))
    return when (weight.suffix) {
        WeightSuffix.PER_HAND -> stringResource(R.string.program_weight_per_hand, value)
        WeightSuffix.ASSISTANCE -> stringResource(R.string.program_weight_assistance, value)
        null -> value
    }
}

@Composable
private fun summaryParts(summary: BlockSummary): List<Part> {
    val weight = summary.weight?.let { Part(weightText(it), InlineField.WEIGHT) }
    val distance =
        summary.distance?.let {
            val unit =
                when (it.label) {
                    DistanceLabel.METRES -> R.string.unit_m
                    DistanceLabel.KILOMETRES -> R.string.unit_km
                    DistanceLabel.MILES -> R.string.unit_mi
                }
            Part(stringResource(R.string.program_measure, it.value, stringResource(unit)))
        }
    val separator = Part(stringResource(R.string.program_dot))
    val done = doneParts(summary, weight, distance, separator)
    val sets = Part(summary.sets.toString(), InlineField.SETS)
    val setsWord = Part(pluralStringResource(R.plurals.program_set_word, summary.sets))
    val head =
        when {
            done.isEmpty() -> listOf(sets, setsWord)
            summary.differ -> listOf(sets, setsWord, separator) + done
            else -> listOf(sets, Part(stringResource(R.string.program_times_sign))) + done
        }
    val added =
        if (summary.weightFirst || weight == null) {
            emptyList()
        } else {
            listOf(Part(stringResource(R.string.program_at)), weight)
        }
    val warmups =
        if (summary.warmups == 0) {
            emptyList()
        } else {
            listOf(separator, Part(pluralStringResource(R.plurals.program_warmups, summary.warmups, summary.warmups)))
        }
    return head + added + warmups
}

/** What is done in each set: the repetitions, or else what is carried or covered, and in what time. */
@Composable
private fun doneParts(
    summary: BlockSummary,
    weight: Part?,
    distance: Part?,
    separator: Part,
): List<Part> {
    if (!summary.weightFirst) return listOfNotNull(summary.reps?.let { Part(it, InlineField.REPS) })
    val time = summary.time?.let { Part(it) }
    val carried = listOfNotNull(weight, distance).flatMap { listOf(separator, it) }.drop(1)
    val joined = listOfNotNull(Part(stringResource(R.string.program_in)).takeIf { distance != null }, time)
    return carried + if (time == null) emptyList() else joined
}
