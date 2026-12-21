package dk.rohden.denz

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.device.ThemeApplier
import dk.rohden.denz.data.user.LocalUserInitializer
import javax.inject.Inject

@HiltAndroidApp
class DenzApplication : Application() {
    @Inject
    lateinit var localUserInitializer: LocalUserInitializer

    @Inject
    lateinit var themeApplier: ThemeApplier

    @Inject
    lateinit var devicePreferencesRepository: DevicePreferencesRepository

    override fun onCreate() {
        super.onCreate()
        installStrictMode()
        themeApplier.start()
        localUserInitializer.initialize()
    }
}
