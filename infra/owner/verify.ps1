#Requires -Version 7.4
param(
    [Parameter(Mandatory)][ValidateSet('Preflight','PrepareLocal','PrepareMigration','VerifyMigration','CleanMigration',
        'VerifyDevState','InitializeDevState','StateStorage','Recovery','Lock','NoStateRole','Grants','GitHub','Protected','Package')]
    [string]$Check,
    [string]$Revision,
    [string]$RunId,
    [string]$ReviewedInventory,
    [string]$BypassEvidence,
    [string]$DisposableBlob,
    [string]$RolelessConfig,
    [string]$CorrectionCheckout,
    [string]$CorrectionRevision,
    [switch]$BeforeIdentifiers,
    [switch]$BeforeDeployment,
    [switch]$FoundationOnly
)

. "$PSScriptRoot/requests.ps1"
. "$PSScriptRoot/bootstrap-state.ps1"
. "$PSScriptRoot/storage-verification.ps1"
. "$PSScriptRoot/grants.ps1"
. "$PSScriptRoot/protected-settings.ps1"
. "$PSScriptRoot/github-configuration.ps1"
. "$PSScriptRoot/package-verification.ps1"

function Assert-OwnerShell {
    $unsafe = @(Get-ChildItem Env: | Where-Object Name -Match '^(ARM_|AZAPI_|TF_(CLI_ARGS|LOG|DATA_DIR|WORKSPACE|VAR_|CLOUD_|CLI_CONFIG_FILE)|AZURE_HTTP_USER_AGENT|GH_(DEBUG|HOST|REPO)|GITHUB_ACTIONS$)')
    if ($unsafe.Count) { throw 'Unsafe authentication or tooling overrides.' }
}

function Assert-RevisionCheckout {
    param([string]$Commit, [string]$InfraRoot = $infra)
    $head = & git -C $InfraRoot rev-parse --verify HEAD 2>$null
    if ($LASTEXITCODE -or $head -cne $Commit) { throw 'Expected a checkout of the applied revision.' }
    $dirty = & git --no-optional-locks -C $InfraRoot status --porcelain --untracked-files=all 2>$null
    if ($LASTEXITCODE -or $dirty) { throw 'Infrastructure checkout has local changes.' }
    foreach ($root in $InfraRoot,"$InfraRoot/bootstrap") {
        if (@(Get-BootstrapLocalFile $root).Count -or @(Get-ChildItem -LiteralPath $root -Force -File |
                Where-Object Name -Match '^(terraform\.tfvars(\.json)?|.*\.auto\.tfvars(\.json)?)$').Count) {
            throw 'Unexpected infrastructure files.'
        }
    }
}

function Invoke-OwnerCheck {
    param([string]$Check, [Collections.IDictionary]$Options, [ref]$ExitCode)
    $ErrorActionPreference = 'Stop'
    $PSNativeCommandUseErrorActionPreference = $false
    $ProgressPreference = 'SilentlyContinue'
    $VerbosePreference = 'SilentlyContinue'
    $DebugPreference = 'SilentlyContinue'
    $transport = $null
    $ExitCode.Value = 1
    $bootstrapRoot = Join-Path $infra 'bootstrap'
    $revision = $Options.Revision
    $runId = $Options.RunId
    try {
    Assert-OwnerShell
    if ($Check -ne 'GitHub' -or !$Options.BeforeIdentifiers) { $transport = Connect-Owner }
    switch ($Check) {
        'Preflight' { Assert-BootstrapPreflight $transport }
        'PrepareLocal' {
            Assert-BootstrapPreflight $transport
            Set-BootstrapOverride $bootstrapRoot
        }
        'PrepareMigration' { Set-BootstrapOverride $bootstrapRoot -Remove }
        'VerifyMigration' { Assert-MigratedState $transport $bootstrapRoot }
        'CleanMigration' {
            if ((Test-Path -LiteralPath "$infra/.terraform/terraform.tfstate") -or
                (Test-Path -LiteralPath "$infra/.terraform/environment")) { Assert-DefaultWorkspace $infra }
            Assert-MigratedState $transport $bootstrapRoot -Clean
        }
        'VerifyDevState' { Initialize-DevState $transport }
        'InitializeDevState' { Initialize-DevState $transport -FirstInitialization }
        'StateStorage' {
            Assert-StateStorage $transport
            'State ARM policy disables shared keys; no signed request was made. State privacy, transport and shared inventory verified.'
        }
        'Recovery' { Assert-StateRecovery $transport $Options.DisposableBlob }
        'Lock' { Assert-StateLock $transport $Options.DisposableBlob }
        'NoStateRole' {
            $url = "$stateOrigin/tfstate-dev/dev.tfstate"
            $before = Read-BlobProperty $transport $url
            $previous = $env:AZURE_CONFIG_DIR
            $roleless = $null
            try {
                $env:AZURE_CONFIG_DIR = (Resolve-Path -LiteralPath $Options.RolelessConfig).Path
                $roleless = Connect-Owner
                if ($roleless.Owner -eq $transport.Owner) { throw 'Use a separate Entra identity for the denial.' }
                Assert-EntraStateDenial $roleless
            }
            finally {
                $env:AZURE_CONFIG_DIR = $previous
                if ($roleless) {
                    $roleless.Deadline.Dispose()
                    $roleless.Client.Dispose()
                }
            }
            Assert-BlobUnchanged $before (Read-BlobProperty $transport $url)
        }
        'Grants' {
            $baseline = Read-OwnerJson ([IO.File]::ReadAllText((Resolve-Path -LiteralPath $Options.ReviewedInventory).Path))
            Assert-DenzGrantInventory $transport $baseline (Get-DenzPrincipal $transport) -FoundationOnly:($Options.FoundationOnly -eq $true)
            Assert-DenzFederation $transport
        }
        'GitHub' {
            $principals = if ($Options.BeforeIdentifiers) { @{} } else { Get-DenzPrincipal $transport }
            $evidence = if ($Options.BypassEvidence) { [IO.File]::ReadAllText((Resolve-Path -LiteralPath $Options.BypassEvidence).Path) }
            $origin = if (!$Options.BeforeIdentifiers -and !$Options.BeforeDeployment) {
                Get-DevOrigin (Read-OwnerResource $transport $siteId '2025-03-01')
            }
            Assert-DevGitHubConfiguration $principals $evidence -BeforeIdentifiers:($Options.BeforeIdentifiers -eq $true) `
                -BeforeDeployment:($Options.BeforeDeployment -eq $true) -Origin $origin
        }
        'Protected' {
            $null = Assert-DeploymentRevision $Revision $RunId
            Assert-RevisionCheckout $Revision
            Assert-RemoteBackend $bootstrapRoot bootstrap
            Assert-RemoteBackend $infra dev
            Assert-DefaultWorkspace $bootstrapRoot
            Assert-DefaultWorkspace $infra
            $initialHealth = Read-RunningRevision $transport $Revision -AllowStale
            foreach ($target in 'bootstrap','dev') {
                $state = Send-OwnerRequest $transport "$stateOrigin/tfstate-$target/$target.tfstate"
                if ($state.Status -ne 200 -or !$state.'x-ms-version-id') { throw 'Established state unavailable.' }
                $null = Read-OwnerState $state.Body
            }
            $bootstrapPlan = Get-OwnerPlan $bootstrapRoot @()
            $devPlan = Get-OwnerPlan $infra @('-var-file=env/dev.tfvars')
            $principals = Get-DenzPrincipal $transport
            $expected = Get-ProtectedExpectation $devPlan $principals
            $drift = @(Compare-ProtectedSetting $transport $expected)
            $finalHealth = Read-RunningRevision $transport $Revision -AllowStale
            $null = Assert-DeploymentRevision $Revision $RunId
            $bootstrapChanges = @(Get-PlanChangedResource $bootstrapPlan)
            $devChanges = @(Get-PlanChangedResource $devPlan)
            $noDrift = !$bootstrapChanges.Count -and !$devChanges.Count -and !$drift.Count
            if ($Options.CorrectionCheckout -or $Options.CorrectionRevision) {
                if ($noDrift) { throw 'No confirmed drift to correct.' }
                $candidate = Assert-CorrectiveCheckout $Options.CorrectionCheckout $Options.CorrectionRevision $Revision `
                    -Bootstrap:($bootstrapChanges.Count -gt 0) -Dev:($devChanges.Count -gt 0 -or $drift.Count -gt 0)
                $newBootstrap = Get-OwnerPlan "$candidate/bootstrap" @()
                $newDev = Get-OwnerPlan $candidate @('-var-file=env/dev.tfvars')
                Assert-CorrectivePlan $bootstrapPlan $newBootstrap @() $principals
                Assert-CorrectivePlan $devPlan $newDev $drift $principals -Dev
                Assert-SameInventory $drift @(Compare-ProtectedSetting $transport $expected) -Ordinal
                $null = Read-RunningRevision $transport $Revision -AllowStale
                $null = Assert-DeploymentRevision $Revision $RunId
                'Correction plans limited to confirmed drift; owner review and fresh post-apply verification still required.'
                $ExitCode.Value = 2
                return
            }
            if ($noDrift -and (!$initialHealth.Healthy -or !$finalHealth.Healthy -or !$initialHealth.Current -or !$finalHealth.Current)) {
                throw 'Readiness of the applied revision not verified.'
            }
            $result = @(Get-OwnerDisposition $bootstrapChanges $devChanges $drift)
            $result
            if ($result.Count -gt 1) { $ExitCode.Value = 2; return }
        }
        'Package' {
            $baseline = Read-OwnerJson ([IO.File]::ReadAllText((Resolve-Path -LiteralPath $Options.ReviewedInventory).Path))
            Assert-DenzGrantInventory $transport $baseline (Get-DenzPrincipal $transport)
            $job = Assert-DeploymentRevision $Revision $RunId -Package
            Assert-PackagePrivacy $transport $Revision $job
        }
    }
    "Verified: $Check."
    $ExitCode.Value = 0
}
catch {
    if ($Check -ceq 'Grants' -and $_.Exception.Message -ceq 'Inventory drift.') {
        'Confirmed inventory discrepancy; block ordinary approval.'
        $ExitCode.Value = 2
        return
    }
    "Incomplete verification: $Check. No approval or sign-off."
}
finally {
    if ($transport) {
        $transport.Deadline.Dispose()
        $transport.Client.Dispose()
    }
}
}

function Assert-CorrectiveCheckout {
    param([string]$Checkout, [string]$Candidate, [string]$Applied, [switch]$Bootstrap, [switch]$Dev)
    if (!$Checkout -or $Candidate -cnotmatch '^(?:[a-f0-9]{40}|[a-f0-9]{64})\z' -or $Candidate -ceq $Applied) {
        throw 'A fresh corrective revision is required.'
    }
    $root = (Resolve-Path -LiteralPath $Checkout).Path
    $candidateInfra = Join-Path $root 'infra'
    Assert-RevisionCheckout $Candidate $candidateInfra
    & git -C $root merge-base --is-ancestor $Applied $Candidate *> $null
    if ($LASTEXITCODE) { throw 'Corrective revision is not based on the applied revision.' }
    $paths = @(& git -C $root diff --no-renames --name-only $Applied $Candidate -- 2>$null)
    if ($LASTEXITCODE -or !$paths.Count) { throw 'Corrective source evidence unavailable.' }
    foreach ($path in $paths) {
        $inBootstrap = $path -cmatch '^infra/bootstrap/[^/]+\.tf\z'
        $inDev = $path -cmatch '^infra/[^/]+\.tf\z'
        if (!(($inBootstrap -and $Bootstrap) -or ($inDev -and $Dev))) { throw 'Correction includes unrelated source changes.' }
    }
    Assert-RemoteBackend "$candidateInfra/bootstrap" bootstrap
    Assert-RemoteBackend $candidateInfra dev
    Assert-DefaultWorkspace "$candidateInfra/bootstrap"
    Assert-DefaultWorkspace $candidateInfra
    return $candidateInfra
}

if ($MyInvocation.InvocationName -ne '.') {
    $code = 1
    Invoke-OwnerCheck $Check $PSBoundParameters ([ref]$code)
    exit $code
}
