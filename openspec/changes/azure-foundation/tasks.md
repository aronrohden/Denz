# Tasks

## 1. The backend builds and answers `GET /api/health` locally from Azurite, and its unit and emulator tests are green locally and in CI

- [ ] 1.1 Install the .NET 10 SDK and Azurite and record their Windows install steps in `AGENTS.md`, replacing "not yet installed" for the .NET 10 SDK. Verify `dotnet --version` reports 10.x and Azurite starts as documented
- [ ] 1.2 Create the `backend/` solution per design D1/D8: `src/Denz.Api` (isolated worker, .NET 10), `tests/Denz.Api.Tests` (xUnit), the git-ignored `local.settings.json`, and `local.settings.sample.json` using the development storage account. Pin package versions. Verify `dotnet build backend` succeeds and `dotnet test backend` finds the test project
- [ ] 1.3 Deliver storage access configuration per design D8 (`TableServiceClientFactory`): managed-identity client from `DenzStorage__tableServiceUri`, `__credential` and `__clientId`, a connection string otherwise, and invalid or missing configuration reported as unavailable instead of crashing. Driven first by unit tests for each configuration case
- [ ] 1.4 Deliver the table probe per design D6: point read of the never-existing `health`/`probe` entity, "entity not found" meaning ok, and table missing, authorisation failure, network failure or the 2 s timeout meaning unavailable. Driven first by Azurite integration tests. The test fixture starts Azurite when nothing listens on the default ports (design D14)
- [ ] 1.5 Deliver the "Health endpoint reports backend and storage status over HTTPS" requirement's response contract (`cloud-infrastructure`): anonymous `GET /api/health`, 200 `ok`/`ok` or 503 `degraded`/`unavailable`, `version` from the informational version (`dev` locally, the commit when built with the SHA), `Cache-Control: no-store`, JSON content type, and no exception detail, account name or identity id in any response. Driven first by unit tests with a fake probe, including probe exception and timeout
- [ ] 1.6 Add `.github/workflows/backend.yml` with the `backend-test` job per design D12 (`app-shell` CI conventions, .NET 10 setup, Azurite service container). Verify the "Backend tests gate merges" scenarios: green on the PR, and red with a deliberately failing test
- [ ] 1.7 Add `backend-test` to `main` branch protection's required checks once green, list it in testing.md "Required checks now", and add `dotnet test backend` to the `AGENTS.md` commands. Verify with `gh` that branch protection lists it
- [ ] 1.8 Run `dotnet test backend` and confirm it passes with no Azure sign-in

## 2. The committed OpenAPI description always matches the backend, passes lint and blocks unmarked breaking changes

- [ ] 2.1 (owner) Get the owner's approval for `Microsoft.Azure.Functions.Worker.Extensions.OpenApi` as recorded in design D8/D9, and record the decision in the PR description. If the owner rejects it, stop and run `/opsx-update` for the contract-first fallback before continuing this slice
- [ ] 2.2 Install Azure Functions Core Tools v4, Spectral CLI and oasdiff and record their Windows install steps in `AGENTS.md`. Verify each tool's version command works as documented
- [ ] 2.3 Deliver the "Health is described" scenario of the "The API contract is committed and gated" requirement: OpenAPI attributes on the health function (200 and 503 bodies, no security scheme), `backend/scripts/update-openapi.ps1` generating the normalised `backend/openapi/denz-api.json` per design D9, and the committed file. Verify that running the script twice gives no diff and that the file describes both responses
- [ ] 2.4 Add `backend/.spectral.yaml` per design D9, and the `backend-contract` job in `backend.yml`: regenerate and compare with the committed file, Spectral lint, oasdiff breaking check against `main` with the `api-breaking-change` label override, and the local host HTTP smoke with `backend/scripts/smoke-health.ps1` against Azurite (route, GET only, unknown route 404 without detail, JSON, 200 and 503). Verify each "API contract" scenario on the PR with deliberate drift, a lint violation, a removed response field with and without the label, and a clean run
- [ ] 2.5 Hide the OpenAPI document and UI endpoints outside local development per design D7/D9. Verify with a host-level test that they are not served when the hide settings are present
- [ ] 2.6 Add `backend-contract` to `main` branch protection's required checks once green, list it in testing.md "Required checks now", and add the OpenAPI update and Spectral commands to `AGENTS.md`. Verify with `gh` that branch protection lists it
- [ ] 2.7 Run `dotnet test backend` and `backend/scripts/update-openapi.ps1`, then confirm the tests pass and `git status` shows no change to `backend/openapi/denz-api.json`

## 3. The state bootstrap root is defined, passes offline tests, and every PR runs the infrastructure static checks

- [ ] 3.1 Install tflint with the azurerm ruleset and Trivy, and record their Windows install steps in `AGENTS.md`. Verify `tflint --version` and `trivy --version` work as documented
- [ ] 3.2 Deliver the bootstrap root under `infra/bootstrap/` per design D2/D3/D4, test-first with `infra/bootstrap/tests/*.tftest.hcl` (`mock_provider`). Cover:
  - the "Remote infrastructure state is secretless and protected" posture: shared key off, OAuth default, no public nested items, HTTPS only, TLS 1.2, versioning, soft delete, `prevent_destroy`.
  - separate `tfstate-bootstrap` and `tfstate-dev` containers.
  - `rg-denz-shared-swc` and `stdenzsharedswc` named and tagged `env=shared`; `rg-denz-dev-swc` and the CI identities named and tagged `env=dev` (design D3).
  - CI identities in the shared resource group, with federated credentials whose issuer, audience and exact subjects are asserted.
  - the D4 role table, including the ABAC condition limited to the two data roles.
  - the git-ignored local backend override for the first run.

  Verify that the bootstrap tests pass offline and that a deliberately wrong subject or role fails them
- [ ] 3.3 Add the infrastructure static gates per design D11: `infra/.tflint.hcl` with `azurerm_resource_missing_tags`, `infra/.trivyignore` with justified entries only, and the `infra/policy` forbidden-resource scan (Application Insights, Log Analytics, diagnostic settings, `APPLICATIONINSIGHTS_` settings). Verify the "Monitoring resource is caught", "A resource without the required tags is caught" and "Insecure storage setting is caught before merge" scenarios with deliberate violations
- [ ] 3.4 Add `.github/workflows/infra.yml` with the `infra-static` job per design D12: fmt, `init -backend=false`, validate, test, tflint, Trivy and the forbidden-resource scan for `infra` and `infra/bootstrap`, with no Azure access. Verify the "Infrastructure static checks and offline tests gate merges" scenarios: green on the PR, and red with unformatted code and with a HIGH Trivy finding
- [ ] 3.5 Add `infra-static` to `main` branch protection's required checks once green, list it in testing.md "Required checks now", and add the infrastructure commands from design D14 to `AGENTS.md`. Verify with `gh` that branch protection lists it
- [ ] 3.6 Run `terraform -chdir=infra/bootstrap fmt -check -recursive`, `terraform -chdir=infra/bootstrap validate` and `terraform -chdir=infra/bootstrap test` and confirm all pass

## 4. The owner has bootstrapped remote state and the CI identities, and the GitHub `dev` environment exists with owner approval and no secrets

- [ ] 4.1 Document the owner bootstrap procedure in `AGENTS.md` per design D4: sign in with az to tenant rohdenfamily and subscription `6a803e98-cebf-4e80-abac-1dc32db85b80`, check name availability for `stdenzsharedswc`, `stdenzdevswc` and `func-denz-dev-swc`, apply with the local backend override, migrate state, then delete the override and local state. Also record the rule that agents never approve `dev` deployments. Verify the procedure against the bootstrap code by running the plan step with the owner signed in
- [ ] 4.2 (owner) Run the one-time bootstrap apply with the owner's own credentials and migrate its state into `tfstate-bootstrap`. Verify the "First bootstrap on an empty subscription" and "Re-applying the bootstrap is a no-op" scenarios with a second plan showing no changes, and that no local state or override file remains in `git status`
- [ ] 4.3 Verify the state storage posture live and record the results in the PR: shared-key and anonymous requests to the state account are refused, the owner can list state versions, and the plan identity cannot write to `tfstate-dev` or read `tfstate-bootstrap`
- [ ] 4.4 (owner) Create the GitHub `dev` environment with required reviewer `aronrohden` and a `main`-only deployment branch policy, and set the repository variables `AZURE_TENANT_ID`, `AZURE_SUBSCRIPTION_ID` and `AZURE_CLIENT_ID_PLAN` and the environment variable `AZURE_CLIENT_ID_DEPLOY` with `gh` per design D12. Verify with `gh` that the environment rules exist and that the repository and environment secrets lists contain no Azure credentials
- [ ] 4.5 Run `terraform -chdir=infra/bootstrap test` and a bootstrap plan with owner credentials, and confirm the tests pass and the plan shows no changes

## 5. Every pull request shows a read-only plan of the dev environment, tested offline for naming, tags and the secretless posture

- [ ] 5.1 Deliver the environment root under `infra/` per design D2/D3/D5/D6/D7, test-first with `infra/tests/*.tftest.hcl` (`mock_provider`). Cover:
  - the "Resources follow naming, tagging and region conventions", "Data storage accepts only Entra-authenticated encrypted traffic" and "Backend publishing endpoints accept no basic credentials" requirements.
  - the "Backend runtime scales to zero and holds least-privilege access" requirement: FC1, .NET 10 isolated, 512 MB, lowest allowed max instances, no always-ready instances, user-assigned identity, exactly two role assignments scoped to `stdenzdevswc`.
  - the identity-based app settings with no connection string, key or monitoring setting.
  - the private `deploymentpackage` container and the `health` table created through the management plane.
  - the location validation.

  Verify that the tests pass offline and that a deliberate always-ready block, a monitoring connection string or a third role assignment fails them
- [ ] 5.2 Deliver `infra/policy/plan-check.ps1` per design D11 (PowerShell 5.1 and pwsh compatible): fail on wrong location, missing tags, top-level names outside the pattern and forbidden types in a plan JSON, while child resources (containers, tables, role assignments, federated credentials) pass the naming rule. Driven first by test fixtures (saved plan JSON samples) run from `infra-static`
- [ ] 5.3 Add the `infra-plan` job to `infra.yml` per design D12, covering the "Pull requests show the infrastructure plan with read-only access" requirement:
  - OIDC sign-in with the plan identity and `plan -lock=false` with `env/dev.tfvars`.
  - `plan-check.ps1` against the plan.
  - one sticky PR comment updated on each push.
  - failure on plan errors.
  - Azure steps skipped with a notice for fork PRs.

  Verify on the PR that the comment shows the dev resources to add, that a second push updates the same comment, that a deliberately broken plan fails the check, and that an attempt by the plan identity to create a resource is refused (recorded in the PR)
- [ ] 5.4 Resolve the plan-refresh permission risk from design Risks: confirm whether the plan identity's read-only roles are enough to refresh the dev resources, and whether the pinned provider stores storage keys in state. Record both results in the PR. If extra read-only roles are needed, add them in the bootstrap root with tests and have the owner apply them
- [ ] 5.5 Add `infra-plan` to `main` branch protection's required checks once green and list it in testing.md "Required checks now". Verify with `gh` that branch protection lists it
- [ ] 5.6 Run `terraform -chdir=infra fmt -check -recursive`, `terraform -chdir=infra validate` and `terraform -chdir=infra test` and confirm all pass

## 6. Deployments to dev run only from `main` after owner approval, with live health, posture and latency checks and a nightly cold-start probe

- [ ] 6.1 Extend `backend/scripts/smoke-health.ps1` per design D13 for live use:
  - retry with backoff for up to 60 s.
  - require 200 with `storage` `ok` and `version` equal to the commit.
  - report the median of 10 warm calls against the 1,000 ms budget.
  - check that plain HTTP redirects without a health body, that TLS 1.1 is refused, and that `POST` is not served.

  Verify locally against the Azurite-backed host for the parts that do not need Azure
- [ ] 6.2 Add `.github/workflows/deploy-dev.yml` with the `deploy-dev` job per design D12, covering the "Infrastructure changes are applied only from main with owner approval" and "Backend is deployed from main and smoke-checked" requirements:
  - `environment: dev`, deploy-identity OIDC sign-in, `concurrency` without cancel.
  - triggered by pushes to `main` that change `infra/`, `backend/` or the deploy workflow, and manually; Android-only merges start no deployment.
  - plan shown in the job summary, then apply.
  - backend published with the commit SHA and deployed to Flex.
  - live health smoke and the D13 posture checks: key-signed request refused, anonymous blob refused, plain HTTP refused, basic-auth publishing refused, no monitoring resources.
  - no backend deployment when the apply fails.

  Verify the "Apply from another branch refused" scenario before merge: a manual run from the PR branch is refused by the `dev` environment's branch policy, with no Azure sign-in
- [ ] 6.3 Add `.github/workflows/backend-nightly.yml` with the `backend-coldstart` job per design D12 (scheduled and manual, no Azure sign-in, timed anonymous health call against `vars.DENZ_DEV_API_BASE_URL`, failing above 10 s, time written to the job summary). This covers the "Performance criteria" requirement's cold-start scenario. Verify that a run without the variable set fails with a clear message rather than passing silently
- [ ] 6.4 Confirm that `main` branch protection lists the Android checks plus `infra-static`, `infra-plan`, `backend-test` and `backend-contract`, that the Android checks are green on the PR with no Android code changed (the "Backend down while using the app" scenario, design D15), that testing.md "Required checks now" matches, and that `AGENTS.md` lists every installed toolchain, the owner procedure, the agent no-approval rule and every command from design D14. Verify with `gh` and by running each documented local command once
- [ ] 6.5 Run `terraform -chdir=infra fmt -check -recursive`, `terraform -chdir=infra validate`, `terraform -chdir=infra test`, `terraform -chdir=infra/bootstrap test` and `dotnet test backend`, confirm all pass and all required CI checks are green on the PR, and update the PR through the `create-pr` skill with the owner bootstrap summary and the approved cost estimate reference

## 7. After the owner merges and approves, dev is live: health returns 200 over HTTPS, posture checks pass, there is no drift and latencies are recorded

- [ ] 7.1 (owner) Merge the PR and approve the first `dev` deployment in the GitHub UI. Verify that the run waited for approval, that apply, deploy and smoke succeeded, and that `GET /api/health` over HTTPS returns 200 with `storage` `ok` and the merge commit as `version`
- [ ] 7.2 Set the repository variable `DENZ_DEV_API_BASE_URL` from the Terraform health URL output with `gh` and document it in `AGENTS.md` (through a small follow-up PR if `AGENTS.md` needs the value). Verify with `gh` that the variable matches the output, and trigger `backend-coldstart` manually after an idle period to record the cold-start time
- [ ] 7.3 Verify the approval and drift controls and record the results in a PR comment: a rejected approval on a manual `deploy-dev` run makes no change, and a fresh plan of dev shows no changes (the "No drift after apply" scenario)
- [ ] 7.4 Verify the deployed foundation against the spec and record the results in a PR comment:
  - only `rg-denz-shared-swc` and `rg-denz-dev-swc` exist for Denz.
  - every resource has the required tags.
  - neither resource group contains Application Insights or Log Analytics.
  - the backend identity's role assignments are exactly the two storage data roles.
  - the backend's instance-count platform metric is zero after an idle period (the "Idle backend runs no instances" scenario).
  - repository and environment secrets contain no Azure credentials.
  - the measured warm median and cold-start time.
- [ ] 7.5 Deliver the security review per `docs/foundation/security.md`, run by a reviewer separate from the implementer: map each threat in design.md's Security section to its mitigation and the test that proves it, check untrusted-input validation, secrets and personal data in code/logs/fixtures, permissions, exported components and RBAC, and new dependencies and actions, and confirm `security-scan`, `dependency-review` and `codeql` are green with no new suppression. Also add `csharp` to the CodeQL matrix (with the .NET build step), the `nuget` and `terraform` ecosystems to `.github/dependabot.yml`, and NuGet lock files so Trivy reads real versions. Record findings with severity, status and evidence in the PR body; an open HIGH or CRITICAL finding blocks the PR. Verified by the findings table in the PR and the green scan checks
- [ ] 7.6 Run `terraform -chdir=infra test`, `terraform -chdir=infra/bootstrap test` and `dotnet test backend` on `main` and confirm all pass

## Workflow follow-up

- `sign-in` and `sync` build on this change. `sync` reuses the storage client factory and adds its own tables and endpoints to the committed OpenAPI description.
- Archive the change after the first `dev` deployment has passed its smoke checks and the results are recorded.

