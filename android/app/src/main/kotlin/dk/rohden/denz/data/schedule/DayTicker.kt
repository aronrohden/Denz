package dk.rohden.denz.data.schedule

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.di.DefaultDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

data class ScheduleDay(
    val date: LocalDate,
    val zone: ZoneId,
)

fun interface ScheduleZoneProvider {
    fun current(): ZoneId
}

fun interface ScheduleResumeEvents {
    fun observe(onResume: () -> Unit): () -> Unit
}

@Singleton
class ProcessScheduleResumeEvents
    @Inject
    constructor() : ScheduleResumeEvents {
        override fun observe(onResume: () -> Unit): () -> Unit {
            val lifecycle = ProcessLifecycleOwner.get().lifecycle
            val observer =
                LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) onResume()
                }
            lifecycle.addObserver(observer)
            return { lifecycle.removeObserver(observer) }
        }
    }

@Singleton
class SystemScheduleZoneProvider
    @Inject
    constructor() : ScheduleZoneProvider {
        override fun current(): ZoneId = ZoneId.systemDefault()
    }

/** Emits the current local date at collection, local midnight and changes to the device clock or zone. */
@Singleton
class DayTicker
    @Inject
    constructor(
        @ApplicationContext context: Context,
        private val clock: Clock,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
        private val zones: ScheduleZoneProvider,
        private val resumeEvents: ScheduleResumeEvents,
    ) {
        private val appContext = context.applicationContext

        @OptIn(ExperimentalCoroutinesApi::class)
        val today: Flow<ScheduleDay> =
            flow {
                val changes = Channel<Unit>(Channel.CONFLATED)
                val receiver =
                    object : BroadcastReceiver() {
                        override fun onReceive(
                            context: Context?,
                            intent: Intent?,
                        ) {
                            changes.trySend(Unit)
                        }
                    }
                val filter =
                    IntentFilter().apply {
                        addAction(Intent.ACTION_TIME_CHANGED)
                        addAction(Intent.ACTION_TIMEZONE_CHANGED)
                        addAction(Intent.ACTION_DATE_CHANGED)
                    }
                var registered = false
                var removeResumeObserver: (() -> Unit)? = null
                try {
                    ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                    registered = true
                    // Kept inside the block: a cancellation while switching back would otherwise lose it.
                    withContext(Dispatchers.Main.immediate) {
                        removeResumeObserver = resumeEvents.observe { changes.trySend(Unit) }
                    }
                    changes.trySend(Unit)
                    while (currentCoroutineContext().isActive) {
                        val zone = zones.current()
                        val instant = clock.instant()
                        val date = instant.atZone(zone).toLocalDate()
                        emit(ScheduleDay(date, zone))
                        val nextMidnight = date.plusDays(1).atStartOfDay(zone).toInstant()
                        val waitMillis = Duration.between(instant, nextMidnight).toMillis().coerceAtLeast(1)
                        withContext(dispatcher) { withTimeoutOrNull(waitMillis) { changes.receive() } }
                    }
                } finally {
                    // First, as it needs no other thread and so cannot be held up or lost.
                    if (registered) unregister(receiver)
                    changes.close()
                    // A cancelled collector must still get to remove the observer.
                    withContext(NonCancellable + Dispatchers.Main.immediate) { removeResumeObserver?.invoke() }
                }
            }

        private fun unregister(receiver: BroadcastReceiver) {
            // The system may have dropped it with its context before a shared collection gets to stop; failing here
            // would crash whatever runs then, with nothing left to release. A context that is already torn down (a
            // Robolectric environment between tests) fails with another runtime exception.
            try {
                appContext.unregisterReceiver(receiver)
            } catch (ignored: RuntimeException) {
                return
            }
        }
    }
