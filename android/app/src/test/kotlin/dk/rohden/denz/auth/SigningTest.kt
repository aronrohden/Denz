package dk.rohden.denz.auth

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import org.junit.Test
import java.io.File

class SigningTest {
    @Test
<<<<<<< HEAD
    fun debugReleaseAndE2eBuildsSignWithTheCommittedKeystore() {
        val committed = File("../keystores/debug.keystore").canonicalFile

        for (buildType in listOf("debug", "release", "e2e")) {
=======
    fun debugAndReleaseBuildsSignWithTheCommittedKeystore() {
        val committed = File("../keystores/debug.keystore").canonicalFile

        for (buildType in listOf("debug", "release")) {
>>>>>>> origin/main
            val store = checkNotNull(System.getProperty("denz.signingStore.$buildType"))
            assertThat(File(store).canonicalFile, name = buildType).isEqualTo(committed)
        }
        assertThat(committedSigningCertificate()).isNotNull()
    }
}
