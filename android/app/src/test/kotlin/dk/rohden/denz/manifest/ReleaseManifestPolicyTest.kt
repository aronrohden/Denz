package dk.rohden.denz.manifest

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEmpty
import org.junit.Test

class ReleaseManifestPolicyTest {
    private fun manifest(
        permissions: List<String> = listOf(OWN_PERMISSION, INTERNET, NETWORK_STATE),
        applicationAttributes: String =
            """android:allowBackup="false" $DATA_EXTRACTION_REFERENCE $CLEARTEXT_REFUSED""",
        components: String = "$LAUNCHER$PROFILE_INSTALLER$REDIRECT",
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
        networkSecurityConfig: String = NETWORK_SECURITY_CONFIG,
    ): List<String> =
        releaseManifestViolations(
            manifestXml,
            mapOf(
                "data_extraction_rules.xml" to listOf(dataExtractionRules),
                "network_security_config.xml" to listOf(networkSecurityConfig),
            ),
            REDIRECT_PATH,
        )

    @Test
    fun aMissingNetworkPermissionIsReported() {
        val violations = releaseManifestViolations(manifest(permissions = listOf(OWN_PERMISSION)))

        assertThat(violations).contains("does not declare the permission $INTERNET")
        assertThat(violations).contains("does not declare the permission $NETWORK_STATE")
    }

    @Test
    fun anExactAlarmFullScreenOrForegroundServicePermissionIsReported() {
        listOf(
            "SCHEDULE_EXACT_ALARM",
            "USE_EXACT_ALARM",
            "USE_FULL_SCREEN_INTENT",
            "FOREGROUND_SERVICE",
            "FOREGROUND_SERVICE_HEALTH",
        ).map { "android.permission.$it" }.forEach { permission ->
            val permissions = listOf(OWN_PERMISSION, INTERNET, NETWORK_STATE, permission)

            val violations = releaseManifestViolations(manifest(permissions = permissions))

            assertThat(violations, name = permission).containsExactly("declares the unexpected permission $permission")
        }
    }

    @Test
    fun aDenzServiceOrAnExportedDenzReceiverIsReported() {
        val own =
            """
            <service android:name="dk.rohden.denz.data.timer.RestService" android:exported="false" />
            <receiver android:name="dk.rohden.denz.data.timer.RestEndReceiver" android:exported="true" />
            """.trimIndent()

        val violations =
            releaseManifestViolations(manifest(components = "$LAUNCHER$PROFILE_INSTALLER$REDIRECT$own"))

        assertThat(violations).containsExactlyInAnyOrder(
            "declares the service dk.rohden.denz.data.timer.RestService",
            "exports dk.rohden.denz.data.timer.RestEndReceiver",
            "exports the Denz receiver dk.rohden.denz.data.timer.RestEndReceiver",
        )
    }

    @Test
    fun theNfcPermissionIsReported() {
        val permissions = listOf(OWN_PERMISSION, INTERNET, NETWORK_STATE, "android.permission.NFC")

        val violations = releaseManifestViolations(manifest(permissions = permissions))

        assertThat(violations).containsExactly("declares the unexpected permission android.permission.NFC")
    }

    @Test
    fun theComponentsSignInDoesNotUseAreReportedWhenExported() {
        val unused =
            """
            <activity android:name="com.microsoft.identity.client.CurrentTaskBrowserTabActivity" android:exported="true" />
            <service android:name="com.google.android.gms.auth.api.signin.RevocationBoundService" android:exported="true" />
            """.trimIndent()

        val violations =
            releaseManifestViolations(manifest(components = "$LAUNCHER$PROFILE_INSTALLER$REDIRECT$unused"))

        assertThat(violations).containsExactly(
            "exports com.microsoft.identity.client.CurrentTaskBrowserTabActivity",
            "exports com.google.android.gms.auth.api.signin.RevocationBoundService",
        )
    }

    @Test
    fun aMissingRedirectActivityIsReported() {
        val violations = releaseManifestViolations(manifest(components = "$LAUNCHER$PROFILE_INSTALLER"))

        assertThat(violations)
            .containsExactly("does not declare com.microsoft.identity.client.BrowserTabActivity once")
    }

    @Test
    fun aRedirectFilterThatAcceptsMoreThanTheDenzRedirectIsReported() {
        val wider =
            listOf(
                REDIRECT.replace("""android:path="$REDIRECT_PATH"""", ""),
                REDIRECT.replace(REDIRECT_PATH, "/another"),
                REDIRECT.replace("""android:scheme="msauth"""", """android:scheme="https""""),
                REDIRECT.replace("""android:host="dk.rohden.denz"""", """android:host="com.example""""),
                REDIRECT.replace("</intent-filter>", """<data android:scheme="denz" /></intent-filter>"""),
                REDIRECT.replace(
                    "</intent-filter>",
                    """</intent-filter><intent-filter><action android:name="x" /></intent-filter>""",
                ),
            )

        for (redirect in wider) {
            val violations =
                releaseManifestViolations(manifest(components = "$LAUNCHER$PROFILE_INSTALLER$redirect"))

            assertThat(violations, name = redirect).containsExactly(
                "com.microsoft.identity.client.BrowserTabActivity accepts more than the Denz redirect",
            )
        }
    }

    @Test
    fun cleartextThatIsNotDisabledIsReported() {
        val violations =
            releaseManifestViolations(
                manifest(applicationAttributes = """android:allowBackup="false" $DATA_EXTRACTION_REFERENCE"""),
            )

        assertThat(violations).contains("does not disable usesCleartextTraffic")
        assertThat(violations)
            .contains("does not set android:networkSecurityConfig to @xml/network_security_config")
    }

    @Test
    fun aNetworkSecurityConfigThatCanPermitCleartextIsReported() {
        val domainOverride =
            """<domain-config cleartextTrafficPermitted="true"><domain>example.com</domain></domain-config>"""
        val weakened =
            listOf(
                NETWORK_SECURITY_CONFIG.replace("false", "true"),
                NETWORK_SECURITY_CONFIG.replace(
                    "</network-security-config>",
                    "$domainOverride</network-security-config>",
                ),
                "<network-security-config />",
            )

        for (config in weakened) {
            val violations = releaseManifestViolations(manifest(), networkSecurityConfig = config)

            assertThat(violations, name = config)
                .containsExactly("@xml/network_security_config does not only refuse cleartext traffic")
        }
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
            releaseManifestViolations(manifest(), emptyMap(), REDIRECT_PATH),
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
        val modernRules =
            mapOf(
                "data_extraction_rules.xml" to listOf(DATA_EXTRACTION_RULES),
                "network_security_config.xml" to listOf(NETWORK_SECURITY_CONFIG),
            )
        val legacyRules = "<full-backup-content>$DOMAIN_EXCLUSIONS</full-backup-content>"

        assertThat(releaseManifestViolations(manifest, modernRules, REDIRECT_PATH))
            .contains("missing XML for @xml/backup_rules")
        val allRules = modernRules + ("backup_rules.xml" to listOf(legacyRules))
        assertThat(releaseManifestViolations(manifest, allRules, REDIRECT_PATH)).isEmpty()
    }

    @Test
    fun exportedServiceIsReported() {
        val service = """<service android:name="com.example.SyncService" android:exported="true" />"""

        val violations =
            releaseManifestViolations(manifest(components = "$LAUNCHER$PROFILE_INSTALLER$REDIRECT$service"))

        assertThat(violations).contains("exports com.example.SyncService")
    }

    @Test
    fun exportedActivityAliasIsReported() {
        val alias =
            """<activity-alias android:name="com.example.Alias" android:targetActivity="dk.rohden.denz.MainActivity" android:exported="true" />"""

        val violations = releaseManifestViolations(manifest(components = "$LAUNCHER$PROFILE_INSTALLER$REDIRECT$alias"))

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

        val violations =
            releaseManifestViolations(manifest(components = "$LAUNCHER$PROFILE_INSTALLER$REDIRECT$receiver"))

        assertThat(violations).contains("exports com.example.BootReceiver")
    }

    @Test
    fun exportedProviderIsReported() {
        val provider =
            """<provider android:name="com.example.Files" android:authorities="com.example.files" android:exported="true" />"""

        val violations =
            releaseManifestViolations(manifest(components = "$LAUNCHER$PROFILE_INSTALLER$REDIRECT$provider"))

        assertThat(violations).contains("exports com.example.Files")
    }

    @Test
    fun cleartextTrafficIsReported() {
        val violations =
            releaseManifestViolations(
                manifest(applicationAttributes = """android:allowBackup="false" android:usesCleartextTraffic="true""""),
            )

        assertThat(violations).contains("does not disable usesCleartextTraffic")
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
        val extra = """<uses-permission-sdk-23 android:name="android.permission.CAMERA" />"""

        val violations = releaseManifestViolations(manifest().replace("<application", "$extra<application"))

        assertThat(violations).contains("declares the unexpected permission android.permission.CAMERA")
    }

    @Test
    fun whatWorkManagerNeedsIsAllowed() {
        val permissions = listOf(OWN_PERMISSION, INTERNET, NETWORK_STATE, WAKE_LOCK, BOOT_COMPLETED)

        val violations =
            releaseManifestViolations(
                manifest(permissions = permissions, components = "$LAUNCHER$PROFILE_INSTALLER$REDIRECT$JOB_SERVICE"),
            )

        assertThat(violations).isEmpty()
    }

    @Test
    fun theJobServiceWithoutItsGuardIsReported() {
        val weakened =
            listOf(
                JOB_SERVICE.replace("""android:permission="android.permission.BIND_JOB_SERVICE"""", ""),
                JOB_SERVICE.replace("BIND_JOB_SERVICE", "VIBRATE"),
            )

        for (service in weakened) {
            val violations =
                releaseManifestViolations(manifest(components = "$LAUNCHER$PROFILE_INSTALLER$REDIRECT$service"))

            assertThat(violations, name = service).containsExactly(
                "does not guard androidx.work.impl.background.systemjob.SystemJobService " +
                    "with android.permission.BIND_JOB_SERVICE",
            )
        }
    }

    @Test
    fun theForegroundServiceAndDiagnosticsOfWorkManagerAreReported() {
        val permissions = listOf(OWN_PERMISSION, INTERNET, NETWORK_STATE, "android.permission.FOREGROUND_SERVICE")
        val diagnostics =
            """
            <receiver
                android:name="androidx.work.impl.diagnostics.DiagnosticsReceiver"
                android:exported="true"
                android:permission="android.permission.DUMP" />
            """.trimIndent()

        val violations =
            releaseManifestViolations(
                manifest(permissions = permissions, components = "$LAUNCHER$PROFILE_INSTALLER$REDIRECT$diagnostics"),
            )

        assertThat(violations).containsExactly(
            "declares the unexpected permission android.permission.FOREGROUND_SERVICE",
            "exports androidx.work.impl.diagnostics.DiagnosticsReceiver",
        )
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
        const val NETWORK_STATE = "android.permission.ACCESS_NETWORK_STATE"
        const val CLEARTEXT_REFUSED =
            """android:usesCleartextTraffic="false" android:networkSecurityConfig="@xml/network_security_config""""
        const val NETWORK_SECURITY_CONFIG =
            """<network-security-config><base-config cleartextTrafficPermitted="false" /></network-security-config>"""
        const val REDIRECT_PATH = "/c2lnbmF0dXJlLWhhc2g="
        const val REDIRECT = """
            <activity android:name="com.microsoft.identity.client.BrowserTabActivity" android:exported="true">
                <intent-filter>
                    <action android:name="android.intent.action.VIEW" />
                    <category android:name="android.intent.category.DEFAULT" />
                    <category android:name="android.intent.category.BROWSABLE" />
                    <data android:host="dk.rohden.denz" android:path="$REDIRECT_PATH" android:scheme="msauth" />
                </intent-filter>
            </activity>"""
        const val OWN_PERMISSION = "dk.rohden.denz.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        const val WAKE_LOCK = "android.permission.WAKE_LOCK"
        const val BOOT_COMPLETED = "android.permission.RECEIVE_BOOT_COMPLETED"
        const val JOB_SERVICE = """
            <service
                android:name="androidx.work.impl.background.systemjob.SystemJobService"
                android:exported="true"
                android:permission="android.permission.BIND_JOB_SERVICE" />"""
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
