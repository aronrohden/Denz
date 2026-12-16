package dk.rohden.denz

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.provider.Settings
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import assertk.assertThat
import assertk.assertions.doesNotContain
import dk.rohden.denz.testing.screenTitle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class OfflineLaunchTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun launchInAirplaneModeShowsHomeAndTheAppDoesNotRequestInternetPermission() {
        Settings.Global.putInt(rule.activity.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 1)
        shadowOf(rule.activity.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager)
            .setActiveNetworkInfo(null)

        rule.activityRule.scenario.recreate()

        rule.screenTitle(R.string.home_title).assertExists()
        val requestedPermissions =
            rule.activity.packageManager
                .getPackageInfo(rule.activity.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions
        assertThat(requestedPermissions.orEmpty().toList()).doesNotContain(Manifest.permission.INTERNET)
    }
}
