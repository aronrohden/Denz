# Denz - Branding & Color System

Design framework: **Material Design 3** (Jetpack Compose `material3`, M3 Expressive components where stable).
Dynamic color (wallpaper-based, Android 12+) is **disabled** so the brand palette is always used.

## Brand palette (bright level: higher = lighter)

| Token | Hex | Name | Level | WCAG vs Maui Mist | vs Green Kelp |
|---|---|---|---|---|---|
| `mist` | `#EDF4F5` | Maui Mist | 10 | - | 10.57 |
| `organza` | `#B8CDC0` | Organza Green | 8 | 1.50 | 7.02 |
| `zucchini` | `#99A88B` | Zucchini Cream | 6 | 2.26 | 4.67 |
| `clay` | `#8C7F58` | Clay Creek | 4 | 3.56 | 2.97 |
| `fjord` | `#606342` | Fjord | 2 | 5.61 | 1.88 |
| `kelp` | `#353A26` | Green Kelp | 0 | 10.57 | - |

Contrast rules (WCAG 2.2): body text >= 4.5:1, large text >= 3:1, non-text UI (icons, borders, chart lines) >= 3:1.
Implications: Clay and Zucchini are never text colors on light surfaces; Clay is never text on Kelp. Derived tones (marked *) keep the hue but fix contrast.

## Approach

Seed Material Theme Builder with **Fjord `#606342`** (fidelity matching), then override roles with the exact brand hex values below. Generated tones remain for roles not listed. Always pair a role with its `on*` role.

## Light scheme

| Role | Value | Pair contrast |
|---|---|---|
| primary / onPrimary | Fjord `#606342` / Mist `#EDF4F5` | 5.61 |
| primaryContainer / onPrimaryContainer | Organza `#B8CDC0` / Kelp `#353A26` | 7.02 |
| secondary / onSecondary | *`#5A6B52` / `#FFFFFF` | 5.74 |
| secondaryContainer / onSecondaryContainer | Zucchini `#99A88B` / Kelp `#353A26` | 4.67 |
| tertiary / onTertiary | *`#6B5F3C` / Mist `#EDF4F5` | 5.67 |
| tertiaryContainer / onTertiaryContainer | *`#E9DFBF` / *`#2A2410` | 11.61 |
| background, surface | Mist `#EDF4F5` | - |
| surfaceContainerLowest..Highest | `#FFFFFF`, *`#E8EFEE`, *`#E3EAE8`, *`#DFE8E4`, *`#DBE6E0` | Kelp on Highest 9.19 |
| onSurface / onBackground | Kelp `#353A26` | 10.57 |
| onSurfaceVariant | *`#44483A` | 8.44 |
| outline | Clay `#8C7F58` | 3.56 (UI only) |
| outlineVariant | Organza `#B8CDC0` | decorative dividers only |
| inverseSurface / inverseOnSurface | Kelp / Mist | 10.57 |
| inversePrimary | Organza `#B8CDC0` | - |
| error / onError | M3 standard `#B3261E` / `#FFFFFF` | 6.54 |

## Dark scheme

| Role | Value | Pair contrast |
|---|---|---|
| background, surface | *`#1A1D12` | - |
| surfaceContainerLow / Container / High / Highest | *`#1F2217`, *`#23261A`, *`#2B2F20`, Kelp `#353A26` | Mist on High 12.33 |
| onSurface / onSurfaceVariant | Mist `#EDF4F5` / *`#C3C8B6` | 15.35 / 9.98 |
| primary / onPrimary | Organza `#B8CDC0` / Kelp `#353A26` | 7.02 |
| primaryContainer / onPrimaryContainer | Fjord `#606342` / Mist `#EDF4F5` | 5.61 |
| secondary / onSecondary | Zucchini `#99A88B` / Kelp `#353A26` | 4.67 |
| tertiary / onTertiary | *`#C9B98A` / Kelp `#353A26` | 6.05 |
| tertiaryContainer / onTertiaryContainer | *`#5A4F2C` / *`#ECE0BC` | 6.16 |
| outline / outlineVariant | *`#8A8C6A` / Fjord `#606342` | 4.92 |
| inverseSurface / inverseOnSurface | Mist / Kelp | 10.57 |
| error / onError | M3 standard `#F2B8B5` / `#601410` | - |

## Fitness semantics

| Meaning | Light | Dark | Rule |
|---|---|---|---|
| Progress ring/bar fill on track | primary on surfaceContainerHighest | primary on surfaceContainerHighest | 3:1 met |
| Personal record (PR) accent | *gold `#8A6A1F` | *gold `#D9B45A` | always with icon/badge (never color alone) |
| Goal achieved | secondary + check icon | secondary + check icon | - |
| Missed / over limit | error | error | - |

Chart series order - light: Kelp, Fjord, Clay, *`#5A6B52`, *gold `#8A6A1F`. Dark: Mist, Organza, Zucchini, *`#C9B98A`, *gold `#D9B45A`.
Organza/Zucchini on light backgrounds only as area fills with a darker stroke. Differentiate adjacent series with dash/marker shape as well as color.

## Typography & shape

- Display/headline: Fraunces (soft serif, natural feel). Body/label: Inter. Numbers: Inter with tabular figures (`fontFeatureSettings = "tnum"`).
- Fonts loaded via Compose downloadable Google Fonts (`ui-text-google-fonts`) with bundled fallback so first launch offline still renders.
- Shapes (dp): extraSmall 6, small 10, medium 16, large 24, extraLarge 32; pill buttons/chips.

## Verification

Theme correctness is enforced by tests: unit test asserting contrast >= thresholds for every on*/container pair in both schemes, and Roborazzi screenshots of key components in light/dark, phone/tablet.
