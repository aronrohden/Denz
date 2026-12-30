package dk.rohden.denz.data.schedule

import dk.rohden.denz.domain.schedule.Decision
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

internal data class PendingScheduleMutation(
    val id: Long,
    val runId: String,
    val additions: List<Decision>,
    val tombstoneIds: Set<String>,
    val committed: Boolean = false,
)

/**
 * Decision changes shown before the database has them. Each collector of the projections reads the database at its own
 * pace, so a committed change is dropped only when every open reader has read its rows.
 */
internal class OptimisticDecisions {
    class Reader {
        @Volatile
        var seen: Set<Long> = emptySet()
    }

    private val mutablePending = MutableStateFlow<List<PendingScheduleMutation>>(emptyList())
    private val readers = ConcurrentHashMap.newKeySet<Reader>()
    private val nextId = AtomicLong()

    val pending: StateFlow<List<PendingScheduleMutation>> = mutablePending

    fun add(
        runId: String,
        additions: List<Decision>,
        tombstoneIds: Set<String>,
    ): Long {
        val id = nextId.incrementAndGet()
        mutablePending.update { it + PendingScheduleMutation(id, runId, additions, tombstoneIds) }
        return id
    }

    fun finish(
        id: Long,
        committed: Boolean,
    ) {
        mutablePending.update { mutations ->
            mutations.mapNotNull { mutation ->
                when {
                    mutation.id != id -> mutation
                    !committed -> null
                    else -> mutation.copy(committed = true)
                }
            }
        }
    }

    /** A run that is no longer active is not read again, so its committed changes would be held for good. */
    fun dropInactive(
        mutations: List<PendingScheduleMutation>,
        activeRunIds: Set<String>,
    ) {
        val ids = mutations.filter { it.committed && it.runId !in activeRunIds }.mapTo(mutableSetOf()) { it.id }
        if (ids.isNotEmpty()) {
            mutablePending.update { current -> current.filterNot { it.id in ids } }
        }
    }

    fun openReader(): Reader = Reader().also(readers::add)

    fun closeReader(reader: Reader) {
        readers.remove(reader)
    }

    /** [rowsByRun] is what [reader] has read, tombstoned rows included. */
    fun acknowledge(
        reader: Reader,
        mutations: List<PendingScheduleMutation>,
        rowsByRun: Map<String, List<ScheduleDecisionEntity>>,
    ) {
        val inRows =
            mutations
                .filter { it.committed && it.isIn(rowsByRun[it.runId].orEmpty()) }
                .map(PendingScheduleMutation::id)
        if (inRows.isEmpty()) return
        reader.seen += inRows
        val seenByAll = inRows.filterTo(mutableSetOf()) { id -> readers.all { id in it.seen } }
        if (seenByAll.isNotEmpty()) {
            mutablePending.update { current -> current.filterNot { it.id in seenByAll } }
        }
    }

    private fun PendingScheduleMutation.isIn(rows: List<ScheduleDecisionEntity>): Boolean {
        val byId = rows.associateBy { it.id }
        return additions.all { it.id in byId } && tombstoneIds.all { byId[it]?.deletedAt != null }
    }
}

/** A row that was read wins over a pending addition, so an addition never brings back a tombstoned decision. */
internal fun decisionsWithOverlay(
    rows: List<ScheduleDecisionEntity>,
    mutations: List<PendingScheduleMutation>,
): List<Decision> {
    val readIds = rows.mapTo(mutableSetOf()) { it.id }
    val decisions =
        rows
            .filter { it.deletedAt == null }
            .mapNotNull { it.toDecisionOrNull() }
            .associateByTo(linkedMapOf()) { it.id }
    mutations.forEach { mutation ->
        mutation.additions.filterNot { it.id in readIds }.forEach { decisions[it.id] = it }
        mutation.tombstoneIds.forEach(decisions::remove)
    }
    return decisions.values.toList()
}
