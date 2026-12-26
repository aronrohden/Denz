package dk.rohden.denz.data.sync

/** The merge rules of the server and of this device. Times are epoch milliseconds. */
object SyncMerge {
    const val CLOCK_TOLERANCE_MILLIS = 60_000L

    /**
     * The server's merge, which the backend runs too; both pass `backend/contracts/merge-vectors.json`. Returns the
     * [stored] instance when [incoming] changes nothing.
     */
    fun merge(
        stored: SyncRow?,
        incoming: SyncRow,
        serverTime: Long,
    ): SyncRow {
        val deletedAt = incoming.deletedAt
        val createdAt = stored?.createdAt ?: clamp(incoming.createdAt, serverTime)
        return when {
            stored?.deletedAt != null -> {
                stored
            }

            deletedAt != null -> {
                incoming.copy(createdAt = createdAt, deletedAt = clamp(deletedAt, serverTime), fields = emptyMap())
            }

            else -> {
                val fields = mergedFields(stored?.fields.orEmpty(), incoming.fields, serverTime)
                if (stored != null && fields == stored.fields) {
                    stored
                } else {
                    incoming.copy(createdAt = createdAt, fields = fields)
                }
            }
        }
    }

    private fun mergedFields(
        stored: Map<String, SyncField>,
        incoming: Map<String, SyncField>,
        serverTime: Long,
    ): Map<String, SyncField> {
        val fields = stored.toMutableMap()
        for ((name, field) in incoming) {
            val time = timeToStore(fields[name], field, serverTime) ?: continue
            fields[name] = field.copy(t = time)
        }
        return fields
    }

    // The time the incoming value is stored with, or null when nothing is written.
    private fun timeToStore(
        current: SyncField?,
        incoming: SyncField,
        serverTime: Long,
    ): Long? =
        when {
            !isAhead(incoming.t, serverTime) -> incoming.t.takeIf { current == null || it > current.t }

            current == null -> serverTime

            // A guarded time moves with the server's clock, so a resent value must not count as a newer change.
            incoming.v == current.v -> null

            // After the stored time too, which can be ahead of the server itself: an edit made after seeing it wins.
            else -> maxOf(serverTime, current.t + 1)
        }

    private fun isAhead(
        time: Long,
        serverTime: Long,
    ): Boolean = time > serverTime + CLOCK_TOLERANCE_MILLIS

    private fun clamp(
        time: Long,
        serverTime: Long,
    ): Long = if (isAhead(time, serverTime)) serverTime else time

    /** A row this device does not have yet. It is stored clean. */
    fun received(
        type: SyncEntityType,
        id: String,
        server: SyncRow,
    ): LocalRow =
        LocalRow(
            id = id,
            createdAt = server.createdAt,
            deletedAt = server.deletedAt,
            localRevision = 1,
            syncedRevision = 1,
            // A deletion marker has no values, and an older app version may not have sent every field.
            fields = type.fields.associate { it.name to (server.fields[it.name] ?: SyncField(it.emptyValue(), 0)) },
        )

    /** The stored row after a pulled [server] row. */
    fun applyPulled(
        type: SyncEntityType,
        local: LocalRow,
        server: SyncRow,
    ): LocalRow {
        fun mergedFields(): LocalRow {
            val fields =
                local.fields.mapValues { (name, field) ->
                    server.fields[name]?.takeIf { it.t >= wireTime(type, local, field) } ?: field
                }
            val merged = local.copy(fields = fields)
            val equalsServer =
                fields.all { (name, field) ->
                    val time = wireTime(type, merged, field)
                    server.fields[name]?.let { it == field.copy(t = time) } ?: (time == 0L)
                }
            return local.updated(null, fields, clean = equalsServer)
        }

        return when {
            server.deletedAt != null -> {
                val pendingDelete = local.deletedAt != null && local.isDirty
                local.updated(server.deletedAt, local.fields, clean = !pendingDelete)
            }

            // A local deletion is kept, and stays to be sent.
            local.deletedAt != null -> {
                local
            }

            else -> {
                mergedFields()
            }
        }
    }

    /**
     * The stored row after the server's answer to [sent]. A field that did not change since it was sent takes the
     * server's time also when that is earlier, which is how a clamped time is adopted.
     */
    fun acknowledge(
        type: SyncEntityType,
        local: LocalRow,
        sent: SyncRow,
        sentRevision: Long,
        server: SyncRow,
    ): LocalRow {
        val unchanged = local.localRevision == sentRevision

        fun answered(
            name: String,
            field: SyncField,
        ): SyncField {
            val answer = server.fields[name] ?: return field
            val time = wireTime(type, local, field)
            return if (sent.fields[name] == field.copy(t = time) || answer.t >= time) answer else field
        }

        return when {
            server.deletedAt != null -> {
                local.updated(server.deletedAt, local.fields, clean = unchanged)
            }

            // Deleted after it was sent.
            local.deletedAt != null -> {
                local
            }

            else -> {
                local.updated(null, local.fields.mapValues { (name, field) -> answered(name, field) }, unchanged)
            }
        }
    }

    private fun LocalRow.updated(
        deletedAt: Long?,
        fields: Map<String, SyncField>,
        clean: Boolean,
    ): LocalRow {
        val changed = deletedAt != this.deletedAt || fields != this.fields
        val revision = if (changed) localRevision + 1 else localRevision
        return copy(
            deletedAt = deletedAt,
            fields = fields,
            localRevision = revision,
            syncedRevision = if (clean) revision else syncedRevision,
        )
    }

    private fun FieldSpec.emptyValue(): Any? =
        when {
            nullable -> null

            // A required number with a lower limit starts there, so that the row can still be sent.
            kind == FieldKind.INTEGER || kind == FieldKind.INSTANT -> min?.toLong() ?: 0L

            kind == FieldKind.REAL -> 0.0

            kind == FieldKind.BOOLEAN -> false

            else -> ""
        }
}
