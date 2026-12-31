package dk.rohden.denz.designsystem

import android.app.Activity
import android.app.Application
import android.app.LocaleManager
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.LocaleList

/** Launch argument of a journey: the language tag the app runs in, such as "da-DK". */
private const val LANGUAGE_ARGUMENT = "fakeLanguage"

/**
 * Sets the app's own language in the e2e build, as Android's settings do. Maestro cannot change a device's language,
 * and this leaves the device as it is: clearing the app's state resets it. A provider runs before any activity.
 */
class FakeAppLanguage : ContentProvider() {
    override fun onCreate(): Boolean {
        val application = context?.applicationContext as? Application ?: return false
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(
                    activity: Activity,
                    savedInstanceState: Bundle?,
                ) = applyLanguage(activity)

                override fun onActivityStarted(activity: Activity) = Unit

                override fun onActivityResumed(activity: Activity) = Unit

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivityStopped(activity: Activity) = Unit

                override fun onActivitySaveInstanceState(
                    activity: Activity,
                    outState: Bundle,
                ) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
        return true
    }

    private fun applyLanguage(activity: Activity) {
        val language = activity.intent.getStringExtra(LANGUAGE_ARGUMENT) ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val manager = activity.getSystemService(LocaleManager::class.java)
        val locales = LocaleList.forLanguageTags(language)
        if (manager.applicationLocales != locales) manager.applicationLocales = locales
    }

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<String>?,
    ): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<String>?,
    ): Int = 0
}
