package dk.rohden.denz.data.sync

/**
 * A field travels with change time 0 when it is still default-valued: seeded or added with time 0, or, for a
 * singleton, unchanged since the row was created. A default never overrides a chosen value.
 */
fun wireTime(
    type: SyncEntityType,
    row: LocalRow,
    field: SyncField,
): Long = if (type.singleton && field.t == row.createdAt) 0 else field.t

/** The row as it is sent. A deleted row carries no values. */
fun LocalRow.toWire(type: SyncEntityType): SyncRow =
    SyncRow(
        type = type.code,
        id = if (type.singleton) SINGLETON_ID else id,
        createdAt = createdAt,
        deletedAt = deletedAt,
        fields =
            if (deletedAt == null) {
                fields.mapValues { (_, field) -> field.copy(t = wireTime(type, this, field)) }
            } else {
                emptyMap()
            },
    )

/** A row that is not synced but never sent: an untouched one, or a deleted local singleton. */
fun LocalRow.isNeverSent(type: SyncEntityType): Boolean = isPristine(type) || (type.singleton && deletedAt != null)

/** A row nobody has touched is never uploaded. */
fun LocalRow.isPristine(type: SyncEntityType): Boolean =
    deletedAt == null && fields.values.all { wireTime(type, this, it) == 0L }
