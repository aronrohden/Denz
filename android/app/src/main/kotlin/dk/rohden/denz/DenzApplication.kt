package dk.rohden.denz

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import dk.rohden.denz.auth.data.AccountRepository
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

    // Reads the stored account link early, so Profile shows it in its first frame. It starts no sign-in work.
    @Inject
    lateinit var accountRepository: AccountRepository

    override fun onCreate() {
        super.onCreate()
        installStrictMode()
        themeApplier.start()
        localUserInitializer.initialize()
    }
}
