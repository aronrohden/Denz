package dk.rohden.denz.settings.data

import android.content.Context
import androidx.annotation.RawRes
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.R
import dk.rohden.denz.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
enum class Licence(
    @RawRes val text: Int,
) {
    @SerialName("apache-2.0")
    APACHE_2_0(R.raw.licence_apache_2_0),

    @SerialName("ofl-1.1-fraunces")
    OFL_1_1_FRAUNCES(R.raw.licence_ofl_1_1_fraunces),

    @SerialName("ofl-1.1-inter")
    OFL_1_1_INTER(R.raw.licence_ofl_1_1_inter),

    @SerialName("mit-microsoft")
    MIT_MICROSOFT(R.raw.licence_mit_microsoft),

    @SerialName("mit-slf4j")
    MIT_SLF4J(R.raw.licence_mit_slf4j),

    @SerialName("android-sdk")
    ANDROID_SDK(R.raw.licence_android_sdk),
}

/** A bundled third-party component; [identifier] is a version-free Maven pattern or a bundled asset path. */
@Serializable
data class LicensedComponent(
    val name: String,
    val identifier: String,
    val licence: Licence,
)

fun parseLicencesIndex(json: String): List<LicensedComponent> = Json.decodeFromString(json)

@Singleton
class LicencesRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) {
        private val mutex = Mutex()
        private var components: List<LicensedComponent>? = null

        suspend fun components(): List<LicensedComponent> =
            mutex.withLock {
                components ?: withContext(ioDispatcher) {
                    parseLicencesIndex(readRaw(R.raw.third_party_licences))
                }.also { components = it }
            }

        suspend fun component(identifier: String): LicensedComponent? =
            components().firstOrNull {
                it.identifier ==
                    identifier
            }

        suspend fun licenceText(licence: Licence): String = withContext(ioDispatcher) { readRaw(licence.text) }

        private fun readRaw(
            @RawRes resource: Int,
        ): String =
            context.resources
                .openRawResource(resource)
                .bufferedReader()
                .use { it.readText() }
    }
