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
- **WHEN** the owner inspects the state storage
- **THEN** an earlier version of the state file is available to restore

### Requirement: State foundation is bootstrapped once by the owner
The state storage and the CI identities SHALL be created by a separate, minimal infrastructure root that only the owner applies, with his own credentials. CI SHALL NOT be able to change this root's resources. The bootstrap root's own state SHALL also end up in the remote state storage, not on a local disk.

#### Scenario: First bootstrap on an empty subscription
- **GIVEN** none of the Denz resources exist
- **WHEN** the owner applies the bootstrap root with his own signed-in credentials
- **THEN** the shared resource group, the state storage, the dev resource group and the CI identities with their federated credentials and role assignments exist
- **AND** the bootstrap root's state is stored in the remote state storage afterwards

#### Scenario: Re-applying the bootstrap is a no-op
- **GIVEN** the bootstrap root was applied and nothing changed
- **WHEN** the owner plans the bootstrap root again
- **THEN** the plan shows no changes

#### Scenario: CI cannot modify the bootstrap resources
- **GIVEN** a CI identity signed in from a workflow run
- **WHEN** it tries to change the state storage, a CI identity, a federated credential or a role assignment in the shared resource group
- **THEN** Azure refuses the change with an authorisation error

### Requirement: Resources follow naming, tagging and region conventions
Every top-level Azure resource SHALL be named `<abbrev>-denz-<env>-<region>` (CAF abbreviation, optional purpose segment after `denz`), or the no-hyphen form (`stdenzdevswc`) where hyphens are not allowed. Child resources are exempt. `<env>` SHALL be `shared` for cross-environment resources. Every taggable resource SHALL carry `project=denz`, `env=<env>` and `managed-by=terraform`. Located resources SHALL be in `swedencentral` (`swc`).

#### Scenario: Dev resources are named and tagged
- **WHEN** the dev environment is planned
- **THEN** every planned resource name matches the naming pattern for env `dev` and region `swc`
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
- **WHEN** the bootstrap root is planned
- **THEN** the resources used by all environments (the shared resource group and the state storage) are named with env `shared`, for example `rg-denz-shared-swc`, and tagged `env=shared`
- **AND** the dev-specific resources it creates (the dev resource group and the dev CI identities) are named with env `dev` and tagged `env=dev`

#### Scenario: Child resources are exempt from the name pattern
- **GIVEN** a plan that contains containers, tables, role assignments and federated credentials
- **WHEN** the naming check runs
- **THEN** those child resources do not fail the check

### Requirement: Azure resources exist only through infrastructure code
All Denz Azure resources, role assignments and federated credentials SHALL be defined in infrastructure code in the repository. A plan of the dev environment against live Azure SHALL show no changes after a successful apply, so any manual change in the portal or CLI shows up as drift.

#### Scenario: No drift after apply
- **GIVEN** the latest `main` was applied to dev successfully
- **WHEN** a new plan of dev runs with no code changes
- **THEN** the plan reports no changes

#### Scenario: Manual change shows up as drift
- **GIVEN** someone changed a dev resource setting in the portal
- **WHEN** the next pull-request plan runs
- **THEN** the plan shows the change needed to restore the coded setting

### Requirement: Data storage accepts only Entra-authenticated encrypted traffic
The dev storage account SHALL reject shared-key and shared-key-signed SAS authorisation, SHALL refuse anonymous access to any container or blob, SHALL accept only HTTPS, and SHALL refuse TLS versions older than 1.2. Authorised Entra identities SHALL be able to use it.

#### Scenario: Shared-key request rejected
- **WHEN** a request to the dev storage account's table or blob endpoint is authorised with an account key
- **THEN** the request is refused with an authorisation error

#### Scenario: Plain HTTP refused
- **WHEN** a request is sent to the dev storage account over plain HTTP
- **THEN** the request is refused and no data is returned

#### Scenario: Old TLS refused
- **WHEN** a client connects to the dev storage account with TLS 1.0 or 1.1
- **THEN** the connection is refused

#### Scenario: Anonymous blob access refused
- **WHEN** an unauthenticated client requests the deployment package blob
- **THEN** the request is refused and the package is not returned

#### Scenario: Insecure storage setting is caught before merge
- **GIVEN** a pull request enables shared-key access, anonymous blob access, plain HTTP or a minimum TLS below 1.2 on any storage account
- **WHEN** the infrastructure checks run
- **THEN** the infrastructure check fails

### Requirement: Backend runtime scales to zero and holds least-privilege access
The dev backend SHALL run on a serverless plan that has no always-ready instances, so it costs nothing to run while idle, with a capped maximum scale-out. It SHALL run as its own user-assigned managed identity. That identity SHALL hold only the data roles the backend needs on the dev storage account (table data read/write and its own host and deployment storage), and no management-plane roles.

#### Scenario: Backend reaches table data with its identity
- **GIVEN** the dev backend is deployed
- **WHEN** it accesses the dev table service
- **THEN** the access succeeds using the backend's managed identity
- **AND** no connection string, key or secret appears in the backend's configuration

#### Scenario: Backend identity has no other access
- **WHEN** the role assignments of the backend's identity are listed
- **THEN** they contain only the storage data roles on the dev storage account
- **BUT** no role on any other resource and no management-plane role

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

#### Scenario: Plain HTTP is redirected without content
- **WHEN** a client sends `GET /api/health` over plain HTTP
- **THEN** the response redirects to the HTTPS URL
- **BUT** no health body is served over HTTP

#### Scenario: Old TLS is refused
- **WHEN** a client connects to the backend with TLS 1.0 or 1.1
- **THEN** the connection is refused

#### Scenario: Other methods are not served
- **WHEN** a client sends `POST /api/health`
- **THEN** the response is a 404 or 405 error and nothing is changed

#### Scenario: Unknown route
- **WHEN** a client requests an API path that does not exist
- **THEN** the response is 404 with no internal detail

#### Scenario: First call after idle
- **GIVEN** the backend has scaled to zero
- **WHEN** a client calls `GET /api/health`
- **THEN** the response is 200 within the cold-start budget stated in the Performance criteria

### Requirement: Backend publishing endpoints accept no basic credentials
The dev backend SHALL NOT accept FTP or basic-authentication publishing credentials. Code SHALL be deployable only by an Entra identity holding a deployment role on the app.

#### Scenario: Basic-auth publishing refused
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
- **WHEN** the dev and shared resource groups are listed after apply
- **THEN** neither contains an Application Insights component or a Log Analytics workspace

### Requirement: CI authenticates to Azure without stored secrets
Every workflow that talks to Azure SHALL sign in with a short-lived federated token issued to that workflow run. The repository and its environments SHALL hold no Azure client secret, certificate, storage key or connection string. Only non-secret identifiers (tenant, subscription, client ids) SHALL be configured.

#### Scenario: Azure sign-in from CI
- **WHEN** a pull-request plan or a main-branch apply signs in to Azure
- **THEN** it uses a federated token for that run and no stored secret

#### Scenario: Repository holds no Azure secrets
- **WHEN** the repository and environment secrets are listed
- **THEN** none of them is an Azure credential, key or connection string

#### Scenario: Token from another repository is refused
- **GIVEN** a workflow in a different repository or fork requests a token for a Denz CI identity
- **WHEN** it tries to sign in to Azure
- **THEN** Azure refuses the sign-in because no federated credential matches

### Requirement: Pull requests show the infrastructure plan with read-only access
Every pull request to `main` from the repository SHALL run a plan of the dev environment against live Azure, using an identity that can read but not change Azure resources, and SHALL show the plan in the pull request. A plan that fails SHALL fail the check. Pull requests from forks SHALL get no Azure access.

#### Scenario: Pull request touching infrastructure
- **GIVEN** a pull request changes files under `infra/`
- **WHEN** CI runs
- **THEN** a plan of dev is posted to the pull request listing the resources to add, change or destroy
- **AND** a later push to the same pull request updates that plan instead of adding another one

#### Scenario: Pull request not touching infrastructure
- **GIVEN** a pull request changes only Android files
- **WHEN** CI runs
- **THEN** the plan check still runs and reports no infrastructure changes

#### Scenario: Plan fails
- **GIVEN** a pull request contains infrastructure code that cannot be planned
- **WHEN** CI runs
- **THEN** the plan check fails and the error is visible in the pull request

#### Scenario: Plan identity cannot change Azure
- **GIVEN** the pull-request plan identity is signed in
- **WHEN** it attempts to create, change or delete a dev resource
- **THEN** Azure refuses the action with an authorisation error

#### Scenario: Pull request from a fork
- **GIVEN** a pull request comes from a fork
- **WHEN** CI runs
- **THEN** no Azure sign-in happens and the plan step is skipped with a visible note
- **AND** no plan output or Azure identifier from the live environment is posted

#### Scenario: Plan output keeps sensitive values hidden
- **WHEN** a plan is posted to a pull request
- **THEN** values marked sensitive appear redacted

### Requirement: Infrastructure changes are applied only from main with owner approval
Infrastructure changes SHALL be applied to dev only by a workflow on `main`, only after the owner approves the `dev` environment deployment, and only one apply at a time. A dev deployment SHALL start only when a push to `main` changes infrastructure code, backend code or the deployment workflow, or when the owner starts one manually. No pull-request, other-branch or manual local apply SHALL be possible with CI credentials.

#### Scenario: Merge to main waits for approval
- **GIVEN** a pull request that changes infrastructure is merged to `main`
- **WHEN** the main workflow reaches the apply step
- **THEN** it waits for the owner's approval of the `dev` environment
- **AND** it applies only after approval

#### Scenario: Merge that touches neither infrastructure nor backend
- **GIVEN** a pull request that changes only Android files or documentation is merged to `main`
- **WHEN** CI runs on `main`
- **THEN** no dev deployment is started and no approval is requested

#### Scenario: Approval rejected
- **GIVEN** an apply is waiting for approval
- **WHEN** the owner rejects the deployment
- **THEN** no infrastructure change is made and no backend is deployed

#### Scenario: Apply from another branch refused
- **GIVEN** a workflow on a branch other than `main` targets the `dev` environment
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

### Requirement: Infrastructure static checks and offline tests gate merges
Every pull request SHALL run formatting, validation, lint rules for Azure, a misconfiguration security scan and infrastructure tests that run without Azure access, for both the environment root and the bootstrap root. Any failure SHALL block merge.

#### Scenario: Unformatted infrastructure code
- **GIVEN** a pull request contains unformatted infrastructure code
- **WHEN** CI runs
- **THEN** the infrastructure static check fails and names the file

#### Scenario: Misconfiguration found by the scan
- **GIVEN** a pull request introduces a high or critical misconfiguration finding
- **WHEN** CI runs
- **THEN** the infrastructure static check fails and lists the finding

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

### Requirement: The API contract is committed and gated
The repository SHALL contain the backend's OpenAPI description, generated from the backend code. Every pull request SHALL fail when the committed description differs from what the code generates, when the description breaks the lint ruleset, or when it contains a breaking change against `main`'s description, unless the pull request is explicitly marked as an intended breaking change.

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
- **WHEN** the committed description is read
- **THEN** it describes `GET /api/health` with its 200 and 503 responses and their bodies, and requires no security scheme for it

### Requirement: Only the dev environment exists
This change SHALL create the dev environment only. No prod resources SHALL be planned or created. Environment-specific values SHALL be kept separate so a prod environment of the same shape can be added later without changing dev.

#### Scenario: Dev plan contains only dev resources
- **WHEN** the dev environment is planned
- **THEN** every planned resource is tagged `env=dev`

#### Scenario: No prod resources in Azure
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
