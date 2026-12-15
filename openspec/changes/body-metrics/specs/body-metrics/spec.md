# Spec Delta

## Purpose

Lets a user record and review their bodyweight, body fat and body measurements over time, prompts a weekly weigh-in without nagging, and gives other features the bodyweight that applies to a workout, while keeping this sensitive health data private to the user's own device and account.

## ADDED Requirements

### Requirement: A fixed list of body metrics is offered
The app SHALL offer exactly these body metrics, in this order: Bodyweight, Body fat, Waist, Chest, Hips, Arm, Thigh, Neck. Each metric SHALL have a name and an icon with a TalkBack description. Arm and thigh SHALL each be one value with no left or right side (assumed). The user SHALL NOT be able to add, rename or remove metrics.

#### Scenario: Metric list in the entry sheet
- **GIVEN** the user opens the entry sheet
- **WHEN** the user expands "More metrics"
- **THEN** Bodyweight is shown first, followed by Body fat, Waist, Chest, Hips, Arm, Thigh and Neck in that order
- **AND** each metric shows its name and icon

#### Scenario: No custom metrics
- **WHEN** the user looks for a way to add a metric in the entry sheet or the history screen
- **THEN** no add, rename or remove metric action exists

### Requirement: Body values are shown and entered in the user's units
Bodyweight SHALL be shown and entered in the user's weight unit (kg or lb). Measurements SHALL be in cm when the distance unit is km and in inches when it is mi (assumed). Body fat SHALL always be in %. Values SHALL be shown with at most 1 fraction digit in the region's number format (assumed). Changing a unit SHALL change only how values are shown, never the stored values.

#### Scenario: Metric units
- **GIVEN** the weight unit is kg and the distance unit is km on a da-DK device
- **WHEN** bodyweight 80.5 kg and waist 85 cm are shown
- **THEN** they read "80,5 kg" and "85 cm"

#### Scenario: Imperial units
- **GIVEN** the weight unit is lb and the distance unit is mi on an en-US device
- **WHEN** the same entries are shown
- **THEN** they read "177.5 lb" and "33.5 in"

#### Scenario: Switching units keeps history
- **GIVEN** a bodyweight entry of 80 kg exists
- **WHEN** the user switches the weight unit to lb and back to kg
- **THEN** the entry reads "80 kg" again

#### Scenario: Body fat ignores units
- **GIVEN** a body fat entry of 18.5 % exists and the units are lb and mi
- **WHEN** the entry is shown on an en-US device
- **THEN** it reads "18.5 %"

### Requirement: User can log body metrics from the entry sheet
The entry sheet SHALL show a date (today by default), a Bodyweight field and a "More metrics" control revealing the other metrics. Each field SHALL show the metric's most recent value as a hint, not as a value. A valid value SHALL be saved automatically as one entry for that metric and date, with no Save button. Done SHALL close the sheet and keep what was saved.

#### Scenario: Log bodyweight only
- **GIVEN** the user opens the entry sheet
- **WHEN** the user types "80,5" in Bodyweight on a da-DK device with kg and taps Done
- **THEN** one bodyweight entry of 80.5 kg dated today is stored
- **AND** no entries are stored for the other metrics

#### Scenario: Log several metrics at once
- **GIVEN** the entry sheet is open
- **WHEN** the user enters bodyweight 80, expands "More metrics", enters waist 85 and body fat 18 and taps Done
- **THEN** three entries with today's date are stored, one per metric

#### Scenario: Hint shows the previous value
- **GIVEN** the last bodyweight entry is 81 kg
- **WHEN** the user opens the entry sheet
- **THEN** the Bodyweight field is empty and its hint reads "Last: 81 kg"

#### Scenario: Correcting a value before closing
- **GIVEN** the user typed bodyweight 8 and then 80 in the open sheet
- **WHEN** the user taps Done
- **THEN** exactly one bodyweight entry of 80 kg is stored

#### Scenario: Clearing a value before closing
- **GIVEN** the user typed waist 85 in the open sheet
- **WHEN** the user clears the waist field and taps Done
- **THEN** no waist entry is stored

#### Scenario: Leaving without values
- **GIVEN** the user opened the entry sheet
- **WHEN** the user closes it with back without entering a value
- **THEN** nothing is stored

#### Scenario: Log offline and signed out
- **GIVEN** the device is offline and the user is signed out
- **WHEN** the user logs bodyweight 80 kg
- **THEN** the entry is stored and shown in history at once

#### Scenario: Sheet survives process death
- **GIVEN** the user typed waist 85 and the date yesterday in the open sheet
- **WHEN** the app process is killed in the background and the user returns
- **THEN** the sheet shows waist 85 and yesterday's date
- **AND** exactly one waist entry of 85 cm dated yesterday is stored

### Requirement: Entry dates are chosen by the user and never in the future
An entry's date SHALL default to today and SHALL be changeable to any past date from 1 January 2000 (assumed) up to today in the phone's current time zone. Future dates SHALL NOT be selectable. Changing the date in an open sheet SHALL apply to every value saved in that sheet.

#### Scenario: Log for yesterday
- **GIVEN** the entry sheet is open
- **WHEN** the user picks yesterday and enters bodyweight 80
- **THEN** the entry is dated yesterday

#### Scenario: Future dates refused
- **GIVEN** the date picker is open
- **WHEN** the user tries to pick tomorrow
- **THEN** tomorrow cannot be selected

#### Scenario: Date change applies to saved values
- **GIVEN** the user entered bodyweight 80 with today's date in the open sheet
- **WHEN** the user changes the date to two days ago
- **THEN** the bodyweight entry is dated two days ago

### Requirement: Body values are validated
Input SHALL use the regional decimal input rules (the region's separator, and a dot in comma regions). Values SHALL be within plausible ranges (assumed): bodyweight 20–400 kg, body fat 2–75 %, measurements 10–300 cm, checked in the display unit after conversion, with at most 1 fraction digit. An invalid value SHALL show an inline error naming the allowed range in the display unit and SHALL NOT be stored.

#### Scenario: Comma and dot both accepted in Denmark
- **GIVEN** a da-DK device with kg
- **WHEN** the user enters "80,5" or "80.5" as bodyweight
- **THEN** 80.5 kg is stored in both cases

#### Scenario: Out of range
- **GIVEN** the weight unit is kg
- **WHEN** the user enters bodyweight 800
- **THEN** an inline error says the value must be between 20 and 400 kg
- **BUT** nothing is stored

#### Scenario: Range shown in pounds
- **GIVEN** the weight unit is lb
- **WHEN** the user enters bodyweight 1000
- **THEN** the inline error names the range in lb

#### Scenario: Too precise or malformed
- **WHEN** the user enters "80.25", "8o" or "80,5,1" as bodyweight
- **THEN** an inline error is shown and nothing is stored

#### Scenario: Previous valid value kept while invalid
- **GIVEN** the user entered bodyweight 80 in the open sheet
- **WHEN** the user changes it to 800 and taps Done
- **THEN** the stored bodyweight entry is 80 kg

### Requirement: The history screen shows each metric's entries and trend
A history screen SHALL show a metric selector (Bodyweight by default), a trend chart of the selected metric's entries over time, and the entries newest first with date, value and the change from the previous entry. A "Log" action SHALL be pinned in the thumb zone. A metric with no entries SHALL show an empty state with Log. The chart SHALL have a TalkBack description of its range and latest value.

#### Scenario: Bodyweight history
- **GIVEN** bodyweight entries of 82 kg four weeks ago, 81 kg two weeks ago and 80 kg today exist
- **WHEN** the user opens the history screen
- **THEN** Bodyweight is selected
- **AND** the entries are listed 80, 81, 82 with today's entry first and "−1 kg" on it
- **AND** the chart shows the three points

#### Scenario: Switch metric
- **GIVEN** the history screen shows Bodyweight
- **WHEN** the user selects Waist
- **THEN** only waist entries are listed and charted

#### Scenario: Empty metric
- **GIVEN** no neck entries exist
- **WHEN** the user selects Neck
- **THEN** an empty state says no entries yet and offers Log

#### Scenario: Log from history
- **GIVEN** the history screen shows Waist
- **WHEN** the user taps Log
- **THEN** the entry sheet opens with the waist field visible

#### Scenario: Several entries on one day
- **GIVEN** two bodyweight entries are dated today, 80.4 kg logged in the morning and 80.9 kg logged in the evening
- **WHEN** the history is shown
- **THEN** both are listed, the later-logged one first

#### Scenario: Chart described for TalkBack
- **GIVEN** TalkBack is on and the chart shows bodyweight
- **WHEN** focus reaches the chart
- **THEN** it announces the date range, the lowest and highest values and the latest value

#### Scenario: Long history stays smooth
- **GIVEN** 1,000 bodyweight entries exist
- **WHEN** the user scrolls the history list
- **THEN** the list scrolls without visible stutter

### Requirement: User can edit an entry
Tapping an entry in the history SHALL open it for editing its value and date, with the same validation and automatic saving as logging. The edit SHALL apply to that entry only.

#### Scenario: Correct a value
- **GIVEN** a bodyweight entry of 80 kg dated today
- **WHEN** the user taps it, changes the value to 79,8 on a da-DK device and closes the editor
- **THEN** the entry reads 79.8 kg and no new entry is created

#### Scenario: Move an entry to another date
- **GIVEN** a waist entry dated today
- **WHEN** the user changes its date to last Monday
- **THEN** the entry is listed under last Monday

#### Scenario: Invalid edit not stored
- **GIVEN** a bodyweight entry of 80 kg
- **WHEN** the user changes the value to 5 and closes the editor
- **THEN** the entry still reads 80 kg

### Requirement: User can delete an entry with undo
The user SHALL be able to delete an entry from the history list (swipe or the entry's action) and from its editor. Deletion SHALL take effect at once with an undo prompt and no confirmation dialog. Undo SHALL restore the entry exactly.

#### Scenario: Delete and undo
- **GIVEN** a bodyweight entry of 80 kg dated today
- **WHEN** the user deletes it and taps Undo
- **THEN** the entry is listed again with 80 kg and today's date

#### Scenario: Delete without undo
- **GIVEN** a bodyweight entry of 80 kg is the latest bodyweight entry
- **WHEN** the user deletes it and the undo prompt times out
- **THEN** the entry is gone from history
- **AND** the previous bodyweight entry is now the latest

#### Scenario: Delete offline
- **GIVEN** the device is offline
- **WHEN** the user deletes an entry
- **THEN** it disappears at once

### Requirement: The bodyweight in effect at a moment is available to other features
For a moment, the bodyweight in effect SHALL be the latest bodyweight entry measured at or before the end of that moment's local calendar day (assumed). Among several, the one measured latest SHALL apply, and on equal times the one logged last. If there is none, there SHALL be no bodyweight in effect. Later entries, edits and deletions SHALL change the result for affected moments.

#### Scenario: Latest earlier entry
- **GIVEN** bodyweight entries of 82 kg on 1 March and 80 kg on 15 March
- **WHEN** the bodyweight in effect for a workout on 10 March is looked up
- **THEN** it is 82 kg

#### Scenario: Weigh-in later the same day counts
- **GIVEN** a workout finished at 18:00 today and the user logs bodyweight 80 kg at 18:05 today
- **WHEN** the bodyweight in effect for that workout is looked up
- **THEN** it is 80 kg

#### Scenario: Nothing before the moment
- **GIVEN** the only bodyweight entry is dated 15 March
- **WHEN** the bodyweight in effect for a workout on 10 March is looked up
- **THEN** there is no bodyweight in effect

#### Scenario: Deleted entry no longer applies
- **GIVEN** bodyweight entries of 82 kg on 1 March and 80 kg on 9 March
- **WHEN** the 9 March entry is deleted and the bodyweight in effect for 10 March is looked up
- **THEN** it is 82 kg

#### Scenario: Other metrics are ignored
- **GIVEN** only waist and body fat entries exist
- **WHEN** the bodyweight in effect is looked up for any moment
- **THEN** there is no bodyweight in effect

### Requirement: Bodyweight-based sets use the bodyweight in effect for volume
For sets whose weight-entry convention is bodyweight, weighted or assisted, volume SHALL use the session's bodyweight in effect: bodyweight × reps, (bodyweight + added) × reps, or max(bodyweight − assistance, 0) × reps (assumed). With no bodyweight in effect, those sets SHALL count reps only, and the workout summary's volume SHALL say "Log your weight for volume" with a Log action (assumed: the summary is the one place with this prompt).

#### Scenario: Pull-ups with a bodyweight
- **GIVEN** a bodyweight of 80 kg is in effect for a session with 3 × 10 pull-ups (bodyweight convention)
- **WHEN** the session's volume is computed
- **THEN** the pull-ups contribute 2,400 kg

#### Scenario: Weighted and assisted
- **GIVEN** a bodyweight of 80 kg is in effect
- **WHEN** a set of 5 dips with +20 kg (weighted) and a set of 8 pull-ups with 30 kg assistance (assisted) are counted
- **THEN** they contribute 500 kg and 400 kg

#### Scenario: Assistance above bodyweight
- **GIVEN** a bodyweight of 60 kg is in effect
- **WHEN** a set of 5 pull-ups with 70 kg assistance is counted
- **THEN** it contributes 0 kg

#### Scenario: No bodyweight logged
- **GIVEN** no bodyweight is in effect for a session with 3 × 10 push-ups
- **WHEN** the session's workout summary is shown
- **THEN** the push-ups count as 30 reps and add no weight
- **AND** the summary's volume shows "Log your weight for volume" with Log

#### Scenario: Logging weight fills in the volume
- **GIVEN** the workout summary shows "Log your weight for volume"
- **WHEN** the user taps Log and logs bodyweight 80 kg
- **THEN** the summary's volume includes the bodyweight sets without reopening the summary

#### Scenario: Volume never changes the log
- **GIVEN** a logged session with bodyweight sets
- **WHEN** the user later logs, edits or deletes bodyweight entries
- **THEN** the session's logged sets are unchanged
- **BUT** its computed volume reflects the bodyweight now in effect for it

### Requirement: A weekly weigh-in is due when no recent bodyweight exists
A weigh-in SHALL be due when the weekly weigh-in reminder is on and no bodyweight entry is measured within the last 7 days (assumed), counted as the last 7 local calendar days including today. Entries of other metrics SHALL NOT count.

#### Scenario: Due after a week
- **GIVEN** the reminder is on and the latest bodyweight entry is dated 7 days ago
- **WHEN** due state is evaluated today
- **THEN** a weigh-in is due

#### Scenario: Not due within the week
- **GIVEN** the reminder is on and the latest bodyweight entry is dated 6 days ago
- **WHEN** due state is evaluated today
- **THEN** no weigh-in is due

#### Scenario: Never weighed in
- **GIVEN** the reminder is on and no bodyweight entry exists
- **WHEN** due state is evaluated
- **THEN** a weigh-in is due

#### Scenario: Only measurements logged
- **GIVEN** the reminder is on, a waist entry is dated today and the latest bodyweight entry is 10 days old
- **WHEN** due state is evaluated
- **THEN** a weigh-in is due

#### Scenario: Reminder off
- **GIVEN** the reminder is off and no bodyweight entry exists
- **WHEN** due state is evaluated
- **THEN** no weigh-in is due

### Requirement: A weigh-in card is shown on the workout summary when due
When a weigh-in is due and not snoozed on this device, the summary of a completed workout SHALL show a card "Log this week's weight?" with Log and Later. Log SHALL open the entry sheet. After a bodyweight entry is saved, the card SHALL disappear. The card SHALL never post a notification.

#### Scenario: Card after a workout
- **GIVEN** a weigh-in is due and not snoozed
- **WHEN** the user finishes a workout and the summary opens
- **THEN** the card "Log this week's weight?" with Log and Later is shown

#### Scenario: Not shown when not due
- **GIVEN** the user logged bodyweight yesterday
- **WHEN** the workout summary opens
- **THEN** no weigh-in card is shown

#### Scenario: Log from the card
- **GIVEN** the summary shows the weigh-in card
- **WHEN** the user taps Log and logs bodyweight 80 kg
- **THEN** the card disappears from the summary

### Requirement: A weigh-in card is shown on Home when due
When a weigh-in is due and not snoozed on this device, Home's Current view SHALL show the same weigh-in card in Home's region for cards from other features, below the workout cards and after the welcome card. It SHALL never cover or move the active workout card or the Start actions.

#### Scenario: Card on Home
- **GIVEN** a weigh-in is due and not snoozed
- **WHEN** the user opens Home
- **THEN** the weigh-in card is shown after the workout cards

#### Scenario: Card after the welcome card
- **GIVEN** a weigh-in is due and the welcome card is also shown
- **WHEN** the user opens Home
- **THEN** the weigh-in card is shown directly after the welcome card

#### Scenario: Card leaves after weighing in
- **GIVEN** Home shows the weigh-in card
- **WHEN** the user logs a bodyweight entry from anywhere
- **THEN** the card disappears from Home

#### Scenario: Card offline
- **GIVEN** the device is offline and signed out and a weigh-in is due
- **WHEN** the user opens Home
- **THEN** the weigh-in card is shown

### Requirement: Later snoozes the weigh-in reminder on this device
Later on either weigh-in card SHALL hide both cards on this device for 7 days (assumed), with no confirmation. The snooze SHALL end early when a bodyweight entry is saved. The snooze SHALL NOT sync to other devices (assumed).

#### Scenario: Later hides both cards
- **GIVEN** the workout summary shows the weigh-in card
- **WHEN** the user taps Later
- **THEN** the card disappears
- **AND** Home shows no weigh-in card for the next 7 days

#### Scenario: Due again after the snooze
- **GIVEN** the user tapped Later 7 days ago and still logged no bodyweight
- **WHEN** the user opens Home
- **THEN** the weigh-in card is shown again

#### Scenario: Snooze is per device
- **GIVEN** the user tapped Later on the phone and is signed in on the tablet
- **WHEN** a weigh-in is due and the user opens Home on the tablet
- **THEN** the tablet shows the weigh-in card

### Requirement: A weigh-in notification is posted only after a week without workouts
A weigh-in notification SHALL be posted only when all hold: the Body metrics notification category is enabled, notifications are permitted, a weigh-in is due and not snoozed, no workout was completed in the last 7 days, and no weigh-in notification was posted in the last 7 days (assumed). Tapping it SHALL open the entry sheet. It SHALL need no network.

#### Scenario: Week without workouts
- **GIVEN** the Body metrics category is enabled, a weigh-in is due and the last completed workout was 8 days ago
- **WHEN** the daily check runs
- **THEN** one notification "Log this week's weight?" is posted

#### Scenario: Recent workout means no notification
- **GIVEN** the Body metrics category is enabled, a weigh-in is due and a workout was completed 3 days ago
- **WHEN** the daily check runs
- **THEN** no notification is posted

#### Scenario: Category disabled
- **GIVEN** the Body metrics category is disabled, a weigh-in is due and there was no workout for 10 days
- **WHEN** the daily check runs
- **THEN** no notification is posted

#### Scenario: No repeat within a week
- **GIVEN** a weigh-in notification was posted 3 days ago and the conditions still hold
- **WHEN** the daily check runs
- **THEN** no new notification is posted

#### Scenario: Tap opens the entry sheet
- **GIVEN** a weigh-in notification is shown
- **WHEN** the user taps it
- **THEN** the app opens with the entry sheet over the bodyweight history

#### Scenario: Offline device
- **GIVEN** the device has been offline for 8 days with no workouts and the conditions hold
- **WHEN** the daily check runs
- **THEN** the notification is posted

### Requirement: User can turn the weekly weigh-in reminder off
Settings SHALL have a Body metrics section with a "Weekly weigh-in reminder" switch, On by default (assumed). Off SHALL stop the weigh-in cards and the weigh-in notification, and SHALL leave logging, history and volume unchanged. The setting SHALL sync with the account as a user preference.

#### Scenario: Turn off
- **GIVEN** a weigh-in is due and Home shows the weigh-in card
- **WHEN** the user turns the reminder off in Settings and returns to Home
- **THEN** no weigh-in card is shown

#### Scenario: Setting follows the account
- **GIVEN** the user is signed in on phone and tablet
- **WHEN** the user turns the reminder off on the phone and both devices sync
- **THEN** the tablet's switch is off

### Requirement: The Progress BODY section shows the latest values and a bodyweight trend
The BODY section of Home > Progress SHALL show the latest value and date of each metric that has entries, in the fixed metric order, a mini trend of bodyweight entries from the last 90 days (assumed), and a Log action. Tapping a value or the trend SHALL open the history for that metric. With no entries, it SHALL show a short prompt with Log.

#### Scenario: Section with data
- **GIVEN** bodyweight entries in the last 90 days with the latest 80 kg today and a waist entry of 85 cm last week
- **WHEN** the user opens Home > Progress
- **THEN** the BODY section shows "80 kg" with today's date, "85 cm" with last week's date and a bodyweight mini trend

#### Scenario: Open history from the section
- **GIVEN** the BODY section shows a waist value
- **WHEN** the user taps it
- **THEN** the history screen opens with Waist selected

#### Scenario: Empty section
- **GIVEN** no body entries exist
- **WHEN** the user opens Home > Progress
- **THEN** the BODY section shows a prompt to log body metrics with Log

#### Scenario: Trend described for TalkBack
- **GIVEN** TalkBack is on
- **WHEN** focus reaches the mini trend
- **THEN** it announces the bodyweight change over the shown period

### Requirement: Body entries sync with the user's own account
When signed in, body entries, their edits and deletions SHALL sync with the user's account only, merging per field, a delete winning over a concurrent edit. Signed out, body entries SHALL stay on the device and SHALL upload when the user later signs in. Derived values (latest values, trends, changes, due state, volume) SHALL NOT be synced.

#### Scenario: Entry reaches the other device
- **GIVEN** the user is signed in on phone and tablet
- **WHEN** the user logs bodyweight 80 kg on the phone and both devices sync
- **THEN** the tablet's history shows the entry

#### Scenario: Offline entry uploads later
- **GIVEN** the user is signed in and the phone is offline
- **WHEN** the user logs an entry and the phone reconnects
- **THEN** the entry syncs without user action

#### Scenario: Signed-out entries upload on sign-in
- **GIVEN** the user logged entries while signed out and the account has no cloud data
- **WHEN** the user signs in
- **THEN** the entries are uploaded to the account

#### Scenario: Delete wins over a concurrent edit
- **GIVEN** both devices hold the same entry and are offline
- **WHEN** the phone deletes it, the tablet edits its value and both sync
- **THEN** the entry is deleted on both devices

#### Scenario: Concurrent edits of different fields
- **GIVEN** both devices hold the same entry and are offline
- **WHEN** the phone changes its value and the tablet changes its date and both sync
- **THEN** both devices show the new value and the new date

### Requirement: Body data stays private
Body entries SHALL NOT be included in any shared (portable) file. They SHALL be sent only to the signed-in user's own account. Body values SHALL NOT appear in logs, crash data or notification text beyond the reminder prompt. Body data SHALL NOT be included in Android cloud or device-transfer backups.

#### Scenario: Shared exercise file has no body data
- **GIVEN** the user has body entries and shares an exercise
- **WHEN** the shared file is inspected
- **THEN** it contains no body metric, value or date

#### Scenario: Another account never sees the data
- **GIVEN** user A has body entries in the cloud
- **WHEN** user B signs in on another device and syncs
- **THEN** user B receives none of user A's body entries

#### Scenario: Notification shows no values
- **GIVEN** a weigh-in notification is posted
- **WHEN** it is shown on the lock screen
- **THEN** it shows only the prompt and no body values

### Requirement: Entries of unknown metrics are preserved but hidden
An entry whose metric this app version does not know (for example from a newer version on another device) SHALL be kept and synced unchanged, SHALL NOT be shown, and SHALL NOT affect latest values, trends, due state or volume.

#### Scenario: Newer metric from another device
- **GIVEN** a newer app version on the tablet logged an entry of a metric this phone does not know
- **WHEN** the phone syncs
- **THEN** the phone shows no new metric and its history is unchanged
- **AND** the entry is still present on the tablet after both sync again

### Requirement: Body metric screens meet the accessibility baseline
The entry sheet, history screen, weigh-in cards and BODY section SHALL have TalkBack labels for every value, icon and action, touch targets of at least 48 dp, and SHALL keep every action reachable at 200% font scale on phone and tablet.

#### Scenario: Entry sheet at 200% font scale
- **GIVEN** the font scale is 200% on a phone
- **WHEN** the user opens the entry sheet and expands "More metrics"
- **THEN** every field, the date and Done are reachable without clipping

#### Scenario: History entries read aloud
- **GIVEN** TalkBack is on
- **WHEN** focus reaches a history entry
- **THEN** it announces the metric, value with unit, date and change from the previous entry

### Requirement: Body metric screens never wait on storage
The entry sheet, history screen, weigh-in cards and BODY section SHALL render without a blocking progress indicator, and a saved value SHALL be visible in the history and the BODY section within one frame of being saved. Opening the history with 1,000 entries SHALL show content within 300 ms on the reference device (assumed).

#### Scenario: Instant feedback
- **GIVEN** the history screen is open behind the entry sheet
- **WHEN** the user enters a valid bodyweight
- **THEN** the history shows the new entry without a progress indicator
