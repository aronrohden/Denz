# Spec Delta

## Purpose

Fills Home > Progress with an always-current, offline overview of the user's progress built only from their own logs: recent records, this week's volume per muscle and consistency, per-exercise trend charts, fun totals with milestones, and places for goals, body metrics and achievements.

## ADDED Requirements

### Requirement: Progress shows its sections in a fixed order
The Progress view SHALL show its sections in this order: HIGHLIGHTS, GOALS, THIS WEEK, TRENDS, BODY, FUN, ACHIEVEMENTS. A section whose content is provided by a later feature SHALL be hidden until that feature provides it. A section that has no data SHALL show a short prompt instead of being empty, unless this spec says it is hidden.

#### Scenario: Order with history
- **GIVEN** the user has finished workouts in the last 30 days
- **AND** goals, body and achievements content are not provided yet
- **WHEN** the user opens Home > Progress
- **THEN** the view shows HIGHLIGHTS, THIS WEEK, TRENDS and FUN in that order
- **BUT** no GOALS, BODY or ACHIEVEMENTS section is shown

#### Scenario: Order with every section provided
- **GIVEN** goals, body and achievements content are provided by their features
- **WHEN** the user opens Home > Progress
- **THEN** the sections appear as HIGHLIGHTS, GOALS, THIS WEEK, TRENDS, BODY, FUN, ACHIEVEMENTS

#### Scenario: First use with no workouts
- **GIVEN** the user has never finished a workout
- **WHEN** the user opens Home > Progress
- **THEN** the view shows one short message that progress appears after the first finished workout
- **AND** THIS WEEK shows the consistency strip if sessions are planned this week
- **BUT** HIGHLIGHTS, TRENDS and FUN are not shown

### Requirement: Progress content appears without waiting
The Progress view SHALL never show a loading spinner or block the screen. Sections SHALL appear in their final position as their values become available, without moving content that is already shown, and the user SHALL be able to scroll, swipe and switch views at any time.

#### Scenario: Large history
- **GIVEN** the user has 10 years of logged workouts
- **WHEN** the user swipes from Current to Progress right after launching the app
- **THEN** the Progress view responds to scrolling at once
- **AND** no loading spinner is shown
- **AND** sections that are already shown do not jump when later sections fill in

### Requirement: Highlights show recent personal records
HIGHLIGHTS SHALL list new personal records set in finished workouts that started in the last 30 days (assumed), newest first. Only the latest record per exercise, equipment and record type SHALL be listed. "Most reps at a weight" records SHALL NOT be listed (assumed). At most 5 entries (assumed) SHALL be shown, with a "Show all" action for the rest.

#### Scenario: A recent record
- **GIVEN** the user set a heaviest record of 85 kg × 5 on Barbell Chest Press 3 days ago
- **WHEN** the user opens Home > Progress
- **THEN** HIGHLIGHTS shows "Barbell Chest Press", "85 kg × 5", the date and a record badge with a trophy icon

#### Scenario: Only the latest record per type
- **GIVEN** the user set heaviest records on Barbell Squat of 100 kg 20 days ago and 105 kg 5 days ago
- **WHEN** the user opens Home > Progress
- **THEN** HIGHLIGHTS shows only the 105 kg Squat record

#### Scenario: Older records are not highlights
- **GIVEN** the user's latest record was set 31 days ago
- **WHEN** the user opens Home > Progress
- **THEN** HIGHLIGHTS shows "No new records in the last 30 days"

#### Scenario: More than five
- **GIVEN** the user set 8 qualifying records in the last 30 days
- **WHEN** the user opens Home > Progress
- **THEN** HIGHLIGHTS shows the 5 newest and "Show all (8)"
- **WHEN** the user taps "Show all (8)"
- **THEN** a sheet lists all 8 newest first

#### Scenario: First value is not a record
- **GIVEN** the user did Trap Bar Deadlift for the first time 2 days ago
- **WHEN** the user opens Home > Progress
- **THEN** HIGHLIGHTS does not list Trap Bar Deadlift

#### Scenario: Tap a record
- **GIVEN** HIGHLIGHTS shows the 85 kg × 5 Barbell Chest Press record
- **WHEN** the user taps it
- **THEN** the trend chart of Barbell Chest Press opens with the matching metric selected and that record's marker highlighted

### Requirement: Highlights include recently earned achievements
When the goals feature provides achievements, HIGHLIGHTS SHALL also list achievements earned in the last 30 days (assumed), merged with the records newest first, within the same limit of 5 entries. Tapping an achievement SHALL open the place the goals feature links it to. Until achievements are provided, HIGHLIGHTS SHALL list records only.

#### Scenario: Achievement and record mixed
- **GIVEN** the goals feature provides an achievement earned yesterday and a record was set 4 days ago
- **WHEN** the user opens Home > Progress
- **THEN** HIGHLIGHTS shows the achievement first and the record second

#### Scenario: Tap an achievement
- **GIVEN** HIGHLIGHTS shows an achievement that the goals feature links to its achievement detail
- **WHEN** the user taps it
- **THEN** that achievement detail opens and back returns to Home > Progress

#### Scenario: No achievements provided
- **GIVEN** no feature provides achievements
- **WHEN** the user opens Home > Progress
- **THEN** HIGHLIGHTS lists records only and shows no achievement placeholder

### Requirement: Goals content is shown in the GOALS section
The GOALS section SHALL show the content the goals feature provides, after HIGHLIGHTS and before THIS WEEK. While no content is provided, the section SHALL be hidden.

#### Scenario: Goals provided
- **GIVEN** the goals feature provides content for the GOALS section
- **WHEN** the user opens Home > Progress
- **THEN** the content is shown between HIGHLIGHTS and THIS WEEK

#### Scenario: Goals not provided
- **GIVEN** no feature provides GOALS content
- **WHEN** the user opens Home > Progress
- **THEN** THIS WEEK follows HIGHLIGHTS directly

### Requirement: This week counts finished workouts in the region's week
THIS WEEK SHALL cover the week that contains today, starting on the region's first day of week. A workout SHALL count in the week of its start date in the time zone it was logged in. Only finished workouts (completed or auto-finished) SHALL count; a workout in progress SHALL count once finished (assumed).

#### Scenario: Danish week
- **GIVEN** the region is da-DK (week starts Monday) and today is Sunday
- **AND** the user finished workouts on Monday and on Sunday
- **WHEN** the user opens THIS WEEK
- **THEN** both workouts count

#### Scenario: US week
- **GIVEN** the region is en-US (week starts Sunday) and today is Sunday
- **AND** the user finished a workout yesterday, Saturday
- **WHEN** the user opens THIS WEEK
- **THEN** Saturday's workout does not count

#### Scenario: Workout in progress
- **GIVEN** a workout is in progress with completed sets
- **WHEN** the user opens THIS WEEK
- **THEN** the in-progress workout's sets do not count
- **WHEN** the user finishes the workout
- **THEN** its sets count

### Requirement: This week shows volume per muscle group on the body map
THIS WEEK SHALL show the body map shaded by each muscle group's volume this week in four levels: none, low, medium and high, relative to the week's highest muscle group (assumed thirds). Below it a list SHALL name the muscle groups by volume, highest first, with their volume and set count: the top 5 (assumed) and "+N" opening the full list.

#### Scenario: Shaded body map and list
- **GIVEN** this week the user's chest volume is 4,200 kg in 9 sets and triceps volume is 1,050 kg in 9 sets
- **WHEN** the user opens THIS WEEK
- **THEN** chest is shaded high and triceps low on the body map
- **AND** the list shows "Chest 4,200 kg · 9 sets" before "Triceps 1,050 kg · 9 sets" in en-US

#### Scenario: Muscle group without a body region
- **GIVEN** this week the user trained a user-created muscle group that has no region on the body map
- **WHEN** the user opens THIS WEEK
- **THEN** the muscle group appears in the list with its volume
- **BUT** no body region is shaded for it

#### Scenario: Nothing trained this week
- **GIVEN** the user has no finished workout this week
- **WHEN** the user opens THIS WEEK
- **THEN** the body map shows no shading and the text "No workouts yet this week"

#### Scenario: TalkBack on the body map
- **GIVEN** this week chest and quads are high and triceps is low
- **WHEN** TalkBack focuses the body map
- **THEN** it announces the week's volume with "High: Chest, Quads" and "Low: Triceps"

#### Scenario: Level is not shown by colour alone
- **GIVEN** THIS WEEK shows muscle groups at low, medium and high levels
- **WHEN** the screen is viewed in greyscale
- **THEN** the levels can still be told apart on the body map and the values are readable in the list

### Requirement: Volume is attributed to muscle groups by tag role
A set's volume SHALL follow the workout volume rule (reps × load). It SHALL count 100% to the exercise's Primary muscle group, 50% to its Secondary and 25% to its Tertiary (assumed). A set SHALL add 1 to the set count of every tagged muscle group. Sets without volume SHALL count as sets only, and a muscle group with sets but no volume SHALL show the low level (assumed).

#### Scenario: Attribution by role
- **GIVEN** Chest Press has Primary Chest, Secondary Triceps and Tertiary Front delts
- **AND** this week the user did one set of 10 × 100 kg on Barbell Chest Press
- **WHEN** the user opens THIS WEEK
- **THEN** Chest shows 1,000 kg, Triceps 500 kg and Front delts 250 kg, each with 1 set

#### Scenario: Sets without volume
- **GIVEN** this week the user only did Plank (Duration) sets tagged Primary Abs
- **WHEN** the user opens THIS WEEK
- **THEN** Abs is shaded low and listed with its set count and no kilograms

#### Scenario: Bodyweight sets without a known bodyweight
- **GIVEN** no bodyweight is known and the user did pull-ups this week tagged Primary Lats
- **WHEN** the user opens THIS WEEK
- **THEN** Lats is listed with its set count and shaded low
- **AND** a note says that bodyweight sets are not counted in volume until a bodyweight is logged

#### Scenario: Changed muscle tags
- **GIVEN** THIS WEEK shows triceps volume from Chest Press
- **WHEN** the user changes Chest Press's Secondary tag from Triceps to Front delts
- **THEN** THIS WEEK attributes Chest Press's volume with the new tags

### Requirement: The consistency strip shows sessions done versus planned this week
THIS WEEK SHALL show "done/planned" for the session occurrences of active programs dated this week, plus a strip with one segment per occurrence in date order showing done, missed, today or planned by icon and colour. Skipped occurrences SHALL show but not count (assumed). Workouts that match no planned occurrence SHALL show as "+N extra" and not change the ratio (assumed).

#### Scenario: Three of four
- **GIVEN** 4 sessions are planned this week, 3 are done and 1 is planned for tomorrow
- **WHEN** the user opens THIS WEEK
- **THEN** the strip reads "3/4" with three done segments and one planned segment

#### Scenario: Missed and skipped sessions
- **GIVEN** 4 sessions are dated this week: 2 done, 1 missed and 1 skipped
- **WHEN** the user opens THIS WEEK
- **THEN** the strip reads "2/3" with done, missed and skipped segments

#### Scenario: Extra workout
- **GIVEN** 3 sessions are planned and done this week and the user also finished a quick workout
- **WHEN** the user opens THIS WEEK
- **THEN** the strip reads "3/3" and shows "+1 extra"

#### Scenario: No active program
- **GIVEN** no program is active and the user finished 2 quick workouts this week
- **WHEN** the user opens THIS WEEK
- **THEN** the strip area reads "2 workouts this week" without a ratio

#### Scenario: TalkBack on the strip
- **GIVEN** the strip reads "3/4"
- **WHEN** TalkBack focuses it
- **THEN** it announces "3 of 4 planned sessions done this week" followed by each session's day and status

### Requirement: Trends lists recently trained exercises
TRENDS SHALL list the 5 (assumed) exercise and equipment combinations most recently trained in finished workouts, each with its full name, its main current record and the date last trained, plus an "All exercises" entry. Tapping a row SHALL open its trend chart.

#### Scenario: Recent exercises
- **GIVEN** the user trained Barbell Squat yesterday and Dumbbell Chest Press last week
- **WHEN** the user opens TRENDS
- **THEN** Barbell Squat is listed before Dumbbell Chest Press with their records and dates

#### Scenario: Same exercise, two equipment options
- **GIVEN** the user trained Chest Press with Barbell and with Dumbbell
- **WHEN** the user opens TRENDS
- **THEN** Barbell Chest Press and Dumbbell Chest Press are separate rows

### Requirement: All exercises has pinned search and filter
"All exercises" SHALL list every exercise and equipment combination with at least one completed working set in a finished workout, most recently trained first (assumed). A search field and filters by muscle group (any tag role) and equipment (assumed) SHALL stay pinned at the top while the list scrolls. Search SHALL follow `exercise-library`'s rules, including words in any order and alternate names.

#### Scenario: Search
- **GIVEN** the user has history for Barbell Chest Press and Incline Dumbbell Chest Press, both also known as "Bench Press"
- **WHEN** the user types "bench" in the search field
- **THEN** both are listed
- **AND** the search field stays visible while the list scrolls

#### Scenario: Search by equipment and variation
- **GIVEN** the same history
- **WHEN** the user types "dumbbell incline"
- **THEN** only Incline Dumbbell Chest Press is listed

#### Scenario: Filter by muscle group
- **GIVEN** the user filters by "Triceps"
- **WHEN** the list updates
- **THEN** only exercises tagged with Triceps in any role are listed

#### Scenario: No match
- **GIVEN** the user types "zzz"
- **WHEN** the list updates
- **THEN** the list shows "No exercises match" with an action to clear the search and filters

#### Scenario: Archived exercise with history
- **GIVEN** the user archived an exercise that has logged sets
- **WHEN** the user opens All exercises
- **THEN** the archived exercise is listed and its trend can be opened

### Requirement: The trend chart shows metrics for the tracking type
The trend chart SHALL show one point per finished workout for one exercise and equipment, with metric choices by tracking type and weight convention (see scenarios). The first listed metric SHALL be the default. Best-of metrics SHALL use the same qualifying rules as personal records; totals SHALL follow the workout volume rule. Unknown tracking types SHALL show a message and no chart.

#### Scenario: Weighted lift metrics
- **GIVEN** the exercise is tracked as Reps × Weight with a total, per hand, single or stack convention
- **WHEN** the user opens its trend
- **THEN** the metric choices are Estimated 1RM (selected), Top set and Volume

#### Scenario: Metrics for other conventions and types
- **GIVEN** the exercise and equipment use one of these: weighted, assisted, bodyweight, Reps, Duration, Distance, Distance + Duration, Weight + Distance
- **WHEN** the user opens its trend
- **THEN** the metric choices are, in order: weighted: Top set, Volume; assisted: Least assistance, Total reps; bodyweight and Reps: Most reps, Total reps; Duration: Longest, Total duration; Distance: Longest, Total distance; Distance + Duration: Longest distance, Fastest pace; Weight + Distance: Heaviest, Total distance

#### Scenario: One point per workout
- **GIVEN** the user did three working sets of Barbell Squat at 100 kg × 5, 105 kg × 3 and 95 kg × 8 in one workout
- **WHEN** the user views Top set
- **THEN** that workout has one point at 105 kg

#### Scenario: Warm-ups excluded from best-of metrics
- **GIVEN** a workout's heaviest Squat set was a 120 kg warm-up single and the heaviest working set was 100 kg
- **WHEN** the user views Top set
- **THEN** that workout's point is 100 kg

#### Scenario: Unknown tracking type
- **GIVEN** a synced exercise has a tracking type this version does not know
- **WHEN** the user opens its trend
- **THEN** a message says the trend is not available in this version and no chart is drawn

### Requirement: The trend chart has a time range selector
The trend chart SHALL offer the ranges 1 month, 3 months, 6 months, 1 year and All, ending today, with 6 months selected first (assumed). Above the chart a summary SHALL show the latest value, the change over the range and the current record. With fewer than 2 points in the range the chart SHALL say there is not enough data for a trend yet.

#### Scenario: Change range
- **GIVEN** the trend of Barbell Squat shows 6 months
- **WHEN** the user selects 1 year
- **THEN** the chart shows the points of the last year and the summary shows the change over that year

#### Scenario: Not enough data
- **GIVEN** only one workout of the exercise falls in the selected range
- **WHEN** the chart is shown
- **THEN** the single point is shown with "Not enough data for a trend yet"

#### Scenario: Nothing in range
- **GIVEN** the exercise was last trained 8 months ago and the range is 6 months
- **WHEN** the chart is shown
- **THEN** it says there are no workouts in this range and offers to show All

### Requirement: Personal records are marked on the trend chart
Points where a new personal record of the metric's record type was set SHALL carry a record marker that differs from other points by shape and icon, not only by the record gold colour. The first value ever logged SHALL NOT be marked. Total metrics SHALL have no markers.

#### Scenario: Record markers
- **GIVEN** the user set new heaviest records on Barbell Squat in two workouts in the range
- **WHEN** the user views Top set
- **THEN** those two points show the record marker
- **AND** the first point ever logged shows no marker

#### Scenario: Volume has no markers
- **GIVEN** the trend shows Volume
- **WHEN** the chart is shown
- **THEN** no point shows a record marker

### Requirement: Chart points can be inspected
Tapping or dragging sideways on the trend chart SHALL show the nearest point's date and value, and "Personal record" when it carries a marker. Below the chart, the points in the range SHALL be listed newest first; tapping one SHALL open that workout's log detail.

#### Scenario: Inspect a point
- **GIVEN** the trend chart shows points
- **WHEN** the user drags a finger sideways across the chart
- **THEN** the date and value of the nearest point follow the finger

#### Scenario: Open a workout from the list
- **GIVEN** the list below the chart shows a workout from 12 March
- **WHEN** the user taps it
- **THEN** the log detail of that workout opens and back returns to the trend

### Requirement: Charts follow the region and the user's units
Chart axes, inspected values, summaries and lists SHALL format numbers and dates for the system region and show weights and distances in the user's units. A change of units or region SHALL update the shown values without leaving the screen.

#### Scenario: Danish formatting
- **GIVEN** the region is da-DK and units are kg
- **WHEN** the user inspects a point of 102.5 kg on 3 March 2026
- **THEN** it shows "102,5 kg" with a Danish date

#### Scenario: Units change
- **GIVEN** the trend of Barbell Squat shows kilograms
- **WHEN** the user changes the weight unit to lb in Settings and returns
- **THEN** the axis, points and summary show pounds

### Requirement: Charts use the brand palette and never rely on colour alone
Charts SHALL use the brand chart series colours for the current light or dark theme, in the branding order. When more than one series is shown, adjacent series SHALL also differ by line dash or marker shape. Record markers SHALL use the record gold with a distinct shape and icon.

#### Scenario: Dark theme
- **GIVEN** the system uses the dark theme
- **WHEN** a trend chart is shown
- **THEN** the series uses the first dark chart colour and meets the 3:1 non-text contrast against its background

#### Scenario: Greyscale
- **GIVEN** a trend chart with record markers is viewed in greyscale
- **WHEN** the user looks at the points
- **THEN** record points can be told apart from other points by shape

### Requirement: Charts are described for TalkBack
Every chart SHALL have a TalkBack description that summarises the trend: metric, range, first and latest value, highest and lowest value, number of workouts and number of records. The values SHALL also be readable as the list below the chart.

#### Scenario: Trend summary
- **GIVEN** the Estimated 1RM of Barbell Squat rose from 80 kg to 92.5 kg over 6 months in 14 workouts with 2 records
- **WHEN** TalkBack focuses the chart
- **THEN** it announces "Estimated 1RM, last 6 months, 14 workouts: from 80 to 92.5 kilograms, highest 92.5, lowest 80, 2 personal records"

### Requirement: Progress and charts hold at large font sizes
At 200% font scale in portrait and landscape, Progress sections, the trends list and the trend chart screen SHALL not clip text or hide actions. Chart axis labels SHALL not overlap; fewer labels SHALL be shown when space is short.

#### Scenario: 200 percent font
- **GIVEN** font scale is 200%
- **WHEN** the user opens a trend chart on a phone in portrait
- **THEN** the metric choices, range selector, chart and summary are fully readable and axis labels do not overlap

### Requirement: Chart gestures never fight Home's swipe
A chart that reacts to horizontal drags SHALL keep those drags, so they SHALL NOT switch Home between Current and Progress. Charts on the Progress view that do not react to drags SHALL let a horizontal swipe switch views. Vertical drags on a chart SHALL scroll the screen.

#### Scenario: Swipe over a static chart
- **GIVEN** the Progress view shows a mini chart that does not react to drags
- **WHEN** the user swipes from left to right on it
- **THEN** Home switches to the Current view

#### Scenario: Drag on an interactive chart
- **GIVEN** an interactive chart is shown
- **WHEN** the user drags sideways on it
- **THEN** the chart shows the nearest point
- **BUT** the screen does not switch or navigate

#### Scenario: Vertical scroll over a chart
- **GIVEN** the trend chart screen is longer than the display
- **WHEN** the user drags up on the chart
- **THEN** the screen scrolls

### Requirement: Body content is shown in the BODY section
The BODY section SHALL show the content the body metrics feature provides, after TRENDS and before FUN. While no content is provided, the section SHALL be hidden.

#### Scenario: Body content provided
- **GIVEN** the body metrics feature provides BODY content
- **WHEN** the user opens Home > Progress
- **THEN** it is shown between TRENDS and FUN

#### Scenario: Body content not provided
- **GIVEN** no feature provides BODY content
- **WHEN** the user opens Home > Progress
- **THEN** FUN follows TRENDS directly

### Requirement: Fun shows volume and distance totals with comparisons
FUN SHALL show the total volume and the total distance of finished workouts for this week, this month and all time, in the user's units, each with a comparison from the shared catalogue. A comparison SHALL stay the same while its total is unchanged. Distance SHALL be hidden when all its totals are zero. Uncounted bodyweight reps SHALL be noted.

#### Scenario: Volume comparison
- **GIVEN** the user's all-time volume is 152,000 kg
- **WHEN** the user opens FUN
- **THEN** all time shows "152,000 kg" in en-US with a comparison such as "about 1 blue whale"

#### Scenario: Distance hidden
- **GIVEN** the user never logged a distance
- **WHEN** the user opens FUN
- **THEN** only volume totals are shown

#### Scenario: Stable comparison
- **GIVEN** FUN shows "about 3.2 elephants" for this week
- **WHEN** the user leaves and reopens Progress without new logs
- **THEN** the same comparison is shown

#### Scenario: Units follow the setting
- **GIVEN** units are lb and mi
- **WHEN** the user opens FUN
- **THEN** totals are shown in pounds and miles and the comparisons are unchanged

### Requirement: Milestones are celebrated in the app only
FUN SHALL show the last reached and the next all-time volume and distance milestone with the remaining amount (assumed ladders in design). When a total first reaches a new milestone on this device, FUN SHALL show a short celebration card until dismissed. Milestones passed before this feature first ran SHALL be recorded silently (assumed). No notification SHALL ever be sent.

#### Scenario: New milestone
- **GIVEN** the user's all-time volume was 98,000 kg and the next milestone is 100 t
- **WHEN** the user finishes a workout that brings it to 101,000 kg and opens Progress
- **THEN** FUN shows a celebration card for 100 t with a short animation
- **AND** no notification is posted

#### Scenario: Celebrated once per device
- **GIVEN** the user dismissed the 100 t celebration
- **WHEN** an edit drops the total below 100 t and a later workout passes it again
- **THEN** no second celebration is shown

#### Scenario: Existing history on first run
- **GIVEN** the user has 300 t of history when this feature first runs
- **WHEN** the user opens Progress
- **THEN** FUN shows 250 t as last reached and 500 t as next
- **BUT** no celebration card is shown

#### Scenario: Remove animations
- **GIVEN** the system setting to remove animations is on
- **WHEN** a celebration card appears
- **THEN** it appears without animation

### Requirement: Achievements archive entry is shown last
The ACHIEVEMENTS section SHALL show the archive entry the goals feature provides, as the last section. While no entry is provided, the section SHALL be hidden.

#### Scenario: Entry provided
- **GIVEN** the goals feature provides an achievements archive entry
- **WHEN** the user scrolls to the end of Home > Progress
- **THEN** the entry is the last section

#### Scenario: Entry not provided
- **GIVEN** no feature provides an archive entry
- **WHEN** the user scrolls to the end of Home > Progress
- **THEN** FUN is the last section

### Requirement: Progress values are derived and stay current
All Progress values SHALL be computed from the logs, plans, master data and settings on the device and SHALL NOT be stored or synced; the only thing remembered is which milestones were already celebrated on this device. While Progress or a trend is shown, they SHALL update by themselves after a finished, edited or discarded workout, data arriving by sync, a muscle tag change, a PB threshold change or a plan change.

#### Scenario: Edit a past log
- **GIVEN** the trend of Barbell Squat shows a 105 kg point on 3 March
- **WHEN** the user corrects that set to 100 kg in the log detail and returns
- **THEN** the point shows 100 kg and the record markers and HIGHLIGHTS follow the corrected log

#### Scenario: Sync brings a workout
- **GIVEN** the user is signed in on a phone with Progress open
- **WHEN** a workout finished on the tablet arrives by sync
- **THEN** THIS WEEK, TRENDS and FUN include it without leaving the screen

#### Scenario: Discarded workout
- **GIVEN** THIS WEEK includes today's workout
- **WHEN** the user discards that workout
- **THEN** THIS WEEK no longer includes it

#### Scenario: Nothing uploaded
- **GIVEN** the user is signed in
- **WHEN** sync uploads changes after the user viewed Progress
- **THEN** no progress value, chart point or highlight is uploaded

### Requirement: Progress works offline and signed out
Every part of Progress, the trends list and the trend chart SHALL work without network and without an account, with the same content as when online.

#### Scenario: Airplane mode
- **GIVEN** the device is in airplane mode and the user is signed in
- **WHEN** the user opens Home > Progress and a trend chart
- **THEN** all sections and the chart show their values with no error or waiting message

#### Scenario: Signed out
- **GIVEN** the user never signed in and has logged workouts
- **WHEN** the user opens Home > Progress
- **THEN** every section shows the same values it would show when signed in

### Requirement: Trends adapt to tablets
On expanded width (assumed 840 dp and wider), All exercises and the selected trend chart SHALL be shown side by side. On narrower widths the trend chart SHALL open as its own screen, with back returning to the list.

#### Scenario: Tablet landscape
- **GIVEN** a tablet in landscape
- **WHEN** the user opens All exercises and selects Barbell Squat
- **THEN** the list stays on one side and the Barbell Squat trend is shown beside it

#### Scenario: Phone
- **GIVEN** a phone in portrait
- **WHEN** the user selects Barbell Squat in All exercises
- **THEN** the trend opens as its own screen
- **AND** back returns to the list

### Requirement: Progress latency targets
With 10 years of history (about 100,000 logged sets) on the reference device in a release build, HIGHLIGHTS, THIS WEEK and TRENDS SHALL show their values within 300 ms of opening Progress after a cold start, FUN all-time totals within 1 s, and a trend chart its first content within 300 ms of opening it. No disk or database work SHALL run on the main thread.

#### Scenario: Measured latency
- **GIVEN** a benchmark database with 10 years of history
- **WHEN** the Progress and trend journeys are benchmarked on the reference device
- **THEN** every latency target is met
- **AND** no main-thread disk or database access is reported

### Requirement: Progress frame targets
While scrolling Progress, swiping between Current and Progress, changing a trend's range and dragging on a chart, at least 95% of frames SHALL be within the frame deadline and P99 frame time SHALL be at most 50 ms on the reference device in a release build with 10 years of history.

#### Scenario: Measured frames
- **GIVEN** a benchmark database with 10 years of history
- **WHEN** the frame-timing journeys run on the reference device
- **THEN** the frame targets are met
