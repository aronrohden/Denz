package dk.rohden.denz.domain.schedule

import dk.rohden.denz.domain.program.PhaseLength
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

internal data class ScheduleGenCase(
    val skeleton: ScheduleSkeleton,
    val startDay: LocalDate,
    val decisions: List<Decision>,
    val performed: List<Performed>,
)

internal object ScheduleGen {
    private val zone = ZoneId.of("Europe/Copenhagen")
    private val today = LocalDate.of(2027, 1, 4)

    fun assertProperties(seed: Int) {
        val generated = generate(seed)
        verify(seed, "determinism", generated, ::deterministic)
        verify(
            seed,
            "performed date independent of projection zone",
            generated,
            ::performedDateIndependentOfProjectionZone,
        )
        verify(seed, "non-decreasing slot dates", generated, ::nonDecreasingDates)
        verify(seed, "finite occurrence conservation", generated, ::conservesOccurrences)
        verify(seed, "horizon prefix", generated, ::prefixIsStable)
        verify(seed, "future plan edits preserve past statuses", generated, ::futurePlanEditPreservesPastStatuses)
        verify(
            seed,
            "completion matches resolved finite occurrences",
            generated,
            ::completionMatchesResolvedOccurrences,
        )
        verify(seed, "completion after plan edits matches the walk", generated, ::completionMatchesTheWalkAfterEdits)
    }

    /** Ends a phase, then deletes, adds and replaces days: completion counts exactly the sessions the walk shows. */
    private fun completionMatchesTheWalkAfterEdits(case: ScheduleGenCase) {
        val random = Random(case.skeleton.programId.hashCode())
        val before = project(case, case.skeleton, case.startDay, today.plusDays(1_000), case.decisions)
        val ends =
            before.phases
                .mapNotNull { it.firstUnresolvedSlot }
                .filter { random.nextInt(3) == 0 }
                .mapIndexed { index, slot -> Decision.EndPhase("end-$index", Instant.EPOCH, slot, today) }
        val performAll = random.nextBoolean()
        val performed =
            if (performAll) {
                before.sessions.mapIndexed { index, session ->
                    Performed(
                        occurrence = session.occurrence,
                        programId = case.skeleton.programId,
                        logId = "all-$index",
                        startedAt = minOf(session.date, today).atStartOfDay(zone).toInstant(),
                        zoneId = zone.id,
                        state = PerformedState.COMPLETED,
                        displayName = session.name.orEmpty(),
                        programName = case.skeleton.programName,
                    )
                }
            } else {
                case.performed
            }
        val edited = case.skeleton.copy(phases = case.skeleton.phases.map { editedPhase(it, random) })
        val after =
            project(
                case.copy(performed = performed),
                edited,
                case.startDay,
                today.plusDays(1_000),
                case.decisions + ends,
            )

        after.phases.filterNot { it.repeatsForever }.forEach { phase ->
            val open =
                after.sessions.count {
                    it.position.phaseId == phase.id &&
                        it.status != SessionStatus.DONE && it.status != SessionStatus.SKIPPED
                }
            check(phase.unresolvedSessionCount == open.toLong())
        }
    }

    private fun editedPhase(
        phase: SchedulePhase,
        random: Random,
    ): SchedulePhase {
        fun added(name: String) =
            ScheduleDay(
                id = "${phase.id}-$name",
                createdAt = today.minusDays(random.nextLong(0, 4)).atStartOfDay(zone).toInstant(),
                rest = false,
                sessions = listOf(ScheduleSession("${phase.id}-$name", name, null)),
            )
        return when (random.nextInt(4)) {
            0 -> {
                phase.copy(days = phase.days.filterNot { random.nextInt(3) == 0 })
            }

            1 -> {
                val at = random.nextInt(phase.days.size + 1)
                phase.copy(days = phase.days.take(at) + added("added") + phase.days.drop(at))
            }

            2 -> {
                phase.copy(days = listOf(added("first"), added("second")))
            }

            else -> {
                phase
            }
        }
    }

    internal fun shrink(
        original: ScheduleGenCase,
        stillFails: (ScheduleGenCase) -> Boolean,
    ): ScheduleGenCase {
        var smallest = original
        while (true) {
            val smaller =
                candidates(smallest).firstOrNull { candidate ->
                    runCatching { stillFails(candidate) }.getOrDefault(false)
                }
                    ?: return smallest
            smallest = smaller
        }
    }

    private fun deterministic(case: ScheduleGenCase) {
        val random = Random(case.skeleton.programId.hashCode())
        val run = run(case)
        val horizon = today.plusDays(120)
        val first =
            ScheduleProjector.project(
                case.skeleton,
                run,
                today,
                horizon,
                zone,
                case.decisions,
                case.performed,
            )
        val shuffled =
            ScheduleProjector.project(
                case.skeleton,
                run,
                today,
                horizon,
                zone,
                case.decisions.shuffled(random),
                case.performed.shuffled(random),
            )
        check(first == shuffled)
    }

    private fun performedDateIndependentOfProjectionZone(case: ScheduleGenCase) {
        val run = run(case)
        val zones = listOf(zone, ZoneId.of("UTC"), ZoneId.of("America/New_York"), ZoneId.of("Pacific/Auckland"))
        val performedDatesByZone =
            zones.map { currentZone ->
                ScheduleProjector
                    .project(
                        case.skeleton,
                        run,
                        today,
                        today.plusDays(120),
                        currentZone,
                        case.decisions,
                        case.performed,
                    ).sessions
                    .filter { it.status == SessionStatus.DONE }
                    .map { it.occurrence to it.date }
            }
        check(performedDatesByZone.distinct().size == 1)
    }

    private fun nonDecreasingDates(case: ScheduleGenCase) {
        val projection =
            project(
                case.copy(performed = emptyList()),
                case.skeleton,
                case.startDay,
                case.startDay.plusDays(500),
            )
        val entries = projection.entries
        check(entries.zipWithNext().all { (first, second) -> !second.date.isBefore(first.date) })

        val datesBySlot =
            entries
                .mapNotNull { entry ->
                    when (entry) {
                        is ProjectionEntry.Session -> entry.occurrence.slot to entry.date
                        is ProjectionEntry.Rest -> (entry.key as? SlotKey)?.let { it to entry.date }
                    }
                }.groupBy({ it.first }, { it.second })
        check(datesBySlot.values.all { dates -> dates.distinct().size == 1 })
    }

    private fun conservesOccurrences(case: ScheduleGenCase) {
        val finiteSkeleton =
            case.skeleton.copy(
                phases =
                    case.skeleton.phases.map { phase ->
                        if (phase.length == PhaseLength.Forever) phase.copy(length = PhaseLength.Once) else phase
                    },
            )
        val finiteSlots = SequenceWalker.walk(finiteSkeleton).toList()
        val finiteRun =
            ProgramRun(
                "run-${finiteSkeleton.programId}",
                finiteSkeleton.programId,
                Instant.EPOCH,
                case.startDay,
            )
        val horizon = case.startDay.plusDays(finiteSlots.size.toLong() + 1)
        val projection =
            ScheduleProjector.project(
                finiteSkeleton,
                finiteRun,
                case.startDay,
                horizon,
                zone,
            )
        val expected =
            finiteSlots
                .filterIsInstance<ScheduleSlot.Day>()
                .flatMap { slot -> slot.day.sessions.map { OccurrenceKey(finiteRun.id, slot.key, it.id) } }
        check(projection.sessions.map { it.occurrence } == expected)
        check(
            projection.sessions
                .map { it.occurrence }
                .toSet()
                .size == expected.size,
        )
    }

    private fun prefixIsStable(case: ScheduleGenCase) {
        val shorter = project(case, case.skeleton, today, today.plusDays(40), case.decisions)
        val longer = project(case, case.skeleton, today, today.plusDays(120), case.decisions)
        check(longer.entries.take(shorter.entries.size) == shorter.entries)
    }

    private fun futurePlanEditPreservesPastStatuses(case: ScheduleGenCase) {
        val edit = generatedFuturePlanEdit(case)
        val after =
            ScheduleProjector.project(
                edit.edited,
                edit.run,
                today,
                today.plusDays(120),
                zone,
                performed = listOf(edit.performed),
            )
        val pastBefore =
            edit.before.sessions.filter { it.date.isBefore(today) }.map {
                it.occurrence to
                    (it.date to it.status)
            }
        val pastAfter =
            after.sessions
                .filter {
                    it.date.isBefore(
                        today,
                    )
                }.map { it.occurrence to (it.date to it.status) }

        check(pastAfter == pastBefore)
        check(after.sessions.single { it.sessionId == edit.insertedSessionId }.status != SessionStatus.MISSED)
    }

    private fun generatedFuturePlanEdit(case: ScheduleGenCase): FuturePlanEdit {
        val seed = generatedFuturePlanSeed(case)
        val before =
            ScheduleProjector.project(
                seed.skeleton,
                seed.run,
                today,
                today.plusDays(120),
                zone,
                performed = listOf(seed.performed),
            )
        val days =
            seed.skeleton.phases
                .single()
                .days
        val insertionIndex =
            before.sessions.indexOfFirst { !it.date.isBefore(today) }.also {
                check(it in 1 until days.size)
            }
        val insertedId = "inserted-${case.skeleton.programId}"
        val edited =
            seed.skeleton.copy(
                phases =
                    listOf(
                        seed.skeleton.phases.single().copy(
                            days = days.take(insertionIndex) + insertedPlanDay(insertedId) + days.drop(insertionIndex),
                        ),
                    ),
            )
        return FuturePlanEdit(edited, seed.run, seed.performed, before, insertedId)
    }

    private fun generatedFuturePlanSeed(case: ScheduleGenCase): FuturePlanSeed {
        val random = Random(case.skeleton.programId.hashCode())
        val skeleton = generatedEditSkeleton(case, random)
        val startDay = today.minusDays(random.nextLong(2, 5))
        val run = ProgramRun("run-${skeleton.programId}", skeleton.programId, Instant.EPOCH, startDay)
        val firstDay =
            skeleton.phases
                .single()
                .days
                .first()
        val occurrence = OccurrenceKey(run.id, SlotKey("phase", 0, firstDay.id), firstDay.sessions.single().id)
        val performed = performedEditSession(case, skeleton, occurrence, startDay)
        return FuturePlanSeed(skeleton, run, performed)
    }

    private fun generatedEditSkeleton(
        case: ScheduleGenCase,
        random: Random,
    ): ScheduleSkeleton {
        val days =
            (1..random.nextInt(6, 15)).map { index ->
                ScheduleDay(
                    id = "day-$index",
                    createdAt = Instant.EPOCH,
                    rest = false,
                    sessions = listOf(ScheduleSession("session-$index", "Session $index", null)),
                )
            }
        return ScheduleSkeleton(
            "edit-${case.skeleton.programId}",
            "Edit",
            listOf(SchedulePhase("phase", null, PhaseLength.Once, 0, days)),
        )
    }

    private fun performedEditSession(
        case: ScheduleGenCase,
        skeleton: ScheduleSkeleton,
        occurrence: OccurrenceKey,
        startDay: LocalDate,
    ) = Performed(
        occurrence = occurrence,
        programId = skeleton.programId,
        logId = "first-${case.skeleton.programId}",
        startedAt = startDay.atStartOfDay(zone).toInstant(),
        zoneId = zone.id,
        state = PerformedState.COMPLETED,
        displayName = "Session 1",
        programName = skeleton.programName,
    )

    private fun insertedPlanDay(id: String) =
        ScheduleDay(
            id = id,
            createdAt = today.atStartOfDay(zone).toInstant(),
            rest = false,
            sessions = listOf(ScheduleSession(id, id, null)),
        )

    private data class FuturePlanSeed(
        val skeleton: ScheduleSkeleton,
        val run: ProgramRun,
        val performed: Performed,
    )

    private data class FuturePlanEdit(
        val edited: ScheduleSkeleton,
        val run: ProgramRun,
        val performed: Performed,
        val before: Projection,
        val insertedSessionId: String,
    )

    private fun completionMatchesResolvedOccurrences(case: ScheduleGenCase) {
        val operations = with(SequenceWalker) { case.skeleton.phaseOperations(case.decisions) }
        val hasForeverPhase =
            case.skeleton.phases.any { phase ->
                phase.length == PhaseLength.Forever && phase.id !in operations.skipped && phase.id !in operations.ended
            }
        val performed = case.performed.mapNotNull(Performed::occurrence).toSet()
        val expectedComplete =
            !hasForeverPhase &&
                SequenceWalker
                    .walk(case.skeleton, case.decisions)
                    .filterIsInstance<ScheduleSlot.Day>()
                    .flatMap { slot -> slot.day.sessions.map { OccurrenceKey(run(case).id, slot.key, it.id) } }
                    .all { it in performed }
        val projection =
            project(case, case.skeleton, case.startDay, today.plusDays(1_000), case.decisions)
        check(projection.isComplete == expectedComplete)
    }

    private fun project(
        case: ScheduleGenCase,
        skeleton: ScheduleSkeleton,
        startDay: LocalDate,
        horizon: LocalDate,
        decisions: List<Decision> = emptyList(),
    ) = ScheduleProjector.project(
        skeleton,
        ProgramRun("run-${skeleton.programId}", skeleton.programId, Instant.EPOCH, startDay),
        today,
        horizon,
        zone,
        decisions,
        case.performed.filter { it.programId == skeleton.programId },
    )

    private fun run(case: ScheduleGenCase) =
        ProgramRun("run-${case.skeleton.programId}", case.skeleton.programId, Instant.EPOCH, case.startDay)

    private fun generate(seed: Int): ScheduleGenCase {
        val random = Random(seed)
        val phaseCount = random.nextInt(1, 6)
        val phases =
            (0 until phaseCount).map { phaseIndex ->
                val dayCount = random.nextInt(1, 15)
                val days =
                    (0 until dayCount).map { dayIndex ->
                        val rest = random.nextInt(4) == 0
                        val sessions =
                            if (rest) {
                                emptyList()
                            } else {
                                List(random.nextInt(1, 4)) { sessionIndex ->
                                    val time = if (random.nextBoolean()) random.nextInt(1_440) else null
                                    ScheduleSession(
                                        "p$phaseIndex-d$dayIndex-s$sessionIndex",
                                        "Session $sessionIndex",
                                        time,
                                    )
                                }
                            }
                        ScheduleDay("p$phaseIndex-d$dayIndex", Instant.EPOCH, rest, sessions)
                    }
                val length =
                    if (phaseIndex == phaseCount - 1 && random.nextInt(5) == 0) {
                        PhaseLength.Forever
                    } else {
                        PhaseLength.Repeat(random.nextInt(1, 6))
                    }
                SchedulePhase("phase-$phaseIndex", "Phase $phaseIndex", length, random.nextInt(8), days)
            }
        val skeleton = ScheduleSkeleton("program-$seed", "Program $seed", phases)
        val startDay = today.plusDays(random.nextLong(-3, 4))
        val decisions =
            phases.mapIndexedNotNull { index, phase ->
                when (random.nextInt(3)) {
                    0 -> Decision.SkipPhase("skip-$index", Instant.ofEpochSecond(index.toLong()), phase.id, today)
                    1 -> Decision.RepeatPhase("repeat-$index", Instant.ofEpochSecond(index.toLong()), phase.id, today)
                    else -> null
                }
            }
        val run = ProgramRun("run-${skeleton.programId}", skeleton.programId, Instant.EPOCH, startDay)
        val preview = ScheduleProjector.project(skeleton, run, today, today.plusDays(120), zone, decisions)
        val performed = generatePerformed(seed, random, skeleton, preview)
        return ScheduleGenCase(skeleton, startDay, decisions, performed)
    }

    private fun generatePerformed(
        seed: Int,
        random: Random,
        skeleton: ScheduleSkeleton,
        preview: Projection,
    ): List<Performed> =
        preview.sessions
            .filter { random.nextInt(4) == 0 }
            .mapIndexed { index, session ->
                Performed(
                    occurrence = session.occurrence,
                    programId = skeleton.programId,
                    logId = "log-$seed-$index",
                    startedAt = session.date.atStartOfDay(zone).toInstant(),
                    zoneId = zone.id,
                    state = PerformedState.COMPLETED,
                    displayName = session.name.orEmpty(),
                    programName = skeleton.programName,
                )
            }

    private fun verify(
        seed: Int,
        propertyName: String,
        case: ScheduleGenCase,
        property: (ScheduleGenCase) -> Unit,
    ) {
        try {
            property(case)
        } catch (failure: Throwable) {
            val shrunk = shrink(case) { candidate -> runCatching { property(candidate) }.isFailure }
            val report = "ScheduleGen property=$propertyName seed=$seed shrunk=$shrunk"
            println(report)
            throw AssertionError(report, failure)
        }
    }

    private fun candidates(case: ScheduleGenCase): Sequence<ScheduleGenCase> =
        sequence {
            case.decisions.indices.forEach { index ->
                val decisions = case.decisions.filterIndexed { decisionIndex, _ -> decisionIndex != index }
                yield(case.copy(decisions = decisions))
            }
            case.skeleton.phases.indices.forEach { index ->
                if (case.skeleton.phases.size > 1) {
                    val phases = case.skeleton.phases.filterIndexed { at, _ -> at != index }
                    yield(case.withSkeleton(case.skeleton.copy(phases = phases)))
                }
            }
            case.skeleton.phases.forEachIndexed { phaseIndex, phase ->
                if (phase.days.size > 1) {
                    phase.days.indices.forEach { dayIndex ->
                        val phases =
                            case.skeleton.phases.mapIndexed { at, value ->
                                if (at == phaseIndex) {
                                    val days = value.days.filterIndexed { index, _ -> index != dayIndex }
                                    value.copy(days = days)
                                } else {
                                    value
                                }
                            }
                        yield(case.withSkeleton(case.skeleton.copy(phases = phases)))
                    }
                }
            }
        }

    private fun ScheduleGenCase.withSkeleton(skeleton: ScheduleSkeleton): ScheduleGenCase {
        val phaseIds = skeleton.phases.mapTo(mutableSetOf()) { it.id }
        val dayIds = skeleton.phases.flatMapTo(mutableSetOf()) { phase -> phase.days.map { it.id } }
        return copy(
            skeleton = skeleton,
            decisions = decisions.filter { it.references(phaseIds, dayIds) },
            performed =
                performed.filter { record ->
                    record.occurrence?.slot?.let { it.phaseId in phaseIds && it.dayId in dayIds } == true
                },
        )
    }

    private fun Decision.references(
        phaseIds: Set<String>,
        dayIds: Set<String>,
    ): Boolean =
        when (this) {
            is Decision.MoveDay -> slot.references(phaseIds, dayIds)
            is Decision.MoveSession -> occurrence.slot.references(phaseIds, dayIds)
            is Decision.SkipSession -> occurrence.slot.references(phaseIds, dayIds)
            is Decision.EndPhase -> firstDroppedSlot.references(phaseIds, dayIds)
            is Decision.SkipPhase -> phaseId in phaseIds
            is Decision.RepeatPhase -> phaseId in phaseIds
            is Decision.StartAhead -> targetSlot.references(phaseIds, dayIds) && beforeSlot.references(phaseIds, dayIds)
            is Decision.Unknown -> true
        }

    private fun SlotKey.references(
        phaseIds: Set<String>,
        dayIds: Set<String>,
    ): Boolean = phaseId in phaseIds && dayId in dayIds
}
