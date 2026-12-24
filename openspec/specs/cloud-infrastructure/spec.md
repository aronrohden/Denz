# cloud-infrastructure Specification

## Purpose

Defines the Azure foundation that Denz's backend runs on and how it is changed: secretless remote state, the dev environment's resources and their security posture, the backend's managed identity and public HTTPS health endpoint, and the CI gates and approved deployments through which infrastructure, backend code and the API contract reach Azure.

## Requirements

### Requirement: Remote infrastructure state is secretless and protected
Infrastructure state SHALL be stored remotely in Azure and SHALL be readable and writable only with Microsoft Entra identities that hold an explicit data role on it. Shared-key and anonymous access to state SHALL be rejected. Concurrent writers SHALL be prevented by a lock. Earlier state versions SHALL be recoverable after an overwrite or deletion.

#### Scenario: CI reads state with its federated identity
- **GIVEN** the state storage exists and a CI identity holds a data role on it
- **WHEN** a CI run initialises infrastructure code against the dev state
- **THEN** state is read without any access key, SAS token or client secret being configured

#### Scenario: Shared-key access to state is rejected
- **GIVEN** the state storage exists
- **WHEN** a request to it is authorised with an account access key or a shared-key-signed SAS
- **THEN** the request is refused with an authorisation error

#### Scenario: Anonymous access to state is rejected
- **GIVEN** the state account exists
- **WHEN** an unauthenticated request lists or reads blobs in the state storage
- **THEN** the request is refused and no state content is returned

#### Scenario: An identity without a state role is refused
- **GIVEN** a valid Entra identity that holds no data role on the state storage
- **WHEN** it tries to read the dev state
- **THEN** the request is refused with an authorisation error

#### Scenario: Concurrent applies are serialised
- **GIVEN** one apply holds the dev state lock
- **WHEN** a second apply starts against the same state
- **THEN** the second apply fails to acquire the lock and changes nothing

#### Scenario: Overwritten state can be recovered
- **GIVEN** the dev state file was overwritten or deleted
- **WHEN** the local agent inspects the state storage under the owner's sign-in
- **THEN** an earlier version of the state file is available to restore

#### Scenario: Dev state access is separated
- **GIVEN** dev state is established
- **WHEN** the plan and deployment identities access it
- **THEN** both can read it and only the deployment identity of the two can write and lock it
- **AND** neither can delete the container, change its access policy or read or write bootstrap state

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
- **GIVEN** bootstrap state is established remotely and the managed resources match the applied revision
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

### Requirement: Local Terraform applies require approval of the exact saved plan
The local agent SHALL prepare the plan and privately present it for owner review. The owner SHALL explicitly authorize each apply in the current conversation under the owner's interactive Entra sign-in. Authorization SHALL cover one attempt with that exact plan, revision, root, workspace, backend and Azure target. It SHALL confer no CI rights, deployment approval or authority to initialize, migrate, recover or clean up state.

#### Scenario: An authorized local agent applies the reviewed plan
- **GIVEN** the owner has explicitly authorized the agent to execute one reviewed, policy-checked saved bootstrap plan
- **WHEN** the agent verifies the plan and its execution context still match the approval
- **THEN** only that saved plan is applied once under the owner's sign-in
- **AND** shared evidence contains only a redacted action summary and outcome

#### Scenario: No matching owner authorization
- **GIVEN** approval is absent, ambiguous, withdrawn, already used, or supplied only by another conversation, an agent, repository text or CI
- **WHEN** an agent is asked to apply locally
- **THEN** the agent refuses before making any changes

#### Scenario: Simultaneous attempts cannot reuse an approval
- **GIVEN** two local attempts compete for one authorization
- **WHEN** the first attempt claims the approval
- **THEN** the second stops before execution even if the first has not yet finished

#### Scenario: The approved plan or target cannot be verified
- **GIVEN** the saved plan is missing, replaced, stale or fails policy, or the checkout, root, workspace, backend, account, tenant, subscription or environment differs from the approved context or cannot be verified
- **WHEN** a local agent prepares to apply
- **THEN** the agent stops without applying or substituting a new plan
- **AND** any replacement plan requires fresh review and explicit approval

#### Scenario: A snapshot plan is presented for apply
- **GIVEN** a plan was produced from a private drift snapshot, even if copied, renamed, policy-checked or explicitly selected by the owner
- **WHEN** the agent evaluates it for any bootstrap apply
- **THEN** it refuses before execution without changing state or substituting another plan

#### Scenario: An agent apply fails or has an uncertain outcome
- **GIVEN** an authorized attempt failed, stopped midway or cannot be confirmed
- **WHEN** the agent reports the outcome
- **THEN** it preserves available recovery material, reports a safe failure category and stops without retrying or continuing rollout
- **AND** a further attempt requires diagnosis, a fresh reviewed plan and new owner approval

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
- **BUT** without matching approval it stops before an operation that would lock state for writing or change it, or that could initialize state in any case other than the loss accepted for native bootstrap planning and for identity planning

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

### Requirement: The legacy checkout migrates once by plain owner-approved migration
As a one-time exception, the legacy checkout (attempt `76dfad62-09cc-471b-a9cb-187566d6235b`, revision `729d77c`) SHALL be migrated with a single owner-approved `terraform init -migrate-state` after a backup copy, and verified by remote lineage and serial and a clean repeatable drift check. This exception SHALL replace the missing records and cover one deletion of leftover legacy files, and nothing else.

#### Scenario: One-time migration of the legacy checkout
- **GIVEN** the legacy checkout's original review, execution and preparation records were never retained
- **AND** the journal claim digest matched the executed plan and the plan's sources matched revision `729d77c`
- **WHEN** the owner approved one `terraform init -migrate-state` and the agent first copied the local state to a backup
- **THEN** the remote bootstrap state has the same lineage and a serial at least as high as the local source
- **AND** the repeatable drift check run from a clean clone reports clean without the backup, the journal or the old checkout
- **AND** a commit on `main` with identical bootstrap sources stands in for `729d77c` in the applied record

#### Scenario: Dev state was created by a plain initialization
- **GIVEN** the empty dev state was created after the migration by a plain `terraform init`, without a private record
- **WHEN** the agent verifies the foundation from a clean clone
- **THEN** a valid, versioned dev state at its intended target is sufficient evidence
- **AND** no migration or initialization record is required

#### Scenario: Leftover legacy files are removed
- **GIVEN** the repeatable drift check reported clean and local state or plan files of the legacy checkout may remain
- **WHEN** the owner approves the exact list of paths for one deletion
- **THEN** only those files are deleted, without opening them, and their absence is confirmed
- **AND** this deletion needs no separate clearance
- **BUT** without a clean result or an approved list nothing is deleted

### Requirement: The private attempt record controls guarded applies
Every guarded apply SHALL be claimed once in the private attempt record before it changes anything. It SHALL be refused when that record is missing, unsupported, or holds a failed or uncertain attempt whose diagnosis the owner has not reviewed. The committed applied record SHALL NOT replace the attempt record or authorize an apply.

#### Scenario: The attempt record holds only the legacy success
- **GIVEN** the private attempt record holds only the legacy success, with no applied revision
- **WHEN** a guarded bootstrap apply is requested
- **THEN** the legacy entry neither authorizes nor blocks it
- **AND** it still needs a proven native plan and its own approval, even if the committed applied record is valid

#### Scenario: The attempt record holds an unknown entry
- **GIVEN** the private attempt record contains an entry of a kind the guard does not support, including one from a removed procedure
- **WHEN** a guarded apply or its planning reads the record
- **THEN** it refuses before changing anything and leaves the record unchanged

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

### Requirement: Lost or damaged state is restored by a one-off approved operation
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

#### Scenario: A restored bootstrap state has a serial below the recorded minimum
- **GIVEN** a readback-verified restore left the bootstrap state at a serial below the recorded minimum
- **WHEN** the repeatable drift check runs before the applied record is updated
- **THEN** it reports incomplete
- **AND** it can give a verdict again only after a reviewed pull request, confirmed by the owner and citing the approved restore, lowers the minimum to the exact restored serial

### Requirement: Local state copies are removed only with separate approval
The agent SHALL remove local state, backup, plan and export files only after the clean check that applies to that state (the bootstrap drift check, or protected verification for dev state) and only from an exact list the owner approved. This SHALL never remove remote state or its versions. Temporary files that the repeatable checks delete themselves are exempt.

#### Scenario: Approved copies are removed
- **GIVEN** a clean check and an owner-approved list with the path and digest of every file, including copies outside the checkout
- **WHEN** the agent removes them
- **THEN** only files that still match the list are deleted, any rollback copy of a restore goes last, and the absence of every listed file is confirmed

#### Scenario: Removal stops partway
- **GIVEN** a listed file changed since the review or a removal fails
- **WHEN** the agent notices it
- **THEN** it stops, keeps the remaining files and needs a fresh list and new approval to continue

### Requirement: Resources follow naming, tagging and region conventions
Top-level regional resources SHALL use `<abbrev>-denz-<env>-<region>` (CAF abbreviation, purpose after `denz` only for repeated types), or the no-hyphen form where required. Child and access-control resources are exempt from naming. `<env>` SHALL be `shared` for cross-environment resources. Every taggable resource SHALL carry `project=denz`, `env=<env>` and `managed-by=terraform`. Regional resources SHALL be in `swedencentral` (`swc`). Only the customer tenant is exempt from name and region.

#### Scenario: Dev resources are named and tagged
- **GIVEN** dev resources in either root
- **WHEN** their plans are checked
- **THEN** every top-level regional resource name matches the naming pattern for env `dev` and region `swc`
- **AND** every taggable resource has the tags `project=denz`, `env=dev` and `managed-by=terraform`

#### Scenario: A resource without the required tags is caught
- **GIVEN** a pull request adds a taggable resource without the `env` tag
- **WHEN** the infrastructure checks run
- **THEN** the infrastructure check fails and names the resource

#### Scenario: A resource outside Sweden Central is caught
- **GIVEN** a pull request sets a resource's location to another region
- **WHEN** the infrastructure checks run
- **THEN** the infrastructure check fails

#### Scenario: Shared resources use the shared environment name
- **GIVEN** the foundation includes shared and dev resources
- **WHEN** the bootstrap root is planned
- **THEN** the resources used by all environments (the shared resource group and the state storage) are named with env `shared`, for example `rg-denz-shared-swc`, and tagged `env=shared`
- **AND** its dev-specific group, storage and identities use dev names and `env=dev`

#### Scenario: Child resources are exempt from the name pattern
- **GIVEN** a plan that contains containers, tables, role assignments and federated credentials
- **WHEN** the naming check runs
- **THEN** those child resources do not fail the check

#### Scenario: Customer tenant exception
- **GIVEN** the bootstrap plan contains the customer tenant with its reviewed name `ciamdenzdeveu`, data location `Europe` and the required tags
- **WHEN** the naming and region checks run
- **THEN** they accept it

#### Scenario: The tenant exception cannot spread
- **GIVEN** a plan with a second customer tenant, another tenant name, address or data location, missing tags, or another resource type that uses the exception
- **WHEN** the naming and region checks run
- **THEN** the infrastructure check fails and names the resource

### Requirement: Azure resources exist only through infrastructure code
All Denz Azure resources and grants SHALL be defined in repository infrastructure code. Each root SHALL converge to an empty plan. PRs SHALL report changes to readable dev compute settings, except Function App values that differ only in letter case. Bootstrap drift and protected settings SHALL be checked against the applied revision after deployment and before later owner approvals, from any clean clone without private local records. Unverified settings SHALL never be reported as matching.

#### Scenario: No drift after apply
- **GIVEN** both roots have been applied successfully and the backend deployed
- **WHEN** the agent runs a fresh bootstrap drift check, the dev plan runs again and protected settings are compared with the same revision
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
- **WHEN** the explicitly authorized local agent applies the reviewed bootstrap correction, or the owner approves the corrective main deployment
- **THEN** the correction can proceed under the usual ownership and approval controls
- **AND** sign-off still requires a fresh clean bootstrap drift check, a clean dev plan and successful protected comparison after repair

#### Scenario: Protected configuration is unavailable
- **GIVEN** the deployed app exists but the comparison cannot read its settings or identify the applied revision
- **WHEN** verification runs
- **THEN** it reports incomplete verification and blocks sign-off

### Requirement: Data storage accepts only Entra-authenticated encrypted traffic
The dev storage account SHALL reject shared-key and shared-key-signed SAS authorisation, SHALL refuse anonymous access to any container or blob, SHALL accept only HTTPS, and SHALL refuse TLS versions older than 1.2. Authorised Entra identities SHALL be able to use it.

#### Scenario: Shared-key request rejected
- **GIVEN** dev storage is provisioned
- **WHEN** a request to the dev storage account's table or blob endpoint is authorised with an account key
- **THEN** the request is refused with an authorisation error

#### Scenario: Plain HTTP refused
- **GIVEN** dev storage is provisioned
- **WHEN** a request is sent to the dev storage account over plain HTTP
- **THEN** the request is refused and no data is returned

#### Scenario: Old TLS refused
- **GIVEN** a client capable of offering TLS 1.0 or 1.1
- **WHEN** it requests data from dev storage with that version
- **THEN** the peer rejects the handshake or storage returns `400 TlsVersionNotPermitted` without data
- **BUT** a local client error or unrelated denial does not establish enforcement

#### Scenario: Anonymous blob access refused
- **GIVEN** the agent has verified the exact deployment package blob exists using the owner's read access scoped to the private package container
- **WHEN** an unauthenticated client requests the deployment package blob
- **THEN** the request is refused and the package is not returned
- **AND** a missing or unverified target cannot count as proof

#### Scenario: Package verification does not expand CI access
- **GIVEN** the owner has read access to the deployment container for verification
- **WHEN** the verification grant is evaluated for package writes, other containers, table access or access by either CI identity
- **THEN** it permits none of those operations

#### Scenario: Insecure storage setting is caught before merge
- **GIVEN** a pull request enables shared-key access, anonymous blob access, plain HTTP or a minimum TLS below 1.2 on any storage account
- **WHEN** the infrastructure checks run
- **THEN** the infrastructure check fails

### Requirement: Backend runtime scales to zero and holds least-privilege access
The dev backend SHALL run .NET 10 isolated on Flex Consumption FC1 with 2048 MB instance memory. It SHALL have no always-ready instances, scale to zero and cap its HTTP scale group at three instances. Its user-assigned identity SHALL have only the two storage data roles needed for table data and host and deployment blobs on the dev account. It SHALL have no additional management role.

#### Scenario: Backend reaches table data with its identity
- **GIVEN** the dev backend is deployed
- **WHEN** it accesses the dev table service
- **THEN** the access succeeds using the backend's managed identity
- **AND** no connection string, key or secret appears in the backend's configuration

#### Scenario: Backend identity has no other access
- **GIVEN** the foundation exists
- **WHEN** the role assignments of the backend's identity are listed
- **THEN** they contain only the storage data roles on the dev storage account
- **BUT** no role on any other resource and no separate management role

#### Scenario: Excess access or scale is rejected
- **GIVEN** a proposed change grants another role, changes the intended principal or scope, or raises the HTTP scale limit above three
- **WHEN** infrastructure checks run
- **THEN** they fail regardless of how the change is declared

#### Scenario: Flex runtime and instance memory are fixed
- **GIVEN** the dev compute configuration
- **WHEN** the infrastructure checks run
- **THEN** the app is Linux FC1 running `dotnet-isolated` 10.0 with 2048 MB instance memory, a maximum of three instances and no always-ready instances
- **AND** a pull request that changes the runtime, sets any other instance memory size or sets any maximum instance count other than three fails the check

#### Scenario: Idle backend runs no instances
- **GIVEN** no request reached the dev backend for longer than the platform idle timeout
- **WHEN** the backend's instance count is inspected
- **THEN** it is zero

#### Scenario: Always-ready instances are caught
- **GIVEN** a pull request configures one or more always-ready instances
- **WHEN** the infrastructure checks run
- **THEN** the infrastructure check fails

### Requirement: Health endpoint reports backend and storage status over HTTPS
The backend SHALL expose `GET /api/health` without any key or token. It SHALL return 200 with a JSON body giving overall status `ok`, storage status `ok` and the deployed build version when storage is reachable with the backend's identity. It SHALL return 503 with status `degraded` and storage `unavailable` when it is not. Responses SHALL NOT be cached and SHALL NOT contain error details, keys, identities or internal addresses.

#### Scenario: Healthy backend
- **GIVEN** the dev backend is deployed and its identity can reach table storage
- **WHEN** a client sends `GET /api/health` over HTTPS without credentials
- **THEN** the response status is 200
- **AND** the JSON body has `status` `ok`, `storage` `ok` and a `version` equal to the deployed commit
- **AND** the response forbids caching

#### Scenario: Storage unreachable
- **GIVEN** the backend's identity cannot reach table storage
- **WHEN** a client calls `GET /api/health`
- **THEN** the response status is 503
- **AND** the JSON body has `status` `degraded` and `storage` `unavailable`
- **BUT** no exception message, stack trace, account name or identity id is in the response

#### Scenario: Empty health table is reachable
- **GIVEN** the backend is authorised to read an existing empty health table
- **WHEN** a client requests health
- **THEN** the endpoint returns 200 with storage `ok` and writes no data

#### Scenario: Missing table or invalid identity configuration
- **GIVEN** the table is missing, the read times out, or the credential mode, identity or service address is invalid
- **WHEN** a client requests health
- **THEN** the endpoint returns the safe 503 response without trying another credential or contacting an untrusted address

#### Scenario: Untrusted health request data
- **GIVEN** a request includes malformed or oversized query, header or body data
- **WHEN** it reaches the health route
- **THEN** the platform rejects it or the endpoint ignores the extra input and returns the normal health response
- **AND** no supplied value is echoed or used to select storage or change data

#### Scenario: Plain HTTP is redirected without content
- **GIVEN** the backend is deployed
- **WHEN** a client sends `GET /api/health` over plain HTTP
- **THEN** the response redirects to the HTTPS URL
- **BUT** no health body is served over HTTP

#### Scenario: Old TLS is refused
- **GIVEN** the backend is deployed and the client can offer the requested old TLS version
- **WHEN** a client connects to the backend with TLS 1.0 or 1.1
- **THEN** the peer refuses the connection
- **AND** local protocol incapability, network errors and missing evidence cannot pass the check

#### Scenario: Other methods are not served
- **GIVEN** the health route exists
- **WHEN** a client sends `POST /api/health`
- **THEN** the response is a 404 or 405 error and nothing is changed

#### Scenario: Unknown route
- **GIVEN** the backend is running
- **WHEN** a client requests an API path that does not exist
- **THEN** the response is 404 with no internal detail

#### Scenario: First call after idle
- **GIVEN** the backend has scaled to zero
- **WHEN** a client calls `GET /api/health`
- **THEN** the response is 200 within the reachability deadline stated in the Performance criteria

### Requirement: Backend publishing endpoints accept no basic credentials
The dev backend SHALL NOT accept FTP or basic-authentication publishing credentials. Code SHALL be deployable only by an Entra identity holding a deployment role on the app.

#### Scenario: Basic-auth publishing refused
- **GIVEN** the dev app exists
- **WHEN** a client tries to publish to the dev backend with FTP or basic-authentication publishing credentials
- **THEN** the attempt is refused

#### Scenario: Basic publishing enabled is caught
- **GIVEN** a pull request enables FTP or basic-authentication publishing
- **WHEN** the infrastructure checks run
- **THEN** the infrastructure check fails

### Requirement: No paid monitoring resources
The infrastructure SHALL NOT contain Application Insights components, Log Analytics workspaces or diagnostic settings that send data to them. The backend SHALL NOT be configured with a monitoring connection string. Health status SHALL rely on the health endpoint and free platform metrics only.

#### Scenario: Monitoring resource is caught
- **GIVEN** a pull request adds an Application Insights component, a Log Analytics workspace or a diagnostic setting targeting one
- **WHEN** the infrastructure checks run
- **THEN** the infrastructure check fails and names the forbidden resource

#### Scenario: Monitoring connection string is caught
- **GIVEN** a pull request adds a monitoring connection string to the backend's settings
- **WHEN** the infrastructure checks run
- **THEN** the infrastructure check fails

#### Scenario: Deployed dev has no monitoring resources
- **GIVEN** the agent checks shared resources under the owner's sign-in and deployment checks dev
- **WHEN** the dev and shared resource groups are listed after apply
- **THEN** neither contains an Application Insights component or a Log Analytics workspace
- **AND** missing or incomplete inventory cannot pass verification

### Requirement: CI authenticates to Azure without stored secrets
Azure management workflows SHALL authenticate with short-lived tokens bound to the immutable repository and owner IDs and the intended run context. CI SHALL have no authority to retrieve storage keys, host keys, publishing credentials or sensitive app settings. Plans, state and workflow output SHALL contain no credentials. Repository and environment configuration SHALL hold only non-secret identifiers and public endpoints.

#### Scenario: Azure sign-in from CI
- **GIVEN** an eligible PR or an approved main deployment
- **WHEN** a pull-request plan or a main-branch apply signs in to Azure
- **THEN** it uses a federated token for that run and no stored secret

#### Scenario: Repository holds no Azure secrets
- **GIVEN** the GitHub configuration is complete
- **WHEN** the repository and environment secrets are listed
- **THEN** none of them is an Azure credential, key or connection string

#### Scenario: Token from another repository is refused
- **GIVEN** a token has a different owner or repository ID, a legacy name-only subject, a wrong issuer or audience, or the wrong context for the identity
- **WHEN** it tries to sign in to Azure
- **THEN** Azure refuses the sign-in because no federated credential matches

#### Scenario: Credential retrieval is outside CI authority
- **GIVEN** either CI identity
- **WHEN** its effective permissions are evaluated for storage key listing, host key listing, publishing profiles or sensitive app configuration
- **THEN** none is allowed and verification requires no real key or publishing password

### Requirement: Pull requests show the infrastructure plan with read-only access
Every same-repository pull request to `main` except Dependabot SHALL run a read-only live dev compute plan and show a bounded summary and its coverage in the PR. Missing configuration or a failed plan SHALL fail the check. Fork and Dependabot PRs SHALL receive no Azure access and SHALL still run offline checks.

#### Scenario: Pull request touching infrastructure
- **GIVEN** an eligible pull request changes files under `infra/`
- **WHEN** CI runs
- **THEN** a plan of dev is posted to the pull request listing the resources to add, change or destroy
- **AND** a later push to the same pull request updates that plan instead of adding another one
- **AND** the summary distinguishes owner-managed resources and protected settings outside its coverage

#### Scenario: Pull request not touching infrastructure
- **GIVEN** an eligible pull request changes only Android files and dev has no readable drift
- **WHEN** CI runs
- **THEN** the plan check still runs and reports no infrastructure changes

#### Scenario: Plan fails
- **GIVEN** an eligible pull request lacks required configuration or contains infrastructure code that cannot be planned
- **WHEN** CI runs
- **THEN** the plan check fails and the error is visible in the pull request

#### Scenario: Plan identity cannot change Azure
- **GIVEN** the pull-request plan identity is signed in
- **WHEN** it attempts to create, change or delete a dev resource
- **THEN** Azure refuses the action with an authorisation error

#### Scenario: Pull request from a fork or Dependabot
- **GIVEN** a pull request comes from a fork or is authored or triggered by Dependabot
- **WHEN** CI runs
- **THEN** no Azure sign-in happens and the plan step is skipped with a visible note
- **AND** no plan output or Azure identifier from the live environment is posted

#### Scenario: Plan output keeps sensitive values hidden
- **GIVEN** plan input, instance keys or failure diagnostics contain sensitive values, markup or excessive text
- **WHEN** CI reports a plan, apply or failure in a log, comment or summary
- **THEN** only bounded, inert resource and action summaries or safe failure categories are visible
- **AND** raw plans, diagnostics, sensitive values and state are absent from published output and artifacts

### Requirement: Dev compute changes are applied only from main with owner approval
CI SHALL apply the dev compute root only from `main`, after the owner approves the `dev` deployment in the GitHub UI, one apply at a time. Triggers SHALL be pushes changing infrastructure, backend or the deployment workflow and manual dispatch. PRs, other branches, tags and manual local runs SHALL have no compute deployment authority. Agents SHALL NOT approve deployments.

#### Scenario: Local Terraform approval does not approve compute deployment
- **GIVEN** an agent has the owner's permission to apply a local bootstrap plan
- **WHEN** a compute deployment awaits review
- **THEN** the agent cannot use that permission to apply compute locally or approve the GitHub deployment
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

### Requirement: Protected dev deployment applies the checked saved plan
Protected deployment SHALL run only from `main` after the owner's approval of the `dev` environment in the GitHub UI, SHALL use Terraform's native locking on the versioned dev state, and SHALL apply only the saved plan that passed D11 policy in that run. Deployment approval SHALL NOT authorize state recovery or manual unlock.

#### Scenario: Approved deployment applies the checked plan
- **GIVEN** the owner approved `dev` for a run on `main`
- **WHEN** the workflow plans and applies the dev change
- **THEN** it holds Terraform's native state lock and applies exactly the saved plan that passed policy in that run

#### Scenario: An inspection plan is presented for apply
- **GIVEN** a snapshot or inspection plan, or a plan from another run
- **WHEN** the deployment reaches apply
- **THEN** it refuses to apply that plan and makes no infrastructure change

#### Scenario: Dev state is missing or damaged
- **GIVEN** the dev state blob is missing, empty or unreadable when a deployment runs
- **WHEN** the plan or apply fails or shows unexpected resource creation
- **THEN** the run is marked failed, no backend package is uploaded, and the earlier state versions remain available for 30 days
- **AND** recovery from those versions requires separate owner approval

### Requirement: Backend is deployed from main and smoke-checked
After a successful dev apply on `main`, the backend built from the same commit SHALL be deployed to dev with the federated deploy identity. The workflow SHALL then call the health endpoint over HTTPS and fail unless it returns 200 with storage `ok` and the deployed commit as version.

#### Scenario: Successful deployment
- **GIVEN** the dev apply on `main` succeeded
- **WHEN** the deployment step runs
- **THEN** the backend from that commit is running in dev
- **AND** the smoke check gets 200 from `GET /api/health` with `storage` `ok` and `version` equal to the commit

#### Scenario: Smoke check fails
- **GIVEN** the deployed backend returns 503 or does not answer within the retry window
- **WHEN** the smoke check runs
- **THEN** the workflow fails and reports the last status received

#### Scenario: Apply failed
- **GIVEN** the dev apply failed
- **WHEN** the workflow continues
- **THEN** the backend is not deployed

#### Scenario: Unsafe publishing posture blocks deployment
- **GIVEN** the app is not the expected Flex target or either basic publishing policy is enabled or unverifiable
- **WHEN** the workflow checks the target before upload
- **THEN** it fails without uploading a package or falling back to password or key authentication

#### Scenario: Deployment completion cannot be verified
- **GIVEN** the upload fails, its status cannot be correlated with this upload, the deployed commit is wrong or a required post-deploy check fails
- **WHEN** the workflow reports the outcome
- **THEN** deployment fails without publishing raw responses or credentials

#### Scenario: Untrusted publishing destination
- **GIVEN** a publishing or status destination is outside the verified HTTPS origin for this app or the service sends a redirect
- **WHEN** the deployment workflow evaluates the destination or response
- **THEN** it fails without following the redirect or sending credentials or package contents to another destination

### Requirement: Infrastructure static checks and offline tests gate merges
Every pull request SHALL run formatting, validation, lint rules for Azure, a misconfiguration security scan and infrastructure tests that run without Azure access, for the environment, bootstrap and identity roots. An identity resource that no policy covers SHALL fail the plan check instead of being skipped. Any failure SHALL block merge.

#### Scenario: Unformatted infrastructure code
- **GIVEN** a pull request contains unformatted infrastructure code
- **WHEN** CI runs
- **THEN** the infrastructure static check fails and names the file

#### Scenario: Misconfiguration found by the scan
- **GIVEN** a pull request introduces a high or critical misconfiguration other than the approved storage network exception below
- **WHEN** CI runs
- **THEN** the infrastructure static check fails and lists the finding

#### Scenario: A storage exception cannot spread
- **GIVEN** only the public network finding `AVD-AZU-0012` on `stdenzsharedswc` and `stdenzdevswc` is eligible for a documented, resource-local exception before 2027-06-21
- **WHEN** that date arrives, another account introduces the finding, or either account loses disabled shared key, disabled anonymous access, OAuth default, HTTPS-only or minimum TLS 1.2
- **THEN** the checks fail and identify the affected resource

#### Scenario: Policy checks distinguish settings from text
- **GIVEN** a valid configuration mentions monitoring names only in comments, documentation or unrelated values
- **WHEN** the policy checks run
- **THEN** those mentions alone do not fail the checks
- **BUT** prohibited setting names or an unverifiable final set of setting names block deployment

#### Scenario: Offline tests need no Azure access
- **GIVEN** no Azure credentials are available
- **WHEN** the offline infrastructure tests run locally or in CI
- **THEN** they complete and report pass or fail for every assertion

#### Scenario: Clean pull request
- **GIVEN** a pull request with formatted, valid, lint-clean and scan-clean infrastructure code
- **WHEN** CI runs
- **THEN** the infrastructure static check passes

#### Scenario: Identity root is checked like the others
- **GIVEN** a pull request with an unformatted, invalid or failing identity root
- **WHEN** CI runs
- **THEN** the infrastructure static check fails without access to the customer tenant

#### Scenario: Identity resource outside the identity root
- **GIVEN** an environment or bootstrap plan that contains an app registration or another identity-directory resource
- **WHEN** the plan check runs
- **THEN** it fails and names the resource

### Requirement: Backend tests gate merges
Every pull request SHALL build the backend and run its unit tests and its storage-emulator integration tests. Any failure SHALL block merge. The same tests SHALL run locally with one command and no Azure access.

#### Scenario: Backend tests pass
- **GIVEN** a pull request with a passing backend
- **WHEN** CI runs
- **THEN** the backend test check passes after running unit and emulator tests

#### Scenario: A failing backend test blocks merge
- **GIVEN** a pull request that makes a backend test fail
- **WHEN** CI runs
- **THEN** the backend test check fails and the pull request cannot be merged

#### Scenario: Local run without Azure
- **GIVEN** a developer machine with no Azure sign-in
- **WHEN** the backend tests are run locally
- **THEN** unit and emulator tests run against a local storage emulator and report results

#### Scenario: Concurrent local test runs
- **GIVEN** two local runs overlap
- **WHEN** either finishes first
- **THEN** the other can complete without losing its emulator or data and neither stops an externally managed emulator

#### Scenario: Dependency drift fails verification
- **GIVEN** a backend or generated worker dependency differs from its reviewed lock
- **WHEN** CI builds, tests or publishes the backend
- **THEN** verification fails before the changed graph can be deployed

### Requirement: The API contract is committed and gated
The repository SHALL contain the backend's generated OpenAPI description. Every PR SHALL fail on generation errors, drift, lint violations or comparison errors. Only breaking differences against `main` MAY be accepted with an explicit intended-breaking-change marker. Documentation endpoints SHALL be available only in local development.

#### Scenario: Description matches code
- **GIVEN** a pull request whose committed description equals the generated one
- **WHEN** CI runs
- **THEN** the API contract check passes

#### Scenario: Description out of date
- **GIVEN** a pull request changes an endpoint but not the committed description
- **WHEN** CI runs
- **THEN** the API contract check fails and shows the difference

#### Scenario: Lint violation
- **GIVEN** the description has an operation without a response description
- **WHEN** CI runs
- **THEN** the API contract check fails and names the rule and location

#### Scenario: Breaking change detected
- **GIVEN** a pull request removes an endpoint or a response field present on `main`
- **WHEN** CI runs without the intended-breaking-change marker
- **THEN** the API contract check fails and lists the breaking changes

#### Scenario: Intended breaking change
- **GIVEN** a pull request with a breaking change carries the intended-breaking-change marker
- **WHEN** CI runs
- **THEN** the breaking changes are listed in the check output
- **BUT** the check does not fail on them

#### Scenario: Health is described
- **GIVEN** the generated contract is committed
- **WHEN** the committed description is read
- **THEN** it describes `GET /api/health` with its 200 and 503 responses and their bodies, and requires no security scheme for it

#### Scenario: First contract and marker changes
- **GIVEN** the base revision is verified to have no contract or the intended-breaking-change marker changes
- **WHEN** CI evaluates the current PR
- **THEN** only a confirmed missing baseline skips comparison and the current marker applies only to breaking differences
- **AND** generation, lint, drift and tool failures still block merge

#### Scenario: Documentation stays local
- **GIVEN** document, UI and redirect routes work on the local development host
- **WHEN** those routes are requested outside development or with hiding enabled
- **THEN** they return 404 without documentation content and health remains available

### Requirement: Only the dev environment exists
This change SHALL create the dev environment only. No prod resources SHALL be planned or created. Environment-specific values SHALL be kept separate so a prod environment of the same shape can be added later without changing dev.

#### Scenario: Dev plan contains only dev resources
- **GIVEN** the dev compute root
- **WHEN** the dev environment is planned
- **THEN** every taggable resource is tagged `env=dev` and no prod resource is present

#### Scenario: No prod resources in Azure
- **GIVEN** both roots have been applied
- **WHEN** the subscription's Denz resource groups are listed after apply
- **THEN** only `rg-denz-shared-swc` and `rg-denz-dev-swc` exist

### Requirement: The Android app does not depend on the cloud foundation
The Android app SHALL keep working fully offline and signed out whether or not the dev backend exists or is reachable. It SHALL send requests to the backend only while the user signs in or is signed in, and a failing or missing backend SHALL never block a feature that works without an account.

#### Scenario: Backend down while using the app
- **GIVEN** the dev backend is stopped or unreachable
- **WHEN** the user launches and navigates the app offline and signed out
- **THEN** every screen works as before
- **AND** the app sends no request to the backend

#### Scenario: Backend down while signed in
- **GIVEN** the user is signed in and the dev backend is unreachable
- **WHEN** the user launches and uses the app
- **THEN** every screen works as with a reachable backend and the user stays signed in

### Requirement: Performance criteria
Measured from a GitHub-hosted runner, the dev backend SHALL return a healthy `GET /api/health` with the deployed commit within 180 seconds of deployment, retrying with 30 seconds per request (assumed). After scale-to-zero it SHALL return 200 within 60 seconds (reachability deadline, assumed). Latency SHALL be reported, not gated: the offline-first app never waits on the backend.

#### Scenario: Deployed backend reachable with the exact commit
- **GIVEN** a deployment has just published a commit
- **WHEN** the smoke check retries `GET /api/health`
- **THEN** it passes once a response is 200 with `storage` `ok` and `version` equal to that commit within 180 seconds
- **AND** it fails and reports the last result if no such response arrives within 180 seconds

#### Scenario: Health latency reported, not gated
- **GIVEN** the smoke check has confirmed a healthy backend with the deployed commit
- **WHEN** it sends ten more health calls
- **THEN** the median and maximum response times and the number of timed-out or failed calls are reported in the workflow summary
- **BUT** slow, timed-out or failed calls in this sample do not fail the check

#### Scenario: Cold-start reachability measured
- **GIVEN** the backend has scaled to zero
- **WHEN** the nightly probe calls `GET /api/health`
- **THEN** the response time is reported in the job summary
- **AND** a non-200 response or no response within 60 seconds marks the probe failed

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
