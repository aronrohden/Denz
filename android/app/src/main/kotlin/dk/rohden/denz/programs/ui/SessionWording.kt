package dk.rohden.denz.programs.ui

import android.content.Context
import androidx.compose.runtime.Immutable
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.RegionalSettings
import javax.inject.Inject

/** What the row of a session on the program screen says. */
@Immutable
data class SessionTexts(
    val title: String = "",
    val details: String = "",
    val description: String = "",
    val menuLabel: String = "",
)

/** Words the rows of sessions while the screen's state is made, so that showing a row only lays text out. */
fun interface SessionWording {
    /** Without [regional], the settings of the app are used. */
    fun of(
        dayNumber: Int,
        session: SessionItem,
        regional: RegionalSettings?,
    ): SessionTexts
}

class ResourceSessionWording
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : SessionWording {
        override fun of(
            dayNumber: Int,
            session: SessionItem,
            regional: RegionalSettings?,
        ): SessionTexts {
            val resources = context.resources
            val name = session.name ?: resources.getString(R.string.program_session, session.number)
            val day = resources.getString(R.string.program_day, dayNumber)
            val label = resources.getString(R.string.program_session_of_day, name, day)
            val time = session.timeOfDayMinutes?.let { clockText(it, regional ?: RegionalSettings.from(context)) }

            fun timed(text: String) =
                time?.let { resources.getString(R.string.program_session_timed, text, it) } ?: text

            val exercises =
                if (session.exercises == 0) {
                    resources.getString(R.string.program_no_exercises)
                } else {
                    resources.getQuantityString(R.plurals.program_exercises, session.exercises, session.exercises)
                }
            val details =
                session.estimateMinutes?.let {
                    val estimate = resources.getString(R.string.program_estimate, it)
                    resources.getString(R.string.program_joined, exercises, estimate)
                } ?: exercises
            return SessionTexts(
                title = timed(name),
                details = details,
                // Sessions of different days often look alike, so a screen reader is told the day too.
                description = listOf(timed(label), details).joinToString(),
                menuLabel = resources.getString(R.string.item_actions, label),
            )
        }
    }
