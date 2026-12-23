# Spec Delta

## ADDED Requirements

### Requirement: Native remote bootstrap plans are discarded when state changes
Changes to established bootstrap state SHALL be planned only by an independently cleared native procedure with exclusive access, from a revision on `main`. The plan SHALL be discarded unless the state's version and ETag are the same before and after planning and policy review. Planning SHALL take no lease, need no owner approval and authorize no apply. If state is lost during planning, Terraform may write an empty one; this accepted risk SHALL lead to a restore, never to a usable plan.

#### Scenario: A plan with changes is ready for review
- **GIVEN** the procedure is cleared, access is exclusive and the established state is verified
- **WHEN** the agent plans a revision on `main` that changes the bootstrap, and the plan passes policy
- **THEN** the exact private plan is recorded as natively made from that state version and ETag, ready for the owner's review
- **AND** the state is unchanged, no lease was taken and no owner approval was asked for

#### Scenario: Nothing to change
- **GIVEN** the live bootstrap matches the planned revision and state
- **WHEN** the agent runs the native procedure
- **THEN** it reports no changes, leaves the state unchanged and leaves no plan that could be applied

#### Scenario: State is unusable before planning
- **GIVEN** the established state is missing, zero-byte, malformed, inaccessible or leased, holds an unrecognised resource or output, or does not identify the established foundation
- **WHEN** the agent starts native planning
- **THEN** it stops before Terraform opens the state and creates no replacement state or plan

#### Scenario: State is lost or changed during planning
- **GIVEN** the first check passed
- **WHEN** the state disappears, becomes zero-byte or gets another version or ETag before planning and policy review are complete, whether or not Terraform itself reports success
- **THEN** the procedure reports that the state changed, removes the plan and records nothing that could be applied
- **AND** an empty state written by Terraform is never accepted as established state: the agent stops, diagnoses the loss and needs a separately approved restore

#### Scenario: Planning preconditions are not met
- **GIVEN** clearance is missing or covers another procedure or tooling revision, exclusive access is not confirmed, the revision is not on `main`, or the checkout has modified files, extra configuration, another backend or another workspace
- **WHEN** the agent starts native planning
- **THEN** it stops before Terraform opens the state

#### Scenario: Planning or policy fails
- **GIVEN** the state stayed unchanged
- **WHEN** initialization, planning or policy evaluation fails or policy refuses the plan
- **THEN** the procedure names the failing stage without raw errors or state content and leaves no plan that could be applied

#### Scenario: Planning again after an unfinished apply
- **GIVEN** a guarded remote apply failed or has an uncertain outcome, so recognised resources or outputs may be missing from state
- **WHEN** the agent plans again with a completed diagnosis of exactly that attempt
- **THEN** the missing resources appear in the new plan instead of blocking it
- **BUT** without that diagnosis, or for an attempt on another state, it stops before Terraform opens the state

#### Scenario: A native plan is not an approval
- **GIVEN** a natively made plan that passed policy
- **WHEN** an apply is requested without the owner's approval of that exact plan and state version
- **THEN** the apply is refused before anything changes

#### Scenario: Apply leaves state incomplete
- **GIVEN** an approved apply of a native plan reported success
- **WHEN** the state read back lacks any recognised resource or output
- **THEN** the outcome is uncertain and further applies stay blocked until it is diagnosed

## MODIFIED Requirements

### Requirement: Read-only bootstrap drift checks use current private snapshots
Bootstrap drift SHALL be checkable from any clean clone under the owner's sign-in, using only the committed applied record and a temporary private copy of the current remote state. The check SHALL NOT open the remote Terraform backend, take a lease, change state or keep a plan. Only a complete, policy-checked result whose remote version and ETag stayed the same throughout SHALL count as evidence.

#### Scenario: Any clean clone can repeat the check
- **GIVEN** a clean clone of the repository, the owner's sign-in and no private files from earlier operations
- **WHEN** the check runs once or repeatedly
- **THEN** each run takes the applied revision, state lineage and minimum serial from the committed applied record and reports clean, drift or incomplete
- **AND** the recorded revision is a commit on `main` whose bootstrap sources are identical to those applied
- **AND** the check asks for no approval, clearance, exclusivity statement, migration receipt or retained copy

#### Scenario: A current snapshot reveals drift
- **GIVEN** a managed bootstrap resource has changed since the applied revision
- **WHEN** the check compares live resources with that revision and all remote freshness checks match
- **THEN** it reports drift and names the affected resources without exposing their values or changing the resource or remote state
- **AND** the result blocks unrelated changes and grants no authority to repair
- **BUT** a refresh difference that is only null against an empty list is not a change

#### Scenario: The applied record cannot be used
- **GIVEN** the applied record is missing, malformed or locally modified, its revision is absent from the clone or was never merged to `main`, or the checked-out commit itself is not on `main`
- **WHEN** the check starts
- **THEN** it stops before reading state, reports incomplete with the failing stage and does not try another revision

#### Scenario: The clone or sign-in is not acceptable
- **GIVEN** the clone has modified or untracked files, or the caller is signed out, is not signed in as a user, or is signed in to another tenant or subscription
- **WHEN** the check starts
- **THEN** it stops before reading state and reports incomplete with the failing stage

#### Scenario: Another user of the same tenant and subscription
- **GIVEN** the caller is signed in to the owner's tenant and subscription as a user other than the owner
- **WHEN** the check runs
- **THEN** it stops after sign-in, because Azure refuses the state read or the state names a different owner, and reports incomplete with the failing stage
- **AND** it stops before any Terraform run and before writing any local file

#### Scenario: No trustworthy snapshot is available
- **GIVEN** the state is missing, zero-byte, malformed, oversized, inaccessible, leased or from another target, has a lineage other than the recorded one or a serial below the recorded minimum, holds a resource, identifier, grant or output that the check does not recognise, or lacks the owner context or an identity that grants are checked against
- **WHEN** the check tries to capture the state
- **THEN** it stops before planning, reports incomplete with the failing stage and changes nothing
- **AND** it creates no replacement state

#### Scenario: An applied resource is missing from state
- **GIVEN** the recorded revision defines a recognised resource or output that an otherwise trustworthy state lacks
- **WHEN** the check completes
- **THEN** it reports drift and names what is missing

#### Scenario: A merged resource awaits its first apply
- **GIVEN** a resource or output is merged and recognised by the check, but neither the recorded revision nor the state contains it
- **WHEN** the check completes and nothing else differs
- **THEN** it reports clean

#### Scenario: An apply is not recorded yet
- **GIVEN** an approved apply created a resource and the applied record still names the earlier revision
- **WHEN** the check completes
- **THEN** it reports drift and names that resource until the record is updated on `main`

#### Scenario: State is newer than the applied record
- **GIVEN** the state has the recorded lineage and a serial above the recorded minimum
- **WHEN** the check completes
- **THEN** it reports the verdict together with a note that the applied record may be out of date

#### Scenario: A guarded apply is unresolved
- **GIVEN** a guarded bootstrap apply ended without a verified outcome
- **WHEN** the repeatable drift check reports clean
- **THEN** that verdict does not resolve the attempt, and sign-off and later applies stay blocked until the owner has reviewed its diagnosis

#### Scenario: Remote evidence goes stale or cannot be confirmed
- **GIVEN** a captured state copy of a particular remote version and ETag
- **WHEN** either value differs or cannot be verified immediately before planning, immediately after planning or after policy evaluation
- **THEN** the check skips planning or discards its result, reports incomplete with the failing stage and requires a fresh run
- **AND** neither clean nor drift can be claimed for removal of copies, correction or rollout

#### Scenario: Planning fails or policy refuses the result
- **GIVEN** initialization, refresh, planning or policy evaluation fails, policy refuses the result, or the result is incomplete
- **WHEN** the check ends
- **THEN** it reports incomplete, names the failing stage and blocks sign-off
- **AND** no raw error, state content, plan content or credential appears in the output

#### Scenario: Temporary files are removed
- **GIVEN** a check that ended clean, with drift or incomplete at any stage
- **WHEN** the command returns
- **THEN** its state copy, plan and exports no longer exist on the machine
- **BUT** if removal fails the check reports incomplete and tells the owner where the files are

#### Scenario: The applied record follows each apply
- **GIVEN** a later bootstrap apply succeeded
- **WHEN** the applied record is updated
- **THEN** the update reaches `main` only through a reviewed pull request that the owner confirmed, and holds only the applied revision, state lineage and minimum serial

### Requirement: The agent runs local Terraform under operation-specific owner control
The agent SHALL run all local Terraform commands, answer only expected prompts and verify results. Each procedure and its tooling, except the repeatable read-only checks, SHALL receive independent security clearance before live use. Before each state change the owner SHALL privately review and explicitly authorize one attempt at that exact operation in the current conversation. The agent SHALL keep plans, state, approval identifiers and diagnostics private.

#### Scenario: One authorized operation
- **GIVEN** the owner approved one operation for a specific revision, root, environment, workspace, backend, source and destination as applicable
- **WHEN** the agent verifies the owner, approval, clearance and exact execution context
- **THEN** it performs only that operation once and reports only a redacted summary and outcome

#### Scenario: Plan and verify without changing state
- **GIVEN** the agent has a verified target and authority to inspect it
- **WHEN** the agent prepares a plan or checks drift
- **THEN** it presents the result for private review without changing infrastructure or persisted state
- **BUT** without matching approval it stops before an operation that would lock state for writing or change it, or that could initialize state in any case other than the loss accepted for native planning

#### Scenario: Approval is missing or specific to another operation
- **GIVEN** clearance is missing or owner authorization is absent, unclear, withdrawn, from elsewhere, used, or covers a different action, source, destination or execution context
- **WHEN** the agent prepares a state operation
- **THEN** it refuses before starting the operation, even when the preceding step succeeded

#### Scenario: Clearance does not cover the proposed execution
- **GIVEN** a procedure that requires clearance, and independent clearance for a different procedure or tooling revision
- **WHEN** the agent checks readiness for live use
- **THEN** execution stops even with matching owner approval

#### Scenario: Untrusted evidence or indirect paths
- **GIVEN** approval, attempt records or state history are malformed, oversized or incomplete, or a source or destination is linked or redirected
- **WHEN** the agent validates the operation
- **THEN** it refuses without following the indirect path, changing state or disclosing the input

#### Scenario: Concurrent attempts or an unverifiable prior attempt
- **GIVEN** an attempt for the same approval or state target is in progress or its outcome is unknown
- **WHEN** another attempt starts
- **THEN** it stops before changing state and cannot reuse the approval after restart

#### Scenario: Unexpected prompt or uncertain outcome
- **GIVEN** an authorized operation encounters a malformed, oversized, unexpected or repeated prompt, a timeout, an interruption, a failure or incomplete evidence
- **WHEN** the agent stops the operation
- **THEN** it gives no further answer, preserves recovery material, reports the uncertainty safely and blocks later changes
- **AND** any further attempt requires diagnosis, fresh review of the actual state and proposed action, and new approval

### Requirement: First-time state setup is a separately approved plain operation
First-time setup SHALL target only a state that is absent, has no history and either never existed or belonged to an environment the owner confirms was deliberately removed. It SHALL need its own one-attempt owner approval that covers every write and lease it can cause.

#### Scenario: A new state is set up once
- **GIVEN** the target is confirmed absent without history and any local source state has a private backup
- **WHEN** the agent runs the one approved setup attempt
- **THEN** the remote state is valid, versioned and unlocked, and a moved state keeps its lineage and inventory with a serial no lower than the source
- **AND** after a clean drift check of moved bootstrap state, one approved deletion of an exact list removes its local copies

#### Scenario: Existing or missing established state
- **GIVEN** a target already exists, has prior history, cannot be inspected completely, or was previously established without the owner confirming that its environment was deliberately removed
- **WHEN** first-time setup is requested, or a plan is requested while the established state is missing
- **THEN** existing state is preserved and no replacement is created
- **AND** missing established state is never treated as new, even if no history is visible

### Requirement: The agent preserves and verifies state throughout its lifecycle
The agent SHALL obtain a separate approval for each state setup, restore, manual unlock and deletion of state copies. Established remote state SHALL never be overwritten or deleted without such an approval; an approved guarded apply or protected deployment covers only Terraform's own state writes. The agent SHALL preserve verified copies before risking state, prevent competing writers, verify results independently of command success and block rollout on incomplete evidence.

#### Scenario: Established state would change without approval
- **GIVEN** established remote state and an approval that is absent, used or for another operation
- **WHEN** an operation would overwrite, delete or unlock that state
- **THEN** the agent stops before changing it, even if an earlier operation failed or the state looks damaged
- **AND** the owner tooling itself refuses every request that would write or delete the content of established state, apart from Terraform during an approved apply or after the loss accepted for native planning

## REMOVED Requirements

### Requirement: Native remote bootstrap plan creation cannot initialize state
**Reason**: It blocked every bootstrap change, although the apply that follows and every dev deployment accept the same risk. The owner relaxed it on 2026-12-23.

**Migration**: Replaced by "Native remote bootstrap plans are discarded when state changes". The lease approval and the separate initialization clearance end. Private policy review and the owner's approval of the exact plan before apply stay.
