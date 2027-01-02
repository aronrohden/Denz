package dk.rohden.denz.domain.progress

private const val THOUSAND = 1_000.0

/** The all-time totals that have milestones, in kilograms and metres. */
enum class MilestoneKind { VOLUME, DISTANCE }

/** Where an all-time total stands on its ladder. */
data class MilestoneProgress(
    val kind: MilestoneKind,
    val total: Double,
    /** Null before the first milestone. */
    val last: Double?,
    val next: Double,
) {
    val remaining: Double get() = next - total
}

object Milestones {
    // Tonnes and kilometres; after the last one every thousand of them.
    private val ladders =
        mapOf(
            MilestoneKind.VOLUME to listOf(1, 5, 10, 25, 50, 100, 250, 500, 1_000).map { it * THOUSAND },
            MilestoneKind.DISTANCE to listOf(10, 50, 100, 250, 500, 1_000).map { it * THOUSAND },
        )

    fun threshold(
        kind: MilestoneKind,
        index: Int,
    ): Double {
        val ladder = ladders.getValue(kind)
        return ladder.getOrNull(index) ?: (ladder.last() * (index - ladder.size + 2))
    }

    /** The place on the ladder of the highest milestone that [total] reaches, or -1 before the first one. */
    fun reached(
        kind: MilestoneKind,
        total: Double,
    ): Int {
        val ladder = ladders.getValue(kind)
        return when {
            !total.isFinite() -> -1
            total < ladder.last() -> ladder.indexOfLast { it <= total }
            else -> ladder.size + (total / ladder.last()).toInt() - 2
        }
    }

    fun progress(
        kind: MilestoneKind,
        total: Double,
    ): MilestoneProgress {
        val index = reached(kind, total)
        val last = if (index < 0) null else threshold(kind, index)
        return MilestoneProgress(kind, total, last, threshold(kind, index + 1))
    }
}
