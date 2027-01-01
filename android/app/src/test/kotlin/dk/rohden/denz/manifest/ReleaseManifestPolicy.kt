package dk.rohden.denz.manifest

import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

private val networkPermissions = setOf("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE")

// WorkManager keeps the device awake while it works, and its work survives a restart.
private val workPermissions = setOf("android.permission.WAKE_LOCK", "android.permission.RECEIVE_BOOT_COMPLETED")

// The end of a rest vibrates.
private const val VIBRATE = "android.permission.VIBRATE"

// Notifications, and the workout's card as a Live Update.
private val notificationPermissions =
    setOf("android.permission.POST_NOTIFICATIONS", "android.permission.POST_PROMOTED_NOTIFICATIONS")

private const val DENZ_PACKAGE = "dk.rohden.denz."
private val allowedPermissions =
    networkPermissions + workPermissions + notificationPermissions + VIBRATE +
        "dk.rohden.denz.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
private const val JOB_SERVICE = "androidx.work.impl.background.systemjob.SystemJobService"
private const val BIND_JOB_SERVICE = "android.permission.BIND_JOB_SERVICE"
private const val PROFILE_RECEIVER = "androidx.profileinstaller.ProfileInstallReceiver"
private const val REDIRECT_ACTIVITY = "com.microsoft.identity.client.BrowserTabActivity"
private val backupDomains = setOf("root", "file", "database", "sharedpref", "external")

/** [xmlResources] holds the XML resources by file name; [redirectPath] is the path of the one sign-in redirect. */
fun releaseManifestViolations(
    manifestXml: String,
    xmlResources: Map<String, List<String>>,
    redirectPath: String,
): List<String> {
    val manifest = parseXml(manifestXml)
    val violations = mutableListOf<String>()

    val permissions =
        listOf("uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-m")
            .flatMap { manifest.children(it) }
            .map { it.androidName() }
    (permissions.toSet() - allowedPermissions)
        .forEach { violations += "declares the unexpected permission $it" }
    (networkPermissions - permissions.toSet()).forEach { violations += "does not declare the permission $it" }
    val application = manifest.children("application").single()
    if (application.getAttribute("android:allowBackup") != "false") violations += "does not disable allowBackup"
    violations += cleartextViolations(application, xmlResources)
    violations += checkBackupRules(application, xmlResources, "dataExtractionRules", "data_extraction_rules")
    if (application.hasAttribute("android:fullBackupContent")) {
        violations += checkBackupRules(application, xmlResources, "fullBackupContent", "backup_rules")
    }
    violations += redirectViolations(application, redirectPath)

    violations += exportViolations(application)
    violations += ownComponentViolations(application)
    return violations
}

private fun exportViolations(application: Element): List<String> {
    // Exported components that only a holder of the permission can reach, and those open to anyone.
    val guards = mapOf(PROFILE_RECEIVER to "android.permission.DUMP", JOB_SERVICE to BIND_JOB_SERVICE)
    val open = setOf("dk.rohden.denz.MainActivity", REDIRECT_ACTIVITY)
    val components =
        listOf("activity", "activity-alias", "service", "receiver", "provider")
            .flatMap { application.children(it) }
    val unexpected =
        components
            .filter { it.isExported() && it.androidName() !in open && it.androidName() !in guards }
            .map { "exports ${it.androidName()}" }
    val unguarded =
        components
            .filter { component ->
                val guard = guards[component.androidName()]
                guard != null && component.getAttribute("android:permission") != guard
            }.map { "does not guard ${it.androidName()} with ${guards.getValue(it.androidName())}" }
    return unexpected + unguarded
}

/** Denz has no service, and only its launcher activity takes anything from other apps. */
private fun ownComponentViolations(application: Element): List<String> {
    fun own(tag: String) = application.children(tag).filter { it.androidName().startsWith(DENZ_PACKAGE) }
    return own("service").map { "declares the service ${it.androidName()}" } +
        own("receiver").filter { it.isExported() }.map { "exports the Denz receiver ${it.androidName()}" }
}

private fun cleartextViolations(
    application: Element,
    xmlResources: Map<String, List<String>>,
): List<String> {
    val violations = mutableListOf<String>()
    if (application.getAttribute("android:usesCleartextTraffic") != "false") {
        violations += "does not disable usesCleartextTraffic"
    }
    if (application.getAttribute("android:networkSecurityConfig") != "@xml/network_security_config") {
        violations += "does not set android:networkSecurityConfig to @xml/network_security_config"
    }
    val files = xmlResources["network_security_config.xml"].orEmpty()
    if (files.isEmpty()) violations += "missing XML for @xml/network_security_config"
    files.map(::parseXml).forEach { root ->
        // One base-config and nothing else: a domain or debug override could allow cleartext again.
        val sections = root.children("*")
        val refusesCleartext =
            root.tagName == "network-security-config" &&
                sections.map { it.tagName } == listOf("base-config") &&
                sections.single().getAttribute("cleartextTrafficPermitted") == "false"
        if (!refusesCleartext) violations += "@xml/network_security_config does not only refuse cleartext traffic"
    }
    return violations
}

private fun redirectViolations(
    application: Element,
    redirectPath: String,
): List<String> {
    val redirect =
        application.children("activity").singleOrNull { it.androidName() == REDIRECT_ACTIVITY }
            ?: return listOf("does not declare $REDIRECT_ACTIVITY once")
    val filter = redirect.children("intent-filter").singleOrNull()
    val expected =
        listOf(
            "action android:name=android.intent.action.VIEW",
            "category android:name=android.intent.category.BROWSABLE",
            "category android:name=android.intent.category.DEFAULT",
            "data android:host=dk.rohden.denz android:path=$redirectPath android:scheme=msauth",
        )
    val actual = filter?.children("*")?.map { it.describe() }?.sorted()
    return if (actual == expected) emptyList() else listOf("$REDIRECT_ACTIVITY accepts more than the Denz redirect")
}

private fun Element.describe(): String {
    val values =
        (0 until attributes.length)
            .map { attributes.item(it) }
            .map { "${it.nodeName}=${it.nodeValue}" }
            .sorted()
    return (listOf(tagName) + values).joinToString(" ")
}

private fun checkBackupRules(
    application: Element,
    backupRules: Map<String, List<String>>,
    attribute: String,
    resource: String,
): List<String> {
    if (application.getAttribute("android:$attribute") != "@xml/$resource") {
        return listOf("does not set android:$attribute to @xml/$resource")
    }
    val files = backupRules["$resource.xml"].orEmpty()
    val expectedRoot = if (attribute == "dataExtractionRules") "data-extraction-rules" else "full-backup-content"
    return if (files.isEmpty()) {
        listOf("missing XML for @xml/$resource")
    } else {
        files.flatMap { xml ->
            val root = parseXml(xml)
            when {
                root.tagName != expectedRoot -> {
                    listOf("unexpected root in @xml/$resource")
                }

                expectedRoot == "full-backup-content" -> {
                    exclusionViolations(root)
                }

                else -> {
                    listOf("cloud-backup", "device-transfer").flatMap { name ->
                        val section = root.directChildren(name).singleOrNull()
                        if (section == null) listOf("must define one $name section") else exclusionViolations(section)
                    }
                }
            }
        }
    }
}

private fun exclusionViolations(section: Element): List<String> {
    val excludedDomains =
        section
            .directChildren("exclude")
            .filter { it.getAttribute("path").let { path -> path.isEmpty() || path == "." } }
            .map { it.getAttribute("domain") }
    return (backupDomains - excludedDomains.toSet()).map { "${section.tagName} does not exclude all of $it" }
}

private fun parseXml(xml: String): Element =
    DocumentBuilderFactory
        .newInstance()
        .newDocumentBuilder()
        .parse(xml.byteInputStream())
        .documentElement

private fun Element.directChildren(tag: String): List<Element> = children(tag).filter { it.parentNode == this }

private fun Element.children(tag: String): List<Element> =
    getElementsByTagName(tag).let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }

private fun Element.androidName(): String = getAttribute("android:name")

private fun Element.isExported(): Boolean =
    when (getAttribute("android:exported")) {
        "true" -> true
        "false" -> false
        else -> children("intent-filter").isNotEmpty()
    }
