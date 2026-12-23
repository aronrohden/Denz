#Requires -Version 7.4
# The repeatable bootstrap drift check (design D4), also used by protected verification. Needs local-apply.ps1 loaded. Keeps no journal, approval or copy.

function Assert-MergedRevision {
    param([string]$Revision)
    & git --no-replace-objects -C $ownerToolingRoot merge-base --is-ancestor $Revision refs/remotes/origin/main *> $null
    if ($LASTEXITCODE) { throw 'Revision is not on main.' }
}

function Test-DenzOrigin {
    param([string]$Url)
    return $Url -match '\A(?:https://github\.com/|git@github\.com:|ssh://git@github\.com/)aronrohden/Denz(?:\.git)?\z'
}

function Get-BootstrapCheckCommit {
    Assert-BootstrapApplyShell
    # get-url applies url.insteadOf rewrites, so this is the address fetch uses.
    $origin = & git -C $ownerToolingRoot remote get-url origin 2>$null
    if ($LASTEXITCODE -or !(Test-DenzOrigin $origin)) { throw 'Unexpected origin.' }
    & git -C $ownerToolingRoot fetch --quiet --no-tags origin '+refs/heads/main:refs/remotes/origin/main' *> $null
    if ($LASTEXITCODE) { throw 'Cannot fetch main.' }
    $head = & git -C $ownerToolingRoot rev-parse --verify HEAD 2>$null
    if ($LASTEXITCODE) { throw 'Revision unavailable.' }
    Assert-OwnerPinnedCheckout $ownerToolingRoot $head
    # Status does not report edits hidden by assume-unchanged or skip-worktree.
    $tracked = @(& git -C $ownerToolingRoot ls-files -v 2>$null)
    if ($LASTEXITCODE -or @($tracked | Where-Object { $_ -cnotlike 'H *' }).Count) { throw 'Checkout cannot be verified.' }
    Assert-MergedRevision $head
    return $head
}

function Read-BootstrapAppliedRecord {
    param([string]$Commit)
    $lines = @(& git --no-replace-objects -C $ownerToolingRoot cat-file blob "${Commit}:infra/owner/bootstrap-applied.json" 2>$null)
    if ($LASTEXITCODE) { throw 'Applied record unavailable.' }
    $record = Read-OwnerJson ($lines -join "`n")
    if ($record.psbase.Count -ne 3 -or
        $record.revision -isnot [string] -or $record.revision -cnotmatch '\A(?:[a-f0-9]{40}|[a-f0-9]{64})\z' -or
        $record.lineage -isnot [string] -or $record.lineage -cnotmatch '\A[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\z' -or
        $record.minimumSerial -isnot [long] -or $record.minimumSerial -lt 0) { throw 'Invalid applied record.' }
    return $record
}

# The request function then allows only GET and HEAD on this root's state blob and its listing.
function Get-StateReadTransport {
    param($Transport, [ValidateSet('bootstrap','dev')][string]$Key)
    $null = Get-OwnerToken $Transport 'https://storage.azure.com'
    $read = $Transport.Clone()
    $read.ReadOnly = $true
    $read.InspectionKey = $Key
    return $read
}

function Read-BootstrapCheckState {
    param($Transport, $Record, [ref]$Stage)
    $Stage.Value = 'state capture'
    $snapshot = Read-CurrentStateSnapshot $Transport bootstrap
    $Stage.Value = 'state identity'
    if ($snapshot.State.lineage -cne $Record.lineage -or $snapshot.State.serial -lt $Record.minimumSerial) {
        throw 'State differs from the applied record.'
    }
    Assert-BootstrapStateInventory $snapshot.State $Transport.Owner -AllowMissing
    return $snapshot
}

function New-CheckDirectory {
    param([string]$Prefix, [ref]$Path)
    $Path.Value = [IO.Directory]::CreateTempSubdirectory($Prefix).FullName
    Assert-BootstrapApplyPrivatePath $Path.Value
    if ($Path.Value.StartsWith("$ownerToolingRoot\",[StringComparison]::OrdinalIgnoreCase)) { throw 'Directory is inside the clone.' }
}

function Remove-CheckDirectory {
    param([string]$Path)
    Remove-Item -LiteralPath $Path -Recurse -Force -ErrorAction SilentlyContinue
    return !(Test-Path -LiteralPath $Path)
}

function Initialize-CheckRoot {
    param([string]$Revision, $Snapshot, [string]$Root, [ref]$Stage, [switch]$Dev)
    $Stage.Value = 'source export'
    $tree = if ($Dev) { 'infra' } else { 'infra/bootstrap' }
    $names = @(& git --no-replace-objects -C $ownerToolingRoot ls-tree --name-only "${Revision}:$tree" 2>$null)
    if ($LASTEXITCODE) { throw 'Sources unavailable.' }
    # Terraform would load these, and they are not exported.
    if (@($names -match '\.(tf\.json|auto\.tfvars(\.json)?)\z').Count) { throw 'Unsupported sources.' }
    $sources = @($names | Where-Object { $_ -cmatch '\A[a-z][a-z0-9_.-]*\.tf\z' })
    if ('backend.tf' -cnotin $sources -or '.terraform.lock.hcl' -cnotin $names) { throw 'Sources unavailable.' }
    $files = [ordered]@{}
    foreach ($name in $sources + '.terraform.lock.hcl') { $files[$name] = $name }
    if ($Dev) { $files['dev.tfvars'] = 'env/dev.tfvars' }
    $digests = @{}
    foreach ($name in $files.Keys) {
        $to = Join-Path $Root $name
        if ($name -ceq 'backend.tf') { [IO.File]::WriteAllText($to,$bootstrapLocalOverride) }
        else {
            & git --no-replace-objects -C $ownerToolingRoot cat-file blob "${Revision}:$tree/$($files[$name])" > $to
            if ($LASTEXITCODE) { throw 'Source export failed.' }
        }
        $digests[$name] = Get-SnapshotFileDigest $to
    }
    [IO.File]::WriteAllBytes((Join-Path $Root 'terraform.tfstate'),$Snapshot.Bytes)
    $digests['terraform.tfstate'] = $Snapshot.Digest
    Assert-IsolatedSnapshotFiles $Root $digests

    $Stage.Value = 'initialization'
    $version = Invoke-SnapshotTerraform $Root @('version','-json') -CaptureOutput
    if ($version.ExitCode -ne 0 -or (Read-OwnerJson $version.Output).terraform_version -cne '1.14.9') { throw 'Terraform version unverified.' }
    $init = Invoke-SnapshotTerraform $Root @('init','-input=false','-lockfile=readonly')
    if ($init.ExitCode -ne 0) { throw 'Isolated initialization failed.' }
    $metadata = Join-Path $Root '.terraform/terraform.tfstate'
    $metadataDigest = Get-SnapshotFileDigest $metadata 64KB
    $saved = Read-OwnerJson (Read-OwnerOperationFile $metadata 64KB)
    $backend = $saved.backend
    if ($saved.version -ne 3 -or $saved.terraform_version -cne '1.14.9' -or $backend.type -cne 'local' -or
        $backend.config -isnot [Collections.IDictionary] -or $backend.config.psbase.Count -ne 2 -or
        !$backend.config.Contains('path') -or !$backend.config.Contains('workspace_dir') -or
        $null -ne $backend.config.path -or $null -ne $backend.config.workspace_dir) { throw 'Isolated backend is not local.' }
    $workspace = Invoke-SnapshotTerraform $Root @('workspace','show') -CaptureOutput
    if ($workspace.ExitCode -ne 0 -or $workspace.Output -cne 'default') { throw 'Isolated workspace unverified.' }
    return @{ Backend = $backend; Files = $sources; Digests = $digests; MetadataDigest = $metadataDigest; Root = $Root }
}

function Invoke-CheckPlan {
    param($Working, $Snapshot, $Transport, [ref]$Stage, [switch]$Dev)
    $Stage.Value = 'planning'
    # Read transports share this deadline. A protected run has up to three plans.
    $Transport.Deadline.CancelAfter([TimeSpan]::FromMinutes(15))
    $root = $Working.Root
    $path = Join-Path $root 'inspection.tfplan'
    [IO.File]::Open($path,[IO.FileMode]::CreateNew).Dispose()
    Assert-BootstrapApplyPrivatePath $path
    $stateStream = [IO.File]::Open((Join-Path $root 'terraform.tfstate'),[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
    try {
        Assert-IsolatedSnapshotBackend $Working
        $Stage.Value = 'freshness'
        Assert-CurrentStateSnapshot $Transport $Snapshot
        $Stage.Value = 'planning'
        $arguments = @('plan','-input=false','-lock=false','-refresh=true','-detailed-exitcode',"-out=$path")
        if ($Dev) { $arguments += '-var-file=dev.tfvars' }
        try {
            $plan = Invoke-SnapshotTerraform $root $arguments
        }
        finally {
            $planStage = $Stage.Value
            $Stage.Value = 'freshness'
            Assert-CurrentStateSnapshot $Transport $Snapshot
            $Stage.Value = $planStage
        }
        Assert-IsolatedSnapshotBackend $Working
        if ($plan.ExitCode -notin 0,2) { throw 'Refresh or planning failed.' }
        $archive = [IO.File]::Open($path,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
        try {
            if ($archive.Length -gt 16MB) { throw 'Plan exceeds its bound.' }
            $embedded = Read-BootstrapPlanSnapshot $archive $root $Working
            if ($embedded.Prior.lineage -cne $Snapshot.State.lineage -or $embedded.Prior.serial -ne $Snapshot.State.serial -or
                !(Test-OwnerJsonEqual $embedded.Previous.resources $Snapshot.State.resources) -or
                !(Test-OwnerJsonEqual $embedded.Previous.outputs $Snapshot.State.outputs)) { throw 'Plan was not made from the captured state.' }
            $Stage.Value = 'policy'
            $json = if ($Dev) { Read-IsolatedDevPlan $root $path }
            else { Assert-BootstrapApplyPolicy $root $path $root $Transport.Owner -Snapshot -AllowNoChanges:($plan.ExitCode -eq 0) }
        }
        finally { $archive.Dispose() }
        if ($json.applyable -ne ($plan.ExitCode -eq 2) -or (@(Get-PlanChangedResource $json).Count -gt 0) -ne ($plan.ExitCode -eq 2)) {
            throw 'Plan disagrees with the detailed exit code.'
        }
        Assert-IsolatedSnapshotBackend $Working
        $Stage.Value = 'freshness'
        Assert-CurrentStateSnapshot $Transport $Snapshot
        return $json
    }
    finally { $stateStream.Dispose() }
}

function Get-BootstrapCheckChanges {
    param([string]$Revision, $Snapshot, [string]$Root, $Transport, [ref]$Stage)
    $working = Initialize-CheckRoot $Revision $Snapshot $Root $Stage
    $plan = Invoke-CheckPlan $working $Snapshot $Transport $Stage
    $Stage.Value = 'policy'
    Get-BootstrapSnapshotChanges $plan
}

function Invoke-BootstrapDriftCheck {
    param([ref]$ExitCode)
    $ErrorActionPreference = 'Stop'
    $PSNativeCommandUseErrorActionPreference = $false
    $ProgressPreference = $VerbosePreference = $DebugPreference = 'SilentlyContinue'
    $ExitCode.Value = 1
    $stage = 'checkout'
    $transport = $directory = $null
    $code = 1
    try {
        $commit = Get-BootstrapCheckCommit
        $stage = 'applied record'
        $record = Read-BootstrapAppliedRecord $commit
        Assert-MergedRevision $record.revision
        $stage = 'sign-in'
        $transport = Connect-Owner
        $read = Get-StateReadTransport $transport bootstrap
        $snapshot = Read-BootstrapCheckState $read $record ([ref]$stage)
        $stage = 'temporary files'
        New-CheckDirectory 'denz-bootstrap-check-' ([ref]$directory)
        $changes = @(Get-BootstrapCheckChanges $record.revision $snapshot $directory $read ([ref]$stage))
        $result = if ($changes.Count) {
            $code = 2
            'Bootstrap drift check: drift. Block ordinary approval; separate correction authority is required.'
            Format-CheckChange $changes
        }
        else {
            $code = 0
            'Bootstrap drift check: clean.'
        }
        if ($snapshot.State.serial -gt $record.minimumSerial) {
            $result = @($result) + 'Note: the state serial is above the recorded minimum; the applied record may be out of date.'
        }
    }
    catch {
        $code = 1
        $detail = if ($_.Exception.Message -cin 'Unexpected credential field.','Unexpected credential material.') {
            'Unexpected credential evidence; notify the owner privately.'
        }
        else { 'No sign-off.' }
        $result = "Bootstrap drift check: incomplete ($stage). $detail"
    }
    finally {
        if ($directory -and !(Remove-CheckDirectory $directory)) {
            $code = 1
            $result = "Bootstrap drift check: incomplete (temporary files). Remove this directory: $directory"
        }
        if ($transport) { $transport.Deadline.Dispose(); $transport.Client.Dispose() }
    }
    $ExitCode.Value = $code
    $result
}
