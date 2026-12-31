# workout-logging Specification

## Purpose

Records performed workouts as facts: starting planned sessions and quick workouts, logging sets quickly with real gym weights, honest targets, last results and progression hints, changing the workout on the fly without touching plans, finishing or auto-finishing safely, and viewing and editing past workouts, offline first and synced.

## Requirements

### Requirement: Start a planned session
The user SHALL be able to start a planned session from the Start and Start early actions that `calendar` and `scheduling` offer. Starting SHALL create an active workout for that planned session occurrence, recording the start instant and the phone's current time zone, and SHALL open the workout screen. Start and Start early SHALL be offered once this capability exists, and stay hidden while a workout is active.

#### Scenario: Start today's session
- **GIVEN** "Push" of program "Strength" is planned today and no workout is active
- **WHEN** the user taps Start in its session preview
- **THEN** an active workout for that "Push" occurrence is created with the current instant and time zone
- **AND** the workout screen opens with the session's exercises in plan order

#### Scenario: Start early hand-off
- **GIVEN** "Pull" is planned two days ahead and the user chose "Move skipped-over sessions after it" in the start-ahead prompt
- **WHEN** the start completes
- **THEN** an active workout for that "Pull" occurrence is created
- **AND** the calendar shows "Pull" as performed today

#### Scenario: Start hidden while a workout is active
- **GIVEN** a workout is active
- **WHEN** the user opens the preview of today's other session
- **THEN** no Start action is shown

#### Scenario: Session with no exercises
- **GIVEN** today's planned session "Mobility" has no exercises
- **WHEN** the user starts it
- **THEN** the workout screen opens with an empty list and the action to add an exercise

### Requirement: Planned targets are snapshot at start
Starting a planned session SHALL copy into the workout: session, program, phase and day names, every exercise block in order with its exercise, planned equipment option and plan notes, and every set with its kind (warm-up or working), targets and cooldown. Later plan edits SHALL never change a started or past workout, and nothing done in a workout SHALL change the plan.

#### Scenario: Plan edited during a workout
- **GIVEN** a workout of "Push" started with Chest Press 3 × 8 @ 60 kg
- **WHEN** the user changes Chest Press in the plan to 4 × 10 @ 65 kg
- **THEN** the active workout still shows 3 sets with targets 8 @ 60 kg

#### Scenario: Plan deleted after a workout
- **GIVEN** a past workout of "Push" in program "Strength"
- **WHEN** the user deletes program "Strength"
- **THEN** the past workout still shows "Push", "Strength", its exercises, sets and targets

#### Scenario: Workout changes never reach the plan
- **GIVEN** an active workout of "Push" with Chest Press planned
- **WHEN** the user swaps equipment, adds an exercise, reorders and skips sets
- **THEN** the "Push" session in the plan is unchanged

### Requirement: Start a quick workout
The user SHALL be able to start a quick workout: an empty workout that belongs to no plan, named "Quick workout" by default and renamable (assumed). It SHALL count for PBs, last results and volume exactly like a planned workout and SHALL appear on its own date in the calendar.

#### Scenario: Start empty workout
- **GIVEN** no workout is active
- **WHEN** the user chooses Start empty workout
- **THEN** an active quick workout with no exercises opens on the workout screen

#### Scenario: Quick workout counts for last result
- **GIVEN** the user logged Barbell Chest Press 5 × 80 kg in a finished quick workout yesterday
- **WHEN** the user logs Barbell Chest Press in today's planned workout
- **THEN** the last result shows 5 × 80 kg from the quick workout

#### Scenario: Rename a quick workout
- **GIVEN** an active quick workout
- **WHEN** the user renames it "Hotel gym"
- **THEN** the workout screen, the log detail and the calendar show "Hotel gym"

### Requirement: One active workout per device at a time
At most one workout SHALL be active on a device: the device's own workout, started or continued there. While it is active, every start action this app offers SHALL be hidden and the app SHALL offer to resume it instead. A workout in progress on another device SHALL be shown as in progress, never as this device's active workout (assumed).

#### Scenario: Resume instead of start
- **GIVEN** a workout is active and the user is on Home
- **WHEN** Home is shown
- **THEN** a Resume action for the active workout is offered and Start empty workout is hidden

#### Scenario: Workout in progress on the other device
- **GIVEN** a workout is in progress on the tablet and none on the phone
- **WHEN** the phone syncs
- **THEN** the phone can still start a workout
- **AND** the phone's calendar shows the tablet's workout as done, and its log detail shows it in progress

### Requirement: Continue a workout on another device
The log detail of a workout in progress on another device SHALL offer Continue here, unless this device has its own active workout. Continue here SHALL make it this device's active workout and open the workout screen. The other device SHALL then show it in progress, not as its active workout (assumed). From then on the midnight and new-start auto-finish rules SHALL count from the moment of Continue here, not from the start.

#### Scenario: Switch from tablet to phone
- **GIVEN** "Push" was started on the tablet and the phone has no active workout
- **WHEN** the user chooses Continue here on the phone
- **THEN** the phone opens the workout screen for "Push" with every set logged so far
- **AND** after sync the tablet shows "Push" in progress and no mini workout bar

#### Scenario: Not offered while busy
- **GIVEN** the phone has its own active workout
- **WHEN** the user opens the log detail of the tablet's workout in progress
- **THEN** Continue here is not offered

#### Scenario: Continue yesterday's workout
- **GIVEN** all auto-finish rules are on, "Push" was started on the tablet yesterday at 20:00 and is still in progress, and another workout was started and finished on the phone at 07:00 today
- **WHEN** the user chooses Continue here on the phone at 08:00 and logs a set
- **THEN** "Push" stays active on the phone

#### Scenario: Midnight after continuing
- **GIVEN** only the midnight rule is on and a workout started yesterday was continued on the phone at 08:00 today
- **WHEN** the next local midnight in the workout's start time zone passes
- **THEN** the workout is auto-finished at that midnight

#### Scenario: Another workout starts after continuing
- **GIVEN** the rule "When another workout starts" is on and a workout was continued on the phone at 08:00
- **WHEN** a workout started on the tablet at 09:00 syncs to the phone
- **THEN** the phone auto-finishes the continued workout at 09:00

### Requirement: Choose the gym at workout start
The workout screen SHALL show "Training at: <gym>", preset to the resolved default gym from `gyms`. The user SHALL be able to change the gym at any time during the workout. Steppers, availability hints, the plate calculator and machine-settings notes SHALL then follow the chosen gym. Sets already logged SHALL keep their values. The workout SHALL store the gym's id and a copy of its name.

#### Scenario: Default gym preset
- **GIVEN** the default gym is "Central"
- **WHEN** a workout starts
- **THEN** the workout screen shows "Training at: Central"

#### Scenario: Change gym mid-workout
- **GIVEN** an active workout at "Central" with one completed set of 60 kg
- **WHEN** the user changes the gym to "Home"
- **THEN** the steppers of pending sets use the weights of "Home"
- **AND** the completed set still shows 60 kg

#### Scenario: Gym deleted later
- **GIVEN** a past workout at "Home"
- **WHEN** the user deletes the gym "Home"
- **THEN** the past workout still shows "Home"

#### Scenario: No gyms configured
- **GIVEN** no gym exists yet
- **WHEN** a workout starts
- **THEN** the workout uses everything available with default increments and shows no gym error

### Requirement: Missing equipment suggests a swap
When the equipment of an exercise's current option is not available at the chosen gym, the exercise card SHALL show a warning pill naming the missing equipment. Tapping it SHALL offer the exercise's allowed options whose equipment is available, in option order with the first marked as suggested, plus Replace with another exercise and Keep. Nothing SHALL be swapped automatically, and the user SHALL be able to log the original option anyway.

#### Scenario: Cable missing at Home
- **GIVEN** Lat Pulldown is planned with Cable and the gym "Home" has no Cable but has Machine
- **WHEN** the user reaches Lat Pulldown at "Home"
- **THEN** the card shows a pill "Cable not at Home"
- **AND** tapping it suggests Machine

#### Scenario: Pick the suggestion
- **GIVEN** the missing-equipment pill offers Machine
- **WHEN** the user picks Machine
- **THEN** Lat Pulldown uses the Machine option in this workout only

#### Scenario: No available alternative
- **GIVEN** Triceps Pushdown allows only Cable and "Home" has no Cable
- **WHEN** the user taps the pill
- **THEN** only Replace with another exercise and Keep are offered

#### Scenario: Keep and log anyway
- **GIVEN** the pill warns that Cable is missing
- **WHEN** the user chooses Keep and logs a set
- **THEN** the set is logged with the Cable option

### Requirement: SET DONE logs the prefilled values in one tap
The workout screen SHALL show one primary SET DONE action for the current set. One tap SHALL mark the current set completed with the values shown, record the completion instant and move to the next set. SET DONE SHALL be unavailable, with an inline hint, while a value the exercise's tracking type requires is empty or invalid.

#### Scenario: Log a set with one tap
- **GIVEN** the current set of Chest Press shows 8 reps @ 60 kg
- **WHEN** the user taps SET DONE
- **THEN** the set is completed with 8 reps @ 60 kg
- **AND** the next set of Chest Press becomes current

#### Scenario: Last set of an exercise
- **GIVEN** the current set is the last pending set of Chest Press and Rows follows
- **WHEN** the user taps SET DONE
- **THEN** Rows becomes the current exercise with its first pending set current

#### Scenario: Required value missing
- **GIVEN** Chest Press is a first-time exercise with empty reps and weight
- **WHEN** the current set is shown
- **THEN** SET DONE is unavailable and a hint asks for reps and weight

#### Scenario: Bodyweight convention needs no weight
- **GIVEN** Push-Up uses the bodyweight convention and the set shows 15 reps
- **WHEN** the user taps SET DONE
- **THEN** the set is completed with 15 reps and no weight

### Requirement: Required values follow the tracking type
Each tracking type SHALL require these values to complete a set:
- Reps × Weight: reps, plus weight unless the convention is bodyweight. For assisted the weight is the assistance.
- Reps: reps.
- Duration: duration.
- Distance: distance.
- Distance + Duration: distance and duration (assumed).
- Weight + Distance: weight and distance.

An exercise with an unknown tracking type SHALL be shown read-only.

#### Scenario: Distance and duration both required
- **GIVEN** the current set of Running has 5 km and no duration
- **WHEN** the set is shown
- **THEN** SET DONE is unavailable until a duration is entered

#### Scenario: Unknown tracking type
- **GIVEN** a synced exercise has a tracking type this app version does not know
- **WHEN** it appears in a workout
- **THEN** its sets are shown read-only and the user can skip it

### Requirement: Pending sets are prefilled
Each value of a pending set SHALL be prefilled from the first source that has it:
1. a value the user entered on that set;
2. the value of the latest completed working set of the same exercise in this workout, if the user changed it from its prefill (carry forward, assumed);
3. the snapshot target;
4. the last result for the same set position;
5. empty.

Warm-up sets SHALL use only sources 1, 3 and 5. An exercise shown as "First time" SHALL skip sources 3 and 4.

#### Scenario: Target prefill
- **GIVEN** Chest Press set 1 has the target 8 @ 60 kg
- **WHEN** it becomes current
- **THEN** it shows 8 reps @ 60 kg

#### Scenario: Changed weight carries forward
- **GIVEN** Chest Press has three working sets with the target 8 @ 60 kg
- **WHEN** the user changes set 1 to 62,5 kg and taps SET DONE
- **THEN** sets 2 and 3 show 8 reps @ 62,5 kg

#### Scenario: No target uses last result
- **GIVEN** a quick workout adds Barbell Chest Press and last time set 2 was 6 × 70 kg
- **WHEN** set 2 becomes current
- **THEN** it shows 6 reps @ 70 kg

#### Scenario: Warm-up not carried from working sets
- **GIVEN** Squat has a warm-up set with the target 5 @ 40 kg after the user changed a working set to 100 kg
- **WHEN** the user adds and reaches another warm-up set
- **THEN** it shows the warm-up's own target or empty, never 100 kg

### Requirement: Steppers move by the gym's real weights
Each weight field SHALL offer − and + buttons that move to the next lower or higher weight available for the exercise's equipment at the chosen gym, as `gyms` defines. When the gym has no detail, the steps SHALL follow the equipment's default increment. When neither exists, the weight SHALL be typed only (assumed). Reps SHALL step by 1, durations by 5 s and distances by 0.1 km or mi (assumed). Buttons SHALL be unavailable at the ends of the allowed range.

#### Scenario: Dumbbell rack steps
- **GIVEN** the gym's dumbbells are 2–40 kg in steps of 2 and the weight shows 20 kg
- **WHEN** the user taps +
- **THEN** the weight shows 22 kg

#### Scenario: Barbell with the gym's plates
- **GIVEN** a 20 kg barbell and the gym's smallest plates are 2.5 kg pairs, and the weight shows 60 kg
- **WHEN** the user taps +
- **THEN** the weight shows 65 kg

#### Scenario: Fallback to the equipment increment
- **GIVEN** the machine at the chosen gym has no configured range and the Machine default increment is 5 kg
- **WHEN** the user taps + from 40 kg
- **THEN** the weight shows 45 kg

#### Scenario: Top of the rack
- **GIVEN** the dumbbells end at 40 kg and the weight shows 40 kg
- **WHEN** the set is shown
- **THEN** the + button is unavailable

#### Scenario: Pounds
- **GIVEN** the user's unit is lb and the gym's dumbbells step by 5 lb
- **WHEN** the user taps + from 50 lb
- **THEN** the weight shows 55 lb

### Requirement: Values can be typed in the region's format
Tapping a value SHALL let the user type it. Decimal values SHALL accept the region's decimal separator, durations SHALL accept m:ss or h:mm:ss, and values SHALL be shown in the region's format and the user's units. Out-of-range or malformed input SHALL show an inline error and SHALL NOT be stored. Limits: reps 1–1,000; weight 0–1,000 kg or the lb equivalent with up to 2 fraction digits; duration 1 s–24 h; distance above 0 and up to 1,000 km or mi with up to 3 fraction digits.

#### Scenario: Danish decimal comma
- **GIVEN** the region is da-DK
- **WHEN** the user types "62,5" into the weight
- **THEN** the weight is 62,5 kg

#### Scenario: US decimal point
- **GIVEN** the region is en-US and the unit is lb
- **WHEN** the user types "137.5" into the weight
- **THEN** the weight is 137.5 lb

#### Scenario: Out of range
- **WHEN** the user types "1500" into reps
- **THEN** an inline error is shown and the set keeps its previous reps

#### Scenario: Malformed
- **WHEN** the user types "6,2,5" into the weight
- **THEN** an inline error is shown and nothing is stored

### Requirement: Sets and exercises show their status
Every set and exercise SHALL show its status with an icon as well as a colour, with a TalkBack description.

Set statuses: pending; current (the set SET DONE applies to); completed; skipped.

Exercise statuses:
- pending: no set completed or skipped, and not current;
- current;
- completed: every working set completed;
- partial: at least one working set completed and at least one skipped, or left with pending sets (assumed);
- skipped: no working set completed and every set skipped.

#### Scenario: Partial exercise
- **GIVEN** Rows has 3 working sets
- **WHEN** the user completes 2 and skips 1
- **THEN** Rows shows the partial status

#### Scenario: Left with pending sets
- **GIVEN** the user completed 1 of 3 sets of Rows
- **WHEN** the user makes Curls current
- **THEN** Rows shows the partial status and keeps 2 pending sets

#### Scenario: Status without colour
- **GIVEN** the screen is shown in greyscale
- **WHEN** completed, partial, skipped, current and pending exercises are shown
- **THEN** each status is distinguishable by its icon

### Requirement: Each set shows target, last result and PB
For the current exercise, each working set SHALL show its plan target (when the workout has one for the current option), the last result for the same set position, and the exercise's PB for the current exercise and equipment option. Missing values SHALL be omitted, never shown as zero. Details SHALL open as a rich tooltip on tap.

#### Scenario: All three shown
- **GIVEN** Barbell Chest Press has the target 8 @ 60 kg, last time 8 @ 60 kg and a PB of 70 kg × 5
- **WHEN** set 1 is current
- **THEN** the set shows the target 8 @ 60 kg, last 8 @ 60 kg and PB 70 kg × 5

#### Scenario: No history
- **GIVEN** the user has never done Barbell Chest Press and the plan has a target
- **WHEN** set 1 is current
- **THEN** only the target is shown, with a "First time" pill and no last result or PB

### Requirement: Last result
The last result of an exercise and equipment option SHALL be its completed working sets in the most recent finished workout (completed or auto-finished, planned or quick, excluding the current one) that has at least one completed working set of that exercise and option. Set position N SHALL use that workout's Nth completed working set. If it had fewer, it SHALL use its last one (assumed).

#### Scenario: Most recent workout wins
- **GIVEN** Barbell Chest Press was 3 × 8 @ 60 kg on Monday and 3 × 8 @ 62,5 kg on Thursday
- **WHEN** Barbell Chest Press is logged on Saturday
- **THEN** the last result is 8 @ 62,5 kg for each set

#### Scenario: Other option is separate
- **GIVEN** Chest Press was last done with Dumbbell, and with Barbell a week ago
- **WHEN** Barbell Chest Press is logged
- **THEN** the last result comes from the workout a week ago

#### Scenario: Fewer sets last time
- **GIVEN** last time Barbell Chest Press had 2 completed working sets of 8 and 6 reps
- **WHEN** set 3 is current today
- **THEN** its last result shows the 6 reps set

#### Scenario: Skipped-only workout ignored
- **GIVEN** in the most recent workout every Barbell Chest Press set was skipped
- **WHEN** Barbell Chest Press is logged
- **THEN** the last result comes from the workout before it

### Requirement: Minimal PB during logging
Until `records-summary` replaces it (assumed), the PB SHALL be the best completed working set of that exercise and option across finished workouts, excluding the current one and warm-ups. Best per tracking type: Reps × Weight: heaviest weight with reps ≥ the effective PB minimum reps (assisted: least assistance; bodyweight: most reps). Reps: most reps. Duration: longest. Distance and Distance + Duration: longest distance (assumed). Weight + Distance: heaviest at ≥ the minimum distance.

#### Scenario: Minimum reps respected
- **GIVEN** the effective PB minimum reps for Barbell Chest Press is 5, with past sets 3 × 90 kg and 5 × 80 kg
- **WHEN** the PB is shown
- **THEN** it is 80 kg × 5

#### Scenario: Assisted PB
- **GIVEN** Assisted Machine Pull-Up was done with 30 kg and with 20 kg assistance
- **WHEN** the PB is shown
- **THEN** it is 20 kg assistance

#### Scenario: Warm-ups never count
- **GIVEN** the heaviest Barbell Squat set was a 5 × 120 kg warm-up and the heaviest working set 5 × 100 kg
- **WHEN** the PB is shown
- **THEN** it is 100 kg × 5

### Requirement: Weight-increase suggestion
For Reps × Weight exercises with an entered weight, the exercise SHALL show an increase suggestion only when the last result's workout completed every working set of that exercise and option, every target reps was reached, and no later working set was lighter than an earlier one (for assisted: had more assistance). Tapping it SHALL apply it to the pending working sets. Prefill SHALL not change otherwise.

#### Scenario: Suggest the next real step
- **GIVEN** last time Barbell Chest Press was 3 × 8 @ 60 kg, all completed with target 8, and the gym's next barbell weight above 60 kg is 62,5 kg
- **WHEN** Barbell Chest Press is shown
- **THEN** a suggestion "+2,5 kg → 62,5 kg" is shown
- **AND** the prefilled weight stays 60 kg until the user taps the suggestion

#### Scenario: Apply the suggestion
- **GIVEN** the suggestion "62,5 kg" is shown and no set is completed yet
- **WHEN** the user taps it
- **THEN** every pending working set of Chest Press shows 62,5 kg

#### Scenario: A set was skipped last time
- **GIVEN** last time one of three Barbell Chest Press sets was skipped
- **WHEN** Barbell Chest Press is shown
- **THEN** no increase suggestion is shown

#### Scenario: Weight dropped on a later set
- **GIVEN** last time Barbell Chest Press was 8 @ 60 kg, 8 @ 60 kg, 8 @ 55 kg
- **WHEN** Barbell Chest Press is shown
- **THEN** no increase suggestion is shown

#### Scenario: Target reps missed
- **GIVEN** last time the targets were 8 reps and the third set had 6 reps
- **WHEN** the exercise is shown
- **THEN** no increase suggestion is shown

#### Scenario: Assisted exercise
- **GIVEN** last time Assisted Machine Pull-Up was 3 × 8 with 30 kg assistance, completed in full, and the machine steps by 5 kg
- **WHEN** Assisted Machine Pull-Up is shown
- **THEN** the suggestion is 25 kg assistance

#### Scenario: Fallback increment
- **GIVEN** the chosen gym has no detail for Dumbbell and the Dumbbell default increment is 2 kg, and last time was completed in full at 20 kg
- **WHEN** the exercise is shown
- **THEN** the suggestion is 22 kg

#### Scenario: Warm-ups ignored
- **GIVEN** last time a warm-up set was skipped and all working sets were completed in full
- **WHEN** the exercise is shown
- **THEN** the increase suggestion is shown

#### Scenario: No higher weight available
- **GIVEN** last time was completed in full at 40 kg and 40 kg is the heaviest dumbbell at the gym
- **WHEN** the exercise is shown
- **THEN** no increase suggestion is shown

### Requirement: First time for never-done combinations
When the user swaps to an exercise and equipment option combination that has no completed working set in any finished workout, the exercise SHALL show "First time" and its sets SHALL start with empty values, without the old target. A planned combination that was never done SHALL show "First time" but keep its plan targets (assumed).

#### Scenario: Swap to a never-done option
- **GIVEN** Chest Press is planned with Barbell at 8 @ 60 kg and the user never did Dumbbell Chest Press
- **WHEN** the user switches the equipment to Dumbbell
- **THEN** the exercise shows "First time" and the sets show empty reps and weight

#### Scenario: Never-done planned exercise
- **GIVEN** Barbell Hip Thrust is planned at 10 @ 60 kg and never done
- **WHEN** it becomes current
- **THEN** it shows "First time" and the sets show 10 @ 60 kg

### Requirement: Do a pending exercise now
Tapping a pending exercise SHALL offer Do now. Do now SHALL swap the positions of that exercise and the current exercise in this workout, make it current, and keep every set of both exercises unchanged.

#### Scenario: Machine busy
- **GIVEN** the order is Chest Press (current, no sets done), Rows, Curls
- **WHEN** the user chooses Do now on Curls
- **THEN** the order is Curls (current), Rows, Chest Press

#### Scenario: Current exercise partly done
- **GIVEN** Chest Press is current with 1 of 3 sets completed, and Rows is pending
- **WHEN** the user chooses Do now on Rows
- **THEN** Rows is current, and Chest Press keeps its completed set and 2 pending sets

### Requirement: Change only what cannot be done as planned
The current exercise SHALL show its equipment as plain text in its name, and one quiet Change action. Change SHALL offer other equipment, Replace with another exercise and Skip exercise, for this workout only. Other equipment SHALL list the exercise's other allowed, non-archived options, each marked available or not at the chosen gym. Once a set of the exercise is completed, only Skip SHALL be offered (assumed). Denz SHALL suggest other equipment only when the gym lacks the current one.

#### Scenario: Equipment is not an invitation to swap
- **WHEN** Barbell Chest Press is current and the gym has a Barbell
- **THEN** "Barbell" is shown above "Chest Press" as plain text and one Change action is shown
- **BUT** no other equipment is shown or suggested until the user taps Change

#### Scenario: Change after a completed set
- **GIVEN** one set of Barbell Chest Press is completed
- **WHEN** the user taps Change
- **THEN** only Skip exercise is offered, and a hint explains how to add the exercise again with other equipment

#### Scenario: No other equipment
- **GIVEN** Triceps Pushdown allows only Cable
- **WHEN** the user taps Change
- **THEN** Replace with another exercise and Skip exercise are offered, but no other equipment

### Requirement: Values follow the changed equipment
After a change of equipment, the name, target, last result, PB, suggestion and steppers SHALL follow the new option. The plan target SHALL be shown only for the planned option. The plan SHALL NOT change.

#### Scenario: Switch to dumbbells
- **GIVEN** Barbell Chest Press is current and has history with Dumbbell, last 8 @ 26 kg
- **WHEN** the user taps Change and picks Dumbbell
- **THEN** the exercise is shown as Dumbbell Chest Press with last 8 @ 26 kg per hand, the Dumbbell PB and dumbbell steps
- **AND** the Barbell target is no longer shown
- **AND** the plan still says Barbell

#### Scenario: Switch back to the planned option
- **GIVEN** the user switched Chest Press to Dumbbell and completed no set
- **WHEN** the user taps Change and picks Barbell
- **THEN** the plan targets are shown again

### Requirement: Replace an exercise
The user SHALL be able to replace an exercise that has no completed set with another exercise from the library, in this workout only. The user SHALL choose from exercises with their equipment, and the replacement SHALL use the chosen equipment. It SHALL keep the number and kinds of sets without targets (assumed) and follow the prefill and "First time" rules. Choosing the same exercise with other equipment SHALL work as a change of equipment.

#### Scenario: Replace a busy exercise
- **GIVEN** Lat Pulldown has 3 pending working sets
- **WHEN** the user taps Change, then Replace with another exercise, and picks Assisted Machine Pull-Up
- **THEN** Assisted Machine Pull-Up appears in its place with 3 working sets
- **AND** Lat Pulldown is not in the workout

#### Scenario: Same exercise with other equipment
- **GIVEN** Barbell Chest Press is current with no completed set
- **WHEN** the user chooses Replace with another exercise and picks Dumbbell Chest Press
- **THEN** the exercise is changed to its Dumbbell option, and the Barbell targets return if the user changes back

#### Scenario: Replace not offered after a completed set
- **GIVEN** one set of Lat Pulldown is completed
- **WHEN** the user taps Change
- **THEN** Replace with another exercise is not offered

### Requirement: Add an exercise mid-workout
The user SHALL be able to add an exercise from the library to the active workout. The user SHALL choose it with its equipment. It SHALL be added at the end with 3 empty working sets (assumed), follow the prefill rules, and can be moved like any exercise. A workout SHALL hold at most 40 exercises and an exercise at most 50 sets (assumed). Add actions SHALL be hidden at the limits.

#### Scenario: Add an exercise
- **GIVEN** an active workout with Chest Press and Rows
- **WHEN** the user adds Cable Face Pull
- **THEN** Cable Face Pull appears after Rows with 3 working sets

#### Scenario: Limit reached
- **GIVEN** an active workout with 40 exercises
- **WHEN** the user looks for the add exercise action
- **THEN** it is not shown

### Requirement: Add a set
The user SHALL be able to add a working set to any exercise of the active workout. The new set SHALL be prefilled from the exercise's last set (assumed).

#### Scenario: One more set
- **GIVEN** Chest Press has 3 completed sets, the last 8 @ 62,5 kg
- **WHEN** the user adds a set
- **THEN** a fourth pending set with 8 @ 62,5 kg is added and becomes current

### Requirement: Skip an exercise
The user SHALL be able to skip the current or a pending exercise. Its pending sets SHALL become skipped. If it was current, the next exercise with pending sets SHALL become current. An undo prompt SHALL be offered.

#### Scenario: Skip the current exercise
- **GIVEN** Rows is current with 3 pending sets and Curls follows
- **WHEN** the user skips Rows
- **THEN** Rows shows skipped and Curls is current

#### Scenario: Undo skip
- **GIVEN** the user just skipped Rows
- **WHEN** the user taps Undo
- **THEN** Rows is current again with its 3 pending sets

### Requirement: Skip and reopen sets while active
The user SHALL be able to skip a pending set and keep completing the exercise's other sets. While the workout is active, the user SHALL be able to reopen a skipped set, which makes it pending again with its values and makes its exercise current (assumed). After the workout is finished, skipped sets SHALL be changed only in the log detail.

#### Scenario: Skip one set
- **GIVEN** Chest Press has 3 pending working sets
- **WHEN** the user skips set 3 and completes sets 1 and 2
- **THEN** Chest Press shows partial

#### Scenario: Reopen a skipped set
- **GIVEN** set 3 of Chest Press was skipped and Rows is current
- **WHEN** the user reopens set 3
- **THEN** set 3 is pending and Chest Press is current with set 3 as the current set

### Requirement: Undo the last set
After SET DONE, an Undo action SHALL be pinned near the primary action until the next SET DONE or the app's standard undo period ends (about 10 s, longer when the system accessibility timeout asks for more), with no confirmation. Undo SHALL return that set to pending with the values it was logged with, and make it the current set again.

#### Scenario: Wrong tap
- **GIVEN** the user just completed set 2 of Chest Press with 8 @ 60 kg
- **WHEN** the user taps Undo
- **THEN** set 2 is pending and current again showing 8 @ 60 kg

#### Scenario: Undo replaced by the next set
- **GIVEN** the user completed set 2 and then set 3
- **WHEN** the user taps Undo
- **THEN** only set 3 returns to pending

### Requirement: Completed sets can be corrected during the workout
The user SHALL be able to tap a completed set of the active workout and change its values. The set SHALL stay completed. The same input rules as for pending sets SHALL apply.

#### Scenario: Fix reps after the fact
- **GIVEN** set 1 of Chest Press was completed with 8 reps
- **WHEN** the user changes it to 7 reps
- **THEN** set 1 shows 7 reps and stays completed

### Requirement: Notes on workouts, exercises and sets
The user SHALL be able to add a note to the workout, to each exercise and to each set. Notes are plain text of up to 1,000 characters, line breaks allowed, are never shown as links or markup, and are stored as typed with no Save action. Plan notes from the snapshot SHALL be shown read-only on their exercise.

#### Scenario: Set note
- **GIVEN** set 2 of Squat is completed
- **WHEN** the user adds the note "knee felt off"
- **THEN** the note is shown on set 2 in the workout and in the log detail

#### Scenario: Plan note shown
- **GIVEN** the plan block for Squat has the note "pause at bottom"
- **WHEN** Squat is current
- **THEN** "pause at bottom" is shown on Squat and cannot be edited there

#### Scenario: Note too long
- **WHEN** the user types a note longer than 1,000 characters
- **THEN** an inline error is shown and only valid text is stored

### Requirement: Machine-settings note per exercise and gym
Each exercise SHALL have one machine-settings note per gym (for example "seat position 4"). It SHALL be shown on the exercise card whenever that exercise is logged at that gym, editable there, and kept across workouts. It SHALL be plain text up to 200 characters (assumed). A different gym SHALL show its own note.

#### Scenario: Note comes back next time
- **GIVEN** the user set the note "seat 4" for Leg Press at "Central"
- **WHEN** Leg Press is logged at "Central" a week later
- **THEN** "seat 4" is shown on Leg Press

#### Scenario: Other gym
- **GIVEN** Leg Press has the note "seat 4" at "Central" and none at "Home"
- **WHEN** Leg Press is logged at "Home"
- **THEN** no machine-settings note is shown and the user can add one for "Home"

### Requirement: Plate calculator
For exercises whose option uses the total-including-bar convention, the exercise SHALL offer a plate calculator. It SHALL show the bar weight and the plates per side, heaviest first, for the current set's weight, using the chosen gym's bar and plate set. When the weight cannot be loaded exactly, it SHALL show the nearest lower and higher loadable weights, and the user SHALL be able to apply one to the set.

#### Scenario: Exact load
- **GIVEN** a 20 kg barbell and a gym with only 25, 10 and 5 kg plates, and the set shows 100 kg
- **WHEN** the user opens the plate calculator
- **THEN** it shows the 20 kg bar and per side 25 kg, 10 kg, 5 kg

#### Scenario: Not loadable with the gym's plates
- **GIVEN** the gym's plates are 20, 10 and 5 kg pairs and the set shows 62,5 kg
- **WHEN** the user opens the plate calculator
- **THEN** it shows the nearest loadable weights 60 kg and 70 kg
- **AND** choosing 60 kg sets the set's weight to 60 kg

#### Scenario: Not offered for dumbbells
- **GIVEN** the current option uses the per-hand convention
- **WHEN** the exercise is shown
- **THEN** no plate calculator is offered

### Requirement: Warm-up sets never count for progression
Warm-up sets SHALL be marked as warm-ups and can be completed and skipped like other sets. They SHALL never count for PBs, last results, the increase suggestion, or an exercise being completed in full or partial.

#### Scenario: Warm-ups skipped, working sets done
- **GIVEN** Squat has 2 warm-up sets and 3 working sets
- **WHEN** the user skips both warm-ups and completes all working sets
- **THEN** Squat shows completed

### Requirement: One value per set for one-sided exercises
A set SHALL record one value per field. There SHALL be no separate left and right values. The exercise card's help SHALL tell the user to log the weaker side for one-sided work (assumed).

#### Scenario: One-arm row
- **GIVEN** the user does one-arm rows with 10 reps on the left and 8 on the right
- **WHEN** the user logs the set
- **THEN** the set has one reps value, and the help suggests logging 8

### Requirement: Finish a workout
The user SHALL be able to finish the active workout at any time. When no pending set remains, the primary action SHALL become Finish workout (assumed). On finish, pending sets SHALL become skipped, the workout SHALL be completed with its finish instant, and the log detail SHALL open until `records-summary` provides the summary (assumed). An undo prompt SHALL be offered.

#### Scenario: Finish with everything done
- **GIVEN** every set of the active workout is completed or skipped
- **WHEN** the user taps Finish workout
- **THEN** the workout is completed and its log detail opens

#### Scenario: Finish early
- **GIVEN** Curls still has 3 pending sets
- **WHEN** the user finishes the workout
- **THEN** the 3 Curls sets are skipped and Curls shows skipped

#### Scenario: Undo finish
- **GIVEN** the user just finished the workout
- **WHEN** the user taps Undo
- **THEN** the workout is active again with the same sets pending as before

### Requirement: Discard a workout
The user SHALL be able to discard the active workout or a past workout. The workout SHALL disappear from the calendar, last results and PBs, and the schedule SHALL be recalculated as if it never happened. An undo prompt SHALL be offered instead of a confirmation.

#### Scenario: Started by mistake
- **GIVEN** the user started "Pull" a day early by mistake
- **WHEN** the user discards the workout
- **THEN** "Pull" returns to its planned date in the calendar

#### Scenario: Undo discard
- **GIVEN** the user just discarded a workout
- **WHEN** the user taps Undo
- **THEN** the workout returns unchanged

### Requirement: Abandoned workouts auto-finish
An active workout SHALL auto-finish at the first enabled rule: no logging action for the inactivity timeout (default 3 h); the first local midnight after its start or Continue here, in its start time zone (assumed); or another workout starting later on any device. The finish instant is when the rule applied, even if the app was not running (assumed). Pending sets become skipped. Only the owning device applies the rules (assumed). With all rules off, it stays active.

#### Scenario: Inactivity
- **GIVEN** the inactivity rule is on with 3 h and the last set was logged at 18:10
- **WHEN** the user opens the app at 22:00
- **THEN** the workout is auto-finished at 21:10 and its pending sets are skipped

#### Scenario: Midnight
- **GIVEN** the midnight rule is on and a workout started at 23:00 had its last action at 23:40
- **WHEN** the app checks at 00:30 with the inactivity rule off
- **THEN** the workout is auto-finished at 00:00

#### Scenario: Another workout starts
- **GIVEN** the rule "When another workout starts" is on and a workout from yesterday is still active on the tablet
- **WHEN** the user starts a workout on the phone and it syncs to the tablet
- **THEN** the tablet shows yesterday's workout auto-finished at the new workout's start instant

#### Scenario: Activity keeps it open
- **GIVEN** the inactivity rule is 3 h
- **WHEN** the user logs a set every 10 minutes for 4 hours
- **THEN** the workout stays active

#### Scenario: All rules off
- **GIVEN** all three rules are off
- **WHEN** a workout has had no action for two days
- **THEN** it is still active

#### Scenario: Other device does not finish it
- **GIVEN** a workout is active on the phone with its last set 4 h ago and the inactivity rule is 3 h
- **WHEN** the tablet syncs while the phone is off
- **THEN** the tablet shows the workout in progress
- **AND** the phone auto-finishes it at the due instant when Denz next runs there

### Requirement: Auto-finish never overrides what another device logged
While signed in and online, a device SHALL fetch the account's changes before it applies a due auto-finish, and SHALL apply it only if the workout is still its own and still due. The wait SHALL be at most 15 seconds (assumed) and SHALL NOT block the app. When signed out, offline or when the fetch fails, the auto-finish SHALL still be applied. Changes made on another device after the last activity this device knows of SHALL win over its auto-finish.

#### Scenario: Continued elsewhere, then the old device opens online
- **GIVEN** a workout from the tablet was continued on the phone, and the tablet has not synced since
- **WHEN** the user opens Denz on the tablet online after the inactivity timeout has passed for the tablet's last known activity
- **THEN** the tablet fetches the changes first and does not auto-finish the workout
- **AND** the tablet shows the workout in progress

#### Scenario: Continued elsewhere, then the old device opens offline
- **GIVEN** a workout from the tablet was continued on the phone at 19:00, where the user completed two more sets and left one pending
- **WHEN** the tablet, which has not synced since 18:30, auto-finishes the workout offline and syncs later
- **THEN** both devices show the workout active on the phone, with the two sets completed and the last one pending

#### Scenario: Edited elsewhere without continuing
- **GIVEN** the tablet's workout is in progress with its last activity at 18:30, and the user completed a set of it at 19:00 in the log detail on the phone
- **WHEN** the tablet auto-finishes the workout offline and both sync later
- **THEN** both devices show that set completed

#### Scenario: Fetch does not answer
- **GIVEN** the device is signed in and online, a workout is due to auto-finish and the cloud does not answer
- **WHEN** 15 seconds have passed
- **THEN** the workout is auto-finished at the instant the rule applied
- **AND** the app could be used the whole time

#### Scenario: Signed out or offline
- **GIVEN** the device is signed out or has no network and its active workout is due to auto-finish
- **WHEN** the user opens the app
- **THEN** the workout is auto-finished without waiting

### Requirement: Auto-finished workouts ask for review
An auto-finished workout SHALL show "Auto-finished: N exercises marked skipped – review", where N counts exercises that had a set skipped by the auto-finish. The note SHALL show on its log detail and on the interim Home entry until the user reviews or dismisses it. That state SHALL sync. Correcting the log SHALL follow the past-workout edit rules.

#### Scenario: Review note
- **GIVEN** a workout auto-finished with pending sets in 2 exercises
- **WHEN** the user opens Home
- **THEN** Home shows "Auto-finished: 2 exercises marked skipped – review"
- **AND** tapping it opens that workout's log detail

#### Scenario: Dismissed on one device
- **GIVEN** the user dismissed the review note on the phone
- **WHEN** the tablet syncs
- **THEN** the tablet no longer shows the note

#### Scenario: Nothing skipped
- **GIVEN** a workout auto-finished with no pending sets left
- **WHEN** Home is shown
- **THEN** no review note is shown

### Requirement: Workouts survive process death
Every logging action SHALL be stored on the device as soon as it is made. When the app process is ended during a workout and the app is opened again, the workout SHALL resume exactly where it was: same exercises, order, statuses, current set, typed values, notes, gym and screen.

#### Scenario: App killed mid-set
- **GIVEN** the user typed 62,5 kg on set 2 of Chest Press and the system ended the app
- **WHEN** the user opens Denz again
- **THEN** the workout screen shows Chest Press set 2 current with 62,5 kg

#### Scenario: Phone restarted
- **GIVEN** a workout was active when the phone restarted
- **WHEN** the user opens Denz
- **THEN** the workout is active with every logged set, unless an auto-finish rule applied meanwhile

### Requirement: Execution-time recovery warnings
For quick workouts and for exercises added to or swapped into a workout (assumed), the exercise card SHALL show recovery warnings from `recovery-validation`'s execution-time check, for example "Chest 20h/48h". Tapping a warning SHALL explain it. Warnings SHALL never block logging, and none SHALL show when the recovery check is Off.

#### Scenario: Chest trained yesterday
- **GIVEN** the recovery check is Warn, Chest needs 48 h, and Chest was trained 20 h ago
- **WHEN** the user adds Chest Press to a quick workout
- **THEN** Chest Press shows "Chest 20h/48h" and can be logged

#### Scenario: Recovery check off
- **GIVEN** the recovery check is Off
- **WHEN** the user adds Chest Press to a quick workout
- **THEN** no recovery warning is shown

### Requirement: Volume uses bodyweight when known
A workout's volume SHALL be the sum of reps × load of its completed sets with weight-based conventions. Load: entered weight for total, single and stack; twice the entered weight per hand; bodyweight for bodyweight; bodyweight plus entered for weighted; bodyweight minus entered, not below 0, for assisted. Until a bodyweight is known, bodyweight-based sets SHALL count as reps only.

#### Scenario: No bodyweight known
- **GIVEN** no bodyweight is known and the workout has Chest Press 3 × 8 @ 60 kg and Push-Up 3 × 15 (bodyweight)
- **WHEN** the log detail is shown
- **THEN** the volume is 1,440 kg plus 45 bodyweight reps

#### Scenario: Bodyweight known
- **GIVEN** the bodyweight in effect is 80 kg and Assisted Machine Pull-Up was 1 × 10 with 20 kg assistance
- **WHEN** the volume is shown
- **THEN** that set adds 600 kg

### Requirement: Log detail shows a performed workout
The log detail SHALL show the workout's name, program and session copy, date and time in its start time zone, duration, gym, state (completed or auto-finished), review note, notes, volume, and every exercise in order with option, status, sets with values, statuses, warm-up marks, targets and notes. It SHALL open from a done session in the calendar and after finishing. An active workout SHALL open its workout screen instead (assumed).

#### Scenario: Open from the calendar
- **GIVEN** "Push" was performed on Monday
- **WHEN** the user taps it in the calendar
- **THEN** the log detail of that workout opens

#### Scenario: Active workout from the calendar
- **GIVEN** today's "Push" is active
- **WHEN** the user taps it in the calendar
- **THEN** the workout screen opens

### Requirement: Past workouts can be edited
In the log detail the user SHALL be able to change set values, switch sets between completed and skipped, add and remove sets, and edit notes. Edits SHALL be stored at once with no Save action, use the same input rules as logging, and offer undo for removals. Edits SHALL never change any plan. Last results, PBs, statuses, volume and the calendar SHALL follow the edited values.

#### Scenario: Correct a typo
- **GIVEN** a past Chest Press set was logged as 600 kg
- **WHEN** the user changes it to 60 kg in the log detail
- **THEN** the set shows 60 kg and the PB no longer uses 600 kg

#### Scenario: Correct an auto-finish
- **GIVEN** an auto-finished workout marked Curls skipped although it was done
- **WHEN** the user switches the 3 Curls sets to completed and enters their values
- **THEN** Curls shows completed and the last result for Curls uses them

#### Scenario: Plan untouched
- **GIVEN** a past workout of "Push" with targets 8 @ 60 kg
- **WHEN** the user edits its sets
- **THEN** the plan of "Push" is unchanged

#### Scenario: Remove a set with undo
- **WHEN** the user removes a set in the log detail and taps Undo
- **THEN** the set returns unchanged

### Requirement: Save a quick workout as a session
For a finished quick workout, the log detail SHALL offer Save as session. It SHALL create a new draft program (assumed) named after the workout, with one phase, one day and one session. The session SHALL contain the exercises with a completed set, in order, with their options. Completed working sets become working targets, completed warm-ups become warm-ups, and skipped sets are left out. Existing plans SHALL stay unchanged, and an undo prompt and an Open action SHALL be offered.

#### Scenario: Save a hotel workout
- **GIVEN** a finished quick workout "Hotel gym" with Push-Up 3 × 15 and Goblet Squat 3 × 12 @ 20 kg
- **WHEN** the user chooses Save as session
- **THEN** a draft program "Hotel gym" exists with one session of Push-Up 3 × 15 and Goblet Squat 3 × 12 @ 20 kg

#### Scenario: Skipped exercise left out
- **GIVEN** a quick workout where every Plank set was skipped
- **WHEN** the user saves it as a session
- **THEN** the session has no Plank block

#### Scenario: Not offered for planned workouts
- **GIVEN** the log detail of a planned "Push" workout
- **WHEN** the actions are shown
- **THEN** Save as session is not offered

### Requirement: Settings Workout section
Settings SHALL have a Workout section with:
- "After inactivity" (on, 3 h; 30 min–12 h in 30-min steps, assumed), "At midnight" (on) and "When another workout starts" (on). These are user preferences that sync with the account.
- "Keep screen on during workouts" (on, assumed) and "Haptic feedback on set done" (on, assumed). These stay on the device.

Changes SHALL apply at once.

#### Scenario: Change the timeout
- **WHEN** the user sets "After inactivity" to 1 h 30 min
- **THEN** an active workout with no action for 1 h 30 min auto-finishes

#### Scenario: User preference syncs
- **GIVEN** the user is signed in on phone and tablet
- **WHEN** the user turns off "At midnight" on the phone
- **THEN** the tablet shows "At midnight" off after sync

#### Scenario: Device preference stays local
- **GIVEN** the user is signed in on phone and tablet
- **WHEN** the user turns off "Keep screen on during workouts" on the tablet
- **THEN** the phone keeps its own setting

### Requirement: Performed sessions feed the schedule
Each workout SHALL provide `scheduling` with its planned session occurrence (none for quick workouts), program, start instant, start time zone, state (started, completed or auto-finished), and its session and program name copies. Discarding SHALL remove it. Edits to a past workout's sets SHALL not change its date.

#### Scenario: Performed on its own date after travel
- **GIVEN** "Push" was started at 23:30 on 4 January in Copenhagen
- **WHEN** the user opens the calendar in New York
- **THEN** "Push" is done on 4 January

#### Scenario: Quick workout in the calendar
- **GIVEN** the user finished a quick workout today
- **WHEN** the calendar is shown
- **THEN** it appears on today in the row for workouts outside programs

### Requirement: Interim Home entry
Until `home-current` replaces it (assumed), Home SHALL show a workout entry: Resume with the workout name and current exercise while a workout is active, otherwise Start empty workout. Any auto-finish review note SHALL appear with it.

#### Scenario: Start from Home
- **GIVEN** no workout is active
- **WHEN** the user taps Start empty workout on Home
- **THEN** a quick workout starts

#### Scenario: Resume from Home
- **GIVEN** "Push" is active with Rows current
- **WHEN** Home is shown
- **THEN** it shows Resume "Push · Cable Row"

### Requirement: Workout progress is available to other features
Other features SHALL be able to observe the active workout (name, exercises with statuses, current exercise and set, elapsed time, next set's cooldown from the snapshot), be told each time a set is completed or undone, read the time of the latest finished workout, and get the active workout restored from the device when no workout screen is open (for example after process death). Observing SHALL never slow down logging.

#### Scenario: Active workout restored on demand
- **GIVEN** the app process was ended during a workout and no screen is open
- **WHEN** another feature asks for the active workout
- **THEN** it gets the workout as stored, with every logged set and the current set

#### Scenario: Set done event
- **GIVEN** another feature observes the active workout
- **WHEN** the user completes set 1 of Chest Press
- **THEN** that feature is told set 1 of Chest Press was completed, with its cooldown

#### Scenario: Latest finished workout time
- **GIVEN** the latest finished workout ended yesterday at 18:00
- **WHEN** another feature asks for the latest finished workout time
- **THEN** it gets yesterday 18:00

### Requirement: Logs protect the exercises they use
An exercise or equipment option used by any workout SHALL count as referenced for `exercise-library`. It can then only be archived, not deleted, and its tracking type and the option's convention stay locked. Archived exercises and options SHALL still show in past workouts.

#### Scenario: Delete a logged exercise
- **GIVEN** Hip Thrust was logged once
- **WHEN** the user tries to delete Hip Thrust
- **THEN** only Archive is offered

#### Scenario: Archived exercise in history
- **GIVEN** Hip Thrust is archived
- **WHEN** the user opens a past workout with Hip Thrust
- **THEN** Hip Thrust is shown with its sets

### Requirement: Logging works offline and signed out
Every part of this capability SHALL work without network and without sign-in, and nothing SHALL wait for the network.

#### Scenario: Airplane mode at the gym
- **GIVEN** the phone is in airplane mode and the user is signed out
- **WHEN** the user starts a workout, logs sets, swaps, finishes and edits the log
- **THEN** everything works and is stored on the device

#### Scenario: Sign in later
- **GIVEN** the user logged ten workouts signed out
- **WHEN** the user signs in for the first time with no cloud data
- **THEN** the ten workouts upload and appear on the user's other devices after sync

### Requirement: Workouts sync as facts
When signed in, workouts with their exercises, sets and notes, and machine-settings notes, SHALL sync with the account. Merges are per field with the later change winning, and deletion winning over a concurrent edit. Statuses, last results, PBs, suggestions and volume SHALL be recalculated on each device and never synced. Machine-settings notes SHALL merge into one note per exercise and gym.

#### Scenario: Edits on two devices
- **GIVEN** a past workout on phone and tablet
- **WHEN** the user changes set 1 on the phone and set 2 on the tablet while offline, then both sync
- **THEN** both devices show both changes

#### Scenario: Discard wins
- **GIVEN** the user edits a past workout on the tablet while offline and discards it on the phone
- **WHEN** both sync
- **THEN** the workout is discarded on both devices

#### Scenario: Live workout seen elsewhere
- **GIVEN** a workout is active on the phone
- **WHEN** the tablet syncs
- **THEN** the log detail on the tablet shows the workout in progress
- **AND** the calendar on the tablet shows it as done today

#### Scenario: Same machine note on two devices
- **GIVEN** both devices are offline
- **WHEN** the user writes "seat 4" for Leg Press at "Central" on the phone and "seat 5" later on the tablet, then both sync
- **THEN** both devices show one note "seat 5"

### Requirement: Notes sync with their line breaks
Notes that may have line breaks in the app SHALL sync with their line breaks unchanged: workout, exercise and set notes, plan notes in workouts and programs, and machine-settings notes. The cloud SHALL accept line breaks only in fields declared as multi-line. It SHALL refuse line breaks in every other text field, and all other control characters in every text field.

#### Scenario: Note with two lines
- **GIVEN** the user is signed in and types a set note with two lines on the phone
- **WHEN** both devices sync
- **THEN** the tablet shows the note with the same two lines and Profile shows no sync error

#### Scenario: Plan note with a line break
- **GIVEN** an exercise in a program has a plan note with two lines
- **WHEN** the user starts a workout from it and both devices sync
- **THEN** the program and the workout on the other device show the plan note with both lines

#### Scenario: Line break in a name
- **WHEN** a request sends a workout name with a line break
- **THEN** the cloud refuses that item and stores the others

#### Scenario: Other control character in a note
- **WHEN** a request sends a note with a tab or a null character
- **THEN** the cloud refuses that item and stores the others

#### Scenario: Note refused before the cloud was updated
- **GIVEN** the cloud refused a note with a line break before it accepted them
- **WHEN** the cloud has been updated and the device syncs
- **THEN** the note is sent again and accepted without an edit

### Requirement: Stored and synced workout data cannot break logging
Workout data from disk or sync SHALL be re-checked when read. Out-of-range values SHALL be shown but SHALL NOT count for PBs, last results, suggestions or volume. Unknown codes SHALL be kept and shown read-only. Sets or exercises whose parent is missing SHALL be hidden. Nothing SHALL crash.

#### Scenario: Invalid synced value
- **GIVEN** a synced set has 5,000 reps
- **WHEN** the log detail is shown
- **THEN** the value is shown and excluded from PBs and volume

#### Scenario: Unknown set status
- **GIVEN** a synced set has a status code this app version does not know
- **WHEN** the workout is shown
- **THEN** the set is shown read-only and the rest of the workout works

### Requirement: Workout content never reaches system logs
Workout names, exercise names, values and notes SHALL never be written to system logs, crash reports or build output.

#### Scenario: Debug log during a workout
- **WHEN** a full workout is logged with a debug build while the system log is captured
- **THEN** the captured log contains no workout name, exercise name, value or note
