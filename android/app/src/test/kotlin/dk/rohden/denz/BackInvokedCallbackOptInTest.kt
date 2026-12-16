package dk.rohden.denz

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class BackInvokedCallbackOptInTest {
    @Test
    fun applicationOptsInToBackInvokedCallbacksForTheSystemBackToHomePreview() {
        val manifest =
            DocumentBuilderFactory
                .newInstance()
                .apply { isNamespaceAware = true }
                .newDocumentBuilder()
                .parse(File("src/main/AndroidManifest.xml"))

        val application = manifest.getElementsByTagName("application").item(0)

        val optIn = application.attributes.getNamedItemNS(ANDROID_NAMESPACE, "enableOnBackInvokedCallback")
        assertThat(optIn?.nodeValue).isEqualTo("true")
    }
}

private const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
