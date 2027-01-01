package dk.rohden.denz.notifications.reminders

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.sync.data.AfterSync
import dk.rohden.denz.sync.data.FirstFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

internal const val REMINDER_WORK = "reminders"

/**
 * Posts and withdraws what is due and plans the next look. It follows every change while the process lives, and the
 * one work it leaves with WorkManager starts the process again when the next reminder can fall due.
 */
@Singleton
class ReminderScheduler
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val inputs: ReminderInputs,
        private val ledgers: ReminderLedgerStore,
        private val renderer: RemindersRenderer,
        private val firstFrame: FirstFrame,
        private val clock: Clock,
        @ApplicationScope private val scope: CoroutineScope,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) : AfterSync {
        private val evaluating = Mutex()

        /** Call once. */
        fun start() {
            scope.launch(dispatcher) {
                // A shown notification is withdrawn also in a process that never draws, as one that only syncs.
                if (!renderer.anyShown()) firstFrame.await()
                combine(inputs.observe(), ledgers.ledger) { facts, _ -> facts }.conflate().collect(::evaluate)
            }
        }

        override suspend fun run() = evaluate(inputs.observe().first())

        private suspend fun evaluate(facts: ReminderFacts) =
            evaluating.withLock {
                val moment = ReminderMoment(clock.instant(), facts)
                val plan = ReminderRules.evaluate(facts, ledgers.ledger.first(), moment.now)
                // A notification that was posted is always recorded, also when the work that asked is replaced.
                withContext(NonCancellable) { apply(plan, moment) }
                enqueue(plan.nextWakeAt, moment.now)
            }

        private suspend fun apply(
            plan: ReminderPlan,
            moment: ReminderMoment,
        ) {
            val day = moment.facts.today.toEpochDay()
            plan.withdraw.forEach { category ->
                renderer.withdraw(category)
                ledgers.update {
                    if (category == NotificationCategory.MISSED_SESSIONS) {
                        it.copy(missedShown = emptySet())
                    } else {
                        it.copy(reminderShown = emptySet())
                    }
                }
            }
            plan.reminder?.let { post ->
                if (renderer.remind(post, moment)) {
                    ledgers.update { it.reminderPosted(day, post.sessions.mapTo(mutableSetOf()) { s -> s.key }) }
                }
            }
            if (plan.missed.isNotEmpty() && renderer.missed(plan.missed, moment)) {
                ledgers.update { it.missedPosted(day, plan.missed.mapTo(mutableSetOf()) { s -> s.key }) }
            }
            renderer.pin(plan.pin, moment)
            val missed = moment.facts.missed.mapTo(mutableSetOf()) { it.key }
            ledgers.update { it.reminded(day, plan.reminded).stillMissed(day, missed).pruned(day) }
        }

        /** What WorkManager cannot store, as with full storage, is planned again by a later change or app start. */
        private suspend fun enqueue(
            at: Instant?,
            now: Instant,
        ) {
            try {
                val workManager = WorkManager.getInstance(context)
                if (at == null) {
                    workManager.cancelUniqueWork(REMINDER_WORK).await()
                } else {
                    val work =
                        OneTimeWorkRequestBuilder<ReminderWorker>()
                            .setInitialDelay(Duration.between(now, at))
                            .build()
                    workManager.enqueueUniqueWork(REMINDER_WORK, ExistingWorkPolicy.REPLACE, work).await()
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // Not logged: notification content never reaches the log.
                return
            }
        }
    }
