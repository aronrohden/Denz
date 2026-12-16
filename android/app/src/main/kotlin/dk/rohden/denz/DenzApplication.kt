package dk.rohden.denz

import android.app.Application

class DenzApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        installStrictMode()
    }
}
