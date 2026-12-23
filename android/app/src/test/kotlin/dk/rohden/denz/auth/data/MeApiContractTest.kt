package dk.rohden.denz.auth.data

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import dk.rohden.denz.BuildConfig
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.elementDescriptors
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import retrofit2.http.GET
import retrofit2.http.Header
import java.io.File
import java.net.URI

/** [MeApi] against the committed description of the Denz API. */
class MeApiContractTest {
    private val document =
        Json.parseToJsonElement(File(checkNotNull(System.getProperty("denz.openApi"))).readText())
    private val method = MeApi::class.java.declaredMethods.single { it.name == "me" }
    private val operation =
        document["paths"][
            URI(BuildConfig.API_BASE_URL).path + checkNotNull(method.getAnnotation(GET::class.java)).value,
        ]["get"]

    @Test
    fun thePathAndMethodRequireABearerTokenInTheAuthorizationHeader() {
        val requirements = operation["security"].jsonArray.flatMap { it.jsonObject.keys }

        assertThat(requirements).containsExactly("bearer")
        assertThat(document["components"]["securitySchemes"]["bearer"]["scheme"].jsonPrimitive.content)
            .isEqualTo("bearer")
        val header =
            method.parameterAnnotations
                .first()
                .filterIsInstance<Header>()
                .single()
        assertThat(header.value).isEqualTo("Authorization")
    }

    @Test
    fun theResponsePropertiesAreThoseOfMeResponse() {
        val reference =
            operation["responses"]["200"]["content"]["application/json"]["schema"]["\$ref"].jsonPrimitive.content
        val schema = document["components"]["schemas"][reference.substringAfterLast('/')]
        val descriptor = MeResponse.serializer().descriptor
        val expected =
            descriptor.elementNames.zip(descriptor.elementDescriptors) { name, element ->
                name to
                    when (element.kind) {
                        PrimitiveKind.STRING -> "string"
                        PrimitiveKind.BOOLEAN -> "boolean"
                        else -> error("no contract type for ${element.kind}")
                    }
            }

        val properties = schema["properties"].jsonObject.map { it.key to it.value["type"].jsonPrimitive.content }
        assertThat(properties.toMap()).isEqualTo(expected.toMap())
        assertThat(schema["required"].jsonArray.map { it.jsonPrimitive.content })
            .containsExactlyInAnyOrder(*descriptor.elementNames.toList().toTypedArray())
    }

    private operator fun JsonElement.get(name: String): JsonElement =
        checkNotNull(jsonObject[name]) { "the API description has no $name" }
}
