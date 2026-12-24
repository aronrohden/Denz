# Spec Delta

## MODIFIED Requirements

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
