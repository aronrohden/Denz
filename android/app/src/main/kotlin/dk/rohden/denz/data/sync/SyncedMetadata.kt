package dk.rohden.denz.data.sync

import java.time.Instant

interface SyncedRecord {
    val id: String
    val createdAt: Instant
    val updatedAt: Instant
    val deletedAt: Instant?
    val localRevision: Long
    val syncedRevision: Long
}

data class SyncedMetadata(
    override val id: String,
    override val createdAt: Instant,
    override val updatedAt: Instant,
    override val deletedAt: Instant?,
    override val localRevision: Long,
    override val syncedRevision: Long,
) : SyncedRecord

data class FieldChange(
    val changedAt: Instant,
    val metadata: SyncedMetadata,
)

fun newSyncedMetadata(
    id: String,
    now: Instant,
): SyncedMetadata =
    SyncedMetadata(
        id = id,
        createdAt = now,
        updatedAt = now,
        deletedAt = null,
        localRevision = 1,
        syncedRevision = 0,
    )

fun stamp(
    previous: Instant,
    now: Instant,
): Instant {
    val previousMillis = previous.toEpochMilli()
    val nowMillis = now.toEpochMilli()
    return Instant.ofEpochMilli(maxOf(nowMillis, previousMillis + 1))
}

fun <T> changeField(
    metadata: SyncedMetadata,
    previousValue: T,
    newValue: T,
    previousChangedAt: Instant,
    now: Instant,
): FieldChange? {
    if (previousValue == newValue) return null

    val changedAt = stamp(previousChangedAt, now)
    val updatedAt = maxOf(stamp(metadata.updatedAt, now), changedAt)
    return FieldChange(
        changedAt = changedAt,
        metadata = metadata.copy(updatedAt = updatedAt, localRevision = metadata.localRevision + 1),
    )
}

fun deleteRecord(
    metadata: SyncedMetadata,
    now: Instant,
): SyncedMetadata {
    if (metadata.deletedAt != null) return metadata

    val deletedAt = stamp(metadata.updatedAt, now)
    return metadata.copy(deletedAt = deletedAt, updatedAt = deletedAt, localRevision = metadata.localRevision + 1)
}

fun restoreRecord(
    metadata: SyncedMetadata,
    now: Instant,
): SyncedMetadata {
    if (metadata.deletedAt == null) return metadata

    return metadata.copy(
        deletedAt = null,
        updatedAt = stamp(metadata.updatedAt, now),
        localRevision = metadata.localRevision + 1,
    )
}

fun SyncedRecord.isDirty(): Boolean = localRevision > syncedRevision
