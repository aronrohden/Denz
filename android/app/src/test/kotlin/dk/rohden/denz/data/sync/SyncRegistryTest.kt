package dk.rohden.denz.data.sync

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import assertk.assertions.isNotEqualTo
import dk.rohden.denz.testing.contract
import dk.rohden.denz.testing.noteType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.io.File

private const val SCHEMAS = "schemas/dk.rohden.denz.data.db.DenzDatabase"
private const val MAX_FIELDS = 100
private const val MAX_ROW_BYTES = 32 * 1024

/** The registry against the database, the contract shared with the backend and the backend's limits. */
class SyncRegistryTest {
    private val registry = SyncRegistry()

    private val latestSchema =
        File(SCHEMAS)
            .listFiles()
            .orEmpty()
            .maxBy { it.nameWithoutExtension.toInt() }
            .readText()

    @Test
    fun everyStoredTableAndFieldIsRegistered() {
        assertThat(registrationViolations(latestSchema, registry)).isEmpty()
    }

    @Test
    fun anUnregisteredTableIsCaughtAndNamed() {
        val schema =
            schemaWith(table("user_profile", "display_name" to "TEXT"), table("muscle_group", "name" to "TEXT"))

        assertThat(registrationViolations(schema, SyncRegistry(registry.types.take(1))))
            .containsExactly("muscle_group is not registered for sync")
    }

    @Test
    fun anUnregisteredFieldIsCaughtAndNamed() {
        val schema = schemaWith(table("user_profile", "display_name" to "TEXT", "nickname" to "TEXT"))

        assertThat(registrationViolations(schema, SyncRegistry(registry.types.take(1))))
            .containsExactly("user_profile.nickname is not registered for sync")
    }

    @Test
    fun aFieldWithoutAColumnOrWithAnotherTypeIsCaught() {
        val schema = schemaWith(table("user_profile", "display_name" to "INTEGER"))
        val registered =
            registry.types.first().let { profile ->
                profile.copy(fields = profile.fields + FieldSpec("height", FieldKind.REAL, nullable = true))
            }

        assertThat(registrationViolations(schema, SyncRegistry(listOf(registered))))
            .containsExactly(
                "user_profile.display_name is not TEXT",
                "user_profile.height has no column",
            )
    }

    @Test
    fun theRegistryIsTheContract() {
        val declared =
            Json
                .parseToJsonElement(contract("sync-types.json").readText())
                .jsonObject
                .getValue("types")
                .jsonArray
                .map { it.jsonObject.toType() }

        assertThat(registry.types.associateBy { it.code }).isEqualTo(declared.associateBy { it.code })
        assertThat(registry.version).isEqualTo(SyncRegistry(declared).version)
    }

    // The backend computes the version from the contract file; its fixture records the result.
    @Test
    fun theVersionIsTheOneTheBackendComputes() {
        val response = Json.parseToJsonElement(contract("fixtures/sync/push-response.json").readText())

        assertThat(registry.version).isEqualTo(response.jsonObject.string("registryVersion"))
        assertThat(SyncRegistry(registry.types + noteType).version).isNotEqualTo(registry.version)
    }

    @Test
    fun noTypeCanExceedTheLimitsOfTheBackend() {
        registry.types.forEach { type ->
            assertThat(type.fields.size).isLessThanOrEqualTo(MAX_FIELDS)
            assertThat(worstRowBytes(type)).isLessThanOrEqualTo(MAX_ROW_BYTES)
        }
    }

    private fun worstRowBytes(type: SyncEntityType): Int {
        val number = Long.MIN_VALUE.toString().length
        val envelope = 200 + type.code.length
        return envelope +
            type.fields.sumOf { field ->
                val value =
                    when (field.kind) {
                        // A code point is at most four bytes of UTF-8.
                        FieldKind.TEXT -> checkNotNull(field.maxLength) { "${field.name} has no limit" } * 4

                        FieldKind.CODE, FieldKind.REF -> 36

                        else -> number
                    }
                field.name.length + value + number + 20
            }
    }

    private fun JsonObject.toType() =
        SyncEntityType(
            code = string("code"),
            singleton = getValue("singleton").jsonPrimitive.boolean,
            fields =
                getValue("fields").jsonArray.map { element ->
                    val field = element.jsonObject
                    FieldSpec(
                        name = field.string("name"),
                        kind = FieldKind.valueOf(field.string("kind").uppercase()),
                        nullable = field.getValue("nullable").jsonPrimitive.boolean,
                        maxLength = field["maxLength"]?.jsonPrimitive?.int,
                        min = field["min"]?.jsonPrimitive?.content?.toBigDecimal(),
                        max = field["max"]?.jsonPrimitive?.content?.toBigDecimal(),
                        multiline = field["multiline"]?.jsonPrimitive?.boolean == true,
                    )
                },
        )

    private fun JsonObject.string(name: String) = getValue(name).jsonPrimitive.content
}

private val sqliteTypes =
    mapOf(
        FieldKind.TEXT to "TEXT",
        FieldKind.CODE to "TEXT",
        FieldKind.REF to "TEXT",
        FieldKind.INTEGER to "INTEGER",
        FieldKind.REAL to "REAL",
        FieldKind.BOOLEAN to "INTEGER",
        FieldKind.INSTANT to "INTEGER",
    )

/** A synced field is a column with a `_changed_at` partner; every such column of every synced table is registered. */
private fun registrationViolations(
    schema: String,
    registry: SyncRegistry,
): List<String> {
    val entities =
        Json
            .parseToJsonElement(schema)
            .jsonObject
            .getValue("database")
            .jsonObject
            .getValue("entities")
            .jsonArray
            .map { it.jsonObject }
    val columnsByTable =
        entities.associate { entity ->
            entity.text("tableName") to
                entity
                    .getValue("fields")
                    .jsonArray
                    .map { it.jsonObject }
                    .associateBy { it.text("columnName") }
        }
    val synced = columnsByTable - nonSyncedTables
    val unregisteredTables = synced.keys.filter { registry.find(it) == null }.map { "$it is not registered for sync" }
    return unregisteredTables +
        registry.types.filter { it.table in synced }.flatMap { fieldViolations(it, synced.getValue(it.table)) }
}

private fun fieldViolations(
    type: SyncEntityType,
    columns: Map<String, JsonObject>,
): List<String> {
    val stamped = columns.keys.filter { "${it}_changed_at" in columns }
    val unregistered = stamped - type.fields.map { it.name }.toSet()
    return unregistered.map { "${type.table}.$it is not registered for sync" } +
        type.fields.mapNotNull { field ->
            val column = columns[field.name]
            val notNull = column?.get("notNull")?.jsonPrimitive?.boolean == true
            when {
                column == null || field.name !in stamped -> "has no column"
                column.text("affinity") != sqliteTypes.getValue(field.kind) -> "is not ${sqliteTypes[field.kind]}"
                notNull == field.nullable -> "has another nullability"
                else -> null
            }?.let { "${type.table}.${field.name} $it" }
        }
}

private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

private fun schemaWith(vararg tables: JsonElement): String = """{"database":{"entities":[${tables.joinToString()}]}}"""

private fun table(
    name: String,
    vararg fields: Pair<String, String>,
): JsonElement {
    val columns =
        fields.flatMap { (field, affinity) ->
            listOf(
                """{"columnName":"$field","affinity":"$affinity","notNull":false}""",
                """{"columnName":"${field}_changed_at","affinity":"INTEGER","notNull":true}""",
            )
        }
    return Json.parseToJsonElement("""{"tableName":"$name","fields":[${columns.joinToString()}]}""")
}
