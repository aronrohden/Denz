package dk.rohden.denz.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.MainActivity
import javax.inject.Inject
import javax.inject.Singleton

/** The only maker of pending intents: each is immutable and names its component. */
@Singleton
class DenzPendingIntents
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        /** Opens Denz at [route], as the content intent of a notification. */
        fun content(route: String): PendingIntent =
            PendingIntent.getActivity(
                context,
                route.hashCode(),
                Intent(context, MainActivity::class.java).putExtra(EXTRA_ROUTE, route),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        companion object {
            const val EXTRA_ROUTE = "dk.rohden.denz.extra.ROUTE"
        }
    }
