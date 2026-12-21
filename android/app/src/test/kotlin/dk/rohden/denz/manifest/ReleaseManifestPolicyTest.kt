package dk.rohden.denz.manifest

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEmpty
import org.junit.Test

class ReleaseManifestPolicyTest {
    private fun manifest(
        permissions: List<String> = listOf(OWN_PERMISSION),
        applicationAttributes: String = """android:allowBackup="false" $DATA_EXTRACTION_REFERENCE""",
        components: String = "$LAUNCHER$PROFILE_INSTALLER",
    ) = """
        <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="dk.rohden.denz">
            ${permissions.joinToString("\n") { """<uses-permission android:name="$it" />""" }}
            <application $applicationAttributes>
                $components
            </application>
        </manifest>
        """.trimIndent()

    private fun releaseManifestViolations(
        manifestXml: String,
        dataExtractionRules: String = DATA_EXTRACTION_RULES,
    ): List<String> =
        releaseManifestViolations(manifestXml, mapOf("data_extraction_rules.xml" to listOf(dataExtractionRules)))

    @Test
    fun internetPermissionIsReported() {
        val violations = releaseManifestViolations(manifest(permissions = listOf(OWN_PERMISSION, INTERNET)))

        assertThat(violations).contains("declares the INTERNET permission")
    }

    @Test
    fun enabledBackupIsReported() {
        val violations = releaseManifestViolations(manifest(applicationAttributes = """android:allowBackup="true""""))

        assertThat(violations).contains("does not disable allowBackup")
    }

    @Test
    fun missingBackupAttributeIsReported() {
        val violations = releaseManifestViolations(manifest(applicationAttributes = ""))

        assertThat(violations).contains("does not disable allowBackup")
    }

    @Test
    fun missingDataExtractionRulesReferenceIsReportedEvenWithBackupDisabled() {
        val violations = releaseManifestViolations(manifest().replace(DATA_EXTRACTION_REFERENCE, ""))

        assertThat(violations).contains("does not set android:dataExtractionRules to @xml/data_extraction_rules")
    }

    @Test
    fun redirectedBackupRulesReferencesAreReported() {
        val manifest =
            manifest()
                .replace("@xml/data_extraction_rules", "@xml/other")
                .replace("<application ", """<application android:fullBackupContent="@xml/other_legacy" """)
        val violations = releaseManifestViolations(manifest)

        assertThat(violations).contains("does not set android:dataExtractionRules to @xml/data_extraction_rules")
        assertThat(violations).contains("does not set android:fullBackupContent to @xml/backup_rules")
    }

    @Test
    fun missingRulesXmlIsReported() {
        assertThat(
            releaseManifestViolations(manifest(), emptyMap()),
        ).contains("missing XML for @xml/data_extraction_rules")
    }

    @Test
    fun narrowedOrRemovedExclusionsAreReportedInBothSections() {
        val weakenedRules =
            DATA_EXTRACTION_RULES
                .replace("""<exclude domain="database" />""", """<exclude domain="database" path="one.db" />""")
                .replace("""<exclude domain="sharedpref" />""", "")
        val violations = releaseManifestViolations(manifest(), weakenedRules)

        for (section in listOf("cloud-backup", "device-transfer")) {
            assertThat(violations).contains("$section does not exclude all of database")
            assertThat(violations).contains("$section does not exclude all of sharedpref")
        }
    }

    @Test
    fun legacyBackupRulesAreCheckedWhenReferenced() {
        val manifest =
            manifest().replace("<application ", """<application android:fullBackupContent="@xml/backup_rules" """)
        val modernRules = mapOf("data_extraction_rules.xml" to listOf(DATA_EXTRACTION_RULES))
        val legacyRules = "<full-backup-content>$DOMAIN_EXCLUSIONS</full-backup-content>"

        assertThat(releaseManifestViolations(manifest, modernRules)).contains("missing XML for @xml/backup_rules")
        assertThat(
            releaseManifestViolations(manifest, modernRules + ("backup_rules.xml" to listOf(legacyRules))),
        ).isEmpty()
    }

    @Test
    fun exportedServiceIsReported() {
        val service = """<service android:name="com.example.SyncService" android:exported="true" />"""

        val violations = releaseManifestViolations(manifest(components = "$LAUNCHER$PROFILE_INSTALLER$service"))

        assertThat(violations).contains("exports com.example.SyncService")
    }

    @Test
    fun exportedActivityAliasIsReported() {
        val alias =
            """<activity-alias android:name="com.example.Alias" android:targetActivity="dk.rohden.denz.MainActivity" android:exported="true" />"""

        val violations = releaseManifestViolations(manifest(components = "$LAUNCHER$PROFILE_INSTALLER$alias"))

        assertThat(violations).contains("exports com.example.Alias")
    }

    @Test
    fun receiverWithIntentFilterAndNoExportedAttributeIsReported() {
        val receiver =
            """
            <receiver android:name="com.example.BootReceiver">
                <intent-filter><action android:name="android.intent.action.BOOT_COMPLETED" /></intent-filter>
            </receiver>
            """.trimIndent()

        val violations = releaseManifestViolations(manifest(components = "$LAUNCHER$PROFILE_INSTALLER$receiver"))

        assertThat(violations).contains("exports com.example.BootReceiver")
    }

    @Test
    fun exportedProviderIsReported() {
        val provider =
            """<provider android:name="com.example.Files" android:authorities="com.example.files" android:exported="true" />"""

        val violations = releaseManifestViolations(manifest(components = "$LAUNCHER$PROFILE_INSTALLER$provider"))

        assertThat(violations).contains("exports com.example.Files")
    }

    @Test
    fun cleartextTrafficIsReported() {
        val violations =
            releaseManifestViolations(
                manifest(applicationAttributes = """android:allowBackup="false" android:usesCleartextTraffic="true""""),
            )

        assertThat(violations).contains("enables usesCleartextTraffic")
    }

    @Test
    fun unexpectedPermissionIsReported() {
        val violations =
            releaseManifestViolations(manifest(permissions = listOf(OWN_PERMISSION, "android.permission.CAMERA")))

        assertThat(violations).contains("declares the unexpected permission android.permission.CAMERA")
    }

    @Test
    fun profileInstallerWithoutTheDumpGuardIsReported() {
        val unguarded = PROFILE_INSTALLER.replace("""android:permission="android.permission.DUMP"""", "")

        val violations = releaseManifestViolations(manifest(components = "$LAUNCHER$unguarded"))

        assertThat(
            violations,
        ).contains("does not guard androidx.profileinstaller.ProfileInstallReceiver with android.permission.DUMP")
    }

    @Test
    fun profileInstallerGuardedByAnotherPermissionIsReported() {
        val weak = PROFILE_INSTALLER.replace("android.permission.DUMP", "android.permission.VIBRATE")

        val violations = releaseManifestViolations(manifest(components = "$LAUNCHER$weak"))

        assertThat(
            violations,
        ).contains("does not guard androidx.profileinstaller.ProfileInstallReceiver with android.permission.DUMP")
    }

    @Test
    fun sdkSpecificPermissionTagsAreChecked() {
        val extra = """<uses-permission-sdk-23 android:name="android.permission.INTERNET" />"""

        val violations = releaseManifestViolations(manifest().replace("<application", "$extra<application"))

        assertThat(violations).contains("declares the INTERNET permission")
    }

    @Test
    fun manifestWithOnlyTheExpectedEntriesHasNoViolations() {
        assertThat(releaseManifestViolations(manifest())).isEmpty()
    }

    private companion object {
        const val DATA_EXTRACTION_REFERENCE = """android:dataExtractionRules="@xml/data_extraction_rules""""
        const val DOMAIN_EXCLUSIONS = """
            <exclude domain="root" />
            <exclude domain="file" />
            <exclude domain="database" />
            <exclude domain="sharedpref" />
            <exclude domain="external" />
        """
        const val DATA_EXTRACTION_RULES = """
            <data-extraction-rules>
                <cloud-backup>$DOMAIN_EXCLUSIONS</cloud-backup>
                <device-transfer>$DOMAIN_EXCLUSIONS</device-transfer>
            </data-extraction-rules>
        """
        const val INTERNET = "android.permission.INTERNET"
        const val OWN_PERMISSION = "dk.rohden.denz.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        const val LAUNCHER = """
            <activity android:name="dk.rohden.denz.MainActivity" android:exported="true">
                <intent-filter>
                    <action android:name="android.intent.action.MAIN" />
                    <category android:name="android.intent.category.LAUNCHER" />
                </intent-filter>
            </activity>"""
        const val PROFILE_INSTALLER = """
            <receiver
                android:name="androidx.profileinstaller.ProfileInstallReceiver"
                android:exported="true"
                android:permission="android.permission.DUMP">
                <intent-filter><action android:name="androidx.profileinstaller.action.INSTALL_PROFILE" /></intent-filter>
            </receiver>"""
    }
}
