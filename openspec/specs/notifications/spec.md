# notifications Specification

## Purpose

Defines every notification Denz posts and how the user controls them: the categories and their system channels, Settings > Notifications, the permission flow, workout and missed-session reminders that never spam, the pinned session card with Live Updates and actions on the log, pin before start, cooldown finished, the Body metrics category, lock-screen privacy and battery limits.

## Requirements

### Requirement: Notifications are grouped in six categories with their own system channels
Denz SHALL post notifications only in these categories, each a separate channel named the same in Android's notification settings: Workout reminders, Pinned session, Pin before start, Cooldown finished, Missed sessions and Body metrics. A category SHALL post only when its Denz setting is on, its channel is not turned off in Android, and Denz may post notifications.

#### Scenario: Channels listed in system settings
- **GIVEN** Denz has been opened once
- **WHEN** the user opens Denz's notification settings in Android
- **THEN** six categories are listed: Workout reminders, Pinned session, Pin before start, Cooldown finished, Missed sessions and Body metrics

#### Scenario: Channel turned off in Android
- **GIVEN** Cooldown finished is on in Denz but its channel is turned off in Android
- **WHEN** a rest ends while Denz is in the background
- **THEN** no notification is posted

#### Scenario: Category off in Denz
- **GIVEN** Pinned session is off in Denz
- **WHEN** a workout is started
- **THEN** no pinned session card is posted

### Requirement: Settings > Notifications shows and changes each category
Settings SHALL have a Notifications section after Workout (assumed). It SHALL show Workout reminders with its style (Off | Gentle | On schedule), a Reminder time while Gentle, Missed sessions or Pin before start uses it, then switches for Pinned session, Pin before start, Cooldown finished, Missed sessions and Body metrics. Each row SHALL link to that channel's Android settings and SHALL show when Android has turned it off. Changes SHALL apply at once.

#### Scenario: Defaults on a new install
- **WHEN** the user opens Settings > Notifications for the first time
- **THEN** Workout reminders is Gentle, Reminder time is 17:00, Pinned session is on, Pin before start is off, Cooldown finished is on, Missed sessions is off and Body metrics is off

#### Scenario: Open the channel's system settings
- **WHEN** the user taps the system-settings action on the Cooldown finished row
- **THEN** Android's settings for the Cooldown finished channel open

#### Scenario: Channel off shown in Denz
- **GIVEN** the Missed sessions channel was turned off in Android
- **WHEN** the user opens Settings > Notifications
- **THEN** the Missed sessions row shows "Off in system settings" with an icon and text and links to that channel's settings

#### Scenario: Reminder time
- **GIVEN** Workout reminders is Gentle
- **WHEN** the user sets the Reminder time to 07:30 with the time picker in the region's 12- or 24-hour format
- **THEN** the next gentle nudge is planned for 07:30

### Requirement: Notification settings stay on the device
All notification settings SHALL be device preferences: they persist across restarts, stay on this device and do not sync with the account. This covers the category switches (brief proposed default) and the reminder style and Reminder time (assumed).

#### Scenario: Not synced
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the user sets Workout reminders to Off on the tablet
- **THEN** the phone still uses Gentle

#### Scenario: Survives restart
- **GIVEN** the user turned on Missed sessions
- **WHEN** Denz is restarted
- **THEN** Missed sessions is still on

### Requirement: The notification permission is asked only when needed
Denz SHALL NOT request the notification permission on first launch or at any time before the user acts. It SHALL request it when the user turns on a category or chooses Gentle or On schedule while posting is not allowed. It SHALL also request it once at the user's first workout start when Pinned session or Cooldown finished is on and the permission was never requested (assumed).

#### Scenario: First launch
- **WHEN** Denz is launched for the first time on Android 13 or later
- **THEN** no permission dialog is shown

#### Scenario: Turning on a category
- **GIVEN** Denz may not post notifications and the system dialog can still be shown
- **WHEN** the user turns on Missed sessions
- **THEN** the system notification permission dialog is shown

#### Scenario: First workout start
- **GIVEN** the permission was never requested and Pinned session is on
- **WHEN** the user starts their first workout on this device
- **THEN** the system permission dialog is shown once over the workout screen, and the workout runs whatever the answer

#### Scenario: Second workout start
- **GIVEN** the permission was requested at the first workout start and denied
- **WHEN** the user starts another workout
- **THEN** no permission dialog is shown

### Requirement: A denied permission is shown, never nagged about
When Denz may not post notifications, Settings > Notifications SHALL show "Notifications are off for Denz" with a Turn on action. Turn on SHALL show the system dialog when Android still allows it, and otherwise open Denz's notification settings in Android. Denz SHALL NOT show the dialog again on its own. Category settings SHALL keep their values.

#### Scenario: Permanently denied
- **GIVEN** the user denied the permission twice
- **WHEN** the user taps Turn on in Settings > Notifications
- **THEN** Denz's notification settings in Android open

#### Scenario: Android 12
- **GIVEN** a device with Android 12 where notifications for Denz were turned off in system settings
- **WHEN** the user opens Settings > Notifications
- **THEN** "Notifications are off for Denz" is shown and Turn on opens Denz's notification settings in Android

### Requirement: Denz never needs exact alarms or a running service
Denz SHALL NOT request or use the exact-alarm permission, full-screen alarms or a foreground service. Reminders, rest end alerts and the pinned card SHALL use inexact system scheduling. When the system delays them, they SHALL be late, never early.

#### Scenario: No alarm permission
- **WHEN** the user uses rest timers, reminders and the pinned card
- **THEN** Denz never asks for "Alarms & reminders" access and Android shows no running Denz service

#### Scenario: Delayed reminder is not early
- **GIVEN** a gentle nudge is planned for 17:00
- **WHEN** the device is idle at 17:00
- **THEN** the nudge is not posted before 17:00

### Requirement: Gentle reminders nudge at most once a day
With Gentle, Denz SHALL post at most one Workout reminder per local day, at the Reminder time. It SHALL post only when at least one session of an active program is planned for today and no workout was started today on any device. The text SHALL name today's sessions. A nudge more than 60 min late SHALL be dropped (assumed).

#### Scenario: Session planned and not started
- **GIVEN** Gentle with Reminder time 17:00 and "Push" is planned today
- **WHEN** it is 17:00 and no workout was started today
- **THEN** one notification "Push is planned today" is posted

#### Scenario: Already trained
- **GIVEN** Gentle and "Push" is planned today
- **WHEN** a quick workout was started at 12:00 and it is 17:00
- **THEN** no reminder is posted

#### Scenario: Rest day
- **GIVEN** Gentle and today is a rest day in every active program
- **WHEN** it is 17:00
- **THEN** no reminder is posted

#### Scenario: Two sessions today
- **GIVEN** Gentle and "Push" and "Run" are planned today
- **WHEN** it is 17:00
- **THEN** one notification "Push and Run are planned today" is posted

#### Scenario: Too late
- **GIVEN** Gentle with Reminder time 17:00 and the device delayed the reminder until 18:15
- **WHEN** the delayed check runs
- **THEN** no reminder is posted for that day

### Requirement: On schedule reminds at each session's planned time
With On schedule, Denz SHALL post a Workout reminder at the planned time of day of each of today's sessions that has a time and has not been started. Sessions without a time SHALL get no reminder. Sessions planned at the same time SHALL share one notification. A reminder more than 60 min late SHALL be dropped (assumed).

#### Scenario: Timed session
- **GIVEN** On schedule and "Push" is planned today at 18:00
- **WHEN** it is 18:00 and "Push" has not been started
- **THEN** a notification "Push · 18:00" is posted

#### Scenario: Untimed session
- **GIVEN** On schedule and "Run" is planned today without a time
- **WHEN** the day passes
- **THEN** no reminder for "Run" is posted

#### Scenario: Same time
- **GIVEN** On schedule and "Push" (Strength) and "Mobility" (Yoga) are both planned today at 07:00
- **WHEN** it is 07:00
- **THEN** one notification names both sessions

#### Scenario: Started early
- **GIVEN** On schedule and "Push" planned at 18:00 was started at 17:30
- **WHEN** it is 18:00
- **THEN** no reminder is posted

#### Scenario: Travel
- **GIVEN** On schedule, "Push" planned at 18:00 and the user flies to New York
- **WHEN** the device's time zone changes to America/New_York
- **THEN** the reminder is posted at 18:00 New York time

### Requirement: Workout reminders never spam
Denz SHALL post at most 3 Workout reminders per local day (assumed) and never two for the same session. No reminder SHALL be posted while a workout is active on this device. A posted reminder SHALL be removed when its session is started, skipped or moved to another day, and at the end of the day. Off SHALL remove pending and posted reminders.

#### Scenario: Daily cap
- **GIVEN** On schedule and four timed sessions today at 07:00, 10:00, 13:00 and 16:00
- **WHEN** the day passes without any of them being started
- **THEN** only the first three reminders are posted

#### Scenario: Workout running
- **GIVEN** On schedule, "Run" planned at 19:00 and a workout started at 18:30 is still active
- **WHEN** it is 19:00
- **THEN** no reminder is posted

#### Scenario: Started after the reminder
- **GIVEN** the reminder "Push · 18:00" is shown
- **WHEN** the user starts "Push"
- **THEN** the reminder disappears

#### Scenario: Pushed after the reminder
- **GIVEN** the reminder for "Push" is shown
- **WHEN** the user pushes "Push" to tomorrow
- **THEN** the reminder disappears and no further reminder for "Push" is posted today

#### Scenario: Style set to Off
- **GIVEN** On schedule with a reminder planned for 18:00
- **WHEN** the user sets Workout reminders to Off at 17:00
- **THEN** no reminder is posted at 18:00

### Requirement: Missed sessions notify once per newly missed session
When Missed sessions is on, Denz SHALL post at most one Missed sessions notification per local day, at the Reminder time. It SHALL post only when an active program has pending missed sessions that no earlier notification named. It SHALL name them and say that they can be pushed, skipped or picked up. Each session SHALL be named at most once. A notification the device delayed SHALL still be posted later the same day.

#### Scenario: Newly missed
- **GIVEN** Missed sessions is on and "Push" planned yesterday was not done or resolved
- **WHEN** it is the Reminder time today
- **THEN** one notification "Missed: Push (yesterday)" is posted with the text "Push, skip or pick up the slack in Denz"

#### Scenario: Delayed by the device
- **GIVEN** Missed sessions is on with Reminder time 17:00, "Push" is newly missed and the device delayed the check until 18:30
- **WHEN** the delayed check runs
- **THEN** the notification about "Push" is posted

#### Scenario: Still missed the next day
- **GIVEN** a notification about "Push" was posted yesterday and "Push" is still pending
- **WHEN** it is the Reminder time today
- **THEN** no notification is posted

#### Scenario: Resolved
- **GIVEN** a Missed sessions notification about "Push" is shown
- **WHEN** the user skips the missed session
- **THEN** the notification disappears

#### Scenario: Off by default
- **GIVEN** a new install with default settings and a missed session
- **WHEN** the Reminder time passes
- **THEN** no Missed sessions notification is posted

### Requirement: A pinned session card is shown while a workout is active
While a workout is active and owned by this device, Denz SHALL keep one ongoing Pinned session notification. It SHALL show the workout name, the current exercise with set position (or the rest and the next set), progress in exercises with text, and a chronometer: elapsed time, or the rest countdown during rest. It SHALL be removed when the workout ends or another device takes it over.

#### Scenario: Card during a set
- **GIVEN** Pinned session is on and Denz may post notifications
- **WHEN** the user starts "Push" and Chest Press set 1 of 3 is current
- **THEN** a pinned notification shows "Push", "Barbell Chest Press · Set 1 of 3", "0 of 6 exercises done" and the elapsed time counting up

#### Scenario: Card during rest
- **GIVEN** the pinned card is shown
- **WHEN** a rest timer of 1:30 starts
- **THEN** the card shows "Rest · Next: Barbell Chest Press · Set 2 of 3" and a countdown from 1:30

#### Scenario: Rest ends
- **GIVEN** the card shows a rest countdown
- **WHEN** the rest ends or is skipped
- **THEN** the card shows the current set and the elapsed time again

#### Scenario: Workout finished
- **GIVEN** the pinned card is shown
- **WHEN** the workout is finished, discarded or auto-finished
- **THEN** the pinned card disappears

#### Scenario: Taken over by another device
- **GIVEN** the phone shows the pinned card
- **WHEN** the tablet takes the workout over with Continue here and the phone receives the change
- **THEN** the phone's pinned card disappears and the tablet shows its own

### Requirement: On Android 16 and later the pinned card is a Live Update
On Android 16 and later, the pinned card SHALL ask to be promoted as a Live Update. A marker on its progress bar SHALL show the current exercise. When the user has turned off Live Updates for Denz, the card SHALL show as standard ongoing, and Settings > Notifications SHALL say so and link to that setting.

#### Scenario: Promoted card
- **GIVEN** an Android 16 or later device where Live Updates are allowed for Denz
- **WHEN** a workout with 6 exercises is active, 2 completed, 1 skipped and the fourth current
- **THEN** the card is promoted, its progress bar has 6 segments with those statuses and a marker at the fourth, and the status bar chip shows the chronometer

#### Scenario: Live Updates turned off
- **GIVEN** the user turned off Live Updates for Denz in Android
- **WHEN** a workout is active
- **THEN** the card shows as a standard ongoing notification with the same content and actions
- **AND** Settings > Notifications shows "Live Updates are off for Denz" with a link to that Android setting

### Requirement: The Live Update progress bar shows each exercise's status
Its progress bar SHALL have one segment per exercise in workout order, sized by set count and coloured by status (completed, partial, skipped, current, pending). When the workout has more exercises than Android can draw as segments (10), neighbouring exercises SHALL be merged, trailing pending ones first. The current exercise SHALL keep its own segment, and the text SHALL state the exact progress.

#### Scenario: More exercises than segments
- **GIVEN** an Android 16 or later device and a workout with 14 exercises, 2 completed, the third current and 11 pending
- **WHEN** the card is shown
- **THEN** its progress bar has 10 segments: one for each of the first 9 exercises and one for the last 5 pending ones together
- **AND** the third segment is the current exercise alone and the text says "2 of 14 exercises done"

#### Scenario: Late in a long workout
- **GIVEN** an Android 16 or later device and a workout with 40 exercises where the 39th is current
- **WHEN** the card is shown
- **THEN** its progress bar has at most 10 segments and the current exercise has one of its own

#### Scenario: Status not by colour alone
- **GIVEN** the card is promoted
- **WHEN** the user reads it
- **THEN** the progress is also stated in text, for example "2 of 6 exercises done, 1 skipped"

### Requirement: On older Android the pinned card is a standard ongoing notification
On Android 12 to 15, the pinned card SHALL be a standard ongoing notification with the same title, text, chronometer and actions, and a plain progress bar of resolved sets out of all sets.

#### Scenario: Android 14
- **GIVEN** a device with Android 14
- **WHEN** a workout with 18 sets is active and 7 are completed or skipped
- **THEN** an ongoing notification shows the workout name, current set, elapsed time, a progress bar at 7 of 18 and the actions

### Requirement: Pinned card actions change the log without opening Denz
The pinned card SHALL offer Set done and Skip. Set done SHALL log the current set with the values Denz would prefill, exactly as SET DONE in the app, starting the rest timer the set calls for. It SHALL be offered only when every required value can be prefilled. Skip SHALL read "Skip rest" during rest and "Skip set" otherwise. Actions SHALL require the device to be unlocked (assumed).

#### Scenario: Set done from the shade
- **GIVEN** the card shows "Barbell Chest Press · Set 2 of 3" prefilled with 8 × 60 kg
- **WHEN** the user taps Set done in the notification shade
- **THEN** set 2 is logged as 8 × 60 kg without opening Denz, the rest timer starts and the card shows the rest

#### Scenario: Skip rest
- **GIVEN** the card shows a rest with 0:50 left
- **WHEN** the user taps Skip rest
- **THEN** the rest ends without an alert and the card shows the current set

#### Scenario: Skip set
- **GIVEN** no rest is running and the card shows "Cable Row · Set 3 of 3"
- **WHEN** the user taps Skip set
- **THEN** set 3 of Cable Row is skipped in the log and the card shows the next current set

#### Scenario: Values missing
- **GIVEN** the current set is a first-time exercise with empty values
- **WHEN** the card is shown
- **THEN** Set done is not offered and tapping the card opens the workout screen at that set

#### Scenario: Stale action
- **GIVEN** the card was built for Chest Press set 2 and the user already logged set 2 in the app
- **WHEN** an earlier Set done action from the card is delivered
- **THEN** nothing is logged and the card shows the current state

#### Scenario: Locked device
- **GIVEN** the device is locked and the card shows full content on the lock screen
- **WHEN** the user taps Set done
- **THEN** the device asks to be unlocked before the set is logged

#### Scenario: Undo in the app
- **GIVEN** the user logged a set from the card
- **WHEN** the user opens Denz
- **THEN** the set is shown completed and can be undone or edited as usual

### Requirement: A dismissed pinned card returns with the next session interaction
The user SHALL be able to dismiss the pinned card where Android allows it. A dismissed card SHALL NOT come back from background updates such as a rest starting or ending, or synced changes. It SHALL come back with the next interaction with the session on this device: a logging action or opening the workout screen.

#### Scenario: Swiped away
- **GIVEN** the pinned card is shown on Android 14 or later
- **WHEN** the user swipes it away and a rest timer later ends in the background
- **THEN** the card stays away

#### Scenario: Returns on interaction
- **GIVEN** the user swiped the pinned card away
- **WHEN** the user logs the next set in the app
- **THEN** the pinned card is shown again

### Requirement: Pin before start shows today's next session
When Pin before start is on, Denz SHALL show one standard pinned notification for today's next planned session that has not been started. It SHALL appear 60 min before a timed session (assumed) or at the Reminder time for an untimed one (assumed). It SHALL be removed at start, when resolved, at local midnight, or when turned off. While shown, no Gentle reminder SHALL be posted for that session.

#### Scenario: Timed session
- **GIVEN** Pin before start is on and "Push" is planned today at 18:00
- **WHEN** it is 17:00
- **THEN** a pinned notification "Next: Push · 18:00 · 6 exercises" is shown

#### Scenario: Starting replaces it
- **GIVEN** the pin before start for "Push" is shown
- **WHEN** the user starts "Push"
- **THEN** the pin before start disappears and the pinned session card is shown

#### Scenario: Not promoted
- **GIVEN** an Android 16 or later device
- **WHEN** the pin before start is shown
- **THEN** it is not promoted as a Live Update

#### Scenario: Swiped away
- **GIVEN** the user swiped away the pin before start for "Push"
- **WHEN** the schedule recalculates later that day
- **THEN** it is not shown again for "Push" today

#### Scenario: Off by default
- **GIVEN** a new install
- **WHEN** a session is planned today
- **THEN** no pin before start is shown

### Requirement: Cooldown finished alerts when rest ends outside Denz
When a rest timer ends while Denz is not on screen and Cooldown finished is on, Denz SHALL post a Cooldown finished notification "Rest over" naming the next set. Its sound and vibration SHALL follow the channel's Android settings, which start with vibration on and sound off (assumed). It SHALL be removed when the next set is logged or Denz is opened, and SHALL NOT be posted more than 5 min after the rest ended (assumed).

#### Scenario: Screen off
- **GIVEN** a rest timer of 1:30 is running and the screen is off
- **WHEN** the rest ends
- **THEN** a "Rest over · Next: Barbell Chest Press · Set 2 of 3" notification is posted with vibration

#### Scenario: Denz on screen
- **GIVEN** the workout screen is shown
- **WHEN** the rest ends
- **THEN** no notification is posted and the in-app alert rules apply

#### Scenario: Skipped rest
- **GIVEN** the user skipped the rest from the pinned card
- **WHEN** the original end time passes
- **THEN** no Cooldown finished notification is posted

#### Scenario: Far too late
- **GIVEN** the device delayed the end-of-rest check until 7 min after the rest ended
- **WHEN** the check runs
- **THEN** no notification is posted

### Requirement: Body metrics notifications obey the Body metrics category
Denz SHALL provide the Body metrics category for the weigh-in notifications of `body-metrics`, which own the rule for when one is due. They SHALL follow the same posting rules as every other category (category on, channel not off, posting allowed, public version, shared tap handling). Turning the category off SHALL remove a shown one. Until `body-metrics` exists, the category SHALL be switchable and post nothing.

#### Scenario: Category off
- **GIVEN** Body metrics is off
- **WHEN** a weigh-in notification would be due
- **THEN** no notification is posted

#### Scenario: Turning off removes
- **GIVEN** a Body metrics notification is shown
- **WHEN** the user turns Body metrics off
- **THEN** the notification disappears

#### Scenario: Before body metrics exist
- **GIVEN** Body metrics is on and the weigh-in rule of `body-metrics` is not yet part of Denz
- **WHEN** a week passes without a workout
- **THEN** no Body metrics notification is posted

### Requirement: In-app cards never notify by themselves
Cards inside Denz (Home cards, workout summary cards, missed-session prompts) SHALL NOT post notifications. Only the rules of this capability, and the weigh-in rule of `body-metrics` through its category, SHALL post.

#### Scenario: Home card
- **GIVEN** every category is on and a card on Home asks to log this week's weight
- **WHEN** the card is shown
- **THEN** no notification is posted because of the card

### Requirement: The lock screen shows only minimal workout information
Every notification SHALL have a public version without session, exercise or body details: "Workout in progress" with the chronometer, "Rest over", "Workout reminder", "Missed session" and "Next workout today" (assumed wording). When Android hides sensitive content on the lock screen, only these SHALL show.

#### Scenario: Lock screen hides details
- **GIVEN** Android is set to hide sensitive notification content on the lock screen
- **WHEN** the device is locked during a workout
- **THEN** the lock screen shows "Workout in progress" and the chronometer, without the workout or exercise name

#### Scenario: Reminder on the lock screen
- **GIVEN** the same lock-screen setting
- **WHEN** a gentle reminder is posted
- **THEN** the lock screen shows "Workout reminder" without session names

### Requirement: Tapping a notification opens the matching screen
Tapping a notification SHALL open Denz at:
- the workout screen for the pinned card and Cooldown finished;
- the session preview for a reminder or pin before start about one session;
- Plan > Calendar on today for a reminder about several sessions (assumed);
- Plan > Calendar with the missed-sessions prompt for Missed sessions, also now that Home shows the prompt.

#### Scenario: Pinned card tap
- **GIVEN** the pinned card is shown
- **WHEN** the user taps it
- **THEN** the workout screen opens at the current set

#### Scenario: Reminder tap
- **GIVEN** the reminder "Push · 18:00" is shown
- **WHEN** the user taps it
- **THEN** the session preview of "Push" opens with Start

#### Scenario: Missed tap
- **GIVEN** a Missed sessions notification is shown
- **WHEN** the user taps it
- **THEN** Plan > Calendar opens with the missed-sessions prompt for that program
- **AND** Home is not opened, although it shows the same prompt

#### Scenario: Target gone
- **GIVEN** a reminder for "Push" is shown and "Push" was deleted from the program on another device
- **WHEN** the user taps it
- **THEN** Plan > Calendar opens on today and no error is shown

### Requirement: Notifications work offline and signed out
Every category SHALL work without network and without sign-in, using only data on the device. Changes synced from another device SHALL be taken into account the next time a rule is evaluated.

#### Scenario: Airplane mode
- **GIVEN** the device is in airplane mode, the user is signed out and On schedule is chosen
- **WHEN** a timed session's planned time arrives
- **THEN** the reminder is posted

#### Scenario: Started on another device
- **GIVEN** On schedule, "Push" planned at 18:00, and "Push" was started on the tablet at 17:45 and synced to the phone
- **WHEN** it is 18:00
- **THEN** the phone posts no reminder

### Requirement: Notifications are light on battery and never stall the app
The pinned card SHALL be updated only when its content changes and at most once per second, except that a card action or the end of a rest MAY update it at once. Chronometers SHALL count without updates. No notification SHALL be built or posted on the main thread. Background wake-ups SHALL be at most one per rest end plus one per planned reminder or daily check. A card action SHALL apply within 1 s with Denz running and 3 s from a cold start on the reference device (assumed).

#### Scenario: Rapid logging
- **GIVEN** the pinned card is shown
- **WHEN** the user logs 5 sets within 3 seconds in the app
- **THEN** the card is updated at most 4 times and ends showing the latest state

#### Scenario: Nothing changed
- **GIVEN** the pinned card already shows the current state
- **WHEN** a card action or the end of a rest asks for an update that changes nothing on the card
- **THEN** the card is not posted again

#### Scenario: Cold action
- **GIVEN** Denz's process was ended while a workout is active and the card is shown
- **WHEN** the user taps Set done on the card
- **THEN** the set is logged and the card updated within 3 s
