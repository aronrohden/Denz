package dk.rohden.denz.auth

import android.content.pm.PackageManager
import android.net.Uri
import android.security.NetworkSecurityPolicy
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.auth.data.MsalAuthClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import java.security.MessageDigest

/** The committed MSAL configuration on a real Android runtime. It needs no network and no tenant. */
@RunWith(AndroidJUnit4::class)
class MsalSmokeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theCommittedConfigurationStartsASingleAccountClientWithoutAnAccount() {
        val account = runBlocking { MsalAuthClient(context, Dispatchers.IO).currentAccount() }

        assertThat(account).isNull()
    }

    @Test
    fun theRedirectBelongsToTheSigningCertificateOfTheRunningApp() {
        val certificate =
            context.packageManager
                .getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo!!
                .apkContentsSigners
                .single()
                .toByteArray()
        val hash = Base64.encodeToString(MessageDigest.getInstance("SHA-1").digest(certificate), Base64.NO_WRAP)
        val config =
            context.resources
                .openRawResource(R.raw.msal_config)
                .bufferedReader()
                .use { JSONObject(it.readText()) }

        assertThat(config.getString("redirect_uri"))
            .isEqualTo("msauth://${context.packageName}/${Uri.encode(hash)}")
    }

    @Test
    fun plainHttpIsRefused() {
        assertThat(NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted).isFalse()
    }
}
