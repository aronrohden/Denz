package dk.rohden.denz.programs.ui

import dk.rohden.denz.data.masterdata.unlessWriteFails
import dk.rohden.denz.data.program.PlanShare
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The sharing of one program and its parts, from the request to the finished file. */
internal class ShareRequests(
    private val programId: String,
    private val sharing: PlanShare,
    private val scope: CoroutineScope,
) {
    private val mutableFile = MutableStateFlow<String?>(null)

    /** A finished file for the share sheet. */
    val file: StateFlow<String?> = mutableFile.asStateFlow()

    /** False when the item cannot be shared. */
    fun share(itemId: String): Deferred<Boolean> =
        scope.async {
            val shared = unlessWriteFails { sharing.share(programId, itemId) }
            if (shared != null) mutableFile.value = shared
            shared != null
        }

    /** The finished file has reached the share sheet. */
    fun onShared() {
        mutableFile.value = null
    }
}
