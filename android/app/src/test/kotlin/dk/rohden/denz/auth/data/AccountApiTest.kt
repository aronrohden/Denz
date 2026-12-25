package dk.rohden.denz.auth.data

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import dk.rohden.denz.data.api.AccountApi
import dk.rohden.denz.data.api.model.MeResponse
import dk.rohden.denz.data.network.denzHttpClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.TlsVersion
import org.junit.After
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import java.io.IOException
import java.io.InterruptedIOException
import java.time.Duration
import java.util.concurrent.TimeUnit

class AccountApiTest {
    private val server = MockWebServer()

    // The test server speaks plain HTTP, which the app's client refuses.
    private val plainHttpClient =
        denzHttpClient()
            .newBuilder()
            .connectionSpecs(
                listOf(ConnectionSpec.CLEARTEXT),
            ).build()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    @Test
    fun aValidAnswerIsReadAndTheTokenIsSent() =
        runTest {
            answer(200, """{"userId":"account-a","hasCloudData":true,"added":"later"}""")

            val me = api(plainHttpClient).getMe()

            assertThat(me).isEqualTo(MeResponse(userId = "account-a", hasCloudData = true))
            val request = server.takeRequest()
            assertThat(request.url.encodedPath).isEqualTo("/api/me")
            assertThat(request.headers["Authorization"]).isEqualTo("Bearer token")
        }

    @Test
    fun aRefusedTokenFails() =
        runTest {
            answer(401, "")

            val failure = failure(api(plainHttpClient))

            assertThat(failure).isInstanceOf(HttpException::class)
            assertThat((failure as HttpException).code()).isEqualTo(401)
        }

    @Test
    fun aMalformedBodyFails() =
        runTest {
            answer(200, "<html>")

            assertThat(failure(api(plainHttpClient))).isInstanceOf(SerializationException::class)
        }

    @Test
    fun aBodyWithoutAllPropertiesFails() =
        runTest {
            answer(200, """{"userId":"account-a"}""")

            assertThat(failure(api(plainHttpClient))).isInstanceOf(SerializationException::class)
        }

    @Test
    fun aSlowAnswerTimesOut() =
        runTest {
            server.enqueue(MockResponse.Builder().headersDelay(5, TimeUnit.SECONDS).build())
            val impatient = plainHttpClient.newBuilder().callTimeout(Duration.ofMillis(200)).build()

            assertThat(failure(api(impatient))).isInstanceOf(InterruptedIOException::class)
        }

    @Test
    fun theAppsClientGivesACallFifteenSecondsAndTenToConnect() {
        val client = denzHttpClient()

        assertThat(client.callTimeoutMillis).isEqualTo(15_000)
        assertThat(client.connectTimeoutMillis).isEqualTo(10_000)
    }

    @Test
    fun theAppsClientSpeaksOnlyTls12AndNewer() {
        val specs = denzHttpClient().connectionSpecs

        assertThat(specs).containsExactly(ConnectionSpec.MODERN_TLS)
        assertThat(specs.single().tlsVersions.orEmpty()).containsExactly(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)
    }

    @Test
    fun plainHttpIsRefusedAndNoTokenIsSent() =
        runTest {
            answer(200, """{"userId":"account-a","hasCloudData":false}""")

            assertThat(failure(api(denzHttpClient()))).isInstanceOf(IOException::class)
            assertThat(server.requestCount).isEqualTo(0)
        }

    private fun answer(
        code: Int,
        body: String,
    ) = server.enqueue(
        MockResponse
            .Builder()
            .code(code)
            .body(body)
            .addHeader("Content-Type", "application/json")
            .build(),
    )

    private fun api(client: OkHttpClient): AccountApi =
        HttpAccountApiFactory(client, server.url("/api/").toString()).create("token")

    private suspend fun failure(api: AccountApi): Throwable =
        checkNotNull(
            runCatching {
                api.getMe()
            }.exceptionOrNull(),
        )
}
