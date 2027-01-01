#Requires -Version 7.4
# Plans and applies dev infrastructure under the owner's Azure CLI sign-in. See infra/owner/README.md.
[CmdletBinding(PositionalBinding = $false, DefaultParameterSetName = 'Ask')]
param(
    [ValidateSet('foundation','compute')][string]$Root,
    [Parameter(Mandatory, ParameterSetName = 'Plan')][switch]$PlanOnly,
    [Parameter(Mandatory, ParameterSetName = 'Apply')][ValidatePattern('\A[0-9a-fA-F]{64}\z')][string]$Apply,
    [Parameter(ParameterSetName = 'Apply')][switch]$AllowDelete
)

. "$PSScriptRoot/owner/requests.ps1"
. "$PSScriptRoot/owner/check-common.ps1"
. "$PSScriptRoot/owner/bootstrap-state.ps1"
. "$PSScriptRoot/owner/storage-verification.ps1"

$devRepository = Split-Path $PSScriptRoot -Parent
# Without DoNotVerify the path is empty on Linux while the folder is missing.
$devPrivateDirectory = Join-Path ([Environment]::GetFolderPath('LocalApplicationData','DoNotVerify')) 'Denz/apply-dev'
$devRestore = 'infra/owner/README.md, "One-off state restore"'
$devProtected = 'azapi_resource.state','azapi_resource.state_container','azapi_resource.external_tenant'
$devRoots = [ordered]@{
    foundation = @{ Directory = 'infra/bootstrap'; State = 'bootstrap'; Lineage = $foundationStateLineage; Policy = 'bootstrap'
        InitArguments = @(); PlanArguments = @()
        Backend = @{ type = 'azurerm'; config = @{ storage_account_name = 'stdenzsharedswc'; container_name = 'tfstate-bootstrap'
            key = 'bootstrap.tfstate'; use_azuread_auth = $true; use_cli = $true } } }
    compute = @{ Directory = 'infra'; State = 'dev'; Lineage = '61f2964d-e334-507d-aafb-a55e5ac02c45'; Policy = 'dev'
        InitArguments = @('-backend-config=env/dev.backend.hcl'); PlanArguments = @('-var-file=env/dev.tfvars')
        Backend = @{ type = 'azurerm'; config = @{ storage_account_name = 'stdenzsharedswc'; container_name = 'tfstate-dev'
            key = 'dev.tfstate'; use_azuread_auth = $true } } }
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
    Assert-BootstrapApplyShell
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
    $origin = try { Invoke-DevGit remote get-url origin } catch { }
    if (!(Test-DenzOrigin "$origin")) { throw 'origin is not the Denz repository, github.com/aronrohden/Denz.' }
    try { $null = Invoke-DevGit fetch --quiet --no-tags origin '+refs/heads/main:refs/remotes/origin/main' }
    catch { throw 'Cannot fetch main from origin.' }
    # The command also loads publish-dev.ps1, through the owner request functions.
    $sources = 'infra','backend/scripts/publish-dev.ps1'
    $dirty = @(Invoke-DevGit status --porcelain --untracked-files=all '--' @sources)
    # Terraform also loads files that Git ignores, such as overrides.
    $dirty += @(foreach ($root in $devRoots.Values) {
        $patterns = foreach ($extension in 'tf','tf.json','tfvars','tfvars.json') { ":(glob)$($root.Directory)/*.$extension" }
        Invoke-DevGit ls-files --others '--' @patterns
    })
    # Status does not report edits hidden by assume-unchanged or skip-worktree.
    $dirty += @(Invoke-DevGit ls-files -v '--' @sources | Where-Object { $_ -cnotlike 'H *' })
    if ($dirty.Count) { throw "Commit or remove these changes under infra/ first:`n$(($dirty | Sort-Object -Unique) -join "`n")" }
    & git -C $devRepository diff --quiet 'HEAD...refs/remotes/origin/main' -- ':(glob)infra/*.tf' infra/bootstrap infra/env infra/policy infra/.terraform.lock.hcl *> $null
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
    param([string]$Path)
    $directory = [IO.Path]::GetFullPath($Path)
    if ($IsLinux) { $null = [IO.Directory]::CreateDirectory($directory,[IO.UnixFileMode]'UserRead, UserWrite, UserExecute') }
    else { $null = [IO.Directory]::CreateDirectory($directory) }
    $null = Get-BootstrapApplyItem $directory -Directory
    Assert-BootstrapApplyPrivatePath $directory -TopFolder
    return $directory
}

# One run per user and machine on Linux, because a new run deletes kept plans. Deleting the file would allow two locks.
function Lock-DevRun {
    $path = Join-Path (New-DevPrivateDirectory $devPrivateDirectory) 'run.lock'
    try { $lock = [IO.File]::Open($path,[IO.FileMode]::OpenOrCreate,[IO.FileAccess]::ReadWrite,[IO.FileShare]::None) }
    catch [IO.IOException] {
        $failure = $_.Exception.GetBaseException()
        # A held lock is EWOULDBLOCK, 11. Anything else is another fault.
        if ($failure.HResult -ne 11) { throw "The run lock cannot be opened: $($failure.Message)" }
        throw 'Another run of this command is active on this machine.'
    }
    try { [IO.File]::Open($path,[IO.FileMode]::Open,[IO.FileAccess]::ReadWrite,[IO.FileShare]::None).Dispose() }
    catch [IO.IOException] { return $lock }
    $lock.Dispose()
    throw 'File locking is switched off or ignored here, so a second run could not be stopped.'
}

function Remove-DevPlanFile {
    param([string]$Directory)
    foreach ($name in 'plan.tfplan','plan.json','plan.txt','source.txt','confirm.tfplan','confirm.json') {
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
        if ($action) { @{ Action = $action; Address = $change.address; Previous = $change.previous_address } }
    }
    if ($Plan.output_changes -and @($Plan.output_changes.Values | Where-Object { ($_.actions -join ',') -cne 'no-op' }).Count) {
        @{ Action = 'change'; Address = 'outputs'; Output = $true }
    }
}

function Format-DevAddress {
    param($Change)
    if ($Change.Previous) { return "$($Change.Previous) -> $($Change.Address)" }
    return $Change.Address
}

# prevent_destroy is lost when the whole resource block is removed, also after a moved block took its address away.
function Assert-DevProtected {
    param($Changes)
    $lost = @($Changes | Where-Object {
        ($_.Previous -or $_.Action -cin 'delete','replace') -and
            @($_.Previous,$_.Address | Where-Object { ($_ -creplace '\[.*\]\z') -cin $devProtected }).Count
    } | ForEach-Object { Format-DevAddress $_ })
    if ($lost.Count) { throw "The plan would move, delete or replace protected resources: $($lost -join ', '). No apply is offered." }
}

function Write-DevPlanChange {
    param($Changes)
    foreach ($change in $Changes) { Write-Host ('  {0,-8}{1}' -f $change.Action,(Format-DevAddress $change)) }
}

function Write-DevSummary {
    param([string]$Name, $Source, $Changes)
    Write-Host "$Name plan from branch $($Source.Branch), commit $($Source.Commit):"
    Write-DevPlanChange $Changes
    $count = @{}
    foreach ($change in $Changes) { if (!$change.Output) { $count[$change.Action]++ } }
    $totals = 'Plan: {0} to add, {1} to change, {2} to replace, {3} to delete' -f
        [int]$count['add'],[int]$count['change'],[int]$count['replace'],[int]$count['delete']
    foreach ($action in 'import','move','forget') { if ($count[$action]) { $totals += ", $($count[$action]) to $action" } }
    Write-Host "$totals."
}

function Get-DevDeletion {
    param($Changes)
    return @($Changes | Where-Object { $_.Action -cin 'delete','replace' })
}

function Request-DevApproval {
    param($Changes)
    $deletions = @(Get-DevDeletion $Changes)
    if (!$deletions.Count) { return (Read-Host 'Type yes to apply this plan') -ceq 'yes' }
    Write-Host 'These resources will be deleted or replaced:'
    Write-DevPlanChange $deletions
    return (Read-Host 'Type delete to apply this plan, including these deletions') -ceq 'delete'
}

# Sign-in, owner and state of one root. A fresh sign-in each time, because a transport expires while a prompt waits.
function Assert-DevTarget {
    param([string]$Name, [string]$SignedIn)
    $transport = Connect-DevOwner
    try {
        if ($SignedIn -and $transport.Owner -ine $SignedIn) { throw 'The signed-in user changed.' }
        Assert-DevOwner (Read-DevState $transport $devRoots.foundation) $transport.Owner
        if ($Name -cne 'foundation') { $null = Read-DevState $transport $devRoots[$Name] }
        return $transport.Owner
    }
    finally { Close-DevOwner $transport }
}

function Assert-DevStillFree {
    param($Root, [string]$Owner)
    $transport = Connect-DevOwner
    try {
        if ($transport.Owner -ine $Owner) { throw 'The signed-in user changed.' }
        $null = Read-DevState $transport $Root
    }
    finally { Close-DevOwner $transport }
}

function Get-DevWork {
    param([string]$Name)
    $directory = New-DevPrivateDirectory (Join-Path $devPrivateDirectory $Name)
    return @{
        Name = $Name
        Root = $devRoots[$Name]
        Path = Join-Path $devRepository $devRoots[$Name].Directory
        Directory = $directory
        Data = Join-Path $directory 'data'
        Plan = Join-Path $directory 'plan.tfplan'
    }
}

# A branch can edit the backend settings, so check what init actually opened.
function Assert-DevBackend {
    param($Work)
    $expected = $Work.Root.Backend
    $actual = (Get-Content -LiteralPath (Join-Path $Work.Data 'terraform.tfstate') -Raw | ConvertFrom-Json -AsHashtable).backend
    $differs = @(if ($actual.type -cne $expected.type) { 'type' })
    $differs += @(foreach ($key in @($actual.config.Keys) + @($expected.config.Keys) | Sort-Object -Unique) {
        $value = $actual.config[$key]
        if ($expected.config.Contains($key)) { if ($value -cne $expected.config[$key]) { $key } }
        elseif ($value) { $key }
    })
    $workspace = Join-Path $Work.Data 'environment'
    if ((Test-Path -LiteralPath $workspace) -and [IO.File]::ReadAllText($workspace) -cne 'default') { $differs += 'workspace' }
    if ($differs.Count) { throw "Terraform opened another backend than dev's: $($differs -join ', '). Nothing was applied." }
}

# The changes of the saved plan, after the checks that decide whether it may be offered or applied.
function Read-DevPlan {
    param($Work)
    $json = Join-Path $Work.Directory 'plan.json'
    $export = Export-DevPlan $Work.Path $Work.Data $Work.Plan $json
    Assert-DevPolicy $json $Work.Root.Policy
    $changes = @(Get-DevPlanChange $export)
    Assert-DevProtected $changes
    return $changes
}

# On Windows the hold keeps the checked file unchanged for Terraform. Linux has no such hold: there only this
# comparison, made again right before the apply, protects the plan.
function Open-DevPlan {
    param([string]$Plan, [string]$Sha256)
    if (!(Test-Path -LiteralPath $Plan -PathType Leaf)) { throw 'The plan is gone. Nothing was applied.' }
    $stream = [IO.File]::Open($Plan,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
    if ((Get-FileHash -InputStream $stream -Algorithm SHA256).Hash -cne $Sha256) {
        $stream.Dispose()
        throw 'The plan file differs from the one shown. Nothing was applied.'
    }
    return $stream
}

function Invoke-DevSavedPlan {
    param([string]$RootPath, [string]$DataDirectory, [string]$Plan, [string]$Sha256)
    $stream = Open-DevPlan $Plan $Sha256
    try {
        return Invoke-DevTerraform $RootPath @('apply','-input=false','-no-color',$Plan) $DataDirectory -Live
    }
    finally { $stream.Dispose() }
}

function Confirm-DevApply {
    param($Work)
    $name = $Work.Name
    $plan = Join-Path $Work.Directory 'confirm.tfplan'
    $arguments = @('plan','-input=false','-lock=false','-no-color','-detailed-exitcode') + $Work.Root.PlanArguments + "-out=$plan"
    $second = Invoke-DevTerraform $Work.Path $arguments $Work.Data
    switch ($second.ExitCode) {
        0 { Write-Host "$name applied. A second plan confirms that nothing is left to change."; return 0 }
        2 {
            $export = Export-DevPlan $Work.Path $Work.Data $plan (Join-Path $Work.Directory 'confirm.json')
            Write-Host "$name applied. Warning: these changes remain:"
            Write-DevPlanChange @(Get-DevPlanChange $export)
            return 0
        }
        default {
            Write-Host $second.Errors
            Write-Host "$name applied, but the confirming plan failed."
            return 1
        }
    }
}

# The one apply attempt of a saved plan. The caller removes the plan whatever the outcome.
function Complete-DevApply {
    param($Work, [string]$Sha256)
    $unsaved = Join-Path $Work.Path 'errored.tfstate'
    $applied = $null
    try { $applied = Invoke-DevSavedPlan $Work.Path $Work.Data $Work.Plan $Sha256 }
    finally {
        # Also after Ctrl+C, so unsaved state is never left unmentioned.
        if (Test-Path -LiteralPath $unsaved) {
            if ($applied) { Write-Host $applied.Errors }
            Write-Host "WARNING: Terraform could not save the state to Azure. Unsaved state is in $unsaved."
            Write-Host "Keep that file and restore it on this machine before anything else is applied ($devRestore)."
        }
    }
    if (Test-Path -LiteralPath $unsaved) { return 1 }
    if ($applied.ExitCode -ne 0) {
        Write-Host $applied.Errors
        Write-Host "$($Work.Name) apply failed. What was achieved is kept. Fix the cause and run the command again: it plans only what is left."
        return 1
    }
    return Confirm-DevApply $Work
}

function Invoke-DevRoot {
    param([string]$Name, [string]$Owner, $Source, [switch]$PlanOnly)
    $work = Get-DevWork $Name
    $text = Join-Path $work.Directory 'plan.txt'
    $keep = $false
    Remove-DevPlanFile $work.Directory
    try {
        $arguments = @('init','-input=false','-lockfile=readonly','-no-color') + $work.Root.InitArguments
        Assert-DevSuccess (Invoke-DevTerraform $work.Path $arguments $work.Data) 'Terraform init failed.'
        Assert-DevBackend $work
        $arguments = @('plan','-input=false','-lock=false','-no-color','-detailed-exitcode') + $work.Root.PlanArguments + "-out=$($work.Plan)"
        $planned = Invoke-DevTerraform $work.Path $arguments $work.Data
        if ($planned.ExitCode -eq 0) {
            Write-Host "${Name}: no changes."
            return 0
        }
        if ($planned.ExitCode -ne 2) { Write-Host $planned.Errors; throw 'Planning failed. No apply is offered.' }
        $digest = (Get-FileHash -LiteralPath $work.Plan -Algorithm SHA256).Hash
        $changes = @(Read-DevPlan $work)
        $shown = Invoke-DevTerraform $work.Path @('show','-no-color',$work.Plan) $work.Data
        Assert-DevSuccess $shown 'The plan cannot be shown.'
        [IO.File]::WriteAllText($text,$shown.Output)
        Write-DevSummary $Name $Source $changes
        Write-Host "Full plan: $text"
        if ($PlanOnly) {
            Write-Host "Plan kept, nothing was changed. SHA-256: $digest"
            Write-Host "Only after the owner's yes to this plan: pwsh -NoProfile -File infra/apply-dev.ps1 -Apply $digest"
            if (@(Get-DevDeletion $changes).Count) {
                Write-Host 'This plan deletes or replaces resources. Add -AllowDelete only if that yes covered these deletions.'
            }
            [IO.File]::WriteAllText((Join-Path $work.Directory 'source.txt'),"from branch $($Source.Branch), commit $($Source.Commit)")
            $keep = $true
            return 2
        }
        if (!(Request-DevApproval $changes)) {
            Write-Host 'Not approved. Nothing was applied.'
            return 1
        }
        Assert-DevStillFree $work.Root $Owner
        return Complete-DevApply $work $digest
    }
    finally { if (!$keep) { Remove-DevPlanFile $work.Directory } }
}

function Find-DevKeptPlan {
    param([string[]]$Names, [string]$Sha256)
    foreach ($name in $Names) {
        $path = Join-Path $devPrivateDirectory "$name/plan.tfplan"
        if ((Test-Path -LiteralPath $path -PathType Leaf) -and (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ieq $Sha256) {
            return $name
        }
    }
    throw 'No kept plan has this SHA-256: it is unknown, changed or already used. Nothing was applied.'
}

function Invoke-DevKeptPlan {
    param([string]$Name, [string]$Sha256, [switch]$AllowDelete)
    $work = Get-DevWork $Name
    $stream = Open-DevPlan $work.Plan $Sha256
    $attempted = $false
    try {
        Assert-DevBackend $work
        $deletions = @(Get-DevDeletion @(Read-DevPlan $work))
        if ($deletions.Count -and !$AllowDelete) {
            Write-Host 'These resources would be deleted or replaced:'
            Write-DevPlanChange $deletions
            throw "Nothing was applied. Add -AllowDelete only if the owner's yes covered these deletions. The plan is kept."
        }
        $source = Join-Path $work.Directory 'source.txt'
        if (Test-Path -LiteralPath $source) { Write-Host "Applying the $Name plan $([IO.File]::ReadAllText($source))." }
        $attempted = $true
        return Complete-DevApply $work $Sha256
    }
    finally {
        $stream.Dispose()
        if ($attempted) { Remove-DevPlanFile $work.Directory }
    }
}

function Invoke-DevApply {
    param([ref]$ExitCode, [string]$Root, [switch]$PlanOnly, [string]$Apply, [switch]$AllowDelete)
    $ErrorActionPreference = 'Stop'
    $PSNativeCommandUseErrorActionPreference = $false
    $ProgressPreference = $VerbosePreference = $DebugPreference = 'SilentlyContinue'
    $ExitCode.Value = 1
    $lock = $null
    try {
        Assert-DevTool
        if ($IsLinux) { $lock = Lock-DevRun }
        Assert-DevNoUnsavedState
        $names = @(if ($Root) { $Root.ToLowerInvariant() } else { $devRoots.Keys })
        if ($Apply) { $names = @(Find-DevKeptPlan $names $Apply) }
        $signedIn = $null
        foreach ($name in $names) {
            $ExitCode.Value = 1
            $source = Get-DevSource
            $signedIn = Assert-DevTarget $name $signedIn
            $ExitCode.Value = if ($Apply) { Invoke-DevKeptPlan $name $Apply.ToUpperInvariant() -AllowDelete:$AllowDelete }
                else { Invoke-DevRoot $name $signedIn $source -PlanOnly:$PlanOnly }
            if ($ExitCode.Value) {
                if ($name -cne $names[-1]) { Write-Host 'Compute was not planned, because it follows the foundation.' }
                break
            }
        }
    }
    catch { Write-Host "Stopped: $($_.Exception.Message)" }
    finally { if ($lock) { $lock.Dispose() } }
}

if ($MyInvocation.InvocationName -ne '.') {
    $code = 1
    Invoke-DevApply ([ref]$code) @PSBoundParameters
    exit $code
}
