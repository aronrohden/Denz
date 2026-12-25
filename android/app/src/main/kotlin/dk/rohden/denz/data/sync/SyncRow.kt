package dk.rohden.denz.data.sync

/** A value and its change time in epoch milliseconds. The value is a String, Long, Double, Boolean or null. */
data class SyncField(
    val v: Any?,
    val t: Long,
)

/** One item as it travels, independent of the wire format. */
data class SyncRow(
    val type: String,
    val id: String,
    val createdAt: Long,
    val deletedAt: Long?,
    val fields: Map<String, SyncField>,
)

/** One stored row of a synced table, with the change times as stored. */
data class LocalRow(
    val id: String,
    val createdAt: Long,
    val deletedAt: Long?,
    val localRevision: Long,
    val syncedRevision: Long,
    val fields: Map<String, SyncField>,
) {
    val isDirty: Boolean get() = localRevision > syncedRevision
}
