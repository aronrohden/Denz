package dk.rohden.denz.sync.data

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import dk.rohden.denz.auth.data.AuthException
import dk.rohden.denz.data.api.SyncApi
import dk.rohden.denz.data.api.model.SyncPullResponse
import dk.rohden.denz.data.api.model.SyncPushRequest
import dk.rohden.denz.data.api.model.SyncPushResponse
import dk.rohden.denz.data.network.denzHttpClient
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.OTHER_ACCOUNT_ID
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.contract
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Call
import okhttp3.ConnectionSpec
import okhttp3.EventListener
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.HttpException
import java.io.IOException
import java.io.InterruptedIOException
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// A null value and a null deletion time have to be sent, or the server refuses the request.
private const val NULL_ROW =
    """{"rows":[{"type":"user_profile","id":"self","createdAt":1,"deletedAt":null,""" +
        """"fields":{"display_name":{"v":null,"t":2}}}]}"""

/** The generated client against the shared fixtures, and the sync client with its token against a test server. */
@RunWith(RobolectricTestRunner::class)
class SyncApiTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val web = MockWebServer()
    private lateinit var device: SyncDevice

    @Before
    fun open() {
        web.start()
        device = SyncDevice(folder.root, FakeSyncServer(MutableClock()))
    }

    @After
    fun close() {
        device.close()
        web.close()
    }

    @Test
    fun everyCommittedFixtureIsReadAndWrittenAsItIs() {
        val serializers: Map<String, KSerializer<*>> =
            mapOf(
                "pull-response.json" to SyncPullResponse.serializer(),
                "push-request.json" to SyncPushRequest.serializer(),
                "push-response.json" to SyncPushResponse.serializer(),
            )
        val fixtures =
            contract("fixtures/sync")
                .listFiles()
                .orEmpty()
                .associateBy { it.name }

        assertThat(fixtures.keys).containsExactlyInAnyOrder(*serializers.keys.toTypedArray())
        fixtures.forEach { (name, file) ->
            val text = file.readText()

            assertThat(rewritten(serializers.getValue(name), text), name).isEqualTo(Json.parseToJsonElement(text))
        }
    }

    // Strict, so that a property the client does not know fails.
    private fun <T> rewritten(
        serializer: KSerializer<T>,
        text: String,
    ) = Json.encodeToJsonElement(serializer, Json.decodeFromString(serializer, text))

    @Test
    fun aPushSendsNullValuesAndTheTokenOfTheAccount() =
        runTest {
            answer(200, contract("fixtures/sync/push-response.json").readText())

            val response = api().pushSyncRows(Json.decodeFromString(SyncPushRequest.serializer(), NULL_ROW))

            assertThat(response.results.size).isEqualTo(3)
            val request = web.takeRequest()
            assertThat(request.url.encodedPath).isEqualTo("/api/sync/push")
            assertThat(request.headers["Authorization"]).isEqualTo("Bearer token-silent")
            assertThat(Json.parseToJsonElement(request.body!!.utf8())).isEqualTo(Json.parseToJsonElement(NULL_ROW))
        }

    @Test
    fun aPullSendsTheCursorAndPageSize() =
        runTest {
            answer(200, contract("fixtures/sync/pull-response.json").readText())

            val page = api().pullSyncRows("abc", 100)

            assertThat(page.rows.map { it.type }).containsExactly("user_preferences", "user_profile")
            val url = web.takeRequest().url
            assertThat(url.encodedPath).isEqualTo("/api/sync/pull")
            assertThat(url.encodedQuery).isEqualTo("cursor=abc&limit=100")
        }

    @Test
    fun refusedAndOversizedRequestsFailWithTheirStatus() =
        runTest {
            listOf(400, 413).forEach { status ->
                answer(status, "")

                assertThat(httpFailure(api()).code()).isEqualTo(status)
            }
            assertThat(web.requestCount).isEqualTo(2)
        }

    @Test
    fun anUnavailableServerIsNotAskedAgainAtOnce() =
        runTest {
            web.enqueue(
                MockResponse
                    .Builder()
                    .code(503)
                    .addHeader("Retry-After", "5")
                    .build(),
            )

            val failure = httpFailure(api())

            assertThat(failure.code()).isEqualTo(503)
            assertThat(failure.response()?.headers()?.get("Retry-After")).isEqualTo("5")
            assertThat(web.requestCount).isEqualTo(1)
        }

    @Test
    fun aRefusedTokenIsRenewedOnce() =
        runTest {
            answer(401, "")
            answer(200, contract("fixtures/sync/pull-response.json").readText())

            api().pullSyncRows()

            assertThat(web.takeRequest().headers["Authorization"]).isEqualTo("Bearer token-silent")
            assertThat(web.takeRequest().headers["Authorization"]).isEqualTo("Bearer token-renewed")
            assertThat(device.fixture.auth.forcedRefreshes.value).isEqualTo(1)
        }

    @Test
    fun theRefusedAnswerIsClosedBeforeTheTokenIsRenewed() =
        runTest {
            web.enqueue(
                MockResponse
                    .Builder()
                    .code(401)
                    .body("refused")
                    .build(),
            )
            answer(200, contract("fixtures/sync/pull-response.json").readText())
            val closed = AtomicInteger()
            val closedAtRenewal = mutableListOf<Int>()
            val watched =
                client()
                    .newBuilder()
                    .eventListener(
                        object : EventListener() {
                            override fun responseBodyEnd(
                                call: Call,
                                byteCount: Long,
                            ) {
                                closed.incrementAndGet()
                            }
                        },
                    ).build()
            val api = api(client = watched)
            device.fixture.auth.onForcedRefresh = { closedAtRenewal += closed.get() }

            api.pullSyncRows()

            assertThat(closedAtRenewal).containsExactly(1)
        }

    @Test
    fun aRefusedRenewedTokenIsPassedOn() =
        runTest {
            answer(401, "")
            answer(401, "")

            assertThat(httpFailure(api()).code()).isEqualTo(401)
            assertThat(web.requestCount).isEqualTo(2)
        }

    @Test
    fun aRenewalThatNeedsSignInPassesTheRefusalOn() =
        runTest {
            val api = api()
            var requests = 0
            web.dispatcher =
                refusingAndThen {
                    requests++
                    device.fixture.auth.silentFailure = AuthException.UiRequired()
                }

            assertThat(httpFailure(api).code()).isEqualTo(401)
            assertThat(requests).isEqualTo(1)
        }

    @Test
    fun aRenewalThatFailsOfflineIsNotARefusal() =
        runTest {
            val api = api()
            web.dispatcher = refusingAndThen { device.fixture.auth.silentFailure = AuthException.Network() }

            assertFailure { api.pullSyncRows() }.isInstanceOf(IOException::class)
        }

    @Test
    fun noRequestIsSentWithTheTokenOfAnotherAccount() =
        runTest {
            val api = api(accountId = OTHER_ACCOUNT_ID)

            assertFailure { api.pullSyncRows() }.isInstanceOf(IOException::class)
            assertThat(web.requestCount).isEqualTo(0)
        }

    @Test
    fun theTokenDoesNotFollowARedirectElsewhere() =
        runTest {
            val elsewhere = MockWebServer()
            elsewhere.start()
            elsewhere.use {
                elsewhere.enqueue(
                    MockResponse
                        .Builder()
                        .code(200)
                        .body(contract("fixtures/sync/pull-response.json").readText())
                        .build(),
                )
                web.enqueue(
                    MockResponse
                        .Builder()
                        .code(307)
                        .addHeader(
                            "Location",
                            elsewhere
                                .url("/api/sync/pull")
                                .newBuilder()
                                .host("127.0.0.1")
                                .build(),
                        ).build(),
                )

                api().pullSyncRows()

                assertThat(elsewhere.takeRequest().headers["Authorization"]).isNull()
            }
        }

    @Test
    fun aSlowAnswerTimesOut() =
        runTest {
            web.enqueue(MockResponse.Builder().headersDelay(5, TimeUnit.SECONDS).build())
            val impatient = client().newBuilder().readTimeout(Duration.ofMillis(200)).build()

            val api = api(client = impatient)

            assertFailure { api.pullSyncRows() }.isInstanceOf(InterruptedIOException::class)
        }

    @Test
    fun aMalformedBodyFails() =
        runTest {
            val api = api()
            listOf("<html>", """{"rows":[]}""").forEach { body ->
                answer(200, body)

                assertFailure { api.pullSyncRows() }.isInstanceOf(SerializationException::class)
            }
        }

    private suspend fun api(
        accountId: String = ACCOUNT_ID,
        client: OkHttpClient = client(),
    ): SyncApi {
        if (device.fixture.auth.cached == null) device.signIn()
        return HttpSyncApiFactory(client, device.fixture.repository, web.url("/api/").toString()).create(accountId)
    }

    // The test server speaks plain HTTP, which the app's client refuses.
    private fun client() =
        denzHttpClient()
            .newBuilder()
            .connectionSpecs(listOf(ConnectionSpec.CLEARTEXT))
            .build()

    private fun refusingAndThen(change: () -> Unit) =
        object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest): MockResponse {
                change()
                return MockResponse.Builder().code(401).build()
            }
        }

    private fun answer(
        code: Int,
        body: String,
    ) = web.enqueue(
        MockResponse
            .Builder()
            .code(code)
            .body(body)
            .addHeader("Content-Type", "application/json")
            .build(),
    )

    private suspend fun httpFailure(api: SyncApi): HttpException =
        runCatching { api.pullSyncRows() }.exceptionOrNull() as HttpException
}
