package dk.rohden.denz.records.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.domain.comparison.Comparison
import dk.rohden.denz.domain.format.formatNumber
import java.math.BigDecimal

/** A comparison as it is read, such as "≈ 6.5 small cars". */
@Composable
fun comparisonText(comparison: Comparison): String {
    val locale = LocalRegionalSettings.current.locale
    val count = formatNumber(BigDecimal.valueOf(comparison.count), locale, comparison.fractionDigits)
    // Only a count that reads "1" is singular; a fraction of one and a half is not.
    val quantity = if (count == "1") 1 else 2
    return stringResource(
        R.string.comparison_about,
        pluralStringResource(comparisonNames.getValue(comparison.item.id), quantity, count),
    )
}

private val comparisonNames: Map<String, Int> =
    mapOf(
        "swan" to R.plurals.comparison_swan,
        "golden_retriever" to R.plurals.comparison_golden_retriever,
        "giant_panda" to R.plurals.comparison_giant_panda,
        "grand_piano" to R.plurals.comparison_grand_piano,
        "dairy_cow" to R.plurals.comparison_dairy_cow,
        "small_car" to R.plurals.comparison_small_car,
        "elephant" to R.plurals.comparison_elephant,
        "double_decker_bus" to R.plurals.comparison_double_decker_bus,
        "passenger_jet" to R.plurals.comparison_passenger_jet,
        "blue_whale" to R.plurals.comparison_blue_whale,
        "space_station" to R.plurals.comparison_space_station,
        "eiffel_tower_iron" to R.plurals.comparison_eiffel_tower_iron,
        "football_pitch" to R.plurals.comparison_football_pitch,
        "running_track_lap" to R.plurals.comparison_running_track_lap,
        "eiffel_tower" to R.plurals.comparison_eiffel_tower,
        "golden_gate_bridge" to R.plurals.comparison_golden_gate_bridge,
        "great_belt_east_bridge" to R.plurals.comparison_great_belt_east_bridge,
        "marathon" to R.plurals.comparison_marathon,
        "around_the_earth" to R.plurals.comparison_around_the_earth,
        "to_the_moon" to R.plurals.comparison_to_the_moon,
    )
