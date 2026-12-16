package dk.rohden.denz.manifest

import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

private val allowedPermissions = setOf("dk.rohden.denz.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")

fun releaseManifestViolations(manifestXml: String): List<String> {
    val manifest =
        DocumentBuilderFactory
            .newInstance()
            .newDocumentBuilder()
            .parse(manifestXml.byteInputStream())
            .documentElement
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

private fun Element.children(tag: String): List<Element> =
    getElementsByTagName(tag).let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }

private fun Element.androidName(): String = getAttribute("android:name")

private fun Element.isExported(): Boolean =
    when (getAttribute("android:exported")) {
        "true" -> true
        "false" -> false
        else -> children("intent-filter").isNotEmpty()
    }
