package dk.rohden.denz.data.sync

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.math.BigDecimal
import java.security.MessageDigest
import javax.inject.Inject

enum class FieldKind {
    TEXT,
    CODE,
    REF,
    INTEGER,
    REAL,
    BOOLEAN,
    INSTANT,
}

/** A synced field. Its [name] is both the column and the wire name. */
data class FieldSpec(
    val name: String,
    val kind: FieldKind,
    val nullable: Boolean = false,
    val maxLength: Int? = null,
    val min: BigDecimal? = null,
    val max: BigDecimal? = null,
    /** A text that may hold line breaks. */
    val multiline: Boolean = false,
)

/** A synced table. A [singleton] has one row per account, whose wire id is [SINGLETON_ID]. */
data class SyncEntityType(
    val code: String,
    val singleton: Boolean,
    val fields: List<FieldSpec>,
) {
    val table: String get() = code
}

const val SINGLETON_ID = "self"

/** Tables of device-local bookkeeping. Every other table must be in [SyncRegistry]. */
val nonSyncedTables = setOf("sync_state", "sync_rejection")

/**
 * The synced types, in the order they are pushed. A new synced table is added here and, with the same declaration, to
 * `backend/contracts/sync-types.json`.
 */
class SyncRegistry(
    val types: List<SyncEntityType>,
) {
    @Inject
    constructor() : this(denzTypes)

    /** As the backend computes it: the SHA-256 of the declarations in canonical JSON. */
    val version: String = sha256(canonicalForm().toString())

    fun find(code: String): SyncEntityType? = types.firstOrNull { it.code == code }

    // Object members in ordinal order, types by code, fields by name, absent members left out.
    private fun canonicalForm(): JsonElement =
        buildJsonObject {
            put(
                "types",
                buildJsonArray {
                    types.sortedBy { it.code }.forEach { type ->
                        add(
                            buildJsonObject {
                                put("code", type.code)
                                put("fields", buildJsonArray { type.fields.sortedBy { it.name }.forEach { add(it) } })
                                put("singleton", type.singleton)
                            },
                        )
                    }
                },
            )
        }

    private fun kotlinx.serialization.json.JsonArrayBuilder.add(field: FieldSpec) =
        add(
            buildJsonObject {
                put("kind", field.kind.name.lowercase())
                field.max?.let { put("max", JsonPrimitive(it)) }
                field.maxLength?.let { put("maxLength", it) }
                field.min?.let { put("min", JsonPrimitive(it)) }
                if (field.multiline) put("multiline", true)
                put("name", field.name)
                put("nullable", field.nullable)
            },
        )

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}

private val denzTypes =
    listOf(
        SyncEntityType(
            code = "user_profile",
            singleton = true,
            fields = listOf(FieldSpec("display_name", FieldKind.TEXT, nullable = true, maxLength = 40)),
        ),
        SyncEntityType(
            code = "user_preferences",
            singleton = true,
            fields =
                listOf(
                    FieldSpec("weight_unit", FieldKind.CODE),
                    FieldSpec("distance_unit", FieldKind.CODE),
                    FieldSpec("pb_min_reps_default", FieldKind.INTEGER, min = BigDecimal(1), max = BigDecimal(50)),
                    FieldSpec("recovery_mode", FieldKind.CODE),
                    FieldSpec("cross_program_recovery", FieldKind.BOOLEAN),
                    FieldSpec("show_default_exercises", FieldKind.BOOLEAN),
                    FieldSpec("show_default_programs", FieldKind.BOOLEAN),
                    FieldSpec("default_gym_id", FieldKind.REF, nullable = true),
                    FieldSpec("auto_finish_inactivity", FieldKind.BOOLEAN),
                    FieldSpec(
                        "auto_finish_inactivity_seconds",
                        FieldKind.REAL,
                        min = BigDecimal(1_800),
                        max = BigDecimal(43_200),
                    ),
                    FieldSpec("auto_finish_midnight", FieldKind.BOOLEAN),
                    FieldSpec("auto_finish_new_start", FieldKind.BOOLEAN),
                ),
        ),
        SyncEntityType(
            code = "muscle_group",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("name", FieldKind.TEXT, maxLength = 40),
                    FieldSpec("recovery_seconds", FieldKind.REAL, min = BigDecimal(0), max = BigDecimal(604_800)),
                    FieldSpec("archived", FieldKind.BOOLEAN),
                    FieldSpec("default_key", FieldKind.TEXT, nullable = true, maxLength = 100),
                ),
        ),
        SyncEntityType(
            code = "equipment",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("name", FieldKind.TEXT, maxLength = 40),
                    FieldSpec("default_convention", FieldKind.CODE),
                    FieldSpec(
                        "default_increment_kg",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(50),
                    ),
                    FieldSpec("show_in_name", FieldKind.BOOLEAN),
                    FieldSpec("archived", FieldKind.BOOLEAN),
                    FieldSpec("default_key", FieldKind.TEXT, nullable = true, maxLength = 100),
                ),
        ),
        SyncEntityType(
            code = "variation",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("name", FieldKind.TEXT, maxLength = 40),
                    FieldSpec("archived", FieldKind.BOOLEAN),
                    FieldSpec("default_key", FieldKind.TEXT, nullable = true, maxLength = 100),
                ),
        ),
        SyncEntityType(
            code = "exercise",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("movement", FieldKind.TEXT, maxLength = 60),
                    FieldSpec("variation_1_id", FieldKind.REF, nullable = true),
                    FieldSpec("variation_2_id", FieldKind.REF, nullable = true),
                    FieldSpec("also_known_as", FieldKind.TEXT, nullable = true, maxLength = 200),
                    FieldSpec("icon", FieldKind.CODE, nullable = true),
                    FieldSpec("tracking_type", FieldKind.CODE),
                    FieldSpec("primary_muscle_id", FieldKind.REF, nullable = true),
                    FieldSpec("secondary_muscle_id", FieldKind.REF, nullable = true),
                    FieldSpec("tertiary_muscle_id", FieldKind.REF, nullable = true),
                    FieldSpec("cooldown_seconds", FieldKind.REAL, min = BigDecimal(0), max = BigDecimal(600)),
                    FieldSpec("archived", FieldKind.BOOLEAN),
                    FieldSpec("default_key", FieldKind.TEXT, nullable = true, maxLength = 100),
                ),
        ),
        SyncEntityType(
            code = "exercise_equipment_option",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("exercise_id", FieldKind.REF),
                    FieldSpec("equipment_id", FieldKind.REF),
                    FieldSpec("convention", FieldKind.CODE),
                    FieldSpec("position", FieldKind.INTEGER, min = BigDecimal(0), max = BigDecimal(10_000)),
                    FieldSpec(
                        "pb_min_reps",
                        FieldKind.INTEGER,
                        nullable = true,
                        min = BigDecimal(1),
                        max = BigDecimal(50),
                    ),
                    FieldSpec(
                        "pb_min_distance_m",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(1_609_344),
                    ),
                    FieldSpec("archived", FieldKind.BOOLEAN),
                    FieldSpec("default_key", FieldKind.TEXT, nullable = true, maxLength = 100),
                ),
        ),
        SyncEntityType(
            code = "gym",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("name", FieldKind.TEXT, maxLength = 40),
                    FieldSpec("everything_available", FieldKind.BOOLEAN),
                    FieldSpec("plates_unlimited", FieldKind.BOOLEAN),
                    FieldSpec("default_key", FieldKind.TEXT, nullable = true, maxLength = 100),
                ),
        ),
        SyncEntityType(
            code = "gym_equipment",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("gym_id", FieldKind.REF),
                    FieldSpec("equipment_id", FieldKind.REF),
                    FieldSpec("available", FieldKind.BOOLEAN),
                    FieldSpec(
                        "range_from_kg",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(500),
                    ),
                    FieldSpec(
                        "range_to_kg",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(500),
                    ),
                    FieldSpec(
                        "range_step_kg",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(50),
                    ),
                    FieldSpec(
                        "bar_weight_kg",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(50),
                    ),
                ),
        ),
        SyncEntityType(
            code = "gym_plate",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("gym_id", FieldKind.REF),
                    FieldSpec("weight_kg", FieldKind.REAL, min = BigDecimal(0), max = BigDecimal(50)),
                    FieldSpec("pairs", FieldKind.INTEGER, min = BigDecimal(0), max = BigDecimal(20)),
                ),
        ),
        SyncEntityType(
            code = "program",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("name", FieldKind.TEXT, maxLength = 60),
                    FieldSpec("lifecycle", FieldKind.CODE),
                    FieldSpec("credit_name", FieldKind.TEXT, nullable = true, maxLength = 40),
                    FieldSpec("default_key", FieldKind.TEXT, nullable = true, maxLength = 100),
                ),
        ),
        SyncEntityType(
            code = "program_phase",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("program_id", FieldKind.REF),
                    FieldSpec("position", FieldKind.INTEGER, min = BigDecimal(0), max = BigDecimal(9_999)),
                    FieldSpec("name", FieldKind.TEXT, nullable = true, maxLength = 40),
                    FieldSpec("length_kind", FieldKind.CODE),
                    FieldSpec(
                        "repeat_count",
                        FieldKind.INTEGER,
                        nullable = true,
                        min = BigDecimal(2),
                        max = BigDecimal(99),
                    ),
                    FieldSpec("gap_days", FieldKind.INTEGER, min = BigDecimal(0), max = BigDecimal(90)),
                    FieldSpec("default_key", FieldKind.TEXT, nullable = true, maxLength = 100),
                ),
        ),
        SyncEntityType(
            code = "program_day",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("program_id", FieldKind.REF),
                    FieldSpec("phase_id", FieldKind.REF),
                    FieldSpec("position", FieldKind.INTEGER, min = BigDecimal(0), max = BigDecimal(9_999)),
                    FieldSpec("rest", FieldKind.BOOLEAN),
                    FieldSpec("default_key", FieldKind.TEXT, nullable = true, maxLength = 100),
                ),
        ),
        SyncEntityType(
            code = "program_session",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("program_id", FieldKind.REF),
                    FieldSpec("day_id", FieldKind.REF),
                    FieldSpec("position", FieldKind.INTEGER, min = BigDecimal(0), max = BigDecimal(9_999)),
                    FieldSpec("name", FieldKind.TEXT, nullable = true, maxLength = 40),
                    FieldSpec(
                        "time_of_day_minutes",
                        FieldKind.INTEGER,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(1_439),
                    ),
                    FieldSpec("default_key", FieldKind.TEXT, nullable = true, maxLength = 100),
                ),
        ),
        SyncEntityType(
            code = "program_block",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("program_id", FieldKind.REF),
                    FieldSpec("session_id", FieldKind.REF),
                    FieldSpec("position", FieldKind.INTEGER, min = BigDecimal(0), max = BigDecimal(9_999)),
                    FieldSpec("exercise_id", FieldKind.REF),
                    FieldSpec("option_id", FieldKind.REF, nullable = true),
                    FieldSpec("notes", FieldKind.TEXT, nullable = true, maxLength = 1_000, multiline = true),
                    FieldSpec("customised", FieldKind.BOOLEAN),
                    FieldSpec("default_key", FieldKind.TEXT, nullable = true, maxLength = 100),
                ),
        ),
        SyncEntityType(
            code = "program_set",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("program_id", FieldKind.REF),
                    FieldSpec("block_id", FieldKind.REF),
                    FieldSpec("position", FieldKind.INTEGER, min = BigDecimal(0), max = BigDecimal(9_999)),
                    FieldSpec("kind", FieldKind.CODE),
                    FieldSpec("reps", FieldKind.INTEGER, nullable = true, min = BigDecimal(1), max = BigDecimal(1_000)),
                    FieldSpec(
                        "weight_kg",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(1_000),
                    ),
                    FieldSpec(
                        "duration_seconds",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(1),
                        max = BigDecimal(86_400),
                    ),
                    FieldSpec(
                        "distance_m",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(1_000_000),
                    ),
                    FieldSpec(
                        "cooldown_seconds",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(600),
                    ),
                    FieldSpec("default_key", FieldKind.TEXT, nullable = true, maxLength = 100),
                ),
        ),
        SyncEntityType(
            code = "program_run",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("program_id", FieldKind.REF),
                    FieldSpec("start_day", FieldKind.INTEGER, min = BigDecimal.ZERO, max = BigDecimal(2_932_896)),
                ),
        ),
        SyncEntityType(
            code = "schedule_decision",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("program_id", FieldKind.REF),
                    FieldSpec("run_id", FieldKind.REF),
                    FieldSpec("kind", FieldKind.CODE),
                    FieldSpec("phase_id", FieldKind.REF, nullable = true),
                    FieldSpec("day_id", FieldKind.REF, nullable = true),
                    FieldSpec("session_id", FieldKind.REF, nullable = true),
                    FieldSpec("before_phase_id", FieldKind.REF, nullable = true),
                    FieldSpec("before_day_id", FieldKind.REF, nullable = true),
                    FieldSpec(
                        "iteration",
                        FieldKind.INTEGER,
                        nullable = true,
                        min = BigDecimal.ZERO,
                        max = BigDecimal(10_000),
                    ),
                    FieldSpec(
                        "before_iteration",
                        FieldKind.INTEGER,
                        nullable = true,
                        min = BigDecimal.ZERO,
                        max = BigDecimal(10_000),
                    ),
                    FieldSpec(
                        "target_day",
                        FieldKind.INTEGER,
                        nullable = true,
                        min = BigDecimal.ZERO,
                        max = BigDecimal(2_932_896),
                    ),
                    FieldSpec("decided_day", FieldKind.INTEGER, min = BigDecimal.ZERO, max = BigDecimal(2_932_896)),
                ),
        ),
        SyncEntityType(
            code = "workout_log",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("program_id", FieldKind.REF, nullable = true),
                    FieldSpec("run_id", FieldKind.REF, nullable = true),
                    FieldSpec("phase_id", FieldKind.REF, nullable = true),
                    FieldSpec("day_id", FieldKind.REF, nullable = true),
                    FieldSpec("session_id", FieldKind.REF, nullable = true),
                    FieldSpec(
                        "iteration",
                        FieldKind.INTEGER,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(10_000),
                    ),
                    FieldSpec("name", FieldKind.TEXT, maxLength = 60),
                    FieldSpec("program_name", FieldKind.TEXT, nullable = true, maxLength = 60),
                    FieldSpec("phase_name", FieldKind.TEXT, nullable = true, maxLength = 40),
                    FieldSpec("day_label", FieldKind.TEXT, nullable = true, maxLength = 40),
                    FieldSpec("started_at", FieldKind.INSTANT),
                    FieldSpec("zone_id", FieldKind.TEXT, maxLength = 64),
                    FieldSpec("state", FieldKind.CODE),
                    FieldSpec("finished_at", FieldKind.INSTANT, nullable = true),
                    FieldSpec("auto_finish_reason", FieldKind.CODE, nullable = true),
                    FieldSpec("review_pending", FieldKind.BOOLEAN),
                    FieldSpec("review_count", FieldKind.INTEGER, min = BigDecimal(0), max = BigDecimal(40)),
                    FieldSpec("last_activity_at", FieldKind.INSTANT),
                    FieldSpec("owner_install_id", FieldKind.TEXT, maxLength = 36),
                    FieldSpec("current_exercise_id", FieldKind.REF, nullable = true),
                    FieldSpec("gym_id", FieldKind.REF, nullable = true),
                    FieldSpec("gym_name", FieldKind.TEXT, nullable = true, maxLength = 40),
                    FieldSpec("note", FieldKind.TEXT, nullable = true, maxLength = 1_000, multiline = true),
                ),
        ),
        SyncEntityType(
            code = "workout_exercise",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("workout_id", FieldKind.REF),
                    FieldSpec("position", FieldKind.INTEGER, min = BigDecimal(0), max = BigDecimal(9_999)),
                    FieldSpec("exercise_id", FieldKind.REF),
                    FieldSpec("option_id", FieldKind.REF, nullable = true),
                    FieldSpec("planned_option_id", FieldKind.REF, nullable = true),
                    FieldSpec("block_id", FieldKind.REF, nullable = true),
                    FieldSpec("tracking_type", FieldKind.CODE),
                    FieldSpec("convention", FieldKind.CODE),
                    FieldSpec("plan_note", FieldKind.TEXT, nullable = true, maxLength = 1_000, multiline = true),
                    FieldSpec("note", FieldKind.TEXT, nullable = true, maxLength = 1_000, multiline = true),
                ),
        ),
        SyncEntityType(
            code = "workout_set",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("workout_id", FieldKind.REF),
                    FieldSpec("exercise_entry_id", FieldKind.REF),
                    FieldSpec("position", FieldKind.INTEGER, min = BigDecimal(0), max = BigDecimal(9_999)),
                    FieldSpec("kind", FieldKind.CODE),
                    FieldSpec("status", FieldKind.CODE),
                    FieldSpec(
                        "reps",
                        FieldKind.INTEGER,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(100_000),
                    ),
                    FieldSpec(
                        "weight_kg",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(10_000),
                    ),
                    FieldSpec(
                        "duration_seconds",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(604_800),
                    ),
                    FieldSpec(
                        "distance_m",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(100_000_000),
                    ),
                    FieldSpec(
                        "target_reps",
                        FieldKind.INTEGER,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(100_000),
                    ),
                    FieldSpec(
                        "target_weight_kg",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(10_000),
                    ),
                    FieldSpec(
                        "target_duration_seconds",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(604_800),
                    ),
                    FieldSpec(
                        "target_distance_m",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(100_000_000),
                    ),
                    FieldSpec(
                        "cooldown_seconds",
                        FieldKind.REAL,
                        nullable = true,
                        min = BigDecimal(0),
                        max = BigDecimal(604_800),
                    ),
                    FieldSpec("completed_at", FieldKind.INSTANT, nullable = true),
                    FieldSpec("note", FieldKind.TEXT, nullable = true, maxLength = 1_000, multiline = true),
                ),
        ),
        SyncEntityType(
            code = "machine_setting_note",
            singleton = false,
            fields =
                listOf(
                    FieldSpec("exercise_id", FieldKind.REF),
                    FieldSpec("gym_id", FieldKind.REF),
                    FieldSpec("text", FieldKind.TEXT, maxLength = 200, multiline = true),
                ),
        ),
    )
