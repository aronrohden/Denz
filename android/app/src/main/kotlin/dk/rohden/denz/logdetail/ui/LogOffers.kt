package dk.rohden.denz.logdetail.ui

import dk.rohden.denz.designsystem.UndoPrompt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** The offer to undo what was just done on the log; a newer one replaces it. */
class LogOffers {
    private val offered = MutableStateFlow<Offer?>(null)
    private var lastPrompt = 0L

    internal val prompt = offered.map { it?.prompt }

    internal fun offer(
        message: Int,
        subject: String,
        undo: () -> Unit,
    ) {
        offered.value = Offer(UndoPrompt(++lastPrompt, message, subject), undo)
    }

    fun undo(promptId: Long) {
        val offer = offered.value?.takeIf { it.prompt.id == promptId } ?: return
        offered.value = null
        offer.undo()
    }

    fun handled(promptId: Long) {
        if (offered.value?.prompt?.id == promptId) offered.value = null
    }

    private class Offer(
        val prompt: UndoPrompt,
        val undo: () -> Unit,
    )
}
