package dk.rohden.denz.designsystem.theme

import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FontProviderTest {
    private val resources = ApplicationProvider.getApplicationContext<android.content.Context>().resources

    @Test
    fun requestsFontsFromTheGooglePlayServicesProvider() {
        assertThat(FONT_PROVIDER_AUTHORITY).isEqualTo("com.google.android.gms.fonts")
        assertThat(FONT_PROVIDER_PACKAGE).isEqualTo("com.google.android.gms")
    }

    @Test
    fun theProviderCertificateSetsReferenceNonEmptyCertificateArrays() {
        val sets = resources.obtainTypedArray(fontProviderCertificates)
        val resourceIds = (0 until sets.length()).map { sets.getResourceId(it, 0) }
        sets.recycle()

        assertThat(resourceIds).isNotEmpty()
        resourceIds.forEach { id ->
            val certificates = resources.getStringArray(id)
            assertThat(certificates.toList()).isNotEmpty()
            certificates.forEach { assertThat(it.isNotBlank()).isEqualTo(true) }
        }
    }
}
