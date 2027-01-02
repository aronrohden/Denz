package dk.rohden.denz.progress.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.distanceText
import dk.rohden.denz.designsystem.weightText
import dk.rohden.denz.domain.comparison.Comparison
import dk.rohden.denz.domain.format.formatNumber
import dk.rohden.denz.domain.progress.FunPeriod
import dk.rohden.denz.domain.progress.MilestoneKind
import dk.rohden.denz.domain.progress.MilestoneProgress
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.records.ui.comparisonText
import java.math.BigDecimal

private const val KILOGRAMS_PER_TONNE = 1_000.0
private const val POUND_DIGITS = 0
private const val KILOGRAM_DIGITS = 2
private const val TOTAL_DIGITS = 1

@Composable
internal fun FunSection(
    totals: FunModel,
    onDismiss: (MilestoneCardModel) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(R.string.progress_fun),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        totals.celebrations.forEach { card ->
            key(card.kind, card.index) { MilestoneCard(card, totals.units, onDismiss = { onDismiss(card) }) }
        }
        totals.periods.forEach { PeriodBlock(it, totals) }
        totals.milestones.forEach { MilestoneBlock(it, totals.units) }
    }
}

@Composable
private fun PeriodBlock(
    total: FunPeriodModel,
    totals: FunModel,
) {
    val period =
        when (total.period) {
            FunPeriod.WEEK -> R.string.progress_fun_week
            FunPeriod.MONTH -> R.string.progress_fun_month
            FunPeriod.ALL -> R.string.progress_fun_all_time
        }
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(period), style = MaterialTheme.typography.titleMedium)
        val digits = if (totals.units.weightUnit == WeightUnit.LB) POUND_DIGITS else KILOGRAM_DIGITS
        Amount(weightText(total.volume.kilograms, totals.units.weightUnit, digits), total.volumeComparison)
        val uncounted = total.volume.bodyweightReps
        if (uncounted > 0) {
            Text(
                pluralStringResource(R.plurals.progress_fun_uncounted, uncounted, uncounted),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (totals.showsDistance) {
            Amount(
                distanceText(total.distanceM, totals.units.distanceUnit, TOTAL_DIGITS),
                total.distanceComparison,
            )
        }
    }
}

@Composable
private fun Amount(
    amount: String,
    comparison: Comparison?,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(amount, style = MaterialTheme.typography.headlineSmall)
        comparison?.let { Text(comparisonText(it), style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
private fun MilestoneBlock(
    milestone: MilestoneProgress,
    units: UnitDefaults,
) {
    val title =
        when (milestone.kind) {
            MilestoneKind.VOLUME -> R.string.progress_milestones_volume
            MilestoneKind.DISTANCE -> R.string.progress_milestones_distance
        }
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        milestone.last?.let {
            Text(
                stringResource(R.string.progress_milestone_last, milestoneText(milestone.kind, it, units)),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        Text(
            stringResource(
                R.string.progress_milestone_next,
                milestoneText(milestone.kind, milestone.next, units),
                milestoneText(milestone.kind, milestone.remaining, units),
            ),
            style = MaterialTheme.typography.bodyLarge,
        )
        LinearProgressIndicator(
            progress = { (milestone.total / milestone.next).toFloat() },
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
    }
}

/** A milestone or what is left to it: heavy weights in tonnes where the unit is kilograms. */
@Composable
internal fun milestoneText(
    kind: MilestoneKind,
    amount: Double,
    units: UnitDefaults,
): String =
    when {
        kind == MilestoneKind.DISTANCE -> {
            distanceText(amount, units.distanceUnit, TOTAL_DIGITS)
        }

        units.weightUnit == WeightUnit.KG && amount >= KILOGRAMS_PER_TONNE -> {
            stringResource(
                R.string.program_measure,
                formatNumber(
                    BigDecimal.valueOf(amount / KILOGRAMS_PER_TONNE),
                    LocalRegionalSettings.current.locale,
                    TOTAL_DIGITS,
                ),
                stringResource(R.string.unit_tonne),
            )
        }

        else -> {
            weightText(amount, units.weightUnit, POUND_DIGITS)
        }
    }
