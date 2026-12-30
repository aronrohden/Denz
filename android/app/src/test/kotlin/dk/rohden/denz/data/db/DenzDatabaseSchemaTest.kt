package dk.rohden.denz.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import assertk.assertions.isNull
import dk.rohden.denz.data.sync.nonSyncedTables
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class DenzDatabaseSchemaTest {
    @Test
    fun committedRoomSchemaFollowsTheSyncReadyConvention() {
        val schema = File("schemas/dk.rohden.denz.data.db.DenzDatabase/10.json").readText()
        val entities = JSONObject(schema).getJSONObject("database").getJSONArray("entities")
        val tables = (0 until entities.length()).map { entities.getJSONObject(it).getString("tableName") }.toSet()

        assertThat(schemaViolations(schema)).isEmpty()
        assertThat(JSONObject(schema).getJSONObject("database").getInt("version")).isEqualTo(10)
        assertThat(tables)
            .isEqualTo(
                setOf(
                    "user_profile",
                    "user_preferences",
                    "sync_state",
                    "sync_rejection",
                    "muscle_group",
                    "equipment",
                    "variation",
                    "exercise",
                    "exercise_equipment_option",
                    "gym",
                    "gym_equipment",
                    "gym_plate",
                    "program",
                    "program_phase",
                    "program_day",
                    "program_session",
                    "program_block",
                    "program_set",
                    "program_run",
                    "schedule_decision",
                    "workout_log",
                    "workout_exercise",
                    "workout_set",
                    "machine_setting_note",
                ),
            )
    }

    @Test
    fun scheduleDecisionHasItsDesignFieldsAndLookupIndexes() {
        val schema = JSONObject(File("schemas/dk.rohden.denz.data.db.DenzDatabase/10.json").readText())
        val entity =
            schema
                .getJSONObject("database")
                .getJSONArray("entities")
                .let { entities ->
                    (0 until entities.length())
                        .map(entities::getJSONObject)
                        .single { it.getString("tableName") == "schedule_decision" }
                }
        val columns =
            entity.getJSONArray("fields").let { fields ->
                (0 until fields.length()).map { fields.getJSONObject(it).getString("columnName") }.toSet()
            }
        assertThat(
            columns.containsAll(
                setOf(
                    "program_id",
                    "run_id",
                    "kind",
                    "phase_id",
                    "iteration",
                    "day_id",
                    "session_id",
                    "target_day",
                    "before_phase_id",
                    "before_iteration",
                    "before_day_id",
                    "decided_day",
                ),
            ),
        ).isEqualTo(true)
        val indexes =
            entity.getJSONArray("indices").let { values ->
                (0 until values.length())
                    .map {
                        values
                            .getJSONObject(
                                it,
                            ).getJSONArray("columnNames")
                            .getString(0)
                    }.toSet()
            }
        assertThat(indexes).isEqualTo(setOf("program_id", "run_id"))
    }

    @Test
    fun dataOfVersionOneIsKeptAndNotYetSynced() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val path = context.getDatabasePath(MIGRATED).also { it.parentFile?.mkdirs() }
            val schema =
                JSONObject(File("schemas/dk.rohden.denz.data.db.DenzDatabase/1.json").readText())
                    .getJSONObject("database")
            SQLiteDatabase.openOrCreateDatabase(path, null).use { database ->
                val entities = schema.getJSONArray("entities")
                (0 until entities.length()).map(entities::getJSONObject).forEach {
                    database.execSQL(it.getString("createSql").replace("\${TABLE_NAME}", it.getString("tableName")))
                }
                val setup = schema.getJSONArray("setupQueries")
                (0 until setup.length()).forEach { database.execSQL(setup.getString(it)) }
                database.execSQL(
                    "INSERT INTO user_profile (id, created_at, updated_at, local_revision, display_name, " +
                        "display_name_changed_at) VALUES ('profile', 1, 2, 2, 'Aron', 2)",
                )
                database.version = 1
            }

            // Opening runs the migration and checks the result against the entities.
            val migrated = Room.databaseBuilder(context, DenzDatabase::class.java, MIGRATED).build()
            try {
                val profile = checkNotNull(migrated.userProfileDao().findLive())
                assertThat(profile.displayName).isEqualTo("Aron")
                assertThat(profile.syncedRevision).isEqualTo(0L)
                assertThat(migrated.syncStateDao().find()).isNull()
                assertThat(migrated.syncStateDao().rejections()).isEmpty()
            } finally {
                migrated.close()
            }
        }

    @Test
    fun schemaMissingRequiredMetadataIsRejected() {
        val violations =
            schemaViolations(
                sampleSchema(fields = sampleFields().filterNot { it.getString("columnName") == "created_at" }),
            )

        assertThat(violations).isNotEmpty()
        assertThat(violations.joinToString()).contains("created_at")
    }

    @Test
    fun schemaWithIncorrectTypesNullabilityPrimaryKeyOrRevisionDefaultIsRejected() {
        val brokenFields =
            sampleFields().map { field ->
                when (field.getString("columnName")) {
                    "id" -> field.put("notNull", false)
                    "updated_at" -> field.put("affinity", "TEXT")
                    "deleted_at" -> field.put("notNull", true)
                    "local_revision" -> field.put("notNull", false)
                    "synced_revision" -> field.put("defaultValue", "1")
                    else -> field
                }
            }
        val violations =
            schemaViolations(
                sampleSchema(
                    fields = brokenFields,
                    primaryKey = JSONArray().put("updated_at"),
                ),
            )

        assertThat(violations).isNotEmpty()
        assertThat(violations.joinToString()).contains("synced_revision")
        assertThat(violations.joinToString()).contains("primary key")
    }

    @Test
    fun schemaMissingOrMisTypingAFieldStampPartnerIsRejected() {
        val missingPartner =
            sampleSchema(
                fields =
                    sampleFields().filterNot {
                        it.getString("columnName") ==
                            "label_changed_at"
                    },
            )
        val wrongPartnerType =
            sampleSchema(
                fields =
                    sampleFields().map { field ->
                        if (field.getString("columnName") ==
                            "label_changed_at"
                        ) {
                            field.put("affinity", "TEXT")
                        } else {
                            field
                        }
                    },
            )
        val nullablePartner =
            sampleSchema(
                fields =
                    sampleFields().map { field ->
                        if (field.getString("columnName") == "label_changed_at") field.put("notNull", false) else field
                    },
            )

        assertThat(schemaViolations(missingPartner)).isNotEmpty()
        assertThat(schemaViolations(wrongPartnerType)).isNotEmpty()
        assertThat(schemaViolations(nullablePartner)).isNotEmpty()
    }
}

private const val MIGRATED = "migrated.db"

private fun schemaViolations(schemaText: String): List<String> {
    val entities = JSONObject(schemaText).getJSONObject("database").getJSONArray("entities")
    if (entities.length() == 0) return listOf("database has no tables")
    return (0 until entities.length()).flatMap { index -> entityViolations(entities.getJSONObject(index)) }
}

private fun entityViolations(entity: JSONObject): List<String> {
    val table = entity.getString("tableName")
    if (table in nonSyncedTables) return emptyList()
    val fieldsArray = entity.getJSONArray("fields")
    val fields =
        (0 until fieldsArray.length())
            .map { fieldsArray.getJSONObject(it) }
            .associateBy { it.getString("columnName") }
    val primaryKeyColumns =
        entity
            .getJSONObject("primaryKey")
            .getJSONArray("columnNames")
            .let { columns -> (0 until columns.length()).map(columns::getString) }

    return metadataViolations(table, fields) +
        primaryKeyViolations(table, primaryKeyColumns) +
        fieldStampViolations(table, fields)
}

private fun metadataViolations(
    table: String,
    fields: Map<String, JSONObject>,
): List<String> =
    buildList {
        META_COLUMNS.forEach { (column, expected) ->
            val field = fields[column]
            if (field == null) {
                add("$table is missing $column")
            } else {
                if (field.optString("affinity") != expected.affinity) add("$table.$column has the wrong type")
                if (field.optBoolean("notNull") != expected.notNull) add("$table.$column has the wrong nullability")
                if (column == "synced_revision" && field.optString("defaultValue") != "0") {
                    add("$table.synced_revision must default to 0")
                }
            }
        }
    }

private fun primaryKeyViolations(
    table: String,
    primaryKeyColumns: List<String>,
): List<String> =
    if (primaryKeyColumns == listOf("id")) {
        emptyList()
    } else {
        listOf("$table must use id as its primary key")
    }

private fun fieldStampViolations(
    table: String,
    fields: Map<String, JSONObject>,
): List<String> =
    buildList {
        fields.keys
            .filterNot { it in META_COLUMNS || it.endsWith("_changed_at") }
            .forEach { valueColumn ->
                if ("${valueColumn}_changed_at" !in fields) add("$table.$valueColumn is missing its field stamp")
            }
        fields.values
            .filter { it.getString("columnName").endsWith("_changed_at") }
            .forEach { fieldStamp ->
                val column = fieldStamp.getString("columnName")
                if (fieldStamp.optString("affinity") != "INTEGER") add("$table.$column must be INTEGER")
                if (!fieldStamp.optBoolean("notNull")) add("$table.$column must be NOT NULL")
            }
    }

private fun sampleSchema(
    fields: List<JSONObject> = sampleFields(),
    primaryKey: JSONArray = JSONArray().put("id"),
): String {
    val entity =
        JSONObject()
            .put("tableName", "sample")
            .put("fields", JSONArray(fields))
            .put("primaryKey", JSONObject().put("columnNames", primaryKey))
    return JSONObject().put("database", JSONObject().put("entities", JSONArray().put(entity))).toString()
}

private fun sampleFields(): List<JSONObject> =
    listOf(
        schemaField("id", "TEXT", true),
        schemaField("created_at", "INTEGER", true),
        schemaField("updated_at", "INTEGER", true),
        schemaField("deleted_at", "INTEGER", false),
        schemaField("local_revision", "INTEGER", true),
        schemaField("synced_revision", "INTEGER", true, "0"),
        schemaField("label", "TEXT", true),
        schemaField("label_changed_at", "INTEGER", true),
    )

private fun schemaField(
    name: String,
    affinity: String,
    notNull: Boolean,
    defaultValue: String? = null,
): JSONObject =
    JSONObject()
        .put("columnName", name)
        .put("affinity", affinity)
        .put("notNull", notNull)
        .apply { defaultValue?.let { put("defaultValue", it) } }

private data class ExpectedColumn(
    val affinity: String,
    val notNull: Boolean,
)

private val META_COLUMNS =
    mapOf(
        "id" to ExpectedColumn("TEXT", true),
        "created_at" to ExpectedColumn("INTEGER", true),
        "updated_at" to ExpectedColumn("INTEGER", true),
        "deleted_at" to ExpectedColumn("INTEGER", false),
        "local_revision" to ExpectedColumn("INTEGER", true),
        "synced_revision" to ExpectedColumn("INTEGER", true),
    )
