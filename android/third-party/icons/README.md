# Icons: provenance

The app's icons are Material Symbols (Rounded style, weight 400, optical size 24; the filled variant is used for the
selected navigation item). They are licensed under the Apache License 2.0. The licence text is in this folder
(`Material-Symbols-LICENSE.txt`).

Each icon is an Android vector drawable in `app/src/main/res/drawable/` taken unchanged from the official Android
vector sources in <https://github.com/google/material-design-icons> (`symbols/android/<glyph>/materialsymbolsrounded/`),
apart from the removed `android:tint` attribute and the meaning-based file name.

| Drawable | Material Symbols glyph |
|---|---|
| `ic_more_options.xml` | `more_vert` |
| `ic_delete.xml` | `delete` |
| `ic_search.xml` | `search` |
| `ic_sort.xml` | `sort` |
| `ic_signed_in.xml` | `cloud_done` |
| `ic_sign_in_again.xml` | `sync_problem` |
| `ic_account_busy.xml` | `sync` |
| `ic_warning.xml` | `warning` |
| `ic_archived.xml` | `archive` |
| `ic_close.xml` | `close` |
| `ic_exercise_body.xml` | `accessibility_new` |
| `ic_exercise_cycling.xml` | `directions_bike` |
| `ic_exercise_distance.xml` | `directions_walk` |
| `ic_exercise_distance_duration.xml` | `directions_run` |
| `ic_exercise_duration.xml` | `timer` |
| `ic_exercise_gymnastics.xml` | `sports_gymnastics` |
| `ic_exercise_kettlebell.xml` | `weight` |
| `ic_exercise_reps.xml` | `repeat` |
| `ic_exercise_reps_weight.xml` | `fitness_center` |
| `ic_exercise_rowing.xml` | `rowing` |
| `ic_exercise_stretching.xml` | `self_improvement` |
| `ic_exercise_weight_distance.xml` | `hiking` |
| `ic_update_needed.xml` | `system_update` |
| `ic_add.xml` | `add` |
| `ic_remove.xml` | `remove` |
| `ic_locked.xml` | `lock` |
| `ic_import_file.xml` | `file_open` |
| `ic_drag_handle.xml` | `drag_handle` |
| `ic_trophy.xml` | `trophy` |

Icons added earlier (navigation, `ic_settings`, `ic_navigate_up`, the status and launcher glyphs) come from the same
set. Screens never reference a drawable directly: every meaning is mapped to its file once, in `DenzIcons`
(`designsystem/DenzIcons.kt`), so replacing a drawable file replaces the icon everywhere.

## Open item

Showing the notice inside the app is deferred to the About/licences screen of the `local-user-settings` change. It is not
done yet.
