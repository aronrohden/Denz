package dk.rohden.denz.data.network

import kotlinx.serialization.json.Json
import okhttp3.ConnectionSpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.time.Duration

private val ConnectTimeout = Duration.ofSeconds(10)
private val CallTimeout = Duration.ofSeconds(15)
private val ApiJson = Json { ignoreUnknownKeys = true }

/** The app's one HTTP client. It has no cache and no logging, and it refuses plain HTTP and TLS below 1.2. */
fun denzHttpClient(): OkHttpClient =
    OkHttpClient
        .Builder()
        .connectTimeout(ConnectTimeout)
        .callTimeout(CallTimeout)
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
        .followSslRedirects(false)
        .build()

fun denzRetrofit(
    baseUrl: String,
    client: OkHttpClient,
): Retrofit =
    Retrofit
        .Builder()
        // The generated paths start with api/, as in the API description.
        .baseUrl(baseUrl.removeSuffix("api/"))
        .client(client)
        .addConverterFactory(ApiJson.asConverterFactory("application/json".toMediaType()))
        .build()
