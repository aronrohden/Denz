# Spec Delta

## Purpose

Defines the Azure foundation that Denz's backend runs on and how it is changed: secretless remote state, the dev environment's resources and their security posture, the backend's managed identity and public HTTPS health endpoint, and the CI gates and approved deployments through which infrastructure, backend code and the API contract reach Azure.

## ADDED Requirements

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
- **GIVEN** the local agent initialized dev state with separate owner approval
- **WHEN** the plan and deployment identities access it
- **THEN** both can read it and only the deployment identity of the two can write and lock it
- **AND** neither can delete the container, change its access policy or read or write bootstrap state

### Requirement: The owner controls the infrastructure foundation
The owner SHALL control the bootstrap root and approve each local apply. This root SHALL own both resource groups, storage and its provisioned children, identities, federation and all access grants. CI SHALL check this root offline only and SHALL have no direct authority to modify these resources except for deployment writes and leases on dev state blobs. Bootstrap state SHALL end up in remote storage with no local copies.

#### Scenario: First bootstrap on an empty subscription
- **GIVEN** none of the Denz resources exist
- **WHEN** the authorized local agent applies the approved bootstrap plan under the owner's personal Entra sign-in
- **THEN** both groups, state and dev storage, the private package container, health table, backend and CI identities, federation and grants exist
- **AND** the local apply ends before any migration, dev state initialization or cleanup

#### Scenario: The agent completes separately approved state setup
- **GIVEN** a successful first bootstrap and separate owner approvals for each subsequent change
- **WHEN** the agent verifies migration, a clean private snapshot plan of the migrated bootstrap state, approved cleanup and empty remote dev state
- **THEN** the first read-only CI plan needs no state write and the owner has neither run Terraform nor answered its prompts

#### Scenario: Bootstrap checks in CI stay offline
- **GIVEN** a change to the bootstrap root
- **WHEN** CI checks the infrastructure
- **THEN** bootstrap checks run offline and CI performs no live bootstrap plan or apply

#### Scenario: Checking the unchanged bootstrap is a no-op
- **GIVEN** bootstrap state is established remotely and the managed resources match the applied revision
- **WHEN** the local agent checks drift using a verified private snapshot that remains current through planning
- **THEN** the plan shows no changes and neither the remote state nor the snapshot bytes change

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
For established remote bootstrap state the agent SHALL check drift from a verified private snapshot without opening the remote Terraform backend, taking a write lease or changing persisted state. The exact current remote version and ETag SHALL match the snapshot immediately before and after planning and again after policy evaluation. Only a complete, policy-checked result from an unchanged snapshot SHALL count as evidence.

#### Scenario: A current snapshot reveals drift
- **GIVEN** the agent has inspection authority and a managed bootstrap resource has changed since the applied revision
- **WHEN** the agent checks live resources against that revision using a verified snapshot and all remote freshness checks match
- **THEN** the agent reports drift without exposing private data or changing the resource, remote state or recovery copies
- **AND** the result blocks unrelated changes and grants no authority to repair

#### Scenario: No trustworthy snapshot is available
- **GIVEN** the state is missing, zero-byte, malformed, oversized, inaccessible, from another target or inconsistent with the expected bootstrap identity or inventory
- **WHEN** the agent tries to establish the snapshot for a drift check
- **THEN** it stops before planning, reports incomplete verification and preserves existing state and recovery material without creating a replacement

#### Scenario: Remote evidence goes stale or cannot be confirmed
- **GIVEN** a verified snapshot of a particular remote version and ETag
- **WHEN** either value differs or cannot be verified on the current target immediately before or after planning or after policy evaluation
- **THEN** the agent skips planning or discards its result, reports incomplete verification and requires a fresh check
- **AND** neither a no-op nor drift can be claimed for cleanup, correction or rollout

#### Scenario: Local evidence or planning fails
- **GIVEN** the private snapshot changes, exclusive access is lost, refresh or planning fails, or the result is incomplete or fails policy
- **WHEN** the agent evaluates the check
- **THEN** it discards the result, preserves recovery material and blocks sign-off without exposing private evidence

### Requirement: Native remote bootstrap plan creation cannot initialize state
The agent SHALL prepare a native saved plan for subsequent bootstrap apply only through a separately cleared procedure that prevents initialization of missing or zero-byte established state throughout backend access. Any write lease SHALL require separate, explicit one-attempt owner approval before launch. Neither inspection nor plan creation SHALL authorize apply.

#### Scenario: Native planning cannot guarantee state preservation
- **GIVEN** a native plan could initialize missing or zero-byte state, including if the target disappears or becomes empty after a successful preflight
- **WHEN** the agent checks readiness to create a saved plan for the remote backend
- **THEN** it refuses before opening that backend even with owner approval for a lease
- **AND** it neither initializes state nor substitutes a snapshot plan

#### Scenario: Native planning has a separate authority boundary
- **GIVEN** independent clearance covers the exact native planning procedure and tooling, initialization is prevented throughout and the established target is verified
- **WHEN** the procedure requires a write lease
- **THEN** it may start only with matching one-attempt approval for that operation including the lease
- **AND** any resulting native plan still requires private policy review and separate owner approval before apply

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
The agent SHALL run all local Terraform commands, answer only expected prompts and verify results. Each procedure and its tooling SHALL receive independent security clearance before live use. Before each state change the owner SHALL privately review and explicitly authorize one attempt at that exact operation in the current conversation. The agent SHALL keep plans, state, approval identifiers and diagnostics private.

#### Scenario: One authorized operation
- **GIVEN** the owner approved one operation for a specific revision, root, environment, workspace, backend, source and destination as applicable
- **WHEN** the agent verifies the owner, approval, clearance and exact execution context
- **THEN** it performs only that operation once and reports only a redacted summary and outcome

#### Scenario: Plan and verify without changing state
- **GIVEN** the agent has a verified target and authority to inspect it
- **WHEN** the agent prepares a plan or checks drift
- **THEN** it presents the result for private review without changing infrastructure or persisted state
- **BUT** if the operation could initialize, lock for writing or change state it stops before that effect without matching approval

#### Scenario: Approval is missing or specific to another operation
- **GIVEN** clearance is missing or owner authorization is absent, unclear, withdrawn, from elsewhere, used, or covers a different action, source, destination or execution context
- **WHEN** the agent prepares a state operation
- **THEN** it refuses before starting the operation, even when the preceding step succeeded

#### Scenario: Clearance does not cover the proposed execution
- **GIVEN** independent clearance applies to a different procedure or tooling revision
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

### Requirement: Prepared bootstrap migration requires proof of the last applied revision
Before migration the agent SHALL establish the last successfully applied bootstrap revision and unchanged prepared state. If the original success lacks the revision, only independently cleared reconciliation of retained private evidence with separate one-attempt owner approval SHALL establish the missing binding. The agent SHALL preserve the original history and SHALL NOT repeat apply or preparation.

#### Scenario: Two reviewed plans but only one executed
- **GIVEN** one first-run plan was refused before claim and a second plan with equivalent effects succeeded
- **AND** the retained successful attempt, executed plan digest, original review, execution and state readback agree on one revision, owner, target and unchanged prepared checkout
- **WHEN** the agent verifies that evidence and records the binding with separate owner approval
- **THEN** the agent can verify the same applied revision after restart with the original history, plans and state intact
- **AND** no apply, preparation or migration runs and migration still requires its own approval

#### Scenario: The applied revision or prepared state is uncertain
- **GIVEN** evidence is missing, malformed, oversized, indirect, conflicting, changed or belongs to another owner or target, or only an unexecuted plan, current checkout or unsupported assertion is available
- **WHEN** the agent evaluates the prepared checkout
- **THEN** it stops before recording a binding or starting migration and reports only incomplete verification
- **AND** it preserves the original history and all available copies without recreating evidence

#### Scenario: Reconciliation has no valid authority or has been interrupted
- **GIVEN** clearance or separate approval is missing, withdrawn, mismatched or reused, an attempt is unresolved, or a competing writer or interrupted record prevents verification
- **WHEN** the agent checks reconciliation or migration readiness
- **THEN** it refuses further changes and issues no usable proof or migration authority
- **AND** a subsequent attempt requires diagnosis, fresh review and separate approval

#### Scenario: Evidence changes before migration
- **GIVEN** the prepared state and applied revision were reconciled
- **WHEN** the source, prepared backend, effective workspace, verified history or latest applied revision no longer matches the reviewed evidence
- **THEN** the agent refuses migration before changing either end and preserves all copies

### Requirement: The legacy checkout migrates once by plain owner-approved migration
As a one-time exception, the existing legacy checkout (attempt `76dfad62-09cc-471b-a9cb-187566d6235b`, revision `729d77c`) SHALL be migrated with a single owner-approved `terraform init -migrate-state` after a backup copy, verified by remote readback and a no-change plan.

#### Scenario: One-time migration of the legacy checkout
- **GIVEN** the legacy checkout's original review, execution and preparation records were never retained
- **AND** the journal claim digest matches the executed plan and the plan's sources match revision `729d77c`
- **WHEN** the owner approves one `terraform init -migrate-state` and the agent first copies the local state to a backup
- **THEN** the remote bootstrap blob has the same lineage and a serial at least as high as the local source
- **AND** a fresh `terraform plan` against the remote backend shows no changes, and the backup and journal are kept

### Requirement: The agent preserves and verifies state throughout its lifecycle
The agent SHALL obtain separate approvals for migration, standalone state initialization, recovery, manual unlock and cleanup. Migration approval SHALL cover the exact target and its native first-use effects. The agent SHALL preserve verified recovery copies before risking state, prevent competing writers, verify results independently of command success and block rollout on incomplete evidence.

#### Scenario: Migrate the prepared bootstrap once
- **GIVEN** the last applied revision is proven, the approved local source is intact, a protected recovery copy is verified, first use is established and the exact remote target has no current or historical state
- **AND** the owner explicitly authorized one migration covering zero-byte creation, empty-state initialization, and Terraform’s own lease acquisition, normal release and associated metadata writes on that exact target
- **WHEN** the agent performs the migration and answers the matching empty-destination confirmation exactly once
- **THEN** independent readback confirms the exact remote backend and default workspace, source lineage and matching resource, grant and output inventories, with current state serial exactly one greater than the verified source serial
- **AND** independent readback confirms the original local source, apply record and protected recovery copy remain intact
- **AND** the destination is verified to be unlocked after migration and at the final check
- **AND** migration is verified only after a fresh clean D11 snapshot check against the proven applied revision, the exact migrated version and ETag match before and after planning and after policy evaluation, and the recorded outcome has been reread

#### Scenario: Approval omits pre-confirmation writes
- **GIVEN** migration approval omits any native first-use write or lease effect on the exact destination
- **WHEN** the agent evaluates whether the migration can start
- **THEN** it refuses before launch and the destination remains untouched

#### Scenario: Unsafe migration source or destination
- **GIVEN** source evidence is missing, malformed, oversized, changed or inconsistent, a recovery copy cannot be verified, automatic blob snapshotting is enabled or cannot be ruled out, the destination is occupied, has history, was previously established, cannot be fully inspected or lacks proof of first use, or exclusive access is uncertain
- **WHEN** the agent checks migration readiness
- **THEN** it refuses migration and preserves existing copies without answering an overwrite prompt

#### Scenario: Migration confirmation is missing
- **GIVEN** the approved migration ends without the expected confirmation, even with a successful exit
- **WHEN** the agent evaluates the outcome
- **THEN** it inspects both source and destination without writes, preserves all recovery evidence and blocks further changes pending diagnosis and fresh approval

#### Scenario: Migration stops after initializing the destination
- **GIVEN** the approved attempt created a zero-byte blob or empty state on the exact destination before confirmation
- **WHEN** the attempt is interrupted, the prompt is refused or the outcome cannot be verified
- **THEN** the agent inspects both sides without writes and preserves the local source, recovery copies, remote versions and attempt record
- **AND** it leaves the attempt unresolved and does not retry, overwrite, delete, unlock or allow cleanup or rollout

#### Scenario: Migration readback does not match
- **GIVEN** the expected confirmation was answered once
- **WHEN** the current destination has a serial other than source serial plus one, a different lineage or inventory, incomplete or unexplained version history, an outstanding or unverifiable lease, or an unverifiable or changed current version or ETag
- **THEN** the agent withholds migration sign-off and preserves recovery evidence even if the command succeeded or the expected data remains readable at a historical version
- **AND** cleanup and rollout remain blocked

#### Scenario: Initialize dev state once
- **GIVEN** bootstrap migration has passed its fresh clean D11 check and durable result readback, first use is established and the approved dev target is absent with no history
- **WHEN** the agent initializes the empty dev backend under separate approval
- **THEN** it verifies a valid, versioned empty state at the intended target with no infrastructure changes before allowing CI to read it

#### Scenario: Existing or missing established state
- **GIVEN** a target already exists, has prior history, was previously established or cannot be inspected completely
- **WHEN** initialization is requested or a plan would open a missing backend
- **THEN** existing state is preserved and no replacement is created
- **AND** missing established state requires recovery even if no history is visible

#### Scenario: Restore a verified recovery version
- **GIVEN** the owner has reviewed the diagnosis and approved one specific recovery source, destination and expected result
- **WHEN** the agent independently preserves and verifies any surviving destination before performing that recovery
- **THEN** it verifies the restored identity, contents and current version, checks drift and retains the recovery material for a separate cleanup decision
- **AND** restored remote bootstrap state requires a fresh private snapshot check of the restored version and ETag

#### Scenario: Unsafe recovery or deletion
- **GIVEN** source provenance is uncertain, independent preservation is impossible, recovery evidence is incomplete, the remote version or ETag changed, cleanup would precede drift resolution or a file differs from the reviewed inventory
- **WHEN** the agent checks the recovery or cleanup request
- **THEN** it refuses the unsafe operation, preserves the available copies and blocks sign-off

#### Scenario: Clean only verified copies
- **GIVEN** remote bootstrap state still matches the version, ETag and contents of the clean snapshot check and the owner approved the exact deletion inventory including any private inspection copies
- **WHEN** the agent rechecks and removes those files
- **THEN** it verifies no local state or backup remains, including ignored and external recovery paths, and retains backend metadata, approval records and verified source and recovery bindings
- **AND** fresh verification can still establish the applied revision after approved removal of the raw copies

#### Scenario: Cleanup stops after partial removal
- **GIVEN** the agent has removed some approved files and another removal or verification fails
- **WHEN** cleanup stops
- **THEN** the protected recovery copy remains intact until all other approved removals succeed
- **AND** any further deletion requires a fresh inventory, renewed verification and new owner approval

### Requirement: A lower bootstrap serial is valid only for the exact verified restore
The agent SHALL reject bootstrap state below the last proven apply serial unless independent readback ties that exact current state to a separately approved recovery and the exact latest successful bootstrap apply attempt, its revision and its original serial. A restore SHALL preserve that apply record. Sign-off SHALL require a fresh clean private snapshot check against that revision.

#### Scenario: An approved restore has an earlier serial
- **GIVEN** the owner separately approved one verified recovery source with the same lineage and an exact lower serial for the latest successful apply attempt, its revision, original serial and target
- **WHEN** the agent restores it and independently verifies the approved contents, digest, serial, new current version and ETag
- **THEN** only that restored state qualifies for a fresh snapshot check against the last applied revision
- **AND** the original apply history, original serial and rollback copy remain intact
- **AND** only a fresh clean result permits sign-off and grants no authority for another operation

#### Scenario: A lower serial lacks a matching recovery outcome
- **GIVEN** only an approval or historical version exists, the source or applied revision is unproven, or the recovery is unauthorized, incomplete, interrupted or superseded
- **WHEN** the agent evaluates the lower serial
- **THEN** it refuses to accept the state for ordinary verification and blocks cleanup and rollout without retrying the write

#### Scenario: A later apply of the same revision supersedes recovery proof
- **GIVEN** a lower-serial restore was verified against one successful bootstrap apply
- **AND** a later bootstrap apply of the same revision succeeded for the same target
- **WHEN** the agent evaluates the earlier recovery proof
- **THEN** it refuses the earlier serial exception even if the revision and original serial values match
- **AND** the earlier proof cannot support sign-off, cleanup or rollout

#### Scenario: The restored state no longer matches
- **GIVEN** an earlier serial was verified for one recovery attempt
- **WHEN** the owner, target, applied revision, lineage, serial, digest, inventories, current version or ETag differs or cannot be confirmed, even with identical bytes at a new version
- **THEN** the earlier recovery proof cannot validate the state and no clean or drift verdict is accepted
- **AND** the agent preserves available recovery evidence and reports only incomplete verification

#### Scenario: Restore readback succeeds but the snapshot is not clean
- **GIVEN** the restored lower serial matches the approved recovery and verified applied revision
- **WHEN** the fresh snapshot check confirms drift or cannot complete
- **THEN** the agent reports drift or incomplete verification respectively and blocks sign-off, cleanup and rollout
- **AND** it neither repairs resources nor repeats the restore automatically

### Requirement: Resources follow naming, tagging and region conventions
Every top-level regional resource SHALL use `<abbrev>-denz-<env>-<region>` (CAF abbreviation, purpose after `denz` only for repeated types), or the no-hyphen form where required. Child resources and access-control objects are exempt from regional naming. `<env>` SHALL be `shared` for cross-environment resources. Every taggable resource SHALL carry `project=denz`, `env=<env>` and `managed-by=terraform`. Regional resources SHALL be in `swedencentral` (`swc`).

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

### Requirement: Azure resources exist only through infrastructure code
All Denz Azure resources and grants SHALL be defined in repository infrastructure code. Each root SHALL converge to an empty plan. PRs SHALL report changes to readable dev compute settings. The local agent SHALL check bootstrap drift and compare protected settings against the applied revision after deployment and before subsequent owner approvals. Unverified settings SHALL never be reported as matching.

#### Scenario: No drift after apply
- **GIVEN** both roots have been applied successfully and the backend deployed
- **WHEN** the agent checks a fresh private bootstrap snapshot, the dev plan runs again and protected settings are compared with the same revision
- **THEN** both plans report no changes and the comparison passes

#### Scenario: Manual change shows up as drift
- **GIVEN** someone changed a readable managed dev compute setting in the portal
- **WHEN** the next pull-request plan runs
- **THEN** the plan shows the change needed to restore the coded setting

#### Scenario: Drift outside the PR plan
- **GIVEN** an owner-managed resource changed or a protected setting was added, changed or removed
- **WHEN** the agent runs the private bootstrap snapshot check and protected configuration comparison
- **THEN** the affected check reports drift without revealing values and blocks unrelated changes

#### Scenario: An unmanaged grant is detected
- **GIVEN** a principal outside the expected inventory gains access at a managed scope or a relevant inherited grant changes
- **WHEN** the agent checks actual grants against the owner-reviewed inventory
- **THEN** the check reports the discrepancy even when the bootstrap plan has no changes
- **AND** incomplete enumeration cannot pass

#### Scenario: Confirmed drift can be repaired
- **GIVEN** the owner has identified the drift and reviewed a correction limited to restoring the intended configuration
- **WHEN** the explicitly authorized local agent applies the reviewed bootstrap correction, or the owner approves the corrective main deployment
- **THEN** the correction can proceed under the usual ownership and approval controls
- **AND** sign-off still requires a fresh clean bootstrap snapshot check, a clean dev plan and successful protected comparison after repair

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
The dev backend SHALL have no always-ready instances, scale to zero and cap its HTTP scale group at one instance. Its user-assigned identity SHALL have only the two storage data roles needed for table data and host and deployment blobs on the dev account. It SHALL have no additional management role.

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
- **GIVEN** a proposed change grants another role, changes the intended principal or scope, or raises the HTTP scale limit above one
- **WHEN** infrastructure checks run
- **THEN** they fail regardless of how the change is declared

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
- **THEN** the response is 200 within the cold-start budget stated in the Performance criteria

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
- **GIVEN** a pull request that changes infrastructure is merged to `main` and the protected deployment safeguard is independently cleared
- **WHEN** the main workflow reaches the apply step
- **THEN** it waits for the owner's approval of the `dev` environment
- **AND** it applies only after approval and successful safeguard checks

#### Scenario: Merge that touches neither infrastructure nor backend
- **GIVEN** a pull request that changes only Android files or documentation is merged to `main`
- **WHEN** CI runs on `main`
- **THEN** no dev deployment is started and no approval is requested

#### Scenario: Approval rejected
- **GIVEN** an apply is waiting for approval
- **WHEN** the owner rejects the deployment
- **THEN** no infrastructure change is made and no backend is deployed

#### Scenario: Apply from another branch refused
- **GIVEN** a workflow on another branch or a tag, including a tag named `main`, targets `dev`
- **WHEN** it runs
- **THEN** the environment refuses the deployment and no Azure sign-in for apply happens

#### Scenario: Two merges in quick succession
- **GIVEN** an apply of dev is running
- **WHEN** another merge to `main` triggers an apply
- **THEN** the second apply waits until the first finishes and is not cancelled midway

#### Scenario: Apply fails midway
- **GIVEN** an apply of dev fails after creating some resources
- **WHEN** the workflow ends
- **THEN** the workflow is marked failed, the backend is not deployed, and the next plan shows the remaining changes

### Requirement: Protected dev deployment cannot initialize established state
Protected deployment SHALL fail closed unless a separately approved safeguard, independently cleared for the exact workflow, tooling revision and target, prevents initialization of missing or zero-byte established dev state throughout backend access. Deployment approval SHALL NOT authorize initialization, recovery or manual unlock. Enabled deployments SHALL retain native locking and apply only the saved plan that passed policy in that run.

#### Scenario: Deployment lacks a matching cleared safeguard
- **GIVEN** separate design approval or applicable clearance is absent, stale, unverifiable or for a different workflow, tooling revision or target
- **WHEN** a protected deployment is triggered, even on `main` with owner approval, a verified initialization receipt, a passing read-only plan or a workflow or repository setting that requests deployment
- **THEN** it reports a bounded refusal before requesting the deploy identity's token or starting any Terraform command that can open the backend
- **AND** it takes no lease, changes no infrastructure, uploads no package and does not retry or use a different deployment path

#### Scenario: Established dev state disappears after preflight
- **GIVEN** a cleared deployment has verified established dev state and has the owner's deployment approval
- **WHEN** the current state blob disappears after preflight, before or during a backend access
- **THEN** the deployment stops without creating replacement state, taking an initialization lease, or continuing to apply or publish
- **AND** it preserves any surviving versions and requires separately approved recovery even if no history is visible

#### Scenario: Established dev state is truncated after preflight
- **GIVEN** a cleared deployment has verified established dev state and has the owner's deployment approval
- **WHEN** the current state blob becomes zero-byte after preflight, before or during a backend access
- **THEN** the deployment stops without replacing the zero-byte blob, taking an initialization lease, or continuing to apply or publish
- **AND** it preserves the blob and surviving versions for separately approved recovery

#### Scenario: Established dev state cannot be verified after preflight
- **GIVEN** a cleared deployment has verified established dev state and has the owner's deployment approval
- **WHEN** the current target or state can no longer be verified after preflight, before or during a backend access
- **THEN** the deployment stops without initializing or replacing state, taking an initialization lease, or continuing to apply or publish
- **AND** it preserves available evidence and history for diagnosis, with separate approval required for any recovery

#### Scenario: Guarded dev deployment uses the checked saved plan
- **GIVEN** the safeguard is independently cleared for the exact deployment, the owner approved `dev` from `main`, and the established state remains valid, including a versioned state with no resources
- **WHEN** the workflow plans and applies the dev change
- **THEN** it uses native state locking and applies exactly the saved plan that passed policy in that run
- **AND** it neither initializes state nor uses a read-only inspection plan for apply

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
Every pull request SHALL run formatting, validation, lint rules for Azure, a misconfiguration security scan and infrastructure tests that run without Azure access, for both the environment root and the bootstrap root. Any failure SHALL block merge.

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
The Android app SHALL keep working fully offline and signed out whether or not the dev backend exists or is reachable, and SHALL send no requests to it in this change.

#### Scenario: Backend down while using the app
- **GIVEN** the dev backend is stopped or unreachable
- **WHEN** the user launches and navigates the app offline and signed out
- **THEN** every screen works as before
- **AND** the app sends no request to the backend

### Requirement: Performance criteria
The backend SHALL meet these measurable criteria in dev: `GET /api/health` on a warm instance responds within 1,000 ms at the median measured from a GitHub-hosted CI runner (this includes the network distance to Sweden Central). The first call after scale-to-zero responds within 10 seconds (cold-start budget). The smoke check's retry window covers the cold-start budget. No user-facing flow in the Android app waits on the backend.

#### Scenario: Warm health latency measured
- **GIVEN** the backend has just answered a health call
- **WHEN** the smoke check sends ten more health calls
- **THEN** the median response time is reported in the workflow summary and is at most 1,000 ms

#### Scenario: Cold-start latency measured
- **GIVEN** the backend has scaled to zero
- **WHEN** the nightly cold-start probe calls `GET /api/health`
- **THEN** the response time is reported and a time above 10 seconds marks the probe failed
