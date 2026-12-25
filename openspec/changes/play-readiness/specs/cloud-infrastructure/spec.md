# Spec Delta

## ADDED Requirements

### Requirement: The production pipeline runs only from main after the owner's approval
The production pipeline SHALL run only when started for `main` and SHALL wait for the owner's approval in the GitHub UI, one run at a time. It SHALL apply only saved plans that passed the infrastructure policy in that run, and SHALL use no stored secret. Agents SHALL NOT approve runs.

#### Scenario: A run waits for the owner
- **GIVEN** the pipeline was started for `main`
- **WHEN** it reaches the production environment
- **THEN** it waits, and changes nothing in production until the owner approves that run

#### Scenario: The owner rejects a run
- **GIVEN** a run is waiting for approval
- **WHEN** the owner rejects it
- **THEN** no infrastructure is changed and no backend is deployed

#### Scenario: Another branch, a tag or a pull request
- **GIVEN** the pipeline is started for another branch or a tag, or a pull request tries to use its production rights
- **WHEN** the run starts
- **THEN** it is refused before any Azure sign-in with rights to change production

#### Scenario: The plan breaks a policy
- **GIVEN** a production plan with an insecure setting, a forbidden or unknown resource type, or a name, tag or scope of another environment
- **WHEN** the policy check runs
- **THEN** the run fails before anything is applied

#### Scenario: Established production state is missing or damaged
- **GIVEN** production state was established and is now missing, empty or unreadable
- **WHEN** a run is about to plan
- **THEN** it stops, creates no new state and changes no resource

#### Scenario: A run fails partway
- **GIVEN** a run changed some resources and then failed
- **WHEN** the run ends
- **THEN** it is marked failed and its later steps, including the backend deployment, do not run
- **AND** the next run plans only what is left and needs its own approval

#### Scenario: Two runs are started
- **GIVEN** a production run is applying
- **WHEN** a second run is started
- **THEN** the second run waits until the first has finished and does not cancel it

#### Scenario: Output stays redacted
- **GIVEN** a production plan or failure that contains identifiers, sensitive values or raw diagnostics
- **WHEN** the pipeline reports it
- **THEN** logs, summaries and artifacts contain only a bounded, redacted summary or a safe failure category

### Requirement: Production state is kept apart from dev and from the owner
Production state SHALL be kept in its own storage, separate from the storage that holds dev state. Only identities of the production pipeline and its read-only plan SHALL hold a data role on it. The owner's normal sign-in, the dev identities and the backend identities SHALL hold none.

#### Scenario: The owner's normal sign-in is refused
- **GIVEN** the owner is signed in as usual
- **WHEN** that sign-in tries to read or write production state
- **THEN** the request is refused with an authorisation error

#### Scenario: A dev identity is refused
- **GIVEN** the dev plan, dev deployment or a backend identity is signed in
- **WHEN** it tries to read or write production state
- **THEN** the request is refused with an authorisation error

#### Scenario: A forbidden grant is caught before merge
- **GIVEN** a pull request that gives the owner, a dev identity or a backend identity a data role on the production state storage, or that places production state in the storage of dev state
- **WHEN** the infrastructure checks run
- **THEN** the infrastructure check fails

### Requirement: Dev and production are separate environments
Denz SHALL have a dev and a production environment of the same shape and security posture, each with its own resource group, storage, identities, customer tenant and state. No plan for one environment SHALL contain a resource of the other, and no identity of one SHALL have rights in the other.

#### Scenario: Dev plan contains only dev resources
- **GIVEN** the dev compute root
- **WHEN** the dev environment is planned
- **THEN** every taggable resource is tagged `env=dev` and no production resource is present

#### Scenario: Production plan contains only production resources
- **GIVEN** a production root
- **WHEN** production is planned
- **THEN** every taggable resource is tagged `env=prod` and no dev or shared resource is present

#### Scenario: Only the known resource groups exist
- **GIVEN** both environments have been applied
- **WHEN** the subscription's Denz resource groups are listed
- **THEN** only `rg-denz-shared-swc`, `rg-denz-dev-swc` and `rg-denz-prod-swc` exist

#### Scenario: An identity reaches into the other environment
- **GIVEN** a CI or backend identity of one environment
- **WHEN** it tries to read data or change a resource in the other environment
- **THEN** Azure refuses the request with an authorisation error

## MODIFIED Requirements

### Requirement: Resources follow naming, tagging and region conventions
Top-level regional resources SHALL use `<abbrev>-denz-<env>-<region>` (CAF abbreviation, purpose after `denz` only for repeated types), or the no-hyphen form where required. Child and access-control resources are exempt from naming. `<env>` SHALL be `shared` for cross-environment resources. Every taggable resource SHALL carry `project=denz`, `env=<env>` and `managed-by=terraform`. Regional resources SHALL be in `swedencentral` (`swc`). Only customer tenants are exempt from name and region.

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
- **GIVEN** the foundation plan of an environment contains that environment's customer tenant with its reviewed name (`ciamdenzdeveu` for dev, `ciamdenzprodeu` for production), data location `Europe` and the required tags
- **WHEN** the naming and region checks run
- **THEN** they accept it

#### Scenario: The tenant exception cannot spread
- **GIVEN** a plan with a second customer tenant, the tenant name of another environment, any other tenant name, another address or data location, missing tags, or another resource type that uses the exception
- **WHEN** the naming and region checks run
- **THEN** the infrastructure check fails and names the resource

### Requirement: Production infrastructure changes only through a pipeline
Production infrastructure, including access rights, its state storage and app registrations, SHALL be changed only by a pipeline running from `main` after the owner's approval. The local dev command SHALL have no production target. An emergency state restore SHALL keep its own procedure.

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

#### Scenario: Access rights or app registrations change in production
- **GIVEN** a merged change to a production access right, to the production state storage or to a production app registration
- **WHEN** the change is applied
- **THEN** the pipeline applies it after the owner's approval, like any other production change
- **BUT** a yes to a local dev plan or an approval of a dev deployment does not cover it

## REMOVED Requirements

### Requirement: Only the dev environment exists
**Reason**: This change creates the production environment, so the rule that no production resource may exist no longer holds.
**Migration**: "Dev and production are separate environments" replaces it. It keeps the check that a dev plan contains only dev resources and adds `rg-denz-prod-swc` to the known resource groups.
