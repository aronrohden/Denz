package dk.rohden.denz.sync.data

import dk.rohden.denz.data.sync.FieldKind
import dk.rohden.denz.data.sync.SyncEntityType
import dk.rohden.denz.data.sync.SyncField
import dk.rohden.denz.data.sync.SyncRow
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import dk.rohden.denz.data.api.model.SyncField as WireField
import dk.rohden.denz.data.api.model.SyncRow as WireRow

internal fun SyncRow.toApi(): WireRow =
    WireRow(
        type = type,
        id = id,
        createdAt = createdAt,
        deletedAt = deletedAt,
        fields = fields.mapValues { (_, field) -> WireField(v = field.v.toJson(), t = field.t) },
    )

/** Pulled data is untrusted: fields this version does not know, or with a value of another kind, are left out. */
internal fun WireRow.toSyncRow(type: SyncEntityType): SyncRow =
    SyncRow(
        type = this.type,
        id = id,
        createdAt = createdAt,
        deletedAt = deletedAt,
        fields =
            buildMap {
                type.fields.forEach { spec ->
                    val field = fields[spec.name] ?: return@forEach
                    val value = field.v?.takeUnless { it is JsonNull }
                    val read = value?.valueOf(spec.kind)
                    if (read != null || (value == null && spec.nullable)) put(spec.name, SyncField(read, field.t))
                }
            },
    )

private fun Any?.toJson(): JsonPrimitive =
    when (this) {
        null -> JsonNull
        is String -> JsonPrimitive(this)
        is Boolean -> JsonPrimitive(this)
        is Number -> JsonPrimitive(this)
        else -> error("Not a synced value")
    }

private fun JsonPrimitive.valueOf(kind: FieldKind): Any? =
    when (kind) {
        FieldKind.TEXT, FieldKind.CODE, FieldKind.REF -> content.takeIf { isString }
        FieldKind.INTEGER, FieldKind.INSTANT -> longOrNull.takeUnless { isString }
        FieldKind.REAL -> doubleOrNull.takeUnless { isString }
        FieldKind.BOOLEAN -> booleanOrNull.takeUnless { isString }
    }
