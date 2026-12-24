package dk.rohden.denz.data.user

import dk.rohden.denz.di.ApplicationScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The one write order of the local user's data: enqueue on the caller's thread, the application scope drains accepted
 * writes in FIFO order. Edits, startup recovery and removal all run through it, so none of them can slip into another.
 * Every later feature that writes user-owned records must write through this queue too.
 */
@Singleton
class LocalUserWriteQueue
    @Inject
    constructor(
        @ApplicationScope internal val scope: CoroutineScope,
    ) {
        private val lock = Any()
        private val writes = ArrayDeque<suspend () -> Unit>()
        private var draining = false

        internal fun enqueue(write: suspend () -> Unit) {
            val startDrain =
                synchronized(lock) {
                    writes.addLast(write)
                    if (draining) {
                        false
                    } else {
                        draining = true
                        true
                    }
                }
            if (startDrain) scope.launch { drain() }
        }

        /** Enqueues [write] and waits for its result. The write still runs if the caller stops waiting. */
        internal suspend fun <T> submit(write: suspend () -> T): T {
            val result = CompletableDeferred<T>()
            enqueue { result.completeWith(runCatching { write() }) }
            return result.await()
        }

        private suspend fun drain() {
            try {
                while (true) {
                    val write = synchronized(lock) { writes.removeFirstOrNull() } ?: break
                    write()
                }
            } finally {
                val restart =
                    synchronized(lock) {
                        draining = writes.isNotEmpty()
                        draining
                    }
                if (restart) scope.launch { drain() }
            }
        }
    }
