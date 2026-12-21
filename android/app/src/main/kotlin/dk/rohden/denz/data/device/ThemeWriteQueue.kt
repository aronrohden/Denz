package dk.rohden.denz.data.device

import dk.rohden.denz.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ThemeWriteQueue
    @Inject
    constructor(
        @ApplicationScope private val applicationScope: CoroutineScope,
    ) {
        private val lock = Any()
        private val writes = ArrayDeque<suspend () -> Unit>()
        private var lastCompletedTheme = ThemePreference.SYSTEM
        private var hasThemeBaseline = false
        private var needsReconciliation = false
        private var draining = false

        fun initializeCompletedTheme(theme: ThemePreference) {
            synchronized(lock) {
                if (!hasThemeBaseline) {
                    lastCompletedTheme = theme
                    hasThemeBaseline = true
                }
            }
        }

        fun recordCompletedTheme(theme: ThemePreference) {
            synchronized(lock) {
                lastCompletedTheme = theme
                hasThemeBaseline = true
            }
        }

        fun lastCompletedTheme(): ThemePreference =
            synchronized(lock) {
                lastCompletedTheme
            }

        fun enqueue(write: suspend () -> Unit) {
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
            if (startDrain) applicationScope.launch { drain() }
        }

        fun enqueueTheme(
            reconcile: suspend () -> Boolean,
            write: suspend () -> Boolean,
            reject: () -> Unit,
        ) {
            enqueue {
                val reconciled = !needsReconciliation || reconcile()
                if (reconciled) {
                    needsReconciliation = false
                    if (!write()) needsReconciliation = true
                } else {
                    reject()
                }
            }
        }

        private suspend fun drain() {
            try {
                while (true) {
                    val nextWrite =
                        synchronized(lock) {
                            if (writes.isEmpty()) {
                                null
                            } else {
                                writes.removeFirst()
                            }
                        }
                            ?: break
                    nextWrite()
                }
            } finally {
                val restartDrain =
                    synchronized(lock) {
                        if (writes.isEmpty()) {
                            draining = false
                            false
                        } else {
                            true
                        }
                    }
                if (restartDrain) applicationScope.launch { drain() }
            }
        }
    }
