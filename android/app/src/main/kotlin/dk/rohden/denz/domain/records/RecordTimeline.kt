package dk.rohden.denz.domain.records

import java.time.Instant
import kotlin.math.roundToLong

private const val BUCKETS_PER_KILOGRAM = 1_000

private val setOrder: Comparator<RecordSet> =
    compareBy<RecordSet> { it.startedAt }
        .thenBy { it.workoutId }
        .thenBy { it.completedAt ?: Instant.MAX }
        .thenBy { it.entryPosition }
        .thenBy { it.setPosition }
        .thenBy { it.setId }

/** What one record is kept of; most reps are kept per weight, to the gram. */
internal data class RecordSlot(
    val type: RecordType,
    val grams: Long? = null,
) {
    companion object {
        fun of(
            type: RecordType,
            weightKg: Double?,
        ) = RecordSlot(
            type,
            weightKg?.takeIf { type == RecordType.REPS_AT_WEIGHT }?.let { (it * BUCKETS_PER_KILOGRAM).roundToLong() },
        )
    }
}

/** The records of a [RecordKey] at one point of its history. */
class CurrentRecords internal constructor(
    /** Null when the exercise or option is gone, which leaves it without records. */
    val setup: RecordSetup?,
    private val bySlot: Map<RecordSlot, RecordEvent>,
) {
    /** In the order of [RecordType], most reps at the heaviest weight first. */
    val all: List<RecordEvent>
        get() = bySlot.values.sortedWith(compareBy<RecordEvent> { it.type }.thenByDescending { it.value.weightKg })

    val main: RecordEvent?
        get() = setup?.let { RecordRules.typesFor(it.trackingType, it.convention).firstOrNull() }?.let(::get)

    operator fun get(type: RecordType): RecordEvent? = bySlot[RecordSlot(type)]

    fun repsAt(weightKg: Double): RecordEvent? = bySlot[RecordSlot.of(RecordType.REPS_AT_WEIGHT, weightKg)]

    /** These records with [sets] done after them; those logged for another setup are left out. */
    fun including(sets: List<RecordSet>): CurrentRecords {
        val current = setup ?: return this
        val best = bySlot.toMutableMap()
        sets.filter(current::matches).sortedWith(setOrder).forEach { best.record(it, current) }
        return CurrentRecords(current, best)
    }

    /**
     * By set id, the records that each of [sets] beats when they are done after these. Sets that beat none are left
     * out.
     */
    fun beatenBy(sets: List<RecordSet>): Map<String, List<RecordEvent>> {
        val current = setup ?: return emptyMap()
        val best = bySlot.toMutableMap()
        return sets
            .filter(current::matches)
            .sortedWith(setOrder)
            .associate { set -> set.setId to best.record(set, current).filter { it.previous != null } }
            .filterValues { it.isNotEmpty() }
    }
}

/** Every record of a [RecordKey] as it was set, from one walk over its sets. */
class RecordTimeline private constructor(
    val key: RecordKey,
    val setup: RecordSetup?,
    /** Every record in the order it was set. */
    val events: List<RecordEvent>,
) {
    fun current(): CurrentRecords = records(events)

    /** The records before the workout [workoutId] that started at [startedAt]. */
    fun asOf(
        startedAt: Instant,
        workoutId: String,
    ): CurrentRecords =
        records(
            events.filter {
                it.source.startedAt < startedAt ||
                    (it.source.startedAt == startedAt && it.source.workoutId < workoutId)
            },
        )

    fun eventsOf(workoutId: String): List<RecordEvent> = events.filter { it.source.workoutId == workoutId }

    // Each record is better than the one before it, so the last one of a slot is the best.
    private fun records(upTo: List<RecordEvent>) =
        CurrentRecords(setup, upTo.associateBy { RecordSlot.of(it.type, it.value.weightKg) })

    companion object {
        fun fold(
            key: RecordKey,
            sets: List<RecordSet>,
            setup: RecordSetup?,
        ): RecordTimeline {
            val events =
                setup
                    ?.let {
                        val best = mutableMapOf<RecordSlot, RecordEvent>()
                        sets.filter(setup::matches).sortedWith(setOrder).flatMap { best.record(it, setup) }
                    }.orEmpty()
            return RecordTimeline(key, setup, events)
        }
    }
}

/** Takes up what [set] beats and returns it. */
private fun MutableMap<RecordSlot, RecordEvent>.record(
    set: RecordSet,
    setup: RecordSetup,
): List<RecordEvent> =
    RecordRules.qualifying(set, setup.threshold).mapNotNull { (type, value) ->
        val slot = RecordSlot.of(type, value.weightKg)
        val best = this[slot]
        if (best != null && !RecordRules.isBetter(type, value, best.value, set.convention)) return@mapNotNull null
        // A record of the same workout keeps what there was to beat before that workout.
        val previous = if (best?.source?.workoutId == set.workoutId) best.previous else best?.value
        RecordEvent(type, value, previous, set).also { this[slot] = it }
    }
