package dk.rohden.denz.data.timer

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

private val TwoPulses = longArrayOf(0, 200, 150, 200)
private const val NO_REPEAT = -1

/** Signals the end of a rest as set on this device. */
@Singleton
class RestAlerter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val preferences: DevicePreferencesRepository,
        @IoDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        // Kept, so that it is not collected while it plays.
        private var playing: Ringtone? = null

        suspend fun alert() =
            withContext(dispatcher) {
                val chosen = preferences.observe().first()
                if (chosen.restEndVibrate) vibrate()
                val ringer = context.getSystemService(AudioManager::class.java).ringerMode
                if (chosen.restEndSound && ringer == AudioManager.RINGER_MODE_NORMAL) play()
            }

        private fun vibrate() {
            val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
            val effect = VibrationEffect.createWaveform(TwoPulses, NO_REPEAT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION))
            } else {
                // The only way to name the usage on API 31 and 32.
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, attributes(AudioAttributes.USAGE_NOTIFICATION))
            }
        }

        private fun play() {
            playing =
                RingtoneManager.getRingtone(context, Settings.System.DEFAULT_NOTIFICATION_URI)?.apply {
                    audioAttributes = attributes(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    play()
                }
        }

        private fun attributes(usage: Int) = AudioAttributes.Builder().setUsage(usage).build()
    }
