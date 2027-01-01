package dk.rohden.denz.records.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.RegionalSettings
import dk.rohden.denz.domain.comparison.Comparison
import dk.rohden.denz.domain.comparison.ComparisonCatalogue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class ComparisonTextsTest {
    @get:Rule
    val rule = createComposeRule()

    private fun texts(
        comparisons: List<Comparison>,
        locale: Locale = Locale.US,
    ): List<String> {
        val regional = RegionalSettings.resolve(locale, true, ZoneId.of("Europe/Copenhagen"))
        var read = emptyList<String>()
        rule.setContent {
            CompositionLocalProvider(LocalRegionalSettings provides regional) {
                read = comparisons.map { comparisonText(it) }
            }
        }
        rule.waitForIdle()
        return read
    }

    private fun item(id: String) = ComparisonCatalogue.items.single { it.id == id }

    @Test
    fun everyItemOfTheCatalogueHasAName() {
        val read = texts(ComparisonCatalogue.items.map { Comparison(it, 3.0) })

        assertThat(read.toSet().size).isEqualTo(ComparisonCatalogue.items.size)
    }

    @Test
    fun aCountOfOneIsSingularAndLargeCountsAreWhole() {
        val car = item("small_car")

        assertThat(texts(listOf(1.02, 1.5, 6.0, 9.96, 12.4).map { Comparison(car, it) }))
            .containsExactly(
                "≈ 1 small car",
                "≈ 1.5 small cars",
                "≈ 6 small cars",
                "≈ 10 small cars",
                "≈ 12 small cars",
            )
    }

    @Test
    fun theCountFollowsTheRegion() {
        assertThat(texts(listOf(Comparison(item("small_car"), 6.5)), Locale.forLanguageTag("da-DK")))
            .containsExactly("≈ 6,5 small cars")
    }
}
