package dk.rohden.denz.data.sync

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class SyncedMetadataTest {
    @Test
    fun newRecordUsesTheCreateInstantForCreatedAndUpdatedTimes() {
        val createdAt = Instant.parse("2026-12-15T08:00:00Z")

        val metadata = newSyncedMetadata("record-id", createdAt)

        assertThat(metadata.createdAt).isEqualTo(createdAt)
        assertThat(metadata.updatedAt).isEqualTo(createdAt)
        assertThat(metadata.deletedAt).isNull()
    }

    @Test
    fun anEffectiveFieldChangeAdvancesUpdatedTimeAndPreservesCreatedTime() {
        val createdAt = Instant.parse("2026-12-15T08:00:00Z")
        val changedAt = Instant.parse("2026-12-15T09:30:00Z")
        val metadata = newSyncedMetadata("record-id", createdAt)

        val change = changeField(metadata, "old", "new", createdAt, changedAt)

        assertThat(change!!.metadata.createdAt).isEqualTo(createdAt)
        assertThat(change.metadata.updatedAt).isEqualTo(changedAt)
        assertThat(change.changedAt).isEqualTo(changedAt)
        assertThat(change.metadata.localRevision).isEqualTo(2)
    }

    @Test
    fun changingOneFieldLeavesOtherFieldTimesUnchanged() {
        val weightAt = Instant.parse("2026-12-15T08:00:00Z")
        val distanceAt = Instant.parse("2026-12-15T08:00:00Z")
        val metadata = newSyncedMetadata("record-id", weightAt)
        val changedAt = Instant.parse("2026-12-15T09:00:00Z")
        val before =
            UnitFields(
                weight = TimedValue("kg", weightAt),
                distance = TimedValue("km", distanceAt),
            )

        val weightChange =
            changeField(metadata, before.weight.value, "lb", before.weight.changedAt, changedAt)
        val after = before.copy(weight = TimedValue("lb", weightChange!!.changedAt))

        assertThat(after.weight.changedAt).isEqualTo(changedAt)
        assertThat(after.distance).isEqualTo(before.distance)
    }

    @Test
    fun writingTheSameFieldValueDoesNotChangeTimesOrRevision() {
        val changedAt = Instant.parse("2026-12-15T08:00:00Z")
        val metadata = newSyncedMetadata("record-id", changedAt)

        val change = changeField(metadata, "kg", "kg", changedAt, changedAt.plusSeconds(3600))

        assertThat(change).isNull()
        assertThat(metadata.updatedAt).isEqualTo(changedAt)
        assertThat(metadata.localRevision).isEqualTo(1)
    }

    @Test
    fun aBackwardsClockStillAdvancesTheFieldStampByOneMillisecond() {
        val previous = Instant.parse("2026-12-15T10:00:00Z")
        val metadata = newSyncedMetadata("record-id", previous)

        val change = changeField(metadata, "old", "new", previous, Instant.parse("2026-12-15T09:00:00Z"))

        assertThat(change!!.changedAt).isEqualTo(previous.plusMillis(1))
        assertThat(change.metadata.updatedAt).isEqualTo(previous.plusMillis(1))
    }

    @Test
    fun aLaterInstantWithinTheSameStoredMillisecondAdvancesTheFieldStamp() {
        val previous = Instant.parse("2026-12-15T10:00:00.000100Z")
        val now = Instant.parse("2026-12-15T10:00:00.000900Z")

        val change = changeField(newSyncedMetadata("record-id", previous), "old", "new", previous, now)

        assertThat(change!!.changedAt).isEqualTo(Instant.ofEpochMilli(previous.toEpochMilli() + 1))
    }

    @Test
    fun deletingALiveRecordAdvancesTheTombstoneAndRevision() {
        val metadata = newSyncedMetadata("record-id", CREATED_AT).copy(localRevision = 2, syncedRevision = 2)

        val deleted = deleteRecord(metadata, CREATED_AT.minusSeconds(60))

        assertThat(deleted.createdAt).isEqualTo(CREATED_AT)
        assertThat(deleted.deletedAt).isEqualTo(CREATED_AT.plusMillis(1))
        assertThat(deleted.updatedAt).isEqualTo(CREATED_AT.plusMillis(1))
        assertThat(deleted.localRevision).isEqualTo(3L)
        assertThat(deleted.syncedRevision).isEqualTo(2L)
        assertThat(deleted.isDirty()).isEqualTo(true)
    }

    @Test
    fun deletingAnAlreadyDeletedRecordDoesNotCreateAnotherRevision() {
        val deleted = deleteRecord(newSyncedMetadata("record-id", CREATED_AT), CREATED_AT.plusSeconds(1))

        assertThat(deleteRecord(deleted, CREATED_AT.plusSeconds(2))).isEqualTo(deleted)
    }

    @Test
    fun restoringAnAlreadyLiveRecordDoesNotCreateAnotherRevision() {
        val live = newSyncedMetadata("record-id", CREATED_AT)

        assertThat(restoreRecord(live, CREATED_AT.plusSeconds(1))).isEqualTo(live)
    }

    @Test
    fun restoringADeletedRecordAdvancesMetadataAndPreservesFieldTimestamps() {
        val live = newSyncedMetadata("record-id", CREATED_AT).copy(localRevision = 2, syncedRevision = 2)
        val deleted = deleteRecord(live, CREATED_AT.plusSeconds(60))
        val acknowledgedDelete = deleted.copy(syncedRevision = deleted.localRevision)
        val fields =
            UnitFields(
                weight = TimedValue("kg", CREATED_AT.plusSeconds(10)),
                distance = TimedValue("km", CREATED_AT.plusSeconds(20)),
            )
        val deletedRecord = RecordWithFields(acknowledgedDelete, fields)

        val restoredRecord =
            deletedRecord.copy(
                metadata = restoreRecord(deletedRecord.metadata, CREATED_AT),
            )

        assertThat(restoredRecord.metadata.createdAt).isEqualTo(CREATED_AT)
        assertThat(restoredRecord.metadata.deletedAt).isNull()
        assertThat(restoredRecord.metadata.updatedAt).isEqualTo(deleted.updatedAt.plusMillis(1))
        assertThat(restoredRecord.metadata.localRevision).isEqualTo(4L)
        assertThat(restoredRecord.metadata.syncedRevision).isEqualTo(3L)
        assertThat(restoredRecord.metadata.isDirty()).isEqualTo(true)
        assertThat(restoredRecord.fields).isEqualTo(fields)
    }

    @Test
    fun createdRecordsAreDirtyUntilTheirRevisionIsAcknowledged() {
        val metadata = newSyncedMetadata("record-id", Instant.parse("2026-12-15T08:00:00Z"))

        assertThat(metadata.isDirty()).isEqualTo(true)
        assertThat(metadata.copy(syncedRevision = metadata.localRevision).isDirty()).isEqualTo(false)
    }

    @Test
    fun aNoOpWriteDoesNotMakeAnAcknowledgedRecordDirty() {
        val changedAt = Instant.parse("2026-12-15T08:00:00Z")
        val acknowledged = newSyncedMetadata("record-id", changedAt).copy(syncedRevision = 1)

        val change = changeField(acknowledged, "kg", "kg", changedAt, changedAt.plusSeconds(3600))

        assertThat(change).isNull()
        assertThat(acknowledged.isDirty()).isEqualTo(false)
        assertThat(acknowledged.localRevision).isEqualTo(acknowledged.syncedRevision)
    }

    @Test
    fun aFixedAppClockSuppliesCreateAndFieldChangeInstants() {
        val fixedInstant = Instant.parse("2026-01-01T00:00:00Z")
        val appClock = Clock.fixed(fixedInstant, ZoneId.of("UTC"))
        val metadata = newSyncedMetadata("record-id", appClock.instant())

        val change = changeField(metadata, "old", "new", fixedInstant, appClock.instant())

        assertThat(metadata.createdAt).isEqualTo(fixedInstant)
        assertThat(change!!.changedAt).isEqualTo(fixedInstant.plusMillis(1))
        assertThat(change.metadata.updatedAt).isEqualTo(fixedInstant.plusMillis(1))
    }

    @Test
    fun aSteppedAppClockSuppliesEachEffectiveMutationInstant() {
        val createdAt = Instant.parse("2026-12-15T08:00:00Z")
        val editedAt = Instant.parse("2026-12-15T09:30:00Z")
        val appClock = SequenceClock(listOf(createdAt, editedAt))
        val metadata = newSyncedMetadata("record-id", appClock.instant())

        val change = changeField(metadata, "kg", "lb", createdAt, appClock.instant())

        assertThat(metadata.createdAt).isEqualTo(createdAt)
        assertThat(change!!.changedAt).isEqualTo(editedAt)
        assertThat(change.metadata.updatedAt).isEqualTo(editedAt)
    }

    @Test
    fun changingTheClockZoneDoesNotChangeTheStoredCreatedAtInstant() {
        val instant = Instant.parse("2026-12-15T08:00:00Z")
        val copenhagenClock = Clock.fixed(instant, ZoneId.of("Europe/Copenhagen"))
        val metadata = newSyncedMetadata("record-id", copenhagenClock.instant())

        val newYorkClock = copenhagenClock.withZone(ZoneId.of("America/New_York"))
        val storedCreatedAtAfterZoneChange = metadata.createdAt

        assertThat(newYorkClock.zone).isEqualTo(ZoneId.of("America/New_York"))
        assertThat(storedCreatedAtAfterZoneChange).isEqualTo(instant)
    }

    @Test
    fun aBackwardsJumpingClockCannotMoveAFieldStampBackwards() {
        val previous = Instant.parse("2026-12-15T10:00:00Z")
        val appClock = SequenceClock(listOf(previous, Instant.parse("2026-12-15T09:00:00Z")))
        val createdAt = appClock.instant()
        val metadata = newSyncedMetadata("record-id", createdAt)

        val change = changeField(metadata, "old", "new", createdAt, appClock.instant())

        assertThat(change!!.changedAt).isEqualTo(previous.plusMillis(1))
    }

    private data class TimedValue<T>(
        val value: T,
        val changedAt: Instant,
    )

    private data class UnitFields(
        val weight: TimedValue<String>,
        val distance: TimedValue<String>,
    )

    private data class RecordWithFields(
        val metadata: SyncedMetadata,
        val fields: UnitFields,
    )

    private class SequenceClock(
        private val instants: List<Instant>,
        private val zoneId: ZoneId = ZoneId.of("UTC"),
    ) : Clock() {
        private var nextInstant = 0

        override fun getZone(): ZoneId = zoneId

        override fun withZone(zone: ZoneId): Clock = SequenceClock(instants, zone)

        override fun instant(): Instant = instants[nextInstant++]
    }

    private companion object {
        val CREATED_AT = Instant.parse("2026-12-15T08:00:00Z")
    }
}
