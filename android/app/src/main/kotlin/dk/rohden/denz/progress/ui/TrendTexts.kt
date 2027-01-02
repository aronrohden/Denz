package dk.rohden.denz.progress.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.domain.progress.TrendMetric
import dk.rohden.denz.domain.progress.TrendRange
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
internal fun regionalDate(date: LocalDate): String {
    val regional = LocalRegionalSettings.current
    return DateTimeFormatter.ofPattern(regional.datePattern, regional.locale).format(date)
}

internal val TrendMetric.label: Int
    @StringRes get() =
        when (this) {
            TrendMetric.ESTIMATED_1RM -> R.string.trend_metric_estimated_1rm
            TrendMetric.TOP_SET -> R.string.trend_metric_top_set
            TrendMetric.VOLUME -> R.string.trend_metric_volume
            TrendMetric.LEAST_ASSISTANCE -> R.string.trend_metric_least_assistance
            TrendMetric.MOST_REPS -> R.string.trend_metric_most_reps
            TrendMetric.TOTAL_REPS -> R.string.trend_metric_total_reps
            TrendMetric.LONGEST_DURATION, TrendMetric.LONGEST_DISTANCE -> R.string.trend_metric_longest
            TrendMetric.TOTAL_DURATION -> R.string.trend_metric_total_duration
            TrendMetric.TOTAL_DISTANCE -> R.string.trend_metric_total_distance
            TrendMetric.LONGEST_TIMED_DISTANCE -> R.string.trend_metric_longest_distance
            TrendMetric.FASTEST_PACE -> R.string.trend_metric_fastest_pace
            TrendMetric.HEAVIEST_LOAD -> R.string.trend_metric_heaviest
        }

internal val TrendRange.label: Int
    @StringRes get() =
        when (this) {
            TrendRange.ONE_MONTH -> R.string.trend_range_one_month
            TrendRange.THREE_MONTHS -> R.string.trend_range_three_months
            TrendRange.SIX_MONTHS -> R.string.trend_range_six_months
            TrendRange.ONE_YEAR -> R.string.trend_range_one_year
            TrendRange.ALL -> R.string.trend_range_all
        }

/** The range as a description names it, such as "last 6 months". */
internal val TrendRange.spokenLabel: Int
    @StringRes get() =
        when (this) {
            TrendRange.ONE_MONTH -> R.string.trend_range_spoken_one_month
            TrendRange.THREE_MONTHS -> R.string.trend_range_spoken_three_months
            TrendRange.SIX_MONTHS -> R.string.trend_range_spoken_six_months
            TrendRange.ONE_YEAR -> R.string.trend_range_spoken_one_year
            TrendRange.ALL -> R.string.trend_range_spoken_all
        }
