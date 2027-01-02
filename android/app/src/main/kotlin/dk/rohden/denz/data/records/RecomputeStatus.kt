package dk.rohden.denz.data.records

/** Whether observed records are being worked out again, and how far that has come. */
sealed interface RecomputeStatus {
    data object Idle : RecomputeStatus

    data class Running(
        val done: Int,
        val total: Int,
    ) : RecomputeStatus
}
