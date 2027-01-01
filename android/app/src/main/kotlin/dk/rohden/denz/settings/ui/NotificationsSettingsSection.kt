package dk.rohden.denz.settings.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.PreferenceChoice
import dk.rohden.denz.designsystem.PreferenceChoiceOption
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.TimeOfDayDialog
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.notifications.NotificationSettings
import dk.rohden.denz.notifications.ReminderStyle
import dk.rohden.denz.notifications.ui.openChannelSettings
import dk.rohden.denz.notifications.ui.openLiveUpdateSettings
import dk.rohden.denz.notifications.ui.rememberNotificationPermissionRequester
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private const val MINUTES_PER_HOUR = 60

@Immutable
data class NotificationsUi(
    val settings: NotificationSettings = NotificationSettings(),
    val channelsOff: Set<NotificationCategory> = emptySet(),
    val permitted: Boolean = true,
    val permissionRequested: Boolean = false,
    val liveUpdatesOff: Boolean = false,
)

/** What the Notifications section can do. */
data class NotificationSettingsActions(
    val onStyleSelect: (ReminderStyle) -> Unit = {},
    val onReminderTimeSet: (Int) -> Unit = {},
    val onCategoryChange: (NotificationCategory, Boolean) -> Unit = { _, _ -> },
    val onPermissionRequest: () -> Unit = {},
    /** Android's side may have changed. */
    val onSystemStateChange: () -> Unit = {},
)

/** Also looks again at Android's side on every return to the screen. */
@Composable
internal fun rememberTurnOnNotifications(
    ui: NotificationsUi,
    actions: NotificationSettingsActions,
): () -> Unit {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { actions.onSystemStateChange() }
    val requester = rememberNotificationPermissionRequester(actions.onSystemStateChange)
    return {
        requester.turnOn(
            permitted = ui.permitted,
            requested = ui.permissionRequested,
            onRequest = actions.onPermissionRequest,
        )
    }
}

/** [onTurnOn] asks for what posting needs, which [actions] alone cannot. */
internal fun LazyListScope.notificationsSection(
    ui: NotificationsUi,
    actions: NotificationSettingsActions,
    onTurnOn: () -> Unit,
) {
    item {
        SettingsSectionTitle(
            text = stringResource(R.string.settings_section_notifications),
            modifier = Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 8.dp),
        )
    }
    if (!ui.permitted) {
        item {
            SystemStateRow(
                text = R.string.settings_notifications_off,
                action = R.string.settings_notifications_turn_on,
                tag = SETTINGS_NOTIFICATIONS_OFF_ROW_TAG,
                onAction = onTurnOn,
            )
        }
    }
    if (ui.liveUpdatesOff) {
        item {
            val context = LocalContext.current
            SystemStateRow(
                text = R.string.settings_live_updates_off,
                action = R.string.settings_open_system_settings,
                tag = SETTINGS_LIVE_UPDATES_ROW_TAG,
                onAction = { openLiveUpdateSettings(context) },
            )
        }
    }
    val askWhenOn = { on: Boolean -> if (on && !ui.permitted) onTurnOn() }
    item {
        ReminderStyleRow(ui) {
            actions.onStyleSelect(it)
            askWhenOn(it != ReminderStyle.OFF)
        }
    }
    if (ui.settings.usesReminderTime) {
        item {
            ProvideRegionalSettings {
                ReminderTimeRow(ui.settings.reminderMinutes, actions.onReminderTimeSet)
            }
        }
    }
    NotificationCategory.entries.filterNot { it == NotificationCategory.WORKOUT_REMINDERS }.forEach { category ->
        item {
            CategoryRow(category, ui) {
                actions.onCategoryChange(category, it)
                askWhenOn(it)
            }
        }
    }
}

@Composable
private fun SystemStateRow(
    text: Int,
    action: Int,
    tag: String,
    onAction: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().testTag(tag).padding(horizontal = 24.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WarningIcon(Modifier.size(20.dp))
            Text(
                text = stringResource(text),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        TextButton(onClick = onAction, modifier = Modifier.align(Alignment.End)) { Text(stringResource(action)) }
    }
}

@Composable
private fun ReminderStyleRow(
    ui: NotificationsUi,
    onSelect: (ReminderStyle) -> Unit,
) {
    val category = NotificationCategory.WORKOUT_REMINDERS
    Column(
        Modifier
            .fillMaxWidth()
            .testTag(notificationRowTag(category))
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            PreferenceChoice(
                title = stringResource(category.title),
                selected = ui.settings.style,
                choices =
                    listOf(
                        PreferenceChoiceOption(
                            ReminderStyle.OFF,
                            stringResource(R.string.settings_reminder_style_off),
                            stringResource(R.string.settings_reminder_style_off_supporting),
                        ),
                        PreferenceChoiceOption(
                            ReminderStyle.GENTLE,
                            stringResource(R.string.settings_reminder_style_gentle),
                            stringResource(R.string.settings_reminder_style_gentle_supporting),
                        ),
                        PreferenceChoiceOption(
                            ReminderStyle.ON_SCHEDULE,
                            stringResource(R.string.settings_reminder_style_on_schedule),
                            stringResource(R.string.settings_reminder_style_on_schedule_supporting),
                        ),
                    ),
                onSelect = onSelect,
                modifier = Modifier.weight(1f),
                stackWhenNarrow = true,
            )
            ChannelSettingsButton(category)
        }
        if (category in ui.channelsOff) OffInSystemSettings()
    }
}

@Composable
private fun ReminderTimeRow(
    minutes: Int,
    onSet: (Int) -> Unit,
) {
    val regional = LocalRegionalSettings.current
    var picking by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.settings_reminder_time)
    val time = LocalTime.of(minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR)
    SettingsRow(
        title = title,
        supportingText = time.format(DateTimeFormatter.ofPattern(regional.timePattern, regional.locale)),
        modifier =
            Modifier
                .toggleable(value = picking, role = Role.Button, onValueChange = { picking = true })
                .testTag(SETTINGS_REMINDER_TIME_ROW_TAG),
    )
    if (picking) {
        TimeOfDayDialog(
            title = title,
            minutes = minutes,
            is24Hour = 'H' in regional.timePattern || 'k' in regional.timePattern,
            onSet = {
                picking = false
                onSet(it)
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun CategoryRow(
    category: NotificationCategory,
    ui: NotificationsUi,
    onChange: (Boolean) -> Unit,
) {
    val checked = ui.settings.isOn(category)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(notificationRowTag(category))
                .padding(start = 24.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
                    .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = stringResource(category.title),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(category.description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (category in ui.channelsOff) OffInSystemSettings()
            }
            Switch(checked = checked, onCheckedChange = null)
        }
        ChannelSettingsButton(category)
    }
}

@Composable
private fun ChannelSettingsButton(category: NotificationCategory) {
    val context = LocalContext.current
    DenzIconButton(
        icon = DenzIcons.Settings.drawable,
        label = stringResource(R.string.settings_channel_system_settings, stringResource(category.title)),
        onClick = { openChannelSettings(context, category) },
    )
}

@Composable
private fun OffInSystemSettings() {
    Row(
        modifier = Modifier.padding(top = 4.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WarningIcon(Modifier.size(16.dp))
        Text(
            text = stringResource(R.string.settings_off_in_system_settings),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/** Decoration beside the text that says what is wrong. */
@Composable
private fun WarningIcon(modifier: Modifier = Modifier) {
    Icon(
        painter = painterResource(DenzIcons.Warning.drawable),
        contentDescription = null,
        modifier = modifier,
        tint = DenzTheme.semanticColors.missed,
    )
}

fun notificationRowTag(category: NotificationCategory): String = "settings_notification_${category.channelId}_row"

const val SETTINGS_NOTIFICATIONS_OFF_ROW_TAG = "settings_notifications_off_row"
const val SETTINGS_LIVE_UPDATES_ROW_TAG = "settings_live_updates_row"
const val SETTINGS_REMINDER_TIME_ROW_TAG = "settings_reminder_time_row"
