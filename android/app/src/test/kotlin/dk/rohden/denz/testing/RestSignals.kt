package dk.rohden.denz.testing

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.VibrationAttributes
import android.os.VibratorManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowVibrator
import java.util.concurrent.atomic.AtomicInteger

/**
 * Counts the sounds played. Named in `@Config(shadows = ...)` together with [RecordingRingtoneManager], as Robolectric
 * has no ringtones.
 */
@Implements(Ringtone::class)
class RecordingRingtone {
    private var attributes: AudioAttributes? = null

    @Implementation
    fun setAudioAttributes(chosen: AudioAttributes) {
        attributes = chosen
    }

    @Implementation
    fun play() {
        if (attributes?.usage == AudioAttributes.USAGE_NOTIFICATION_EVENT) plays.incrementAndGet()
    }

    companion object {
        private val plays = AtomicInteger()

        val played: Int get() = plays.get()

        /** Robolectric does not reset the shadows that a test names itself. */
        fun reset() {
            plays.set(0)
        }
    }
}

/** Gives a ringtone for the default notification sound, and for no other. */
@Implements(RingtoneManager::class)
object RecordingRingtoneManager {
    @JvmStatic
    @Implementation
    fun getRingtone(
        context: Context,
        uri: Uri,
    ): Ringtone? = Shadow.newInstanceOf(Ringtone::class.java).takeIf { uri == Settings.System.DEFAULT_NOTIFICATION_URI }
}

private fun vibrator() =
    ApplicationProvider
        .getApplicationContext<Context>()
        .getSystemService(VibratorManager::class.java)
        .defaultVibrator

/** Whether the device vibrated, as a notification, since [forgetVibrations]. */
internal fun vibratedAsNotification(): Boolean {
    val attributes = shadowOf(vibrator()).vibrationAttributesFromLastVibration as VibrationAttributes?
    return attributes?.usage == VibrationAttributes.USAGE_NOTIFICATION
}

internal fun forgetVibrations() = ShadowVibrator.reset()
