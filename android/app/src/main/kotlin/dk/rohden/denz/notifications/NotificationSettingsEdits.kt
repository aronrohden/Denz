package dk.rohden.denz.notifications

import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.RoomEdits

private const val STYLE_FIELD = "notification_style"
private const val TIME_FIELD = "notification_time"

/** The notification settings with a choice shown before it is stored. */
internal class NotificationSettingsEdits(
    queue: LocalUserWriteQueue,
    private val prefs: NotificationPrefs,
) {
    private val edits = RoomEdits(queue, NotificationSettings(), prefs.observe())
    val state = edits.state

    fun selectStyle(style: ReminderStyle) =
        edits.submit(STYLE_FIELD, { prefs.setReminderStyle(style) }) { it.copy(style = style) }

    fun selectReminderMinutes(minutes: Int) =
        edits.submit(TIME_FIELD, { prefs.setReminderMinutes(minutes) }) { it.copy(reminderMinutes = minutes) }

    fun selectCategory(
        category: NotificationCategory,
        on: Boolean,
    ) = edits.submit(category, { prefs.setSwitchedOn(category, on) }) { it.switched(category, on) }
}
