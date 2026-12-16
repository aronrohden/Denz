package dk.rohden.denz.designsystem

import assertk.assertThat
import assertk.assertions.contains
import org.junit.Test
import java.io.File

class IconLicenceNoticeTest {
    private val iconNotices = File("../third-party/icons")

    @Test
    fun theMaterialSymbolsLicenceNoticeIsKeptInTheRepository() {
        val attribution = File(iconNotices, "README.md").readText()
        val licence = File(iconNotices, "Material-Symbols-LICENSE.txt").readText()

        assertThat(attribution).contains("Material Symbols")
        assertThat(attribution).contains("Apache License 2.0")
        assertThat(licence).contains("Apache License")
        assertThat(licence).contains("Version 2.0, January 2004")
    }
}
