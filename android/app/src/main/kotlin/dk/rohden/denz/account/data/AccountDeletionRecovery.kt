package dk.rohden.denz.account.data

import dk.rohden.denz.data.user.InterruptedDeletion
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/** At app start: finishes what the cloud has confirmed, and makes sure the rest is queued. */
class AccountDeletionRecovery
    @Inject
    constructor(
        private val finisher: AccountLocalFinisher,
        private val deletion: AccountDeletionRepository,
    ) : InterruptedDeletion {
        override suspend fun resume() {
            try {
                finisher.finish()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // Still pending, so the queued work tries again.
            }
            deletion.resume()
        }
    }
