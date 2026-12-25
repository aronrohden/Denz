package dk.rohden.denz.data.user

import javax.inject.Inject

/** An account deletion that the last process left unfinished. */
fun interface InterruptedDeletion {
    /** Runs as an item of the write queue. Does what the device can do at once and queues the rest. */
    suspend fun resume()
}

class LocalUserInitializer
    @Inject
    constructor(
        private val queue: LocalUserWriteQueue,
        private val localDataWiper: LocalDataWiper,
        private val localUserRepository: LocalUserRepository,
        private val interruptedDeletion: InterruptedDeletion,
    ) {
        /** Call before any screen exists, so that no edit is queued ahead of an interrupted removal. */
        fun initialize() {
            queue.enqueue {
                localDataWiper.finishPendingRemoval()
                interruptedDeletion.resume()
                localUserRepository.ensureLocalUser()
            }
        }
    }
