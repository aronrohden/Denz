# Proposal

## Why

On tablets and other wide windows the navigation rail shows Home, Plan and Profile packed at the top of the left edge. On a large tablet such as the Galaxy Tab S9 Ultra this leaves most of the rail empty, the destinations sit far from where the thumb rests, and the owner found it looks unbalanced. The owner's checkpoint asked for the destinations to be centred vertically.

## What Changes

- The navigation rail groups its destinations and centres the group vertically within the rail's height, in portrait, landscape and split screen.
- Destination order, icons, labels, selection, behaviour and the rail/bar breakpoint do not change.
- The bottom navigation bar on phones is unchanged.

### Non-goals

- Any change to the bottom navigation bar, the 600 dp breakpoint, destination order or icons.
- A rail header, floating action button or other rail content.
- Alignment options or a user setting for rail position.

### Offline, sync, performance and security

No impact on offline behaviour, sync or security. Performance impact is none: a static layout parameter on an existing component, with no new work on the main thread.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `app-navigation`: the "Navigation adapts to window width" requirement gains the rule that the rail's destinations are centred vertically.

## Impact

- The navigation scaffold in the Android app (`:app`, navigation package) and its Compose tests; the Roborazzi tablet goldens that show the rail change.
- No new dependency, permission, data, network, backend or Azure resource.
