package dk.rohden.denz.manifest

import assertk.assertThat
import assertk.assertions.isEmpty
import dk.rohden.denz.auth.committedSignatureHash
import org.junit.Test
import java.io.File

class MergedReleaseManifestTest {
    @Test
    fun mergedReleaseManifestHasNoViolations() {
        val path = checkNotNull(System.getProperty("denz.releaseManifest")) { "denz.releaseManifest is not set" }
        val resources =
            checkNotNull(System.getProperty("denz.releaseBackupRules")) { "denz.releaseBackupRules is not set" }
        val rules =
            resources
                .split(File.pathSeparatorChar)
                .filter { it.isNotEmpty() }
                .map(::File)
                .groupBy { it.name }
                .filterValues { files -> files.any { it.parentFile?.name == "xml" } }
                .mapValues { (_, files) -> files.map { it.readText() } }

        val redirectPath = "/${committedSignatureHash()}"
        assertThat(releaseManifestViolations(File(path).readText(), rules, redirectPath)).isEmpty()
    }
}
