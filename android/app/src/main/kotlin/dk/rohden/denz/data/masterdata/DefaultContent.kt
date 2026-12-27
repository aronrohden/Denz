package dk.rohden.denz.data.masterdata

import kotlinx.coroutines.flow.Flow

/** The default content of this install. */
interface DefaultContent {
    /** True once default content has been added. */
    val firstImportDone: Flow<Boolean>

    /** True once an attempt to add default content has failed in this process. */
    val importFailed: Flow<Boolean>

    /** The default keys that this app version ships. */
    suspend fun keys(): Set<String>

    /**
     * Adds the default items again after the local data was erased. For a caller that is an item of the write queue.
     * Throws when storage rejects it.
     */
    suspend fun importAgain()
}
