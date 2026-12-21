package dk.rohden.denz.settings.data

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEmpty
import assertk.assertions.isNotEmpty
import org.junit.Test
import java.io.File

class LicencesIndexCompletenessTest {
    private val index = parseLicencesIndex(File("src/main/res/raw/third_party_licences.json").readText())
    private val releaseDependencies =
        File(checkNotNull(System.getProperty("denz.releaseRuntimeDependencies"))).readLines().filter(String::isNotBlank)

    @Test
    fun everyReleaseRuntimeDependencyHasALicenceEntry() {
        assertThat(releaseDependencies).isNotEmpty()
        assertThat(releaseDependencies.uncoveredBy(index)).isEmpty()
    }

    @Test
    fun removingAnyDependencyEntryLeavesAReleaseRuntimeDependencyUncovered() {
        index.filterNot { it.isBundledAsset() }.forEach { entry ->
            assertThat(releaseDependencies.uncoveredBy(index - entry), name = entry.identifier).isNotEmpty()
        }
    }

    @Test
    fun theBundledFontsAndMaterialSymbolsHaveLicenceEntries() {
        val bundledFonts = File("src/main/res/font").list().orEmpty().map { "res/font/$it" }
        val assetIdentifiers = index.filter { it.isBundledAsset() }.map { it.identifier }

        assertThat(bundledFonts).isNotEmpty()
        bundledFonts.forEach { assertThat(assetIdentifiers).contains(it) }
        assertThat(assetIdentifiers).contains("res/drawable/ic_*.xml")
    }

    @Test
    fun aMalformedIndexOrAnUnknownLicenceFailsToParse() {
        assertFailure { parseLicencesIndex("""[{"name": "Broken"""") }
        assertFailure { parseLicencesIndex("""[{"name": "X", "identifier": "x:y", "licence": "gpl-3.0"}]""") }
    }

    private fun List<String>.uncoveredBy(entries: List<LicensedComponent>): List<String> =
        filterNot { coordinate -> entries.any { it.covers(coordinate) } }

    private fun LicensedComponent.covers(coordinate: String): Boolean =
        if (identifier.endsWith("*")) coordinate.startsWith(identifier.removeSuffix("*")) else coordinate == identifier

    private fun LicensedComponent.isBundledAsset(): Boolean = identifier.startsWith("res/")
}
