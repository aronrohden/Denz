package dk.rohden.denz.domain.comparison

private const val SMALLEST_COUNT = 1.0
private const val FEWEST_PREFERRED = 2.0
private const val MOST_PREFERRED = 20.0
private const val WHOLE_FROM = 10.0

/** How many of an item make up a volume or a distance. */
data class Comparison(
    val item: ComparisonItem,
    val count: Double,
) {
    /** Small counts are read with one decimal, larger ones as whole numbers. */
    val fractionDigits: Int get() = if (count < WHOLE_FROM) 1 else 0
}

object ComparisonChooser {
    /**
     * The comparison of [amount], in kilograms or metres. The same [seed] and amount always give the same one.
     * Null when even the smallest item is more than the amount.
     */
    fun choose(
        amount: Double,
        kind: ComparisonKind,
        seed: String,
        items: List<ComparisonItem> = ComparisonCatalogue.items,
    ): Comparison? {
        val comparisons =
            items
                .filter { it.kind == kind }
                .map { Comparison(it, amount / it.amount) }
                .filter { it.count >= SMALLEST_COUNT }
        val preferred = comparisons.filter { it.count in FEWEST_PREFERRED..MOST_PREFERRED }
        return if (preferred.isNotEmpty()) {
            preferred[seed.hashCode().mod(preferred.size)]
        } else {
            comparisons.minByOrNull { maxOf(FEWEST_PREFERRED - it.count, it.count - MOST_PREFERRED) }
        }
    }
}
