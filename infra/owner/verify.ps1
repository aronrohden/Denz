#Requires -Version 7.4
param(
    [Parameter(Mandatory)][ValidateSet('Bootstrap','Preflight','PrepareLocal','PrepareMigration','VerifyMigration','CleanMigration',
        'VerifyDevState','InitializeDevState','StateStorage','Recovery','Lock','NoStateRole','Grants','GitHub','Protected','Package')]
    [string]$Check,
    [string]$Revision,
    [string]$RunId,
    [string]$BypassEvidence,
    [string]$DisposableBlob,
    [string]$RolelessConfig,
    [string]$CorrectionRevision,
    [switch]$BeforeIdentifiers,
    [switch]$BeforeDeployment,
    [switch]$FoundationOnly,
    [switch]$Preview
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

function Invoke-OwnerCheck {
    param([string]$Check, [Collections.IDictionary]$Options, [ref]$ExitCode)
    $ErrorActionPreference = 'Stop'
    $PSNativeCommandUseErrorActionPreference = $false
    $ProgressPreference = 'SilentlyContinue'
    $VerbosePreference = 'SilentlyContinue'
    $DebugPreference = 'SilentlyContinue'
    $transport = $null
    $ExitCode.Value = 1
    if ($Check -eq 'Bootstrap') {
        Invoke-BootstrapDriftCheck $ExitCode
        return
    }
    if ($Check -eq 'Protected') {
        Invoke-OwnerProtectedVerification $Options.Revision $Options.RunId $Options.CorrectionRevision $ExitCode
        return
    }
    if ($Check -in 'PrepareLocal','PrepareMigration','VerifyMigration','CleanMigration','VerifyDevState','InitializeDevState','Lock') {
        'Incomplete verification: operation-specific procedure required. No approval or sign-off.'
        return
    }
    $revision = $Options.Revision
    $runId = $Options.RunId
    $grantCheck = $Check -in 'Grants','Package'
    $preview = $Check -eq 'Grants' -and $Options.Preview -eq $true
    $comparingGrants = $false
    try {
    Assert-OwnerShell
    # Read before sign-in. The preview runs before a baseline is merged.
    if ($grantCheck -and !$preview) { $parent = @(Read-ParentGrantBaseline (Get-BootstrapCheckCommit)) }
    if ($Check -ne 'GitHub' -or !$Options.BeforeIdentifiers) { $transport = Connect-Owner }
    switch ($Check) {
        'Preflight' { Assert-BootstrapPreflight $transport }
        'StateStorage' {
            Assert-StateStorage $transport
            'State ARM policy disables shared keys; no signed request was made. State privacy, transport and shared inventory verified.'
        }
        'Recovery' { Assert-StateRecovery $transport $Options.DisposableBlob }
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
            if ($preview) {
                Show-DenzGrantPreview $transport
                $ExitCode.Value = 0
                return
            }
            $comparingGrants = $true
            Assert-DenzGrantInventory $transport $parent (Get-DenzPrincipal $transport) -FoundationOnly:($Options.FoundationOnly -eq $true)
            $comparingGrants = $false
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
        'Package' {
            $comparingGrants = $true
            Assert-DenzGrantInventory $transport $parent (Get-DenzPrincipal $transport)
            $comparingGrants = $false
            $job = Assert-DeploymentRevision $Revision $RunId -Package
            Assert-PackagePrivacy $transport $Revision $job
        }
    }
    "Verified: $Check."
    $ExitCode.Value = 0
}
catch {
    if ($comparingGrants -and $_.Exception.Message -ceq 'Inventory drift.') {
        'Confirmed inventory discrepancy; block ordinary approval.'
        $ExitCode.Value = 2
        return
    }
    "Incomplete verification: $Check. No approval or sign-off."
}
finally {
    if ($grantCheck) { 'Management group and tenant root scopes were not read directly; inherited grants are those Azure lists at subscription scope' }
    if ($transport) {
        $transport.Deadline.Dispose()
        $transport.Client.Dispose()
    }
}
}

if ($MyInvocation.InvocationName -ne '.') {
    $code = 1
    # Loading local-apply.ps1 dot-sources this script again, which overwrites its parameters.
    $selected, $options = $Check, $PSBoundParameters
    if ($selected -in 'Bootstrap','Protected','Grants','Package') {
        try {
            . "$PSScriptRoot/local-apply.ps1"
            . "$PSScriptRoot/bootstrap-check.ps1"
        }
        catch {
            if ($selected -in 'Grants','Package') { "Incomplete verification: $selected. No approval or sign-off." }
            else {
                $name = if ($selected -eq 'Bootstrap') { 'Bootstrap drift check' } else { 'Protected verification' }
                "${name}: incomplete (checkout). No sign-off."
            }
            exit 1
        }
    }
    Invoke-OwnerCheck $selected $options ([ref]$code)
    exit $code
}
