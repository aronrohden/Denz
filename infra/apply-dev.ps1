#Requires -Version 7.4
# Plans and applies dev infrastructure under the owner's Azure CLI sign-in. See infra/owner/README.md.
[CmdletBinding()]
param()

. "$PSScriptRoot/owner/requests.ps1"
. "$PSScriptRoot/owner/check-common.ps1"
. "$PSScriptRoot/owner/bootstrap-state.ps1"
. "$PSScriptRoot/owner/storage-verification.ps1"

$devRepository = Split-Path $PSScriptRoot -Parent
$devPrivateDirectory = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'Denz/apply-dev'
$devRestore = 'infra/owner/README.md, "One-off state restore"'
$devProtected = 'azapi_resource.state','azapi_resource.state_container','azapi_resource.external_tenant'
$devRoots = [ordered]@{
    foundation = @{ Directory = 'infra/bootstrap'; State = 'bootstrap'; Lineage = $foundationStateLineage; Policy = 'bootstrap' }
}

function Invoke-DevTerraform {
    param([string]$Directory, [string[]]$Arguments, [string]$DataDirectory, [switch]$Live)
    $binary = Get-Command terraform -CommandType Application | Select-Object -First 1
    $info = [Diagnostics.ProcessStartInfo]::new($binary.Source)
    $info.WorkingDirectory = $Directory
    foreach ($argument in $Arguments) { $info.ArgumentList.Add($argument) }
    if ($DataDirectory) { $info.Environment['TF_DATA_DIR'] = $DataDirectory }
    $info.Environment['CHECKPOINT_DISABLE'] = '1'
    $info.RedirectStandardInput = $info.RedirectStandardOutput = $info.RedirectStandardError = $true
    $info.StandardOutputEncoding = $info.StandardErrorEncoding = [Text.UTF8Encoding]::new($false)
    $process = [Diagnostics.Process]::Start($info)
    try {
        $process.StandardInput.Close()
        $errors = $process.StandardError.ReadToEndAsync()
        if ($Live) {
            while ($null -ne ($line = $process.StandardOutput.ReadLine())) { Write-Host $line }
        }
        $output = $process.StandardOutput.ReadToEnd()
        $process.WaitForExit()
        return @{ ExitCode = $process.ExitCode; Output = $output; Errors = $errors.GetAwaiter().GetResult() }
    }
    finally {
        # Never killed: after Ctrl+C, Terraform still has to save what it applied.
        $null = $process.StandardOutput.ReadToEnd()
        $process.WaitForExit()
        $process.Dispose()
    }
}

function Assert-DevSuccess {
    param($Result, [string]$Failure)
    if ($Result.ExitCode -ne 0) { Write-Host $Result.Errors; throw $Failure }
}

function Assert-DevTool {
    Assert-OwnerShell
    $version = Invoke-DevTerraform $devRepository @('version','-json')
    if ($version.ExitCode -ne 0 -or (Read-OwnerJson $version.Output).terraform_version -cne '1.14.9') {
        throw 'Terraform 1.14.9 is required.'
    }
}

function Assert-DevNoUnsavedState {
    foreach ($root in $devRoots.Values) {
        $path = Join-Path $devRepository "$($root.Directory)/errored.tfstate"
        if (Test-Path -LiteralPath $path) {
            throw "Unsaved state exists: $path. Terraform could not save it to Azure. Restore it first ($devRestore)."
        }
    }
}

function Invoke-DevGit {
    $output = & git --no-optional-locks -C $devRepository -c core.fsmonitor=false @args 2>$null
    if ($LASTEXITCODE) { throw "git $($args[0]) failed." }
    return $output
}

function Get-DevSource {
    try { $null = Invoke-DevGit fetch --quiet --no-tags origin '+refs/heads/main:refs/remotes/origin/main' }
    catch { throw 'Cannot fetch main from origin.' }
    $dirty = @(Invoke-DevGit status --porcelain --untracked-files=all '--' infra)
    # Terraform also loads files that Git ignores, such as overrides.
    $dirty += @(foreach ($root in $devRoots.Values) {
        $patterns = foreach ($extension in 'tf','tf.json','tfvars','tfvars.json') { ":(glob)$($root.Directory)/*.$extension" }
        Invoke-DevGit ls-files --others '--' @patterns
    })
    # Status does not report edits hidden by assume-unchanged or skip-worktree.
    $dirty += @(Invoke-DevGit ls-files -v '--' infra | Where-Object { $_ -cnotlike 'H *' })
    if ($dirty.Count) { throw "Commit or remove these changes under infra/ first:`n$(($dirty | Sort-Object -Unique) -join "`n")" }
    & git -C $devRepository diff --quiet 'HEAD...refs/remotes/origin/main' -- ':(glob)infra/*.tf' infra/bootstrap infra/env *> $null
    if ($LASTEXITCODE -eq 1) {
        throw 'main has infrastructure changes that this branch lacks. Bring them in first: git merge origin/main'
    }
    if ($LASTEXITCODE) { throw 'Cannot compare this branch with main.' }
    return @{ Branch = Invoke-DevGit rev-parse --abbrev-ref HEAD; Commit = Invoke-DevGit rev-parse HEAD }
}

function Connect-DevOwner {
    try { return Connect-Owner }
    catch {
        throw "Sign-in not verified: $($_.Exception.Message) Sign in as the owner to tenant $tenant and subscription $subscription."
    }
}

function Close-DevOwner {
    param($Transport)
    if ($Transport) { $Transport.Deadline.Dispose(); $Transport.Client.Dispose() }
}

function Assert-DevStateUnlocked {
    param($Read, [string]$Key)
    $reply = Send-OwnerRequest $Read "$stateOrigin/tfstate-$Key/$Key.tfstate" HEAD
    if ($reply.'x-ms-lease-state' -ceq 'leased') {
        throw "The $Key state is in use: another apply or a deployment holds its lock. Run again when it has finished."
    }
}

function Read-DevState {
    param($Transport, $Root)
    $key = $Root.State
    $read = Get-StateReadTransport $Transport $key
    Assert-DevStateUnlocked $read $key
    try {
        $state = (Read-CurrentStateSnapshot $read $key).State
        if ($state.lineage -cne $Root.Lineage) { throw 'The state is from another origin.' }
        return $state
    }
    catch {
        throw "The $key state in Azure is not usable: $($_.Exception.Message) No new state is created. Restore it: $devRestore."
    }
}

function Assert-DevOwner {
    param($FoundationState, [string]$Owner)
    $ids = @($FoundationState.resources | Where-Object {
        !$_.module -and $_.mode -ceq 'data' -and $_.type -ceq 'azurerm_client_config' -and $_.name -ceq 'owner'
    } | ForEach-Object { $_.instances.attributes.object_id })
    if ($ids.Count -ne 1 -or $ids[0] -ine $Owner) { throw 'The signed-in user is not the owner of the dev foundation.' }
}

function New-DevPrivateDirectory {
    param([string]$Name)
    $directory = [IO.Path]::GetFullPath((Join-Path $devPrivateDirectory $Name))
    $null = [IO.Directory]::CreateDirectory($directory)
    $null = Get-BootstrapApplyItem $directory -Directory
    Assert-BootstrapApplyPrivatePath $directory
    return $directory
}

function Remove-DevPlanFile {
    param([string]$Directory)
    foreach ($name in 'plan.tfplan','plan.json','plan.txt','confirm.tfplan','confirm.json') {
        [IO.File]::Delete((Join-Path $Directory $name))
    }
}

function Export-DevPlan {
    param([string]$RootPath, [string]$DataDirectory, [string]$Plan, [string]$Json)
    $export = Invoke-DevTerraform $RootPath @('show','-json',$Plan) $DataDirectory
    Assert-DevSuccess $export 'The plan cannot be read.'
    [IO.File]::WriteAllText($Json,$export.Output)
    return ConvertFrom-Json $export.Output -AsHashtable -Depth 100
}

function Assert-DevPolicy {
    param([string]$Json, [string]$Environment)
    $violations = & "$PSScriptRoot/policy/plan-check.ps1" -PlanPath $Json -Environment $Environment
    if ($LASTEXITCODE) {
        $violations | Write-Host
        throw 'The plan breaks the infrastructure policy. No apply is offered.'
    }
}

function Get-DevPlanChange {
    param($Plan)
    foreach ($change in $Plan.resource_changes) {
        $action = switch -CaseSensitive ($change.change.actions -join ',') {
            'create' { 'add' }
            'update' { 'change' }
            'delete' { 'delete' }
            { $_ -cin 'delete,create','create,delete' } { 'replace' }
            'forget' { 'forget' }
            'read' { }
            'no-op' { if ($change.change.importing) { 'import' } elseif ($change.previous_address) { 'move' } }
            default { throw 'Unsupported plan action.' }
        }
        if ($action) { @{ Action = $action; Address = $change.address } }
    }
    if ($Plan.output_changes -and @($Plan.output_changes.Values | Where-Object { ($_.actions -join ',') -cne 'no-op' }).Count) {
        @{ Action = 'change'; Address = 'outputs'; Output = $true }
    }
}

# prevent_destroy is lost when the whole resource block is removed.
function Assert-DevProtected {
    param($Changes)
    $lost = @($Changes | Where-Object { $_.Action -cin 'delete','replace' -and ($_.Address -creplace '\[.*\]\z') -cin $devProtected } |
        ForEach-Object { $_.Address })
    if ($lost.Count) { throw "The plan would delete or replace protected resources: $($lost -join ', '). No apply is offered." }
}

function Write-DevPlanChange {
    param($Changes)
    foreach ($change in $Changes) { Write-Host ('  {0,-8}{1}' -f $change.Action,$change.Address) }
}

function Write-DevSummary {
    param([string]$Name, $Source, $Changes)
    Write-Host "$Name plan from branch $($Source.Branch), commit $($Source.Commit):"
    Write-DevPlanChange $Changes
    $count = @{}
    foreach ($change in $Changes) { if (!$change.Output) { $count[$change.Action]++ } }
    Write-Host ('Plan: {0} to add, {1} to change, {2} to replace, {3} to delete.' -f
        [int]$count['add'],[int]$count['change'],[int]$count['replace'],[int]$count['delete'])
}

function Request-DevApproval {
    param($Changes)
    $deletions = @($Changes | Where-Object { $_.Action -cin 'delete','replace' })
    if (!$deletions.Count) { return (Read-Host 'Type yes to apply this plan') -ceq 'yes' }
    Write-Host 'These resources will be deleted or replaced:'
    Write-DevPlanChange $deletions
    return (Read-Host 'Type delete to apply this plan, including these deletions') -ceq 'delete'
}

function Assert-DevStillFree {
    param($Root, [string]$Owner)
    $transport = Connect-DevOwner
    try {
        if ($transport.Owner -ine $Owner) { throw 'The signed-in user changed.' }
        Assert-DevStateUnlocked (Get-StateReadTransport $transport $Root.State) $Root.State
    }
    finally { Close-DevOwner $transport }
}

function Invoke-DevSavedPlan {
    param([string]$RootPath, [string]$DataDirectory, [string]$Plan, [string]$Sha256)
    if (!(Test-Path -LiteralPath $Plan -PathType Leaf)) { throw 'The plan is gone. Nothing was applied.' }
    # Held without write sharing, so the file that was checked is the one Terraform reads.
    $stream = [IO.File]::Open($Plan,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
    try {
        if ((Get-FileHash -InputStream $stream -Algorithm SHA256).Hash -cne $Sha256) {
            throw 'The plan file differs from the one shown. Nothing was applied.'
        }
        return Invoke-DevTerraform $RootPath @('apply','-input=false','-no-color',$Plan) $DataDirectory -Live
    }
    finally { $stream.Dispose() }
}

function Confirm-DevApply {
    param([string]$Name, [string]$RootPath, [string]$DataDirectory, [string]$Directory)
    $plan = Join-Path $Directory 'confirm.tfplan'
    $second = Invoke-DevTerraform $RootPath @('plan','-input=false','-lock=false','-no-color','-detailed-exitcode',"-out=$plan") $DataDirectory
    switch ($second.ExitCode) {
        0 { Write-Host "$Name applied. A second plan confirms that nothing is left to change."; return 0 }
        2 {
            $export = Export-DevPlan $RootPath $DataDirectory $plan (Join-Path $Directory 'confirm.json')
            Write-Host "$Name applied. Warning: these changes remain:"
            Write-DevPlanChange @(Get-DevPlanChange $export)
            return 0
        }
        default {
            Write-Host $second.Errors
            Write-Host "$Name applied, but the confirming plan failed."
            return 1
        }
    }
}

function Invoke-DevRoot {
    param([string]$Name, [string]$Owner, $Source)
    $root = $devRoots[$Name]
    $rootPath = Join-Path $devRepository $root.Directory
    $directory = New-DevPrivateDirectory $Name
    $data = Join-Path $directory 'data'
    $plan = Join-Path $directory 'plan.tfplan'
    $json = Join-Path $directory 'plan.json'
    $text = Join-Path $directory 'plan.txt'
    Remove-DevPlanFile $directory
    try {
        $init = Invoke-DevTerraform $rootPath @('init','-input=false','-lockfile=readonly','-no-color') $data
        Assert-DevSuccess $init 'Terraform init failed.'
        $planned = Invoke-DevTerraform $rootPath @('plan','-input=false','-lock=false','-no-color','-detailed-exitcode',"-out=$plan") $data
        if ($planned.ExitCode -eq 0) {
            Write-Host "${Name}: no changes."
            return 0
        }
        if ($planned.ExitCode -ne 2) { Write-Host $planned.Errors; throw 'Planning failed. No apply is offered.' }
        $digest = (Get-FileHash -LiteralPath $plan -Algorithm SHA256).Hash
        $export = Export-DevPlan $rootPath $data $plan $json
        Assert-DevPolicy $json $root.Policy
        $shown = Invoke-DevTerraform $rootPath @('show','-no-color',$plan) $data
        Assert-DevSuccess $shown 'The plan cannot be shown.'
        [IO.File]::WriteAllText($text,$shown.Output)
        $changes = @(Get-DevPlanChange $export)
        Assert-DevProtected $changes
        Write-DevSummary $Name $Source $changes
        Write-Host "Full plan: $text"
        if (!(Request-DevApproval $changes)) {
            Write-Host 'Not approved. Nothing was applied.'
            return 1
        }
        Assert-DevStillFree $root $Owner
        $applied = Invoke-DevSavedPlan $rootPath $data $plan $digest
        if (Test-Path -LiteralPath (Join-Path $rootPath 'errored.tfstate')) {
            Write-Host $applied.Errors
            Write-Host "WARNING: Terraform could not save the state to Azure. Unsaved state is in $(Join-Path $rootPath 'errored.tfstate')."
            Write-Host "Keep that file and restore it on this PC before anything else is applied ($devRestore)."
            return 1
        }
        if ($applied.ExitCode -ne 0) {
            Write-Host $applied.Errors
            Write-Host "$Name apply failed. What was achieved is kept. Fix the cause and run the command again: it plans only what is left."
            return 1
        }
        return Confirm-DevApply $Name $rootPath $data $directory
    }
    finally { Remove-DevPlanFile $directory }
}

function Invoke-DevApply {
    param([ref]$ExitCode)
    $ErrorActionPreference = 'Stop'
    $PSNativeCommandUseErrorActionPreference = $false
    $ProgressPreference = $VerbosePreference = $DebugPreference = 'SilentlyContinue'
    $ExitCode.Value = 1
    $transport = $null
    try {
        Assert-DevTool
        Assert-DevNoUnsavedState
        $source = Get-DevSource
        $transport = Connect-DevOwner
        $foundation = Read-DevState $transport $devRoots.foundation
        Assert-DevOwner $foundation $transport.Owner
        $ExitCode.Value = Invoke-DevRoot foundation $transport.Owner $source
    }
    catch { Write-Host "Stopped: $($_.Exception.Message)" }
    finally { Close-DevOwner $transport }
}

if ($MyInvocation.InvocationName -ne '.') {
    $code = 1
    Invoke-DevApply ([ref]$code)
    exit $code
}
