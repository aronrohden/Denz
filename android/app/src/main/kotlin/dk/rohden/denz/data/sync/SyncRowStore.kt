package dk.rohden.denz.data.sync

import android.database.Cursor
import dk.rohden.denz.data.db.DenzDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map
import javax.inject.Inject

private const val DIRTY = "local_revision > synced_revision"

/** A row that is not synced, at its latest local write. */
data class DirtyRow(
    val type: String,
    val id: String,
    val revision: Long,
)

/**
 * Reads and writes the rows of any registered table by its declared columns, tombstones included. Table and column
 * names come from [SyncRegistry] only. Apart from [dirtyRows], every call belongs inside a transaction of the caller.
 */
class SyncRowStore
    @Inject
    constructor(
        private val database: DenzDatabase,
    ) {
        private val sql get() = database.openHelper.writableDatabase

        fun find(
            type: SyncEntityType,
            id: String,
        ): LocalRow? = first(type, "id = ?", arrayOf(id))

        fun findLive(type: SyncEntityType): LocalRow? = first(type, "deleted_at IS NULL", emptyArray())

        /** The rows that are not synced, again after every change to a table of [types]. */
        fun dirtyRows(types: List<SyncEntityType>): Flow<Set<DirtyRow>> =
            database.invalidationTracker
                .createFlow(*types.map { it.table }.toTypedArray())
                .conflate()
                .map { types.flatMapTo(mutableSetOf(), ::dirtyRowsOf) }

        private fun dirtyRowsOf(type: SyncEntityType): List<DirtyRow> =
            sql.query("SELECT id, local_revision FROM `${type.table}` WHERE $DIRTY").use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(DirtyRow(type.code, cursor.getString(0), cursor.getLong(1)))
                }
            }

        /** Passes the rows that are not synced to [accept] until it returns false. */
        fun forEachDirty(
            type: SyncEntityType,
            accept: (LocalRow) -> Boolean,
        ) {
            sql.query("SELECT * FROM `${type.table}` WHERE $DIRTY").use { cursor ->
                while (cursor.moveToNext()) {
                    if (!accept(cursor.toRow(type))) return
                }
            }
        }

        fun insert(
            type: SyncEntityType,
            row: LocalRow,
        ) {
            val columns = columnValues(row) + ("id" to row.id) + ("created_at" to row.createdAt)
            val names = (columns.keys + "updated_at").joinToString { "`$it`" }
            val marks = List(columns.size + 1) { "?" }.joinToString()
            sql.execSQL(
                "INSERT INTO `${type.table}` ($names) VALUES ($marks)",
                (columns.values + row.latestTime()).toTypedArray(),
            )
        }

        /** Keeps the id and creation time; the update time never moves backwards. */
        fun update(
            type: SyncEntityType,
            row: LocalRow,
        ) {
            val columns = columnValues(row)
            val assignments = columns.keys.joinToString { "`$it` = ?" }
            sql.execSQL(
                "UPDATE `${type.table}` SET $assignments, updated_at = MAX(updated_at, ?) WHERE id = ?",
                (columns.values + row.latestTime() + row.id).toTypedArray(),
            )
        }

        fun markSynced(
            type: SyncEntityType,
            id: String,
            revision: Long,
        ) {
            sql.execSQL("UPDATE `${type.table}` SET synced_revision = ? WHERE id = ?", arrayOf<Any>(revision, id))
        }

        /**
         * Moves a deletion time that is ahead of [now] back to it. Stored, so that a later run counts the same undo
         * window. It is not a change to send.
         */
        fun limitDeletionTime(
            type: SyncEntityType,
            id: String,
            now: Long,
        ) {
            sql.execSQL(
                "UPDATE `${type.table}` SET deleted_at = MIN(deleted_at, ?) WHERE id = ?",
                arrayOf<Any>(now, id),
            )
        }

        /** Makes every row of the table count as not synced. */
        fun resetSynced(type: SyncEntityType) {
            sql.execSQL("UPDATE `${type.table}` SET synced_revision = 0")
        }

        private fun first(
            type: SyncEntityType,
            where: String,
            arguments: Array<String>,
        ): LocalRow? =
            sql.query("SELECT * FROM `${type.table}` WHERE $where LIMIT 1", arguments).use { cursor ->
                if (cursor.moveToFirst()) cursor.toRow(type) else null
            }
    }

private fun columnValues(row: LocalRow): Map<String, Any?> =
    buildMap {
        put("deleted_at", row.deletedAt)
        put("local_revision", row.localRevision)
        put("synced_revision", row.syncedRevision)
        row.fields.forEach { (name, field) ->
            put(name, if (field.v is Boolean) (if (field.v) 1L else 0L) else field.v)
            put("${name}_changed_at", field.t)
        }
    }

private fun LocalRow.latestTime(): Long =
    maxOf(
        createdAt,
        deletedAt ?: 0,
        fields.values.maxOfOrNull { it.t } ?: 0,
    )

private fun Cursor.toRow(type: SyncEntityType): LocalRow {
    fun index(column: String) = getColumnIndexOrThrow(column)

    fun long(column: String) = getLong(index(column))

    return LocalRow(
        id = getString(index("id")),
        createdAt = long("created_at"),
        deletedAt = index("deleted_at").let { if (isNull(it)) null else getLong(it) },
        localRevision = long("local_revision"),
        syncedRevision = long("synced_revision"),
        fields =
            type.fields.associate {
                it.name to SyncField(value(index(it.name), it.kind), long("${it.name}_changed_at"))
            },
    )
}

private fun Cursor.value(
    column: Int,
    kind: FieldKind,
): Any? =
    when {
        isNull(column) -> null
        kind == FieldKind.INTEGER || kind == FieldKind.INSTANT -> getLong(column)
        kind == FieldKind.REAL -> getDouble(column)
        kind == FieldKind.BOOLEAN -> getLong(column) != 0L
        else -> getString(column)
    }
