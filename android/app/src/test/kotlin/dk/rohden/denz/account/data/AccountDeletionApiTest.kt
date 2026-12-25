package dk.rohden.denz.account.data

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import dk.rohden.denz.data.api.model.AccountDeletionRequest
import dk.rohden.denz.data.network.denzHttpClient
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.ConnectionSpec
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.HttpException

/** The deletion operation with the token of the account, against a test server. */
@RunWith(RobolectricTestRunner::class)
class AccountDeletionApiTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val web = MockWebServer()
    private lateinit var device: SyncDevice

    @Before
    fun open() {
        web.start()
        device = SyncDevice(folder.root, FakeSyncServer(MutableClock()))
        runBlocking { device.signIn() }
    }

    @After
    fun close() {
        device.close()
        web.close()
    }

    @Test
    fun theCallCarriesTheAccountsTokenAndTheConfirmation() =
        runBlocking {
            web.enqueue(
                MockResponse
                    .Builder()
                    .code(202)
                    .addHeader("Content-Type", "application/json")
                    .body("""{"status":"inProgress"}""")
                    .build(),
            )

            val response = api().deleteAccount(AccountDeletionRequest("delete-my-account"))

            assertThat(response.status).isEqualTo("inProgress")
            val request = web.takeRequest()
            assertThat(request.url.encodedPath).isEqualTo("/api/account/deletion")
            assertThat(request.headers["Authorization"]).isEqualTo("Bearer token-silent")
            assertThat(request.body?.utf8()).isEqualTo("""{"confirm":"delete-my-account"}""")
        }

    @Test
    fun aTokenRefusedAlsoAfterRenewalIsPassedOn() =
        runBlocking {
            repeat(2) { web.enqueue(MockResponse.Builder().code(401).build()) }

            assertFailure { api().deleteAccount(AccountDeletionRequest("delete-my-account")) }
                .isInstanceOf(HttpException::class)

            assertThat(List(2) { web.takeRequest().headers["Authorization"] })
                .containsExactly("Bearer token-silent", "Bearer token-renewed")
        }

    private fun api() =
        HttpAccountDeletionApiFactory(
            denzHttpClient().newBuilder().connectionSpecs(listOf(ConnectionSpec.CLEARTEXT)).build(),
            device.fixture.repository,
            web.url("/api/").toString(),
        ).create(ACCOUNT_ID)
}
