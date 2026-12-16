package dk.rohden.denz.testing

import org.junit.rules.ExternalResource

/** Switches the system dark theme for a test and restores the device's own setting afterwards. */
class SystemNightModeRule : ExternalResource() {
    private var original: String? = null

    fun setDarkTheme(dark: Boolean) {
        if (original == null) original = shell("cmd uimode night").substringAfter(": ")
        shell("cmd uimode night ${if (dark) "yes" else "no"}")
    }

    override fun after() {
        original?.let { shell("cmd uimode night $it") }
    }
}
