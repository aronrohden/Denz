package dk.rohden.denz.domain.recovery

data class RecoveryMuscle(
    val id: String,
    val name: String,
    val recoveryHours: Int,
)

/** A compact immutable set of interned muscle indexes. */
class MuscleSet private constructor(
    private val words: LongArray,
) {
    val isEmpty: Boolean get() = words.all { it == 0L }

    fun contains(index: Int): Boolean =
        index >= 0 && index / Long.SIZE_BITS < words.size &&
            (words[index / Long.SIZE_BITS] and (1L shl (index % Long.SIZE_BITS))) != 0L

    fun indexes(): Sequence<Int> =
        words.asSequence().flatMapIndexed { wordIndex, word ->
            generateSequence(word.takeIf { it != 0L }) { remaining ->
                (remaining and (remaining - 1)).takeIf { it != 0L }
            }.map { bits -> wordIndex * Long.SIZE_BITS + java.lang.Long.numberOfTrailingZeros(bits) }
        }

    fun union(other: MuscleSet): MuscleSet {
        val size = maxOf(words.size, other.words.size)
        return MuscleSet(
            LongArray(size) { index ->
                (words.getOrElse(index) { 0L } or other.words.getOrElse(index) { 0L })
            },
        )
    }

    override fun equals(other: Any?): Boolean = other is MuscleSet && words.contentEquals(other.words)

    override fun hashCode(): Int = words.contentHashCode()

    override fun toString(): String = indexes().toList().toString()

    companion object {
        val EMPTY = MuscleSet(longArrayOf())

        fun of(indexes: Iterable<Int>): MuscleSet {
            val values = indexes.filter { it >= 0 }.toList()
            if (values.isEmpty()) return EMPTY
            val words = LongArray(values.max() / Long.SIZE_BITS + 1)
            values.forEach { index ->
                words[index / Long.SIZE_BITS] = words[index / Long.SIZE_BITS] or (1L shl (index % Long.SIZE_BITS))
            }
            return MuscleSet(words)
        }
    }
}

data class RecoveryInputs(
    /** Groups with zero-hour periods are omitted because they cannot conflict. */
    val muscles: List<RecoveryMuscle>,
    val exerciseMuscles: Map<String, MuscleSet>,
    val mode: RecoveryMode,
    val crossProgramRecovery: Boolean,
    val version: Long,
) {
    private val muscleIndexById = muscles.mapIndexed { index, muscle -> muscle.id to index }.toMap()

    fun muscleIndex(id: String): Int? = muscleIndexById[id]

    fun muscleAt(index: Int): RecoveryMuscle = muscles[index]

    fun musclesForExercise(exerciseId: String): MuscleSet = exerciseMuscles[exerciseId] ?: MuscleSet.EMPTY

    fun exerciseWorks(
        exerciseId: String,
        muscleId: String,
    ): Boolean {
        val index = muscleIndexById[muscleId] ?: return false
        return musclesForExercise(exerciseId).contains(index)
    }

    companion object {
        fun create(
            muscles: List<RecoveryMuscle>,
            exerciseTags: Map<String, List<String?>>,
            mode: RecoveryMode = RecoveryMode.WARN,
            crossProgramRecovery: Boolean = false,
            version: Long = 0,
        ): RecoveryInputs {
            val active = muscles.filter { it.recoveryHours > 0 }.sortedBy { it.id }
            val indexes = active.mapIndexed { index, muscle -> muscle.id to index }.toMap()
            val sets =
                exerciseTags.mapValues { (_, tags) ->
                    MuscleSet.of(tags.mapNotNull(indexes::get))
                }
            return RecoveryInputs(active, sets, mode, crossProgramRecovery, version)
        }

        fun empty(version: Long = 0) =
            RecoveryInputs(emptyList(), emptyMap(), RecoveryMode.WARN, crossProgramRecovery = false, version)
    }
}
