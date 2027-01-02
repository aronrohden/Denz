# Spec Delta

## Purpose

Lets the user set global goals (performance, consistency, body and volume), see their baseline, progress, pace and status, and keep a history of past goals, so training has clear targets that work offline and stay the same on every device.

## ADDED Requirements

### Requirement: Goals are global
Goals SHALL belong to the user, not to a program, phase or session. A goal SHALL stay unchanged when programs are edited, completed, restarted or deleted. A consistency goal MAY name a phase or program as its target. The user SHALL reach all goals from the GOALS section on Home > Progress.

#### Scenario: Goal survives a program change
- **GIVEN** an active goal "Barbell Chest Press 8RM ≥ 100 kg"
- **AND** the user's active program "Strength" contains Chest Press
- **WHEN** the user deletes the program "Strength"
- **THEN** the goal is still active with its baseline, target and progress unchanged

#### Scenario: Open all goals
- **GIVEN** the user has 2 active goals and 1 expired goal
- **WHEN** the user opens "All goals" from the GOALS section
- **THEN** a goals screen lists the 2 active goals first and the expired goal under History

### Requirement: Create a goal
The user SHALL create a goal by choosing a type (Performance, Consistency, Body, Volume), filling the type's fields and tapping a pinned Create goal action (assumed: the only explicit commit action, because a half-filled goal is not a fact). Leaving without Create SHALL create nothing. At most 50 goals SHALL be active at once (assumed).

#### Scenario: Create a performance goal
- **GIVEN** the user has logged Barbell Chest Press with a best of 92.5 kg × 8
- **WHEN** the user creates a performance goal for Barbell Chest Press, weight for 8 reps, target 100 kg, and taps Create goal
- **THEN** an active goal "Barbell Chest Press 8RM ≥ 100 kg" is listed with baseline 92.5 kg

#### Scenario: Leave without creating
- **GIVEN** the user has filled in a body goal but not tapped Create goal
- **WHEN** the user goes back
- **THEN** no goal is created

#### Scenario: Active goal limit
- **GIVEN** the user has 50 active goals
- **WHEN** the user opens Create goal
- **THEN** creation is unavailable with the message "You have 50 active goals. Finish or abandon one first."

#### Scenario: Required fields missing
- **GIVEN** the user is creating a performance goal and has not chosen an exercise
- **WHEN** the user looks at Create goal
- **THEN** Create goal is disabled and the missing field is named

### Requirement: Performance goal targets
A performance goal SHALL name an exercise, one of its equipment options (shown together as the full name), a target kind allowed for that option's tracking type and weight-entry convention, and a target value. Targets SHALL use completed working sets only (never warm-ups) and follow `personal-records`' rules for values and direction. A time-for-a-distance target SHALL use a distance of at least 10 m.

#### Scenario: Target kinds by tracking type
- **GIVEN** the user is creating a performance goal
- **WHEN** the user picks an exercise and option
- **THEN** the offered target kinds are:

| Tracking type / convention | Target kinds |
|---|---|
| Reps × Weight (weight entered) | Weight for N reps (N 1–50, default 1), Estimated 1RM |
| Reps × Weight, weighted | Added weight for N reps |
| Reps × Weight, assisted | Assistance for N reps (less is better) |
| Reps × Weight, bodyweight; Reps | Reps in one set |
| Duration | Duration of one set |
| Distance | Distance of one set |
| Distance + Duration | Time for a distance, Distance of one set |
| Weight + Distance | Weight for a distance |

#### Scenario: Rep maximum
- **GIVEN** a goal "Barbell Chest Press 8RM ≥ 100 kg"
- **WHEN** the user completes a working set of 100 kg × 7
- **THEN** the set does not meet the goal because it has fewer than 8 reps

#### Scenario: Time for a distance uses pace
- **GIVEN** a goal "Running 5 km in under 25:00" (assumed: met by any set of at least 5 km whose pace gives 5 km in 25:00 or less)
- **WHEN** the user logs a run of 6 km in 29:30
- **THEN** the set meets the goal, because its pace gives 5 km in 24:35

#### Scenario: Reps in one set
- **GIVEN** a goal "Pull-Up 20 reps"
- **WHEN** the user completes sets of 12, 10 and 9 reps in one workout
- **THEN** the goal is not met, because no single set has 20 reps

#### Scenario: Assisted target
- **GIVEN** a goal "Assisted Machine Pull-Up assistance ≤ 10 kg for 5 reps" with baseline 25 kg
- **WHEN** the user completes 10 kg assistance × 5
- **THEN** the set meets the goal

#### Scenario: Equipment option is part of the target
- **GIVEN** a goal for Barbell Chest Press
- **WHEN** the user completes a qualifying set on Dumbbell Chest Press
- **THEN** the set does not count for the goal

### Requirement: Weekly consistency goals
A weekly consistency goal SHALL target N sessions per week (N 1–14, assumed). It SHALL be recurring: it has no deadline, no pace and no achievement, and it SHALL show this week's count ("3/4"), the current streak and the best streak. The already-met rule SHALL NOT apply to it (assumed).

#### Scenario: This week's count
- **GIVEN** a goal "4 sessions a week"
- **AND** the user finished 3 workouts this week
- **WHEN** the user views the goal
- **THEN** it shows "3/4" for this week

#### Scenario: Created in a week already met
- **GIVEN** the user finished 4 workouts this week
- **WHEN** the user creates "4 sessions a week"
- **THEN** the goal is created and this week shows "4/4" as met

### Requirement: Sessions that count for weekly goals
A session SHALL count for a weekly goal when it is a finished workout (completed or auto-finished) with at least one completed working set, planned or quick (assumed). It SHALL count in the week of its local start date in the zone stored with the log. Active, discarded and empty workouts SHALL NOT count. Two workouts on one day SHALL count as two.

#### Scenario: Quick workout counts
- **GIVEN** a goal "3 sessions a week"
- **WHEN** the user finishes a quick workout with completed sets
- **THEN** this week's count goes up by one

#### Scenario: Empty or discarded workout does not count
- **GIVEN** a goal "3 sessions a week" with this week at 1/3
- **WHEN** the user finishes a workout with no completed sets and discards another
- **THEN** this week's count stays 1/3

#### Scenario: Active workout counts when finished
- **GIVEN** a goal "3 sessions a week" with this week at 2/3 and a workout in progress
- **WHEN** the user views the goal
- **THEN** it shows 2/3 until the workout is finished

### Requirement: Weeks start on the region's first day, fixed per goal
A weekly goal's weeks SHALL start on the region's first day of the week at the time the goal is created, and that first day SHALL be stored with the goal and used on every device (assumed). Changing the region, or viewing on a device with another region, SHALL NOT change any week of an existing goal. The goal detail SHALL state the first day ("Weeks start Monday").

#### Scenario: Danish weeks start Monday
- **GIVEN** the phone region is da-DK
- **WHEN** the user creates "4 sessions a week"
- **THEN** its weeks run Monday to Sunday

#### Scenario: Region change never rewrites past weeks
- **GIVEN** a goal created under da-DK with weeks Monday to Sunday and a streak of 3 weeks
- **WHEN** the user switches the phone region to en-US
- **THEN** the goal's weeks still run Monday to Sunday and the streak is still 3 weeks

#### Scenario: Tablet with another region
- **GIVEN** a weekly goal created on a da-DK phone
- **WHEN** the goal syncs to a tablet set to en-US
- **THEN** the tablet shows the same weeks, counts and streaks as the phone

### Requirement: Streaks
A weekly goal's current streak SHALL be the number of consecutive met weeks ending with the last closed week, plus the current week once it is met. A closed week that is not met SHALL end the streak. The best streak SHALL be the longest streak since the goal was created. The week of creation SHALL be the first week and SHALL count all its sessions, also those before creation (assumed).

#### Scenario: Streak grows
- **GIVEN** a goal "3 sessions a week" met in the last 2 closed weeks
- **WHEN** the user finishes the third workout of the current week
- **THEN** the current streak shows 3 weeks

#### Scenario: Missed week ends the streak
- **GIVEN** a goal "3 sessions a week" with a current streak of 5 weeks
- **WHEN** a week closes with 2 sessions
- **THEN** the current streak shows 0 weeks and the best streak shows 5 weeks

#### Scenario: Current week not yet met
- **GIVEN** a goal "3 sessions a week" met in the last 2 closed weeks and the current week at 1/3
- **WHEN** the user views the goal
- **THEN** the current streak shows 2 weeks

### Requirement: Phase and program completion goals
A one-off consistency goal SHALL target completing a finite phase or a finite program of the user's draft or active programs. Phases and programs that repeat forever SHALL NOT be offered. A program goal SHALL be met when Denz marks the program completed. A phase goal SHALL be met by the rule in the next requirement. Progress SHALL show sessions done of the phase's or program's sessions.

#### Scenario: Complete a program
- **GIVEN** a goal "Complete Strength 12 weeks"
- **WHEN** the last session of the program is performed and Denz marks the program completed
- **THEN** the goal is met

#### Scenario: Forever phase not offered
- **GIVEN** the program "Maintenance" has a single phase that repeats forever
- **WHEN** the user creates a completion goal
- **THEN** neither "Maintenance" nor its phase is offered

#### Scenario: Progress in sessions
- **GIVEN** a goal "Complete Foundation" for a phase of 4 weeks with 3 sessions a week
- **AND** 7 of its sessions are done
- **WHEN** the user views the goal
- **THEN** it shows 7/12 sessions

### Requirement: When a phase counts as completed
A phase SHALL count as completed in a run of its program when every session occurrence of the phase, over all its repeats, is done or skipped and at least one is done. Ending the phase early SHALL count as completed when at least one of its sessions is done. Skipping the whole phase SHALL NOT count (assumed). A completion that happens after goal creation SHALL count, in the current or a later run of the program.

#### Scenario: Phase with a skipped session
- **GIVEN** a goal "Complete Foundation" with 12 sessions
- **WHEN** 11 sessions are done and one missed session is skipped
- **THEN** the goal is met

#### Scenario: Skipped phase
- **GIVEN** a goal "Complete Foundation"
- **WHEN** the user skips the phase "Foundation" before doing any of its sessions
- **THEN** the goal is not met

#### Scenario: Ended early
- **GIVEN** a goal "Complete Foundation" with 5 of 12 sessions done
- **WHEN** the user ends the phase early
- **THEN** the goal is met

#### Scenario: Restarted program
- **GIVEN** a goal "Complete Foundation" created while the program was in its second week
- **WHEN** the user restarts the program and completes "Foundation" in the new run
- **THEN** the goal is met

### Requirement: Body goals
A body goal SHALL target one body metric (bodyweight, body fat, waist, chest, hips, arm, thigh or neck) with a target in the display unit. It SHALL be met by a body entry measured after the goal was created that reaches the target in the goal's direction. Body goals SHALL be offered only once the `body-metrics` capability provides body entries to goals; until then the Body type SHALL be hidden (assumed).

#### Scenario: Bodyweight goal met
- **GIVEN** a goal "Bodyweight ≤ 80 kg" with baseline 84 kg
- **WHEN** the user logs a bodyweight of 79.8 kg today
- **THEN** the goal is met

#### Scenario: Backdated entry before the goal
- **GIVEN** a goal "Bodyweight ≤ 80 kg" created on 1 March
- **WHEN** the user logs 79.5 kg with the date 20 February
- **THEN** the goal is not met

#### Scenario: Body goals before body metrics exist
- **GIVEN** body metric entry is not yet available in the app
- **WHEN** the user opens Create goal
- **THEN** the Body type is not offered

### Requirement: Volume goals
A volume goal SHALL target total weight lifted or total distance covered in a period: a calendar week (the region's first day) or calendar month, the current or a later one (assumed). It MAY be limited to one exercise (any option). Totals SHALL use finished workouts whose local start date lies in the period, and weight SHALL follow `workout-logging`'s volume rules. The period end SHALL be its deadline.

#### Scenario: Monthly weight lifted
- **GIVEN** a goal "10,000 kg in December" and the user has lifted 9,200 kg in December
- **WHEN** the user finishes a workout in December with a volume of 1,000 kg
- **THEN** the goal is met

#### Scenario: Distance for one exercise
- **GIVEN** a goal "100 km Running in March"
- **WHEN** the user logs 8 km of Cycling in March
- **THEN** the Running total does not change

#### Scenario: Workout outside the period
- **GIVEN** a goal "10,000 kg in December"
- **WHEN** the user finishes a workout on 1 January
- **THEN** the December total does not change

#### Scenario: Volume waits for bodyweight
- **GIVEN** a goal "10,000 kg in December" and a weighted pull-up set while no bodyweight is known
- **WHEN** the total is shown
- **THEN** the set adds only its added weight per `workout-logging`'s volume rules and the goal shows "Log your weight for volume"

### Requirement: Baseline from history
At creation the goal SHALL take a baseline from local history: the best qualifying value so far for performance goals, the latest entry for body goals, the period total so far for volume goals, and the sessions done so far for phase and program goals. A performance goal without history SHALL have no baseline. The baseline SHALL be stored and never recomputed later.

#### Scenario: Baseline shown before creating
- **GIVEN** the user's best Barbell Chest Press set with at least 8 reps is 92.5 kg × 8 on 3 December
- **WHEN** the user enters target 100 kg for 8 reps
- **THEN** the form shows "Now: 92.5 kg × 8 (3 Dec)" before Create goal is tapped

#### Scenario: No history
- **GIVEN** the user has never logged Barbell Front Squat
- **WHEN** the user creates "Barbell Front Squat 5RM ≥ 80 kg"
- **THEN** the goal is created with "No baseline yet"

#### Scenario: Baseline is never recomputed
- **GIVEN** a goal created with baseline 92.5 kg
- **WHEN** the user later edits an older log so its best becomes 95 kg
- **THEN** the goal's baseline stays 92.5 kg

### Requirement: Already met at creation
When the baseline already meets the target, the goal SHALL NOT be created. The form SHALL say so at once, with the value and date that meet it, and Create goal SHALL be disabled until the target is changed.

#### Scenario: Performance target already met
- **GIVEN** the user's best Barbell Chest Press 8-rep set is 102.5 kg × 8 on 10 November
- **WHEN** the user enters target 100 kg for 8 reps
- **THEN** the form shows "Already reached: 102.5 kg × 8 on 10 Nov. Pick a higher target." and Create goal is disabled

#### Scenario: Volume target already met
- **GIVEN** the user has lifted 10,500 kg this month
- **WHEN** the user enters "10,000 kg this month"
- **THEN** the form says the target is already reached and no goal is created

#### Scenario: Equal value is already met
- **GIVEN** the latest waist measurement is 85 cm
- **WHEN** the user enters a waist target of 85 cm
- **THEN** the form says the target is already reached

### Requirement: Direction is inferred
The goal's direction (at least or at most) SHALL be inferred: from the record's better direction for performance goals, at least for volume and consistency goals, and from baseline versus target for body goals (target below baseline means at most). A body goal without a baseline SHALL ask the user for the direction (assumed).

#### Scenario: Body goal to gain
- **GIVEN** the latest bodyweight is 68 kg
- **WHEN** the user enters a bodyweight target of 72 kg
- **THEN** the goal reads "Bodyweight ≥ 72 kg"

#### Scenario: Body goal without baseline
- **GIVEN** no waist measurement has been logged
- **WHEN** the user enters a waist target of 85 cm
- **THEN** the form asks "At most" or "At least" and Create goal stays disabled until one is chosen

### Requirement: Optional deadline
Performance, body and phase or program goals MAY have a deadline date. Volume goals SHALL use their period end. Weekly goals SHALL have none. A deadline SHALL be today or later when set, and the goal counts as met on the deadline when evidence falls before the end of that local day.

#### Scenario: Deadline in the past refused
- **GIVEN** the user is creating a body goal
- **WHEN** the user picks yesterday as deadline
- **THEN** the date cannot be chosen

#### Scenario: Met on the deadline day
- **GIVEN** a goal with deadline 31 March
- **WHEN** a qualifying set is completed at 21:00 on 31 March
- **THEN** the goal is met

### Requirement: Progress
Every non-recurring goal SHALL show its current value, its target and a progress bar to the target, clamped between 0% and 100%. The bar SHALL start at the baseline for performance and body goals (at zero without a baseline) and at zero for volume and completion goals. Values SHALL use the user's units and regional number formats.

#### Scenario: Progress of a performance goal
- **GIVEN** a goal "Barbell Chest Press 8RM ≥ 100 kg" with baseline 90 kg
- **WHEN** the best qualifying set since creation is 95 kg × 8
- **THEN** the goal shows 95 kg of 100 kg and the bar at 50%

#### Scenario: Units follow the setting
- **GIVEN** a goal "Bodyweight ≤ 80 kg" and the weight unit is changed to lb
- **WHEN** the goal is shown
- **THEN** it reads "Bodyweight ≤ 176.4 lb" and the stored target is unchanged

#### Scenario: Worse than baseline
- **GIVEN** a goal "Bodyweight ≤ 80 kg" with baseline 84 kg
- **WHEN** the latest bodyweight is 85 kg
- **THEN** the bar shows 0%

### Requirement: Pace towards a deadline
A goal with a deadline SHALL show its pace: "On track" when the value projected to the deadline from the recent trend meets the target, otherwise "Behind". It SHALL show "Not enough data yet" until it has at least 3 data points after creation in the last 28 days (assumed). Goals without a deadline SHALL show no pace.

#### Scenario: On track
- **GIVEN** a goal "Bodyweight ≤ 80 kg" with baseline 84 kg on 1 March and deadline 31 May
- **AND** entries of 83.5 kg, 83 kg and 82.4 kg in the last 3 weeks
- **WHEN** the user views the goal
- **THEN** it shows "On track"

#### Scenario: Behind
- **GIVEN** a goal "Barbell Chest Press 8RM ≥ 100 kg" with baseline 90 kg and a deadline in 2 weeks
- **AND** the best set in each of the last 3 workouts was 90 kg × 8
- **WHEN** the user views the goal
- **THEN** it shows "Behind"

#### Scenario: Not enough data
- **GIVEN** a goal with a deadline created 4 days ago with 2 data points since
- **WHEN** the user views the goal
- **THEN** it shows "Not enough data yet"

### Requirement: Pace for completion and volume goals
A phase or program goal with a deadline SHALL be "On track" when the phase's or program's projected end date is on or before the deadline, otherwise "Behind", and "Not enough data yet" while the program has not started. Volume goals SHALL use the period's running total as their data points.

#### Scenario: Phase projected late
- **GIVEN** a goal "Complete Foundation" with deadline 30 April
- **WHEN** pushed sessions move the phase's projected end to 3 May
- **THEN** the goal shows "Behind"

#### Scenario: Draft program
- **GIVEN** a goal "Complete Foundation" with a deadline for a program that has not started
- **WHEN** the user views the goal
- **THEN** it shows "Not enough data yet"

### Requirement: Goal statuses and expiry
A goal SHALL be active, achieved, expired or abandoned. It SHALL become achieved when its achievement is recorded (`achievements`), and expired from the day after its deadline in the phone's current zone while not achieved. Achieved SHALL be shown with the secondary colour and a check icon, expired with the error colour and an icon, and every status also as text.

#### Scenario: Deadline passes
- **GIVEN** an active goal with deadline 31 March that is not met
- **WHEN** it is 1 April
- **THEN** the goal shows "Expired" with the error colour, an icon and the actions Extend and Abandon

#### Scenario: Expired goals are kept, not achievements
- **GIVEN** a goal expired on 1 April
- **WHEN** the user opens the achievements archive
- **THEN** the expired goal is not listed there
- **BUT** it is listed under History on the goals screen

#### Scenario: Late synced evidence
- **GIVEN** a goal expired on 1 April
- **WHEN** a set completed on 30 March on another device arrives by sync and meets the target
- **THEN** the goal becomes achieved

### Requirement: Extend an expired goal
The user SHALL extend an expired goal by choosing a new deadline of today or later, which makes it active again with its baseline unchanged. For a volume goal, extending SHALL move the period end and keep the period start (assumed). Extending SHALL offer undo.

#### Scenario: Extend
- **GIVEN** a goal expired on 1 April
- **WHEN** the user taps Extend and picks 30 June
- **THEN** the goal is active with deadline 30 June and an Undo prompt is shown

#### Scenario: Extend a volume goal
- **GIVEN** an expired goal "10,000 kg in December"
- **WHEN** the user extends it to 15 January
- **THEN** the goal reads "10,000 kg, 1 Dec – 15 Jan" and counts workouts in that range

### Requirement: Edit an active goal
The user SHALL edit an active goal's target and deadline. Edits SHALL save automatically without a Save button. A target that the current value already meets SHALL be refused with the already-met message and not saved. Type, exercise, option, metric, program and phase SHALL NOT be editable (assumed). Achieved and abandoned goals SHALL be read-only.

#### Scenario: Raise the target
- **GIVEN** an active goal "Barbell Chest Press 8RM ≥ 100 kg"
- **WHEN** the user changes the target to 105 kg
- **THEN** the goal reads "8RM ≥ 105 kg" without a Save action and the baseline is unchanged

#### Scenario: Lowered target already met
- **GIVEN** an active goal "8RM ≥ 100 kg" with a best of 97.5 kg × 8 since creation
- **WHEN** the user changes the target to 95 kg
- **THEN** the change is refused with "Already reached: 97.5 kg × 8" and the target stays 100 kg

#### Scenario: Achieved goal is read-only
- **GIVEN** an achieved goal
- **WHEN** the user opens it
- **THEN** no edit, extend or abandon action is offered

### Requirement: Abandon a goal
The user SHALL abandon an active or expired goal from its detail. Abandoning SHALL show an undo prompt instead of a confirmation dialog. An abandoned goal SHALL stay under History and SHALL NOT be evaluated further on this device.

#### Scenario: Abandon with undo
- **GIVEN** an active goal "Waist 85 cm"
- **WHEN** the user abandons it and taps Undo
- **THEN** the goal is active again with its baseline and target unchanged

#### Scenario: Abandoned goal in history
- **GIVEN** the user abandoned "Waist 85 cm"
- **WHEN** the user opens the goals screen
- **THEN** the goal is listed under History as "Abandoned"

### Requirement: Goal history
The goals screen SHALL list active goals first (deadline soonest first, then newest), then History with achieved, expired and abandoned goals, newest status change first (assumed). Goals SHALL NOT be deleted (assumed).

#### Scenario: History order
- **GIVEN** a goal achieved on 2 March, a goal abandoned on 10 March and a goal expired on 5 March
- **WHEN** the user opens History
- **THEN** they are listed abandoned, expired, achieved

### Requirement: GOALS section on Home > Progress
The GOALS section SHALL show up to 3 active goals (assumed) in the goals screen's order, each with title, progress, pace or this week's count and streak, and "All goals". Without goals it SHALL show "Set a goal" with a Create action. Status and pace SHALL never be shown by colour alone.

#### Scenario: Section with goals
- **GIVEN** the user has 4 active goals
- **WHEN** Home > Progress is shown
- **THEN** the GOALS section shows the first 3 with progress and pace and an "All goals" action

#### Scenario: Empty section
- **GIVEN** the user has no goals
- **WHEN** Home > Progress is shown
- **THEN** the GOALS section shows "Set a goal" and a Create action

#### Scenario: Weekly goal in the section
- **GIVEN** an active goal "4 sessions a week" at 2/4 with a streak of 3 weeks
- **WHEN** the GOALS section is shown
- **THEN** it shows "2/4 this week" and "3-week streak"

### Requirement: Goal progress on the workout summary
For each active goal whose value moved forward in a finished workout, the workout summary SHALL show the goal's progress before and after that workout, as goal progress in `workout-summary`. Goals the workout did not move SHALL NOT be listed.

#### Scenario: Progress listed
- **GIVEN** an active goal "10,000 kg in December" at 6,000 kg before a workout of 1,500 kg in December
- **WHEN** the workout summary opens
- **THEN** goal progress shows "10,000 kg in December: 60% → 75%"

#### Scenario: Unmoved goal not listed
- **GIVEN** an active goal "Barbell Chest Press 8RM ≥ 100 kg"
- **WHEN** a workout without chest press finishes
- **THEN** that goal is not listed in goal progress

#### Scenario: Weekly goal on the summary
- **GIVEN** an active goal "4 sessions a week" at 2/4
- **WHEN** the user finishes a workout with completed sets
- **THEN** goal progress shows "4 sessions a week: 2/4 → 3/4"

### Requirement: Goals work offline and signed out
Creating, editing, extending and abandoning goals, and every baseline, progress, pace, status and streak, SHALL work with no network and without sign-in, from local data only, and SHALL never wait on the network.

#### Scenario: Create offline and signed out
- **GIVEN** the user is signed out and the phone is in airplane mode
- **WHEN** the user creates "4 sessions a week"
- **THEN** the goal is created and shown at once

#### Scenario: Signed-in user offline
- **GIVEN** the user is signed in and offline
- **WHEN** the user abandons a goal
- **THEN** the goal shows as abandoned at once and the change syncs when the network returns

### Requirement: Goals sync across devices
When signed in, goals SHALL sync with the account: creation, target and deadline edits, extensions and abandonment. Progress, pace, status and streaks SHALL NOT sync; each device SHALL derive them from its own data, so equal data gives equal results. Concurrent edits SHALL follow the per-field merge of `data-sync`.

#### Scenario: Goal appears on the tablet
- **GIVEN** the user is signed in on a phone and a tablet
- **WHEN** the user creates "Bodyweight ≤ 80 kg" on the phone
- **THEN** after sync the tablet shows the goal with the same baseline and target

#### Scenario: Concurrent edits
- **GIVEN** the phone and tablet are offline
- **WHEN** the phone changes the deadline and the tablet changes the target of the same goal, then both sync
- **THEN** both devices show the new deadline and the new target

#### Scenario: Sign in later
- **GIVEN** the user created 3 goals while signed out
- **WHEN** the user signs in with an account without cloud data
- **THEN** the 3 goals upload and appear on the user's other devices

### Requirement: Goals stay personal
Goals SHALL NOT appear in shared files, system logs or crash data. Body goals and their values SHALL be treated as health data like body metrics.

#### Scenario: Not in a shared program file
- **GIVEN** the user has goals for exercises in the program "Strength"
- **WHEN** the user shares "Strength" as a file
- **THEN** the file contains no goal

### Requirement: Untrusted goal data
Goals read from storage or sync SHALL be re-checked. Goals with an unknown type or target kind SHALL be kept but hidden (assumed). A goal whose exercise, option, program or phase is missing or deleted SHALL show the reason ("Exercise no longer available") and can only be abandoned. Out-of-range values SHALL be ignored.

#### Scenario: Goal from a newer app version
- **GIVEN** a synced goal with a type this app version does not know
- **WHEN** the goals screen is shown
- **THEN** the goal is not listed and is kept unchanged in storage

#### Scenario: Program deleted
- **GIVEN** a goal "Complete Foundation" and the program is deleted
- **WHEN** the user opens the goal
- **THEN** it shows "Program no longer available" and offers only Abandon

### Requirement: Goal screens are accessible
Goal screens and the GOALS section SHALL meet the app's accessibility baseline: TalkBack descriptions for every progress bar, pace and status ("Barbell Chest Press 8RM, 95 of 100 kilograms, 50 percent, on track"), touch targets of at least 48 dp, layouts that hold at 200% font scale, and status never shown by colour alone.

#### Scenario: TalkBack reads progress
- **GIVEN** TalkBack is on
- **WHEN** focus reaches a goal row
- **THEN** it reads the title, value, target, percentage and pace in one description

#### Scenario: 200% font
- **GIVEN** the font scale is 200%
- **WHEN** the goal form is shown in portrait and landscape
- **THEN** every field and the Create goal action are reachable without clipping

### Requirement: Goal evaluation performance
Goal evaluation SHALL never run on the main thread or block the UI. Measurable targets on the reference device (assumed):
- Goal progress updates within 300 ms after a finished workout, body entry or synced change.
- The baseline and already-met message appear within 300 ms after the target is entered, without a spinner.
- The GOALS section and goals screen show first content within 300 ms.
- Evaluating 50 goals over 100,000 logged sets takes under 2 s in the background.

#### Scenario: Frames stay smooth
- **GIVEN** 50 active goals and 10 years of logs
- **WHEN** Home > Progress opens and scrolls
- **THEN** at least 95% of frames finish within the frame deadline
