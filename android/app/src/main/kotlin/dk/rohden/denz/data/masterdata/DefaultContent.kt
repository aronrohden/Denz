package dk.rohden.denz.data.masterdata

import kotlinx.coroutines.flow.Flow

/** The default content of this install. */
interface DefaultContent {
    /** The default keys that this app version ships. */
    val keys: Set<String>

    /** True once default content has been added. */
    val firstImportDone: Flow<Boolean>
}
