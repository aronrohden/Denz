package dk.rohden.denz.data.program

import dk.rohden.denz.data.masterdata.metadata
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.domain.program.PhaseLength
import java.time.Instant

internal fun ProgramPhaseEntity.withPosition(
    position: Int,
    now: Instant,
) = changeField(metadata(), this.position, position, positionChangedAt, now)?.let {
    withMetadata(it.metadata).copy(position = position, positionChangedAt = it.changedAt)
} ?: this

internal fun ProgramPhaseEntity.withName(
    name: String?,
    now: Instant,
) = changeField(metadata(), this.name, name, nameChangedAt, now)?.let {
    withMetadata(it.metadata).copy(name = name, nameChangedAt = it.changedAt)
} ?: this

internal fun ProgramPhaseEntity.withGapDays(
    gapDays: Int,
    now: Instant,
) = changeField(metadata(), this.gapDays, gapDays, gapDaysChangedAt, now)?.let {
    withMetadata(it.metadata).copy(gapDays = gapDays, gapDaysChangedAt = it.changedAt)
} ?: this

internal fun ProgramPhaseEntity.withLength(
    length: PhaseLength,
    now: Instant,
): ProgramPhaseEntity {
    val kind =
        changeField(metadata(), lengthKind, length.code, lengthKindChangedAt, now)?.let {
            withMetadata(it.metadata).copy(lengthKind = length.code, lengthKindChangedAt = it.changedAt)
        } ?: this
    val count = (length as? PhaseLength.Repeat)?.count
    return changeField(kind.metadata(), kind.repeatCount, count, kind.repeatCountChangedAt, now)?.let {
        kind.withMetadata(it.metadata).copy(repeatCount = count, repeatCountChangedAt = it.changedAt)
    } ?: kind
}

internal fun ProgramDayEntity.withPosition(
    position: Int,
    now: Instant,
) = changeField(metadata(), this.position, position, positionChangedAt, now)?.let {
    withMetadata(it.metadata).copy(position = position, positionChangedAt = it.changedAt)
} ?: this

internal fun ProgramDayEntity.withRest(
    rest: Boolean,
    now: Instant,
) = changeField(metadata(), this.rest, rest, restChangedAt, now)?.let {
    withMetadata(it.metadata).copy(rest = rest, restChangedAt = it.changedAt)
} ?: this

internal fun ProgramSessionEntity.withPosition(
    position: Int,
    now: Instant,
) = changeField(metadata(), this.position, position, positionChangedAt, now)?.let {
    withMetadata(it.metadata).copy(position = position, positionChangedAt = it.changedAt)
} ?: this

internal fun ProgramSessionEntity.withName(
    name: String?,
    now: Instant,
) = changeField(metadata(), this.name, name, nameChangedAt, now)?.let {
    withMetadata(it.metadata).copy(name = name, nameChangedAt = it.changedAt)
} ?: this

internal fun ProgramSessionEntity.withTimeOfDay(
    minutes: Int?,
    now: Instant,
) = changeField(metadata(), timeOfDayMinutes, minutes, timeOfDayMinutesChangedAt, now)?.let {
    withMetadata(it.metadata).copy(timeOfDayMinutes = minutes, timeOfDayMinutesChangedAt = it.changedAt)
} ?: this
