# Spec Delta

## ADDED Requirements

### Requirement: Performance is measured only at the release performance gate
Startup, frame-timing and latency targets, in every capability, SHALL be measured at the release performance gate, together with timing bounds and startup-profile coverage. They SHALL NOT be measured on pull requests or on a schedule. A target that is not yet measured SHALL NOT block a merge.

#### Scenario: New screen without startup-profile rules
- **GIVEN** a pull request adds a screen that the committed startup profile does not cover
- **WHEN** the required checks run
- **THEN** no check fails because of the missing profile rules
- **AND** no benchmark, profile generation or timing bound runs

#### Scenario: Nightly run
- **WHEN** the nightly Android checks run
- **THEN** the sync property tests run with their larger number of histories
- **AND** a failure of them raises or updates an alert on the repository
- **BUT** no benchmark or profile generation runs

#### Scenario: Gate checks started by hand
- **WHEN** someone starts the performance checks by hand
- **THEN** the timing bounds and the startup-profile coverage are checked, and the run fails and names each one that is not met
- **AND** the startup profile is regenerated and the benchmarks run, with the results in the run's summary

#### Scenario: Timing bound added outside the gate
- **GIVEN** a change adds a unit test that measures elapsed time but is not marked as a timing test
- **WHEN** the required checks run
- **THEN** they fail and name the test

#### Scenario: Committed profile keeps shipping
- **GIVEN** the startup profile was not regenerated since the last gate
- **WHEN** a release build is made
- **THEN** it contains the committed startup profile

### Requirement: Cheap performance guards stay on every pull request
Checks that prevent whole classes of slowness without measuring time SHALL stay required on every pull request that runs the Android checks: no disk or network work on the main thread, stable UI state and shared components, and a release build with code optimisation and resource shrinking.

#### Scenario: Unstable UI state
- **GIVEN** a pull request makes a screen's UI state unstable for the UI framework
- **WHEN** the required checks run
- **THEN** they fail and name the class

#### Scenario: Release build broken by optimisation
- **GIVEN** a pull request with code that the optimised release build cannot process
- **WHEN** the required checks run
- **THEN** they fail

## MODIFIED Requirements

### Requirement: Startup time target
Cold start to the first Home frame SHALL take at most 500 ms at the median on the reference device (Galaxy S25 Ultra) (assumed target), measured at the release performance gate on a release-optimised build with startup profiles applied. A run on the CI emulator has no absolute target: it reports the trend against the stored baseline.

#### Scenario: Startup benchmark
- **GIVEN** a release-optimised build with startup profiles
- **WHEN** the cold-start benchmark runs with at least 10 iterations
- **THEN** on the reference device the median time to the first Home frame is within the target

#### Scenario: Startup target missed
- **GIVEN** a reference-device result with a median cold start above 500 ms
- **WHEN** the result is compared with the targets
- **THEN** the comparison fails and names the measure, the result and the target

#### Scenario: Startup regression
- **GIVEN** a CI emulator run whose startup result is more than 10% slower than the stored baseline
- **WHEN** the run finishes
- **THEN** its summary names the measure with the result and the baseline

### Requirement: Smooth frames during navigation and scrolling
While the user switches destinations, opens and closes Settings, uses back and scrolls placeholder content, at least 95% of frames SHALL finish within the display's frame deadline, and the 99th-percentile frame SHALL take at most 50 ms (assumed targets). This is measured at the release performance gate on a release-optimised build on the reference device. A run on the CI emulator has no absolute frame targets: it reports the trend against the stored baseline.

#### Scenario: Frame timing benchmark
- **GIVEN** a release-optimised build
- **WHEN** the frame-timing benchmark runs the navigation and scrolling journey with at least 5 iterations on the reference device
- **THEN** at least 95% of frames finish within the frame deadline
- **AND** the 99th-percentile frame duration is at most 50 ms

#### Scenario: Frame timing regression
- **GIVEN** a CI emulator run whose 99th-percentile frame duration is worse than the stored baseline by more than 10%
- **WHEN** the run finishes
- **THEN** its summary names the measure with the result and the baseline
