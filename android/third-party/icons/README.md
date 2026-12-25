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

Icons added earlier (navigation, `ic_settings`, `ic_navigate_up`, the status and launcher glyphs) come from the same
set. Screens never reference a drawable directly: every meaning is mapped to its file once, in `DenzIcons`
(`designsystem/DenzIcons.kt`), so replacing a drawable file replaces the icon everywhere.

## Open item

Showing the notice inside the app is deferred to the About/licences screen of the `local-user-settings` change. It is not
done yet.
