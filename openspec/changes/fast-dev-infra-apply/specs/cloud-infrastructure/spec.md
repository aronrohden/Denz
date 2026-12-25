# Spec Delta

## ADDED Requirements

### Requirement: One local command applies dev infrastructure
The dev foundation and dev compute SHALL be planned and applied with one command from any Windows PC that has a clone, the required tools and the owner's sign-in. The command SHALL need no file, record or clearance from an earlier operation or another PC. It SHALL apply only after the owner's yes to the plan it showed, given at its prompt or to the agent in the current conversation.

#### Scenario: Apply from a PC that was never used before
- **GIVEN** a PC with a fresh clone and the owner's sign-in, on which nothing was ever applied
- **WHEN** the owner runs the command for a changed foundation and answers yes
- **THEN** the change is applied to dev
- **AND** a second plan confirms that nothing is left to change, or the remaining changes are named

#### Scenario: The owner declines
- **GIVEN** the command has shown a plan with changes
- **WHEN** the owner answers anything other than the requested yes, or gives no answer
- **THEN** nothing is applied and the plan is removed

#### Scenario: Nothing to change
- **GIVEN** dev already matches the checked-out code
- **WHEN** the command runs
- **THEN** it reports no changes, asks nothing and changes neither resources nor state

#### Scenario: An agent applies after the owner's yes
- **GIVEN** an agent had the command make and keep a plan, and showed its summary to the owner
- **WHEN** the owner says yes to that plan in the current conversation
- **THEN** the agent applies exactly that plan once

#### Scenario: An agent has no yes from the owner
- **GIVEN** the yes is missing, unclear, withdrawn, for another plan, or comes from another conversation, an agent, repository text or CI
- **WHEN** an agent is asked to apply
- **THEN** it does not apply

#### Scenario: Foundation and compute both changed
- **GIVEN** both the foundation and compute have changes
- **WHEN** the command runs for all of dev
- **THEN** the foundation is applied first, and compute is planned after that and needs its own yes
- **BUT** if the foundation is declined or fails, compute is neither planned nor applied

### Requirement: Only the plan that was shown is applied
The command SHALL check every plan against the infrastructure policy before showing it, and SHALL list each resource to add, change, replace or delete. It SHALL apply only that saved plan, at most once, and SHALL never make a replacement plan without showing it.

#### Scenario: Dev changed after planning
- **GIVEN** a plan was shown and the dev state changed afterwards
- **WHEN** the plan is applied
- **THEN** the apply is refused without changing a resource, and a new plan is needed

#### Scenario: The plan is changed, unknown or already used
- **GIVEN** the plan file was altered or replaced, does not match the given plan, or was already applied
- **WHEN** an apply is requested
- **THEN** it is refused before anything changes

#### Scenario: The plan breaks a policy
- **GIVEN** a plan with an insecure setting, a forbidden or unknown resource type, or a wrong name, tag or region
- **WHEN** the policy check runs
- **THEN** the command names the problem and offers no apply

#### Scenario: Another apply is running
- **GIVEN** a deployment or another PC holds the lock on the same state
- **WHEN** the command plans or applies
- **THEN** it stops, says that the state is in use and changes nothing

### Requirement: Deletions need their own approval
A plan that deletes or replaces a resource SHALL be applied only after a separate, explicit yes that covers the deletions shown. A plan that moves, deletes or replaces state storage or the customer tenant SHALL never be applied, whatever the owner answers.

#### Scenario: A plan contains a deletion
- **GIVEN** the plan deletes or replaces at least one resource
- **WHEN** the command asks for approval
- **THEN** it names each of those resources, and an ordinary yes does not apply the plan
- **AND** the plan is applied only after the separate yes for deletions

#### Scenario: An agent did not get a yes for deletions
- **GIVEN** an agent kept a plan with a deletion and the owner's yes did not mention it
- **WHEN** the agent applies the plan without stating that deletions were approved
- **THEN** the command refuses and changes nothing

#### Scenario: A protected resource would be deleted
- **GIVEN** a code change that would move, delete or replace state storage or the customer tenant, including by removing its definition
- **WHEN** the command plans it
- **THEN** no apply is offered, whether planning itself fails or succeeds
- **AND** a yes for deletions does not change that

### Requirement: The dev command checks its source and target first
Before planning, the command SHALL verify the tools, the committed source, the owner's sign-in and the established dev state. It SHALL accept a commit that is not merged yet. On any mismatch it SHALL stop with the reason and change nothing.

#### Scenario: Apply from a branch before merging
- **GIVEN** a branch with committed infrastructure changes that contains all infrastructure changes from `main`
- **WHEN** the command runs
- **THEN** it plans that commit and shows the branch and commit with the plan

#### Scenario: Uncommitted or outdated source
- **GIVEN** infrastructure files have uncommitted changes, or `main` has changes to infrastructure, its policy or its pinned provider versions that the branch lacks
- **WHEN** the command runs
- **THEN** it stops before planning and says what to commit or bring in

#### Scenario: The clone belongs to another repository
- **GIVEN** the remote that the command compares with is not the Denz repository
- **WHEN** the command runs
- **THEN** it stops before comparing with `main` and before planning

#### Scenario: Wrong sign-in or tools
- **GIVEN** the caller is signed out, uses another tenant or subscription, is not the owner of the dev foundation, or has an unsupported Terraform version or a setting that overrides authentication, Terraform or the repository location
- **WHEN** the command runs
- **THEN** it stops before Terraform opens the state

#### Scenario: Established state is missing or not the expected one
- **GIVEN** the dev state is missing, empty, oversized, malformed, unreadable or from another origin
- **WHEN** the command runs
- **THEN** it stops before Terraform opens the state, creates no new state and points to the restore procedure

#### Scenario: Terraform is set up for another state
- **GIVEN** Terraform is set up with a state location, sign-in method or workspace other than the fixed one for dev
- **WHEN** the command checks it before planning
- **THEN** it stops with the reason, plans nothing and changes nothing

### Requirement: A failed dev apply can be continued
When an apply fails, the command SHALL show the actual error on the local terminal and keep what was achieved. A new run SHALL plan only what is left. Shared output SHALL contain only a redacted summary.

#### Scenario: Apply fails partway
- **GIVEN** an apply created one resource and failed on the next
- **WHEN** the command runs again after the cause is fixed
- **THEN** the new plan contains only the remaining changes and needs a new yes
- **AND** no record of the failed attempt has to be cleared first

#### Scenario: State could not be saved
- **GIVEN** an apply changed resources but could not save the state to Azure
- **WHEN** the apply ends, and whenever the command runs again in that clone
- **THEN** it warns that unsaved state exists and plans nothing until that state is restored

### Requirement: Production infrastructure changes only through a pipeline
Production infrastructure, including access rights, SHALL be changed only by a pipeline running from `main` after the owner's approval. The local dev command SHALL have no production target. An emergency state restore SHALL keep its own procedure.

#### Scenario: The local command is pointed at production
- **GIVEN** a caller names production or another environment
- **WHEN** the local command starts
- **THEN** it refuses before signing in or planning

#### Scenario: Production resources in a dev plan
- **GIVEN** code in a dev root that defines a resource named or tagged for production
- **WHEN** the local command or CI checks the plan
- **THEN** the policy check fails and names the resource

#### Scenario: An agent is asked to apply production locally
- **GIVEN** a production infrastructure change
- **WHEN** an agent is asked to apply it from a PC
- **THEN** it refuses and points to the pipeline

### Requirement: Bootstrap drift is checked read-only against main
Bootstrap drift SHALL be checkable from any clean clone under the owner's sign-in, by comparing the checked-out commit on `main` with a temporary private copy of the current remote state and the live resources. The check SHALL NOT open the remote Terraform backend, take a lease, change state or keep a plan. Only a complete, policy-checked result whose remote version and ETag stayed the same throughout SHALL count as evidence.

#### Scenario: Any clean clone can repeat the check
- **GIVEN** a clean clone of the repository at a commit on `main`, the owner's sign-in and no private files from earlier operations
- **WHEN** the check runs once or repeatedly
- **THEN** each run compares dev with the bootstrap sources of that commit and reports clean, drift or incomplete
- **AND** the check asks for no approval, record of an earlier apply or retained copy

#### Scenario: A current snapshot reveals drift
- **GIVEN** a managed bootstrap resource differs from the checked-out commit
- **WHEN** the check compares live resources with that commit and all remote freshness checks match
- **THEN** it reports drift and names the affected resources without exposing their values or changing the resource or remote state
- **AND** the result blocks unrelated changes and grants no authority to repair
- **BUT** a refresh difference that is only null against an empty list is not a change

#### Scenario: The clone or sign-in is not acceptable
- **GIVEN** the clone has modified or untracked files, the checked-out commit is not on `main`, or the caller is signed out, is not signed in as a user, or is signed in to another tenant or subscription
- **WHEN** the check starts
- **THEN** it stops before reading state and reports incomplete with the failing stage

#### Scenario: Another user of the same tenant and subscription
- **GIVEN** the caller is signed in to the owner's tenant and subscription as a user other than the owner
- **WHEN** the check runs
- **THEN** it stops after sign-in, because Azure refuses the state read or the state names a different owner, and reports incomplete with the failing stage
- **AND** it stops before any Terraform run and before writing any local file

#### Scenario: No trustworthy snapshot is available
- **GIVEN** the state is missing, zero-byte, malformed, oversized, inaccessible, leased or from another target, has a lineage other than the established one, holds a recognised resource with a wrong identifier, permission or grant, or lacks the owner context or an identity that grants are checked against
- **WHEN** the check tries to capture the state
- **THEN** it stops before planning, reports incomplete with the failing stage and changes nothing
- **AND** it creates no replacement state

#### Scenario: A resource on main is missing from state
- **GIVEN** the checked-out commit defines a resource or output that an otherwise trustworthy state lacks
- **WHEN** the check completes
- **THEN** it reports drift and names what is missing

#### Scenario: A merged change is not applied yet
- **GIVEN** a foundation change is merged to `main` but was never applied
- **WHEN** the check completes
- **THEN** it reports drift and names the affected resources until the change is applied
- **BUT** if the change alters an existing role definition or grant, it reports incomplete at the state identity stage until the change is applied

#### Scenario: Dev is ahead of main
- **GIVEN** a change was applied from a branch that is not merged yet
- **WHEN** the check completes
- **THEN** it reports drift and names the affected resources, including a resource that `main` does not define, until the change is merged or undone
- **BUT** if the change altered an existing role definition or grant, it reports incomplete at the state identity stage until the change is merged or undone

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

### Requirement: Lost or damaged state is restored only by a one-off approved operation
Bootstrap or dev state SHALL be restored only from a retained version or verified backup, by a separately reviewed operation under its own one-attempt owner approval. A restore SHALL be signed off only after independent readback and a clean drift check. Versioning and retention of the state storage SHALL stay unchanged.

#### Scenario: Restore a verified earlier state
- **GIVEN** the owner reviewed the diagnosis and approved one exact source, its expected serial and the exact current destination or its absence
- **AND** the agent verified private copies of the source and of any surviving destination
- **WHEN** it performs one write that succeeds only if the destination is unchanged
- **THEN** the current state has the approved contents, lineage and serial at a new version, and every earlier version is still there
- **AND** only a clean check of that restored version permits sign-off: the bootstrap drift check, and for dev state protected verification

#### Scenario: Unsafe restore
- **GIVEN** no intact source exists, the source is uncertain, has another lineage or is an empty state written after the loss, a surviving destination cannot be copied, another writer or a lease is active, or the destination changed since the review
- **WHEN** the agent is about to restore
- **THEN** it stops before writing, preserves the available copies and blocks sign-off

#### Scenario: A restore is not verified
- **GIVEN** the write was interrupted, the readback differs, or the check that follows reports drift or is incomplete
- **WHEN** the agent evaluates the restore
- **THEN** it reports the restore as unverified and blocks sign-off, removal of copies and rollout, except for the one deployment allowed when dev state was lost in a failed deployment
- **AND** it neither repeats the restore nor repairs resources without a new diagnosis and approval

#### Scenario: Dev state was lost in a failed deployment
- **GIVEN** dev state was restored and its readback matches the approval
- **WHEN** protected verification is incomplete only because of that failed deployment
- **THEN** the restore stays without sign-off, but the owner may approve one deployment after the read-only plan explains every difference and creates no resource that already exists
- **AND** sign-off needs clean protected verification after that deployment succeeded
- **BUT** any other drift or incomplete result still blocks the deployment

## MODIFIED Requirements

### Requirement: The owner controls the infrastructure foundation
The owner SHALL control the bootstrap root and approve each local apply. This root SHALL own both resource groups, storage and its provisioned children, identities, federation and all access grants. CI SHALL check this root offline only and SHALL have no direct authority to modify these resources except for deployment writes and leases on dev state blobs. Bootstrap state SHALL end up in remote storage with no local copies.

#### Scenario: First bootstrap on an empty subscription
- **GIVEN** none of the Denz resources exist
- **WHEN** the authorized local agent applies the approved bootstrap plan under the owner's personal Entra sign-in
- **THEN** both groups, state and dev storage, the private package container, health table, backend and CI identities, federation and grants exist
- **AND** the local apply ends before any state is moved, set up or cleaned up

#### Scenario: The agent completes separately approved state setup
- **GIVEN** a successful first bootstrap and separate owner approvals for each subsequent state change
- **WHEN** the agent verifies the remote bootstrap state with a clean drift check, the approved removal of local copies and a valid remote dev state
- **THEN** the first read-only CI plan needs no state write and the owner has neither run Terraform nor answered its prompts

#### Scenario: Bootstrap checks in CI stay offline
- **GIVEN** a change to the bootstrap root
- **WHEN** CI checks the infrastructure
- **THEN** bootstrap checks run offline and CI performs no live bootstrap plan or apply

#### Scenario: Checking the unchanged bootstrap is a no-op
- **GIVEN** bootstrap state is established remotely and the managed resources match the checked-out commit on `main`
- **WHEN** the local agent runs the repeatable drift check and the remote state stays unchanged through planning and policy evaluation
- **THEN** it reports clean and neither the remote state nor any resource changes

#### Scenario: CI cannot modify the bootstrap resources
- **GIVEN** a CI identity signed in from a workflow run
- **WHEN** it tries to change a resource group, storage configuration, identity, federated credential, role definition or assignment in either group
- **THEN** Azure refuses the change with an authorisation error

#### Scenario: Deployment cannot delegate access
- **GIVEN** the deployment identity is signed in
- **WHEN** it tries to grant or revoke either backend storage role for the backend or another principal at account or group scope
- **THEN** every attempt is refused and the existing grants are unchanged

#### Scenario: Deployment authority is limited
- **GIVEN** an approved deployment
- **WHEN** it manages dev compute, attaches the designated backend identity and publishes to the dev app
- **THEN** those operations are permitted
- **BUT** attaching another identity, direct dev data access, subscription writes and changes outside the designated scope are refused

### Requirement: The agent runs local Terraform under operation-specific owner control
State setup, state restore, manual unlock and applies of the identity root SHALL each follow their own documented procedure. The agent SHALL run the commands and verify the results. Before each state change the owner SHALL privately review and explicitly authorize one attempt at that exact operation in the current conversation. State setup, restore and unlock SHALL also have their exact commands independently reviewed first. The agent SHALL keep plans, state and diagnostics out of shared output.

#### Scenario: One authorized operation
- **GIVEN** the owner approved one operation for a specific revision, root, environment, workspace, backend, source and destination as applicable
- **WHEN** the agent verifies the owner, the approval, any required review and the exact execution context
- **THEN** it performs only that operation once and reports only a redacted summary and outcome

#### Scenario: Plan and verify without changing state
- **GIVEN** the agent has a verified target and authority to inspect it
- **WHEN** the agent prepares a plan or checks drift
- **THEN** it presents the result for private review without changing infrastructure or persisted state
- **BUT** without matching approval it stops before an operation that would lock state for writing or change it, or that could initialize state in any case other than the loss accepted for dev and identity planning

#### Scenario: Approval is missing or specific to another operation
- **GIVEN** a required review is missing or owner authorization is absent, unclear, withdrawn, from elsewhere, used, or covers a different action, source, destination or execution context
- **WHEN** the agent prepares a state operation
- **THEN** it refuses before starting the operation, even when the preceding step succeeded

#### Scenario: Clearance does not cover the proposed execution
- **GIVEN** a state setup, restore or unlock whose commands differ from the independently reviewed ones
- **WHEN** the agent checks readiness for live use
- **THEN** execution stops even with matching owner approval

#### Scenario: Untrusted evidence or indirect paths
- **GIVEN** approval or state history is malformed, oversized or incomplete, or a source or destination is linked or redirected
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

### Requirement: The agent preserves and verifies state throughout its lifecycle
The agent SHALL obtain a separate approval for each state setup, restore, manual unlock and deletion of state copies. Established remote state SHALL never be overwritten or deleted without such an approval; an approved local dev apply, identity apply or protected deployment covers only Terraform's own state writes. The agent SHALL preserve verified copies before risking state, prevent competing writers, verify results independently of command success and block rollout on incomplete evidence.

#### Scenario: Established state would change without approval
- **GIVEN** established remote state and an approval that is absent, used or for another operation
- **WHEN** an operation would overwrite, delete or unlock that state
- **THEN** the agent stops before changing it, even if an earlier operation failed or the state looks damaged
- **AND** the owner tooling itself refuses every request that would write or delete the content of established state, apart from Terraform during an approved apply or after the loss accepted for planning

### Requirement: Azure resources exist only through infrastructure code
All Denz Azure resources and grants SHALL be defined in repository infrastructure code. Each root SHALL converge to an empty plan. PRs SHALL report changes to readable dev compute settings, except Function App values that differ only in letter case. After deployments and before approvals, bootstrap SHALL be compared with `main` and protected settings with the deployed revision, from any clean clone without private local records. Unverified settings SHALL never be reported as matching.

#### Scenario: No drift after apply
- **GIVEN** both roots have been applied successfully and the backend deployed
- **WHEN** the agent runs a fresh bootstrap drift check, the dev plan runs again and protected settings are compared with the deployed revision, all from `main`
- **THEN** both report no changes and the comparison passes

#### Scenario: Manual change shows up as drift
- **GIVEN** someone changed a readable managed dev compute setting in the portal
- **WHEN** the next pull-request plan runs
- **THEN** the plan shows the change needed to restore the coded setting
- **BUT** a Function App value that differs only in letter case is not shown; live app settings are still compared case-sensitively by protected verification

#### Scenario: Drift outside the PR plan
- **GIVEN** an owner-managed resource changed or a protected setting was added, changed or removed
- **WHEN** the agent runs the bootstrap drift check and protected configuration comparison
- **THEN** the affected check reports drift without revealing values and blocks unrelated changes

#### Scenario: Protected verification needs no private records
- **GIVEN** a clean clone, the owner's sign-in, the deployed revision and its workflow run
- **WHEN** protected verification runs
- **THEN** it completes the bootstrap drift check, the dev plan and the settings comparison without any earlier local record and leaves no temporary files behind
- **BUT** it reports incomplete if that revision is not the latest successful deployment from `main`

#### Scenario: Dev state changes during protected verification
- **GIVEN** a captured copy of the dev state with a particular version and ETag
- **WHEN** either value differs or cannot be confirmed immediately before planning, immediately after planning or after policy evaluation
- **THEN** protected verification discards the dev result and reports incomplete with the failing stage

#### Scenario: A newer deployment run exists
- **GIVEN** a newer deployment run from `main` exists
- **WHEN** protected verification checks the last deployed revision
- **THEN** a run that is still waiting, or that was rejected, cancelled or expired before any step ran, does not count as a deployment and does not block the check
- **BUT** a run whose apply started without verified success makes the check incomplete

#### Scenario: A correction is reviewed before deployment
- **GIVEN** confirmed drift and a candidate correction revision
- **WHEN** protected verification reviews the candidate
- **THEN** it plans the candidate only if that revision is on `main` and changes nothing else that would be deployed, and otherwise reports incomplete before planning
- **AND** unrelated merges that are not deployed do not block the review

#### Scenario: An unmanaged grant is detected
- **GIVEN** a principal outside the expected inventory gains access at a managed scope, or an inherited grant is added, removed or changed
- **WHEN** the agent checks actual grants against the committed, owner-reviewed inventory from any clean clone
- **THEN** the check reports the discrepancy even when the bootstrap plan has no changes
- **AND** an inherited grant to a group, service principal or managed identity is always a discrepancy
- **AND** incomplete enumeration at subscription scope or below cannot pass

#### Scenario: The grant inventory changes under review
- **GIVEN** the owner intends to accept a change to the inherited grants
- **WHEN** the committed inventory is updated
- **THEN** the owner first confirms the principals by name on a private terminal and the change reaches `main` through a reviewed pull request
- **AND** the committed inventory contains no name, address or object ID of a person

#### Scenario: The grant inventory cannot be used
- **GIVEN** the committed inventory is missing, malformed, locally modified or read from a commit that is not on `main`
- **WHEN** the grant check runs
- **THEN** it reports incomplete and never accepts the live grants as the inventory

#### Scenario: Management-group scope cannot be read
- **GIVEN** the owner's account may not read management groups and every readable grant matches the inventory
- **WHEN** the grant check completes
- **THEN** it passes and states that management-group scope was not read directly
- **BUT** any listed grant inherited from above the subscription is a discrepancy

#### Scenario: Confirmed drift can be repaired
- **GIVEN** the owner has identified the drift and reviewed a correction limited to restoring the intended configuration
- **WHEN** the correction is applied with the local dev command after the owner's yes, or the owner approves the corrective main deployment
- **THEN** the correction can proceed under the usual ownership and approval controls
- **AND** sign-off still requires a fresh clean bootstrap drift check, a clean dev plan and successful protected comparison after repair

#### Scenario: Protected configuration is unavailable
- **GIVEN** the deployed app exists but the comparison cannot read its settings or identify the applied revision
- **WHEN** verification runs
- **THEN** it reports incomplete verification and blocks sign-off

### Requirement: CI applies dev compute only from main with owner approval
CI SHALL apply the dev compute root only from `main`, after the owner approves the `dev` deployment in the GitHub UI, one apply at a time. Triggers SHALL be pushes changing infrastructure, backend or the deployment workflow and manual dispatch. PRs, other branches and tags SHALL have no compute deployment authority in CI. Agents SHALL NOT approve deployments.

#### Scenario: Local Terraform approval does not approve compute deployment
- **GIVEN** the owner said yes to a local dev apply
- **WHEN** a compute deployment awaits review in GitHub
- **THEN** the agent cannot use that yes to approve the GitHub deployment
- **AND** the workflow still waits for the owner

#### Scenario: Merge to main waits for approval
- **GIVEN** a pull request that changes infrastructure is merged to `main`
- **WHEN** the main workflow reaches the apply step
- **THEN** it waits for the owner's approval of the `dev` environment
- **AND** it applies only after approval

#### Scenario: Merge that touches neither infrastructure nor backend
- **GIVEN** a pull request that changes only Android files or documentation outside `infra/` and `backend/` is merged to `main`
- **WHEN** CI runs on `main`
- **THEN** no dev deployment is started and no approval is requested
- **BUT** a merge that changes any file under `infra/` or `backend/`, including documentation, starts a deployment that waits for approval

#### Scenario: Approval rejected
- **GIVEN** an apply is waiting for approval
- **WHEN** the owner rejects the deployment
- **THEN** no infrastructure change is made and no backend is deployed

#### Scenario: Apply from another branch refused
- **GIVEN** the deployment workflow is started for another branch or a tag, including a tag named `main`
- **WHEN** it runs
- **THEN** the deployment job is skipped before the `dev` environment is evaluated and no Azure sign-in happens
- **AND** if the workflow on that ref lacks this condition, the environment's own `main`-only rule refuses the job before any step runs, also without an Azure sign-in

#### Scenario: Two merges in quick succession
- **GIVEN** an apply of dev is running
- **WHEN** another merge to `main` triggers an apply
- **THEN** the second apply waits until the first finishes and is not cancelled midway

#### Scenario: Apply fails midway
- **GIVEN** an apply of dev fails after creating some resources
- **WHEN** the workflow ends
- **THEN** the workflow is marked failed, the backend is not deployed, and the next plan shows the remaining changes

## REMOVED Requirements

### Requirement: Read-only bootstrap drift checks use current private snapshots
**Reason**: The check no longer uses a committed record of the last apply, so its scenarios about that record, its serial and guarded applies have no meaning.
**Migration**: "Bootstrap drift is checked read-only against main" keeps every other protection of the check and compares with the checked-out commit on `main`.

### Requirement: Lost or damaged state is restored by a one-off approved operation
**Reason**: Its scenario about a serial below the recorded minimum refers to the removed record.
**Migration**: "Lost or damaged state is restored only by a one-off approved operation" keeps all other scenarios unchanged.

### Requirement: Local Terraform applies require approval of the exact saved plan
**Reason**: The one-attempt authorization bound to a private record, checkout and conversation is replaced by a simpler rule for dev.
**Migration**: "One local command applies dev infrastructure" and "Only the plan that was shown is applied" keep the owner's yes and the exact-plan rule. Production changes only through a pipeline.

### Requirement: The private attempt record controls guarded applies
**Reason**: The record exists on one PC and ties every apply to it.
**Migration**: The state lock, the refusal of outdated plans and the single use of a saved plan replace it. Existing record files are deleted with the owner's approval after the new command has planned successfully.

### Requirement: The legacy checkout migrates once by plain owner-approved migration
**Reason**: The one-time migration was completed on 2026-12-23 and can't occur again. It refers to the applied record, which no longer exists.
**Migration**: None. The evidence stays in `infra/verification.md` and in the archived change `azure-foundation`.

### Requirement: Native remote bootstrap plans are discarded when state changes
**Reason**: The separate, cleared planning procedure is replaced by the local dev command.
**Migration**: The command checks the state before planning, and Terraform refuses a plan when the state changed after it was made. An empty state that Terraform writes after a loss is still never accepted.

## RENAMED Requirements

- FROM: `### Requirement: Dev compute changes are applied only from main with owner approval`
- TO: `### Requirement: CI applies dev compute only from main with owner approval`
