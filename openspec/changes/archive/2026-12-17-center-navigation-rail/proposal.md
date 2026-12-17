# Proposal

## Why

On tablets and other wide windows the navigation rail shows Home, Plan and Profile packed at the top of the left edge. On a large tablet such as the Galaxy Tab S9 Ultra this leaves most of the rail empty, the destinations sit far from where the thumb rests, and the owner found it looks unbalanced. The owner's checkpoint asked for the destinations to be centred vertically.

## What Changes

- The navigation rail groups its destinations and centres the group vertically within the rail's height, in portrait, landscape and split screen.
- At 200% system font scale, all rail destinations are fully visible and selectable when the tablet window is at least 262 dp high.
- Destination order, icons, labels, selection, behaviour and the rail/bar breakpoint do not change.
- The bottom navigation bar on phones is unchanged.
- Out of scope: changes to the bottom navigation bar, the 600 dp breakpoint, destination order or icons; a rail header, floating action button, other rail content or alignment setting; and guaranteeing full visibility below 262 dp at 200% system font scale.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `app-navigation`: the "Navigation adapts to window width" requirement gains vertical rail centring and a bounded 200%-font-scale visibility guarantee.

## Impact

- The navigation scaffold in the Android app (`:app`, navigation package) and its Compose tests; the Roborazzi tablet goldens that show the rail change.
- No impact on offline behaviour, sync or security. The change affects navigation layout rendering, so the design records the performance risk and how it will be assessed. No new dependency, permission, data, network, backend or Azure resource is introduced.
