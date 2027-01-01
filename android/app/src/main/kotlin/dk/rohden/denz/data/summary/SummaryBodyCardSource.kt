package dk.rohden.denz.data.summary

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject

/** Whether the summary shows the weekly body-metrics card. */
interface SummaryBodyCardSource {
    fun observeDue(): Flow<Boolean>
}

class NoBodyCard
    @Inject
    constructor() : SummaryBodyCardSource {
        override fun observeDue(): Flow<Boolean> = flowOf(false)
    }
