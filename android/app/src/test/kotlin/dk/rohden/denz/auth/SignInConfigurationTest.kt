package dk.rohden.denz.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotEqualTo
import assertk.assertions.isTrue
import assertk.assertions.matches
import dk.rohden.denz.BuildConfig
import dk.rohden.denz.R
import dk.rohden.denz.auth.data.forwardsMsalLog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.net.URLEncoder
import java.util.Properties

@RunWith(RobolectricTestRunner::class)
class SignInConfigurationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val properties = Properties().apply { File("auth/dev.properties").reader().use(::load) }
    private val config: JsonObject =
        Json
            .parseToJsonElement(
                context.resources
                    .openRawResource(R.raw.msal_config)
                    .bufferedReader()
                    .use { it.readText() },
            ).jsonObject

    @Test
    fun theRedirectMatchesTheCommittedKeystoreCertificate() {
        val hash = committedSignatureHash()

        assertThat(properties.getProperty("signatureHash")).isEqualTo(hash)
        assertThat(config.string("redirect_uri"))
            .isEqualTo("msauth://dk.rohden.denz/${URLEncoder.encode(hash, "UTF-8")}")
    }

    @Test
    fun theSettingsHoldRealWellFormedValuesInsteadOfPlaceholders() {
        val tenantId = properties.getProperty("tenantId")
        val clientId = properties.getProperty("clientId")
        val apiClientId = properties.getProperty("apiScope").removePrefix("api://").removeSuffix("/Data.ReadWrite")

        listOf(tenantId, clientId, apiClientId).forEach { id ->
            assertThat(id).matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            assertThat(id).isNotEqualTo("00000000-0000-0000-0000-000000000000")
        }
        assertThat(properties.getProperty("apiScope")).isEqualTo("api://$apiClientId/Data.ReadWrite")
        assertThat(apiClientId).isNotEqualTo(clientId)
        assertThat(properties.getProperty("tenantSubdomain")).matches(Regex("[a-z0-9]+"))
        assertThat(properties.getProperty("apiBaseUrl")).matches(Regex("https://[a-z0-9-]+\\.azurewebsites\\.net/api/"))
        assertThat(properties.getProperty("signatureHash")).isEqualTo(committedSignatureHash())
    }

    @Test
    fun onlyTheRedirectOfThisPackageAndCertificateReachesTheApp() {
        assertThat(receivers("msauth://dk.rohden.denz/${Uri.encode(committedSignatureHash())}"))
            .containsExactly("com.microsoft.identity.client.BrowserTabActivity")
        assertThat(receivers("msauth://dk.rohden.denz/AAAAAAAAAAAAAAAAAAAAAAAAAAA%3D").isEmpty()).isTrue()
        assertThat(receivers("msauth://com.example/${Uri.encode(committedSignatureHash())}").isEmpty()).isTrue()
    }

    @Test
    fun msalUsesTheBrowserAndOneAccountOfTheCustomerTenant() {
        val tenant = properties.getProperty("tenantId")
        val authority = config["authorities"]!!.jsonArray.single().jsonObject

        assertThat(config.string("client_id")).isEqualTo(properties.getProperty("clientId"))
        assertThat(config.string("account_mode")).isEqualTo("SINGLE")
        assertThat(config.string("authorization_user_agent")).isEqualTo("DEFAULT")
        assertThat(config["broker_redirect_uri_registered"]!!.jsonPrimitive.boolean).isFalse()
        assertThat(authority.string("type")).isEqualTo("CIAM")
        assertThat(authority.string("authority_url"))
            .isEqualTo("https://${properties.getProperty("tenantSubdomain")}.ciamlogin.com/$tenant")
        assertThat(BuildConfig.API_SCOPE).isEqualTo(properties.getProperty("apiScope"))
        assertThat(BuildConfig.API_BASE_URL).isEqualTo(properties.getProperty("apiBaseUrl"))
        assertThat(BuildConfig.API_BASE_URL.startsWith("https://")).isTrue()
    }

    @Test
    fun msalLogsErrorsOnlyAndNeverPersonalData() {
        val logging = config["logging"]!!.jsonObject

        assertThat(logging.string("log_level")).isEqualTo("ERROR")
        assertThat(logging["pii_enabled"]!!.jsonPrimitive.boolean).isFalse()
        assertThat(logging["logcat_enabled"]!!.jsonPrimitive.boolean).isFalse()
        assertThat(forwardsMsalLog(debugBuild = true, containsPii = false)).isTrue()
        assertThat(forwardsMsalLog(debugBuild = true, containsPii = true)).isFalse()
        assertThat(forwardsMsalLog(debugBuild = false, containsPii = false)).isFalse()
    }

    private fun receivers(uri: String): List<String> {
        val intent =
            Intent(Intent.ACTION_VIEW, Uri.parse(uri))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .setPackage(context.packageName)
        return context.packageManager.queryIntentActivities(intent, 0).map { it.activityInfo.name }
    }

    private fun JsonObject.string(key: String): String = getValue(key).jsonPrimitive.content
}
