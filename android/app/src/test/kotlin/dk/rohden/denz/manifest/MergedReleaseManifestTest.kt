package dk.rohden.denz.manifest

import assertk.assertThat
import assertk.assertions.isEmpty
import org.junit.Test
import java.io.File

class MergedReleaseManifestTest {
    @Test
    fun mergedReleaseManifestHasNoViolations() {
        val path = checkNotNull(System.getProperty("denz.releaseManifest")) { "denz.releaseManifest is not set" }

        assertThat(releaseManifestViolations(File(path).readText())).isEmpty()
    }
}
