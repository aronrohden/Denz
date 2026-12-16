package dk.rohden.denz

import assertk.assertThat
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import org.junit.Test
import java.io.File

class ReleaseStrictModeSetupTest {
    private val source = File("src/release/kotlin/dk/rohden/denz/StrictModeSetup.kt").readText()

    @Test
    fun releaseBuildDoesNotTouchStrictMode() {
        assertThat(source).doesNotContain("android.os.StrictMode")
    }

    @Test
    fun releaseInstallIsANoOp() {
        assertThat(source.lines().single { it.startsWith("fun ") }.trim())
            .isEqualTo("fun Application.installStrictMode() = Unit")
    }
}
