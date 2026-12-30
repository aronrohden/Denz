# Proposal

## Why

After `records-summary` and `home-current`, Denz celebrates a single workout and shows what to train today, but the user still cannot see whether they are getting better over weeks and months. There is no place to look back at recent records, to see which muscles got this week's work, to check whether the week's plan is on track, or to follow one lift over time. Progress over time is the main reason people keep logging. Home already has a Progress view that only shows a placeholder, and later changes (`goals-achievements`, `body-metrics`) need a place to show goals, achievements and body trends. This change fills the Progress view with a fast, offline overview built only from the user's own logs, so the user sees their progress in one glance and can dig into any exercise.

## What Changes

- **Home > Progress view content**, replacing the placeholder that `home-current` hosts. Sections in this fixed order, each shown only when it has something to show or a short prompt:
  1. **HIGHLIGHTS**: recent personal records (from the shared record engine of `records-summary`) and recently earned achievements, newest first. "Recent" = the last 30 days (assumed). Tapping a record opens that exercise's trend.
  2. **GOALS**: a slot that `goals-achievements` fills with active goals and their pace (assumed slot contract, defined in this change's design). Hidden until filled.
  3. **THIS WEEK**: the body map from `home-current` shaded by **training volume per muscle group** this week, with a text list of the muscle groups and their volume. Volume is attributed to an exercise's muscle tags as Primary 100%, Secondary 50%, Tertiary 25% (assumed). Below it a **consistency strip** "3/4": sessions done versus sessions planned this week across active programs, with each session's status shown by icon and colour. Workouts outside the plan (quick workouts) are shown as extra and do not change the ratio (assumed). The week follows the region's first day of week.
  4. **TRENDS**: the most recently trained exercise + equipment combinations and an "All exercises" entry to a list with pinned search and filter. Each opens a **trend chart** for that exercise and equipment: estimated 1RM, top set and volume over time (metrics adapted to the tracking type), personal-record markers, and a time range selector.
  5. **BODY**: a slot that `body-metrics` fills with the latest body metrics, a mini trend and Log (its `BodySection`). Hidden until filled.
  6. **FUN**: total volume lifted and distance covered this week, this month and all time, each with a playful comparison from the shared comparison catalogue of `records-summary`, plus the last reached and next volume and distance milestone. Reaching a milestone is celebrated **in the app only**, never with a notification.
  7. **ACHIEVEMENTS**: an archive entry slot that `goals-achievements` fills. Hidden until filled.
- **Charts** for trends (and a shared chart style that `body-metrics` reuses): brand light/dark series colours in branding.md order, adjacent series and record markers differ by dash or marker shape as well as colour, record markers use the personal-record gold together with an icon shape, axes formatted for the region (numbers, dates) and the user's units, a TalkBack summary of the trend ("rose from 80 to 92.5 kg over 6 months, 2 records") plus a readable list of the values, layouts that hold at 200% font scale, and gestures that never fight Home's horizontal swipe between Current and Progress.
- **Everything is derived and local**: all numbers are computed on the device from logs, plans and master data in the local database, never stored as facts and never synced. Values update by themselves when a workout is finished or edited, a plan changes, a muscle tag changes, or sync brings new data from another device. Works fully offline and signed out.
- **Comparison catalogue**: larger everyday objects and distances are added to the shared catalogue that `records-summary` owns, so weekly, monthly and all-time totals get readable comparisons (assumed). The agent drafts the content during implementation and the owner reviews it in the PR.

### Non-goals

- The goals engine, goal types, pace calculation, achievement rules and the achievements archive screen (`goals-achievements`). This change only provides the GOALS, HIGHLIGHTS-achievements and ACHIEVEMENTS archive entry slots.
- Body metric entries, their history screen and the BODY section content (`body-metrics`).
- The record rules themselves, the summary screen and the comparison selection rule (`records-summary`). This change reuses them.
- Share-as-image, exporting charts or chart data, social comparison and leaderboards (brief FUTURE).
- Notifications of any kind for progress, records or milestones.
- Recovery status on the body map (`recovery-validation`) and the remaining Home Current space (parked).
- Stored or synced progress data: no new synced entity, no cloud computation.
- Everything else in the brief's FUTURE list (AI generation, Health Connect, widgets, Wear OS and so on).

## Capabilities

### New Capabilities
- `progress-insights`: the Home > Progress view content and section order, highlights of recent records and achievements, weekly volume per muscle group on the body map and its attribution rule, the weekly consistency strip, the trends list with search and filter, the per exercise and equipment trend chart (metrics, record markers, time range), the fun volume and distance comparisons with in-app milestones, the slot contracts for goals, body and achievements content, chart accessibility, regional formatting and gesture behaviour, and the derived, offline, always-current nature of all progress values.

### Modified Capabilities
- None. `home-dashboard` (`home-current`), `personal-records` and `workout-summary` (`records-summary`), `workout-logging`, `scheduling`, `calendar`, `body-metrics` and the `goals-achievements` capabilities belong to unarchived changes and are not modified. This change fills the Progress host that `home-current` provides and reads the record engine, comparison catalogue, volume rules, schedule projection, muscle tags and the body map through their existing seams. It reuses the shared UI patterns by name: `DenzScaffold`, `PinnedActionBar`, `DenzTopAppBar`, `StatusIcon`/`DetailPopup` with long-press tooltips, `DenzIcons`, `DenzSemanticColors`, and the regional formatting helpers.

## Impact

- **Code**: Android only. New `progress` feature package with the Progress view, trends list and trend detail screens, a shared chart style in the design system, and pure progress rules in a shared domain package. Replaces `home-current`'s Progress placeholder. No backend or infrastructure code.
- **Dependencies**: adds the **Vico** chart library, already approved by the owner (brief section 0). Justified in design.md. No other new dependency.
- **Dependencies on other changes**: requires `app-shell` (patterns, motion, formatting, harness), `local-user-settings` (units, device preferences), `exercise-master-data` (muscle groups, Primary/Secondary/Tertiary tags, tracking types, equipment options), `scheduling-calendar` (planned versus done sessions per week, region week), `workout-logging` (finished logs, volume rule, bodyweight seam), `records-summary` (record engine, record texts, comparison catalogue and chooser) and `home-current` (Progress host, body map, pager). `goals-achievements` and `body-metrics` (written in parallel, applied later) fill the slots defined here, which stay empty and hidden until then; `goals-achievements` also reuses this change's per-workout training totals and both reuse its chart style. Small additions to earlier changes: a medium level on `home-current`'s body map, and the larger catalogue items in `records-summary`'s comparison catalogue.
- **Offline behaviour**: fully offline. Every value comes from the local database; signed-out use is identical.
- **Sync**: no impact. Nothing new is stored as a synced fact. Data that sync brings from other devices updates the Progress values automatically. One device-local flag remembers which milestones were already celebrated on this device (assumed).
- **Performance**: all aggregation runs off the main thread and is kept current incrementally, sized for 10 years of history (about 100,000 logged sets). The Progress view must never show a spinner or block Home's swipe; charts must keep the frame budget. Targets are measured at the release performance gate (`play-readiness` D15).
- **Security**: no new surface. No permissions, network, secrets or stored personal data; training data is only read and shown. Nothing is written to logs.
- **Cost**: no Azure or paid-service cost.
- **Owner review**: the comparison catalogue additions, the volume attribution percentages, the 30-day highlights window and the trend metric defaults are listed as assumed in the PR for the owner to confirm. No hands-on checkpoint is required by the brief for this change.
