# Infrastructure verification

`infra/` manages dev compute. `infra/bootstrap/` contains owner-managed resource groups, identities, access controls, storage and the customer tenant. `infra/identity/` contains the app registrations in that tenant, planned and applied only by the [owner runbook](owner/README.md#customer-tenant-and-identity). Run the following from the repository root without Azure credentials. Use the pinned tool versions in [`docs/dev/setup.md`](../docs/dev/setup.md).

```powershell
terraform -chdir=infra fmt -check -recursive
foreach ($root in 'infra', 'infra/bootstrap', 'infra/identity') {
    terraform "-chdir=$root" init -backend=false -input=false -lockfile=readonly
    terraform "-chdir=$root" validate
    terraform "-chdir=$root" test
}
tflint --chdir=infra --init
tflint --chdir=infra --config "$PWD/infra/.tflint.hcl" '--var-file=env/dev.tfvars'
tflint --chdir=infra/bootstrap --config "$PWD/infra/.tflint.hcl"
tflint --chdir=infra/identity --config "$PWD/infra/.tflint.hcl" '--var-file=env/dev.tfvars'
pwsh -NoProfile -File infra/identity/scripts/test-check-user-flow.ps1
pwsh -NoProfile -File infra/policy/forbidden-resources.ps1
pwsh -NoProfile -File infra/policy/test-policy.ps1
pwsh -NoProfile -File infra/policy/test-authority.ps1 -CheckPlanPolicy
pwsh -NoProfile -File infra/policy/test-mutations.ps1
trivy config --misconfig-scanners terraform --severity HIGH,CRITICAL --exit-code 1 --skip-dirs '**/.terraform' --tf-vars infra/env/dev.tfvars infra
trivy fs --config trivy.yaml --scanners misconfig .
pwsh -NoProfile -File infra/policy/test-scanners.ps1
```

Use `powershell.exe` instead of `pwsh` to repeat the source, plan, authority and mutation suites on Windows PowerShell 5.1. `test-scanners.ps1` uses PowerShell 7.4+. With `jq` and PowerShell on `PATH`, run `bash infra/policy/test-plan-workflow.sh` and `bash backend/scripts/test-deploy-workflow.sh` (Git Bash on Windows). These scripts invoke extracted workflow steps with local command stand-ins. For a network-free scanner run with pre-populated caches, set `TRIVY_SKIP_CHECK_UPDATE=true`, `TRIVY_SKIP_DB_UPDATE=true`, `TRIVY_OFFLINE_SCAN=true`, `TRIVY_SKIP_VERSION_CHECK=true` and `TRIVY_DISABLE_TELEMETRY=true`.

A change to the owner tooling also needs `pwsh -NoProfile -File infra/owner/test-owner.ps1`, run in a disposable source-only copy, on both Windows and Linux until CI runs it.

## Coverage and exceptions

- The identity root's plan policy (`plan-check.ps1 -Environment identity`) allows only the resources of the two secretless registrations. `forbidden-resources.ps1` rejects app passwords, certificates and redirect URIs other than `msauth://dk.rohden.denz/`. `identity.tftest.hcl` covers the settings with a mocked provider, so no check needs access to the customer tenant.
- TFLint checks typed AzureRM resources, including required tags. Terraform mock tests and the plan gate check tags, naming and location on ARM resources that use AzAPI. The source check recognizes literal monitoring types and keys; plan policy checks evaluated names, rejects indeterminate names, and checks unchanged resources too. The authority suite checks both roots' full mocked resource and data-source inventories.
- The dedicated `trivy config` scan and the repository `trivy fs --config trivy.yaml .` scan use the dev inputs and exclude infrastructure `.terraform` caches. Synthetic plans use `.json.fixture` so Trivy doesn't mistake them for deployment inputs. `test-scanners.ps1` proves both scanner entry points reject a separate typed storage account with public networking, insecure transport and old TLS. Use Trivy 0.77.0 for both entry points.
- Trivy does not prove the controls inside the generic AzAPI bodies for `stdenzsharedswc` and `stdenzdevswc`. Bootstrap `storage_posture` asserts the body of **each** account, including disabled shared keys and anonymous blobs, OAuth default, HTTPS-only and TLS 1.2. `test-mutations.ps1` weakens each control on each account and requires the assertion to fail. The authority inventory rejects additional writers. No `AVD-AZU-0012` suppression is present: neither scan reports it for these AzAPI declarations. The conditional exception and its expiry therefore do not apply. The public network endpoint remains reachable; the listed authorization and transport controls limit access.

## Plan and deployment boundaries

Dev `infra/bootstrap` and `infra` are applied from a Windows or Linux machine under the owner's sign-in with `pwsh -NoProfile -File infra/apply-dev.ps1` ([owner runbook](owner/README.md#apply-dev-infrastructure)); `deploy-dev` also applies `infra` from `main`. The command has no production target: production changes only through a pipeline.

Eligible same-repository PRs to `main` get a read-only dev plan even for Android-only changes. The required `infra-plan` job succeeds only after the read-only plan and the separate PR comment job both succeed. The comment job validates the transferred verdict, action names, addresses, and counts before posting. Forks and Dependabot runs get offline checks and a visible skip from `infra-plan`, without either privileged job running. Readable dev compute drift is in scope; owner-managed bootstrap and protected live settings require separate owner verification.

Both workflows require the established `tfstate-dev/dev.tfstate` blob before backend initialization. The preflight uses Entra and reports the same owner-verification failure for absent and unreadable state. The two local workflow scripts simulate these outcomes and assert that no Terraform command runs; the deploy script also checks that publication is skipped. A live failure is handled through the [owner runbook](owner/README.md).

Only the exact `refs/heads/main` branch can run the protected `dev` deployment. The owner approves it in GitHub. The `deploy-dev` concurrency group does not interrupt active runs and uses [`queue: max`](https://docs.github.com/en/actions/how-tos/write-workflows/choose-when-workflows-run/control-workflow-concurrency#example-queueing-multiple-pending-runs), which allows up to 100 pending runs. The job validates and checks a fresh plan, then applies that same private file before publishing. A partial failure leaves Terraform's remote state for the next plan and stops backend publication. Offline simulations verify workflow configuration and plan handling; Azure role enforcement, hosted approvals, and queue scheduling require separate verification.
