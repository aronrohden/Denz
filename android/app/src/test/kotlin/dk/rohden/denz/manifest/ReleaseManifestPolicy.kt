package dk.rohden.denz.manifest

import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

private val allowedPermissions = setOf("dk.rohden.denz.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
private val backupDomains = setOf("root", "file", "database", "sharedpref", "external")

fun releaseManifestViolations(
    manifestXml: String,
    backupRules: Map<String, List<String>>,
): List<String> {
    val manifest = parseXml(manifestXml)
    val violations = mutableListOf<String>()

    listOf("uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-m")
        .flatMap { manifest.children(it) }
        .map { it.androidName() }
        .forEach { permission ->
            when (permission) {
                "android.permission.INTERNET" -> violations += "declares the INTERNET permission"
                !in allowedPermissions -> violations += "declares the unexpected permission $permission"
            }
        }
    val application = manifest.children("application").single()
    if (application.getAttribute("android:allowBackup") != "false") violations += "does not disable allowBackup"
    if (application.getAttribute("android:usesCleartextTraffic") == "true") violations += "enables usesCleartextTraffic"
    violations += checkBackupRules(application, backupRules, "dataExtractionRules", "data_extraction_rules")
    if (application.hasAttribute("android:fullBackupContent")) {
        violations += checkBackupRules(application, backupRules, "fullBackupContent", "backup_rules")
    }

    val allowedExported = setOf("dk.rohden.denz.MainActivity", "androidx.profileinstaller.ProfileInstallReceiver")
    listOf("activity", "activity-alias", "service", "receiver", "provider")
        .flatMap { application.children(it) }
        .filter { it.isExported() && it.androidName() !in allowedExported }
        .forEach { violations += "exports ${it.androidName()}" }
    application
        .children("receiver")
        .filter { it.androidName() == "androidx.profileinstaller.ProfileInstallReceiver" }
        .filter { it.getAttribute("android:permission") != "android.permission.DUMP" }
        .forEach { violations += "does not guard ${it.androidName()} with android.permission.DUMP" }
    return violations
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
