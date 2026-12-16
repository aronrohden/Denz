package dk.rohden.denz.testing

import android.app.UiAutomation
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import androidx.core.content.getSystemService
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.ExternalResource

private const val ROTATION_TIMEOUT_MILLIS = 5_000L
private const val ROTATION_POLL_MILLIS = 50L

/** Rotates the device for a test and puts it back in portrait, with auto-rotate as it was, afterwards. */
class DeviceRotationRule : ExternalResource() {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var autoRotateWasOn: Boolean? = null

    /** [rotation] is a `Surface.ROTATION_*` value; the matching `UiAutomation.ROTATION_FREEZE_*` shares its value. */
    fun rotateTo(rotation: Int) {
        if (autoRotateWasOn == null) {
            autoRotateWasOn =
                Settings.System.getInt(
                    instrumentation.targetContext.contentResolver,
                    Settings.System.ACCELEROMETER_ROTATION,
                ) ==
                1
        }
        freezeAt(rotation)
    }

    override fun after() {
        val wasOn = autoRotateWasOn ?: return
        freezeAt(UiAutomation.ROTATION_FREEZE_0)
        if (wasOn) instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
    }

    private fun freezeAt(rotation: Int) {
        instrumentation.uiAutomation.setRotation(rotation)
        val display =
            instrumentation.targetContext.getSystemService<DisplayManager>()!!.getDisplay(Display.DEFAULT_DISPLAY)
        val deadline = SystemClock.uptimeMillis() + ROTATION_TIMEOUT_MILLIS
        while (display.rotation != rotation) {
            check(SystemClock.uptimeMillis() < deadline) { "Display did not reach rotation $rotation" }
            SystemClock.sleep(ROTATION_POLL_MILLIS)
        }
        instrumentation.waitForIdleSync()
    }
}
