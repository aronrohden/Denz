package dk.rohden.denz.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.ResourceFont
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.startsWith
import dk.rohden.denz.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class DenzTypographyTest {
    @Test
    fun displayAndHeadlineStylesUseFrauncesAndTheOtherRolesUseInter() {
        val frauncesStyles =
            listOf(
                DenzTypography.displayLarge,
                DenzTypography.displayMedium,
                DenzTypography.displaySmall,
                DenzTypography.headlineLarge,
                DenzTypography.headlineMedium,
                DenzTypography.headlineSmall,
            )
        val interStyles =
            listOf(
                DenzTypography.titleLarge,
                DenzTypography.titleMedium,
                DenzTypography.titleSmall,
                DenzTypography.bodyLarge,
                DenzTypography.bodyMedium,
                DenzTypography.bodySmall,
                DenzTypography.labelLarge,
                DenzTypography.labelMedium,
                DenzTypography.labelSmall,
            )

        frauncesStyles.forEach { assertThat(it.bundledFontResources()).contains(R.font.fraunces) }
        interStyles.forEach { assertThat(it.bundledFontResources()).contains(R.font.inter) }
    }

    @Test
    fun everyWeightListsTheDownloadableFontBeforeItsBundledFallback() {
        val families = listOf(DenzTypography.headlineLarge, DenzTypography.bodyLarge, DenzTypography.labelLarge)

        families.forEach { style ->
            val fonts = (style.fontFamily as FontListFontFamily).fonts
            fonts.chunked(2).forEach { (downloadable, bundled) ->
                assertThat(downloadable.loadingStrategy).isEqualTo(FontLoadingStrategy.Async)
                assertThat(bundled).isInstanceOf<ResourceFont>()
                assertThat(bundled.weight).isEqualTo(downloadable.weight)
            }
        }
    }

    @Test
    fun providerCertificatesAreDeclaredForDevelopmentAndProductionPlayServices() {
        val resources = RuntimeEnvironment.getApplication().resources
        val certificateSets = resources.obtainTypedArray(R.array.denz_font_certs)

        val certificates =
            (0 until certificateSets.length()).map {
                resources.getStringArray(certificateSets.getResourceId(it, 0)).single().trim()
            }
        certificateSets.recycle()

        assertThat(certificates).hasSize(2)
        certificates.forEach { assertThat(it).startsWith("MII") }
    }

    private fun TextStyle.bundledFontResources(): List<Int> =
        (fontFamily as FontListFontFamily).fonts.filterIsInstance<ResourceFont>().map {
            it.resId
        }
}
