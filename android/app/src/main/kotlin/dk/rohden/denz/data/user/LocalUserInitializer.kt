package dk.rohden.denz.data.user

import javax.inject.Inject

class LocalUserInitializer
    @Inject
    constructor(
        private val queue: LocalUserWriteQueue,
        private val localDataWiper: LocalDataWiper,
        private val localUserRepository: LocalUserRepository,
    ) {
        /** Call before any screen exists, so that no edit is queued ahead of an interrupted removal. */
        fun initialize() {
            queue.enqueue {
                localDataWiper.finishPendingRemoval()
                localUserRepository.ensureLocalUser()
            }
        }
    }
