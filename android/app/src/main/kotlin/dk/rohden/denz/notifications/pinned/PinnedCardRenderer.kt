package dk.rohden.denz.notifications.pinned

import android.content.Context
import android.os.Build
import androidx.annotation.ColorRes
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.notifications.DenzPendingIntents
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.notifications.NotificationChronometer
import dk.rohden.denz.notifications.NotificationPoster
import dk.rohden.denz.notifications.NotificationRoutes
import dk.rohden.denz.notifications.notificationName
import dk.rohden.denz.notifications.setLine
import javax.inject.Inject

/** Progress units of one set, so that the marker of the first exercise can lie just inside the bar. */
private const val SET_UNITS = 100

/** The card as Android shows it: a Live Update from Android 16, a standard ongoing notification before that. */
class PinnedCardRenderer
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val poster: NotificationPoster,
        private val pendingIntents: DenzPendingIntents,
    ) {
        /** Removes the card for a null [model]. True when a card was posted. */
        suspend fun render(model: PinnedCardModel?): Boolean =
            if (model == null) {
                poster.cancel(NotificationCategory.PINNED_SESSION)
                false
            } else {
                post(model)
            }

        suspend fun isShown(): Boolean = poster.isShown(NotificationCategory.PINNED_SESSION)

        private suspend fun post(model: PinnedCardModel): Boolean =
            poster.post(NotificationCategory.PINNED_SESSION) {
                title = notificationName(model.title)
                text = line(model)
                contentIntent = pendingIntents.content(NotificationRoutes.workout(model.workoutId))
                chronometer =
                    model.rest?.let { NotificationChronometer(it.endsAt, countsDown = true) }
                        ?: NotificationChronometer(model.startedAt, countsDown = false)
                configure {
                    setOngoing(true)
                    setOnlyAlertOnce(true)
                    setCategory(NotificationCompat.CATEGORY_PROGRESS)
                    setSubText(summary(model.counts))
                    setDeleteIntent(
                        pendingIntents.broadcast(PinnedDismissReceiver::class.java) {
                            putExtra(PinnedDismissReceiver.EXTRA_WORKOUT_ID, model.workoutId)
                        },
                    )
                    requests(model).forEach { addAction(button(it)) }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                        setRequestPromotedOngoing(true)
                        setStyle(segments(model))
                    } else {
                        setProgress(model.totalSets, model.resolvedSets, false)
                    }
                }
            }

        private fun requests(model: PinnedCardModel): List<PinnedActionRequest> {
            val setId = model.set?.setId
            val setDone =
                PinnedActionRequest(PinnedAction.SET_DONE, model.workoutId, setId = setId)
                    .takeIf { model.actions.setDone }
            val skip =
                when (model.actions.skip) {
                    CardSkip.SET -> {
                        PinnedActionRequest(PinnedAction.SKIP_SET, model.workoutId, setId = setId)
                    }

                    CardSkip.REST -> {
                        PinnedActionRequest(PinnedAction.SKIP_REST, model.workoutId, timerId = model.rest?.timerId)
                    }

                    null -> {
                        null
                    }
                }
            return listOfNotNull(setDone, skip)
        }

        /** Used only once the device is unlocked. */
        private fun button(request: PinnedActionRequest): NotificationCompat.Action {
            val label =
                when (request.action) {
                    PinnedAction.SET_DONE -> R.string.notification_pinned_set_done
                    PinnedAction.SKIP_SET -> R.string.workout_skip_set
                    PinnedAction.SKIP_REST -> R.string.notification_pinned_skip_rest
                }
            val press =
                pendingIntents.broadcast(PinnedActionReceiver::class.java, request.action.ordinal) {
                    request.writeTo(this)
                }
            return NotificationCompat.Action
                .Builder(null, context.getString(label), press)
                .setAuthenticationRequired(true)
                .build()
        }

        private fun line(model: PinnedCardModel): String? =
            model.set?.let { set ->
                val line = context.setLine(set.exerciseName?.let(::notificationName), set.number, set.workingSets)
                if (model.rest == null) {
                    line
                } else {
                    listOf(
                        context.getString(R.string.notification_pinned_rest),
                        context.getString(R.string.notification_pinned_next, line),
                    ).joinToString(context.getString(R.string.workout_value_separator))
                }
            }

        /** The progress in words, so that no status is told by colour alone. */
        private fun summary(counts: ExerciseCounts): String {
            val done =
                context.resources.getQuantityString(
                    R.plurals.notification_pinned_done,
                    counts.total,
                    counts.completed,
                    counts.total,
                )
            if (counts.skipped == 0) return done
            return context.resources.getQuantityString(
                R.plurals.notification_pinned_skipped,
                counts.skipped,
                done,
                counts.skipped,
            )
        }

        @RequiresApi(Build.VERSION_CODES.BAKLAVA)
        private fun segments(model: PinnedCardModel): NotificationCompat.ProgressStyle {
            val style =
                NotificationCompat
                    .ProgressStyle()
                    .setStyledByProgress(false)
                    .setProgress(model.resolvedSets * SET_UNITS)
                    .setProgressTrackerIcon(
                        IconCompat
                            .createWithResource(context, DenzIcons.ExerciseRepsWeight.drawable)
                            .setTint(context.getColor(R.color.denz_pinned_tracker)),
                    )
            model.segments.forEach {
                style.addProgressSegment(
                    NotificationCompat.ProgressStyle
                        .Segment(it.length * SET_UNITS)
                        .setColor(context.getColor(colorOf(it.status))),
                )
            }
            model.currentSegment?.let { current ->
                val before = model.segments.take(current).sumOf { it.length } * SET_UNITS
                style.addProgressPoint(
                    NotificationCompat.ProgressStyle
                        // Android drops a point at 0.
                        .Point(before.coerceAtLeast(1))
                        .setColor(context.getColor(R.color.denz_pinned_current)),
                )
            }
            return style
        }

        @ColorRes
        private fun colorOf(status: ExerciseStatus): Int =
            when (status) {
                ExerciseStatus.COMPLETED -> R.color.denz_pinned_completed
                ExerciseStatus.PARTIAL -> R.color.denz_pinned_partial
                ExerciseStatus.SKIPPED -> R.color.denz_pinned_skipped
                ExerciseStatus.CURRENT -> R.color.denz_pinned_current
                ExerciseStatus.PENDING -> R.color.denz_pinned_pending
            }
    }
