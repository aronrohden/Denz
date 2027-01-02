# Spec Delta

## Purpose

Turns a reached goal into a lasting achievement: detects when a goal is met, records what, when and how it was achieved, celebrates it inside the app, and keeps an archive the user can browse later, consistent across devices.

## ADDED Requirements

### Requirement: What meets a goal
A goal SHALL be met by evidence that comes after its creation and, when it has a deadline, before the end of the deadline day: a completed working set of a finished workout for performance goals, a body entry for body goals, the period total for volume goals, and phase or program completion for completion goals. Weekly goals SHALL never produce achievements.

#### Scenario: Earlier sets do not count
- **GIVEN** a goal "Pull-Up 20 reps" created at 10:00
- **WHEN** the user edits a workout from last week so a set reads 20 reps
- **THEN** the goal is not met

#### Scenario: Set after the deadline
- **GIVEN** a goal with deadline 31 March that expired
- **WHEN** a qualifying set is completed on 2 April
- **THEN** the goal stays expired and no achievement is recorded

#### Scenario: Weekly goal never becomes an achievement
- **GIVEN** a goal "4 sessions a week"
- **WHEN** the user meets it for 10 weeks in a row
- **THEN** the streak shows 10 weeks and no achievement is recorded

### Requirement: Achievement is recorded when the evidence is final
An achievement SHALL be recorded when the evidence becomes final: when the workout containing the qualifying sets is finished (completed or auto-finished), when a qualifying body entry is saved, when a phase or program completes, or when such evidence arrives by sync. Sets of an active or discarded workout SHALL NOT record an achievement. Recording SHALL make the goal achieved.

#### Scenario: Recorded at finish
- **GIVEN** a goal "Barbell Chest Press 8RM ≥ 100 kg" and an active workout with a completed 100 kg × 8 set
- **WHEN** the user finishes the workout
- **THEN** the achievement is recorded and the goal shows "Achieved" with the secondary colour and a check icon

#### Scenario: Discarded workout
- **GIVEN** an active workout with a set that meets a goal
- **WHEN** the user discards the workout
- **THEN** no achievement is recorded and the goal stays active

#### Scenario: Body entry
- **GIVEN** a goal "Bodyweight ≤ 80 kg"
- **WHEN** the user saves a bodyweight entry of 79.6 kg
- **THEN** the achievement is recorded at once

#### Scenario: Phase completed by a skip
- **GIVEN** a goal "Complete Foundation" with 11 of 12 sessions done
- **WHEN** the user skips the last missed session of the phase
- **THEN** the achievement is recorded with the phase as its source

### Requirement: Achievement details
An achievement SHALL show the goal's title and target, the value reached, the date and time it was achieved, its source (exercise, option, set and session for performance goals; the session that crossed the target for volume goals; the body entry for body goals; the phase or program and the last session for completion goals), how long it took from goal creation ("in 6 weeks"), and a journey chart.

#### Scenario: Performance achievement details
- **GIVEN** the goal "Barbell Chest Press 8RM ≥ 100 kg" created on 1 February with baseline 92.5 kg
- **WHEN** it was achieved with 100 kg × 8 in set 3 of "Push" on 15 March
- **THEN** the achievement shows "100 kg × 8", "15 Mar", "Push · set 3", "in 6 weeks" and the journey chart

#### Scenario: Completion achievement details
- **GIVEN** the goal "Complete Foundation" was achieved when "Day 12" was finished
- **WHEN** the user opens the achievement
- **THEN** it shows the phase "Foundation", its program and "Day 12" as the last session

### Requirement: Journey chart
The achievement detail SHALL show a chart of the goal's value from creation to the moment it was achieved: the baseline, each data point, the target line, the straight line from baseline to target by the deadline when there was one, and a marker at the achievement. The chart SHALL have a TalkBack description with the start value, the achieved value and the time taken.

#### Scenario: Chart with a deadline
- **GIVEN** a body goal with a deadline achieved before it
- **WHEN** the user opens the achievement
- **THEN** the chart shows the entries, the target line, the line from baseline to target by the deadline and the achievement marker

#### Scenario: Source data removed later
- **GIVEN** an achievement whose workout was later discarded
- **WHEN** the user opens the achievement
- **THEN** the chart still shows the baseline and the achieved value, and the source shows "Workout no longer available"

### Requirement: Achievements are facts once earned
Once recorded, an achievement SHALL stay, with its details, when the source log is edited or discarded, body entries are changed, thresholds change or the goal's program is deleted (assumed). Achievements SHALL NOT be removed or edited by the user (assumed). An achievement SHALL be kept for an abandoned goal when it arrives by sync, and the goal SHALL then show as achieved (assumed).

#### Scenario: Log corrected after achievement
- **GIVEN** an achievement recorded from a 100 kg × 8 set
- **WHEN** the user corrects that set to 97.5 kg × 8
- **THEN** the achievement remains with "100 kg × 8"

#### Scenario: Abandoned on one device, achieved on another
- **GIVEN** the phone abandons a goal offline while the tablet records its achievement
- **WHEN** both sync
- **THEN** both devices show the goal as achieved

### Requirement: Earliest evidence wins
When a device knows evidence that met the goal earlier than the recorded achievement's evidence (for example after sync), the achievement's details SHALL move to the earliest evidence (assumed), so every device converges on the same details.

#### Scenario: Earlier set arrives by sync
- **GIVEN** the phone recorded an achievement from a set on 15 March
- **WHEN** a qualifying set from 12 March logged offline on the tablet arrives
- **THEN** both devices show the achievement as achieved on 12 March with the tablet's set as source

### Requirement: One achievement per goal across devices
A goal SHALL have at most one achievement. When two devices detect the same achievement, the user SHALL see one achievement on every device after sync.

#### Scenario: Two devices detect
- **GIVEN** a goal met by a workout that syncs to the tablet before the phone records the achievement
- **WHEN** both devices record the achievement and sync
- **THEN** the archive on both devices lists the achievement once

### Requirement: Goal reached during a workout
When a completed set in the active workout meets an active performance or volume goal (counting the workout's own earlier sets), the set SHALL show a "Goal reached" badge in the secondary colour with a check icon and text. Undoing or editing the set SHALL remove the badge.

#### Scenario: Badge at SET DONE
- **GIVEN** an active goal "Barbell Chest Press 8RM ≥ 100 kg"
- **WHEN** the user taps SET DONE on 100 kg × 8
- **THEN** the set shows "Goal reached" with a check icon and a short celebration plays once

#### Scenario: Undo removes the badge
- **GIVEN** a set shows "Goal reached"
- **WHEN** the user taps Undo last set
- **THEN** the badge disappears and the goal stays active

#### Scenario: Volume goal crossed in a workout
- **GIVEN** a goal "10,000 kg in December" at 9,800 kg
- **WHEN** a completed set brings this December's total past 10,000 kg
- **THEN** that set shows "Goal reached"

### Requirement: Goal celebration on the workout screen
A goal reached by a set completed on the visible workout screen SHALL play one short celebration with one haptic per `personal-records`' rules, on the brief badge when the set's badge is out of view, and instantly with "Remove animations". Restore, rotation and sets completed elsewhere SHALL NOT celebrate. A set that is also a new record SHALL show both badges and celebrate once.

#### Scenario: No celebration after restore
- **GIVEN** a set showed "Goal reached" and the app process was killed
- **WHEN** the user returns to the workout
- **THEN** the badge is shown without a celebration

#### Scenario: Goal reached from the notification
- **GIVEN** the workout screen is not shown and the next set would reach a goal
- **WHEN** the user completes it from the pinned notification and then opens the workout screen
- **THEN** the set shows "Goal reached" without animation, haptic or announcement

#### Scenario: New record and goal on one set
- **GIVEN** a set beats the heaviest record and reaches a goal
- **WHEN** the user taps SET DONE
- **THEN** the set shows both badges, and one celebration and one celebration haptic are given

#### Scenario: Goal reached on the last set of an exercise
- **GIVEN** the last set of Barbell Chest Press is current and would reach a goal
- **WHEN** the user taps SET DONE and the next exercise becomes current
- **THEN** a brief badge shows "Goal reached" and "Barbell Chest Press", and disappears by itself after about 2 s

### Requirement: Achievements on the workout summary
The workout summary SHALL list the achievements whose source is that workout, as achievements earned in `workout-summary`, each with its title and a check icon. They SHALL take part in the summary's celebration.

#### Scenario: Achievement on the summary
- **GIVEN** a workout met the goal "Barbell Chest Press 8RM ≥ 100 kg"
- **WHEN** the summary opens after Finish
- **THEN** the achievement is listed after the new PBs and the celebration plays

#### Scenario: Completion achievement on the summary
- **GIVEN** a workout was the last session of the phase "Foundation" with a goal for it
- **WHEN** the summary opens
- **THEN** "Complete Foundation" is listed as an achievement

### Requirement: Celebration stays in the app
Achievements SHALL be celebrated only inside the app. Denz SHALL NOT post any notification for goals or achievements.

#### Scenario: Achievement while the app is in the background
- **GIVEN** the tablet is closed and a synced body entry meets a goal
- **WHEN** the achievement is recorded
- **THEN** no notification is posted

### Requirement: New achievements are highlighted
An achievement the user has not yet seen on this device SHALL be shown as a "New" row at the top of the GOALS section and marked "New" in the ACHIEVEMENTS entry on Home > Progress, with one short celebration the first time Progress shows it (assumed). HIGHLIGHTS SHALL list recent achievements per `progress-insights`. Opening the achievement or the archive SHALL mark it seen on this device only (assumed).

#### Scenario: Achieved from a body entry
- **GIVEN** a body goal was achieved from an entry logged outside a workout
- **WHEN** the user opens Home > Progress
- **THEN** the GOALS section shows the achievement as a "New" row, HIGHLIGHTS lists it and a short celebration plays once

#### Scenario: Seen achievement
- **GIVEN** the user opened the achievement
- **WHEN** Home > Progress is shown again
- **THEN** the achievement has no "New" mark and no celebration plays

### Requirement: Achievements archive
The ACHIEVEMENTS entry on Home > Progress SHALL show the number of achievements and the latest one, and open the archive. The archive SHALL list achievements newest first with title, date and type icon, and open the achievement detail. Without achievements the entry SHALL read "No achievements yet. Reach a goal to earn one."

#### Scenario: Archive order
- **GIVEN** achievements earned on 2 March and 15 March
- **WHEN** the user opens the archive
- **THEN** the 15 March achievement is listed first

#### Scenario: Empty archive
- **GIVEN** the user has no achievements
- **WHEN** Home > Progress is shown
- **THEN** the ACHIEVEMENTS entry reads "No achievements yet. Reach a goal to earn one."

### Requirement: Achievements work offline and signed out
Detecting, recording, celebrating and browsing achievements SHALL work with no network and without sign-in.

#### Scenario: Offline achievement
- **GIVEN** the user is signed out and offline
- **WHEN** a finished workout meets a goal
- **THEN** the achievement is recorded and listed in the archive at once

### Requirement: Achievements sync
When signed in, achievements SHALL sync with the account as stored facts. A synced achievement SHALL appear in the archive and mark its goal achieved on every device, without an in-workout celebration on the receiving device.

#### Scenario: Achievement appears on the tablet
- **GIVEN** the phone recorded an achievement
- **WHEN** the tablet syncs
- **THEN** the tablet's archive lists it and marks it "New"

### Requirement: Achievements stay personal
Achievements SHALL NOT appear in shared files, system logs or crash data. Achievements of body goals SHALL be handled as health data like body metrics.

#### Scenario: Not in a shared file
- **GIVEN** the user has achievements for the program "Strength"
- **WHEN** the user shares "Strength" as a file
- **THEN** the file contains no achievement

### Requirement: Achievement screens are accessible
The archive, the achievement detail, badges and the ACHIEVEMENTS entry SHALL meet the app's accessibility baseline: TalkBack descriptions ("Achievement, Barbell Chest Press 8RM 100 kilograms, 15 March, in 6 weeks"), a polite announcement for "Goal reached", touch targets of at least 48 dp, layouts that hold at 200% font scale, and meaning never shown by colour alone.

#### Scenario: Announcement at SET DONE
- **GIVEN** TalkBack is on
- **WHEN** a set reaches a goal
- **THEN** TalkBack announces "Goal reached, Barbell Chest Press 8RM 100 kilograms"

### Requirement: Achievement detection performance
Detection SHALL never run on the main thread or delay logging. Measurable targets on the reference device (assumed):
- The in-workout check adds under 5 ms off the main thread and never delays SET DONE (under 50 ms).
- An achievement is recorded within 500 ms after Finish, a body entry or a synced change.
- The archive and achievement detail show first content within 300 ms, with 500 achievements.

#### Scenario: SET DONE stays fast
- **GIVEN** 50 active goals during a workout
- **WHEN** the user taps SET DONE
- **THEN** the completed set is on screen within 50 ms
