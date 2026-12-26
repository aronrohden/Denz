package dk.rohden.denz.domain.exercise

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import org.junit.Test
import java.util.Locale

class WeightConventionTest {
    @Test
    fun theKnownCodesAreTheSevenConventions() {
        assertThat(WeightConvention.Known.entries.map { it.code }).containsExactly(
            "total_incl_bar",
            "per_hand",
            "single",
            "stack",
            "bodyweight",
            "weighted",
            "assisted",
        )
    }

    @Test
    fun aCodeMapsToItsConventionInEveryLanguage() {
        val before = Locale.getDefault()
        try {
            listOf("da-DK", "en-US", "tr-TR").forEach { tag ->
                Locale.setDefault(Locale.forLanguageTag(tag))
                WeightConvention.Known.entries.forEach {
                    assertThat(WeightConvention.fromCode(it.code), name = "$tag ${it.code}").isEqualTo(it)
                }
            }
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun anUnknownCodeIsKeptAsItIs() {
        listOf("banded", "PER_HAND", "").forEach {
            val convention = WeightConvention.fromCode(it)

            assertThat(convention).isEqualTo(WeightConvention.Unknown(it))
            assertThat(convention.code).isEqualTo(it)
        }
    }
}
