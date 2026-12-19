package dk.rohden.denz

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import dk.rohden.denz.data.user.LocalUserInitializer
import javax.inject.Inject

@HiltAndroidApp
class DenzApplication : Application() {
    @Inject
    lateinit var localUserInitializer: LocalUserInitializer

    override fun onCreate() {
        super.onCreate()
        installStrictMode()
        localUserInitializer.initialize()
    }
}
