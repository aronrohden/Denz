package dk.rohden.denz.designsystem.chart

import assertk.assertThat
import assertk.assertions.containsNone
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isNotEqualTo
import dk.rohden.denz.designsystem.theme.DarkSemanticColors
import dk.rohden.denz.designsystem.theme.DenzDarkColorScheme
import dk.rohden.denz.designsystem.theme.DenzLightColorScheme
import dk.rohden.denz.designsystem.theme.LightSemanticColors
import dk.rohden.denz.designsystem.theme.contrastRatio
import org.junit.Test

class DenzChartPaletteTest {
    private val schemes =
        listOf(
            Triple(DenzChartPalette.light, DenzLightColorScheme.surface, LightSemanticColors.personalRecord),
            Triple(DenzChartPalette.dark, DenzDarkColorScheme.surface, DarkSemanticColors.personalRecord),
        )

    @Test
    fun theSeriesFollowTheBrandingOrder() {
        assertThat(
            DenzChartPalette.light.map {
                it.color.value
                    .toString(16)
                    .take(8)
            },
        ).isEqualTo(listOf("ff353a26", "ff606342", "ff8c7f58", "ff5a6b52", "ff8a6a1f"))
        assertThat(
            DenzChartPalette.dark.map {
                it.color.value
                    .toString(16)
                    .take(8)
            },
        ).isEqualTo(listOf("ffedf4f5", "ffb8cdc0", "ff99a88b", "ffc9b98a", "ffd9b45a"))
    }

    @Test
    fun everySeriesAndTheRecordGoldHaveNonTextContrast() {
        schemes.forEach { (series, background, gold) ->
            (series.map { it.color } + gold).forEach {
                assertThat(contrastRatio(it, background), name = "$it on $background").isGreaterThanOrEqualTo(3.0)
            }
        }
    }

    @Test
    fun seriesDifferByLineAndShapeAndNoneUsesTheRecordShape() {
        schemes.forEach { (series, _, _) ->
            assertThat(series.map { it.dash }.distinct().size).isEqualTo(series.size)
            assertThat(series.map { it.point }.distinct().size).isEqualTo(series.size)
            assertThat(series.map { it.point }).containsNone(RecordPointShape)
            assertThat(series.first().dash).isEqualTo(null)
            assertThat(series[1].dash).isNotEqualTo(null)
        }
    }
}
