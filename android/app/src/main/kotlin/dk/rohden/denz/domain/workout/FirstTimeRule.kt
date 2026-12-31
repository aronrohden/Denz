package dk.rohden.denz.domain.workout

object FirstTimeRule {
    /** False while the history is not loaded. */
    fun applies(history: HistorySummary?): Boolean = history?.everDone == false
}
