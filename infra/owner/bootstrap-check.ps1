#Requires -Version 7.4
# The repeatable bootstrap drift check (design D4). Needs local-apply.ps1 loaded. Keeps no journal, approval or copy.

function Assert-MergedRevision {
    param([string]$Revision)
    & git --no-replace-objects -C $ownerToolingRoot merge-base --is-ancestor $Revision refs/remotes/origin/main *> $null
    if ($LASTEXITCODE) { throw 'Revision is not on main.' }
}

function Get-BootstrapCheckCommit {
    Assert-BootstrapApplyShell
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

function Initialize-BootstrapCheckRoot {
    param([string]$Revision, $Snapshot, [string]$Root, [ref]$Stage)
    $Stage.Value = 'source export'
    $names = @(& git --no-replace-objects -C $ownerToolingRoot ls-tree --name-only "${Revision}:infra/bootstrap" 2>$null)
    if ($LASTEXITCODE) { throw 'Bootstrap sources unavailable.' }
    $sources = @($names | Where-Object { $_ -cmatch '\A[a-z][a-z0-9_.-]*\.tf\z' })
    if ('backend.tf' -cnotin $sources -or '.terraform.lock.hcl' -cnotin $names) { throw 'Bootstrap sources unavailable.' }
    $digests = @{}
    foreach ($name in $sources + '.terraform.lock.hcl') {
        $to = Join-Path $Root $name
        if ($name -ceq 'backend.tf') { [IO.File]::WriteAllText($to,$bootstrapLocalOverride) }
        else {
            & git --no-replace-objects -C $ownerToolingRoot cat-file blob "${Revision}:infra/bootstrap/$name" > $to
            if ($LASTEXITCODE) { throw 'Bootstrap source export failed.' }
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

function Invoke-BootstrapCheckPlan {
    param($Working, $Snapshot, $Transport, [ref]$Stage)
    $Stage.Value = 'planning'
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
        try {
            $plan = Invoke-SnapshotTerraform $root @('plan','-input=false','-lock=false','-refresh=true','-detailed-exitcode',"-out=$path")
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
            $json = Assert-BootstrapApplyPolicy $root $path $root $Transport.Owner -Snapshot -AllowNoChanges:($plan.ExitCode -eq 0)
        }
        finally { $archive.Dispose() }
        if ($json.applyable -ne ($plan.ExitCode -eq 2) -or (@(Get-PlanChangedResource $json).Count -gt 0) -ne ($plan.ExitCode -eq 2)) {
            throw 'Plan disagrees with the detailed exit code.'
        }
        $changes = @(Get-BootstrapSnapshotChanges $json)
        Assert-IsolatedSnapshotBackend $Working
        $Stage.Value = 'freshness'
        Assert-CurrentStateSnapshot $Transport $Snapshot
        return $changes
    }
    finally { $stateStream.Dispose() }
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
        $null = Get-OwnerToken $transport 'https://storage.azure.com'
        # From here the request function allows only GET and HEAD on the bootstrap state blob and its listing.
        $transport.ReadOnly = $true
        $transport.InspectionKey = 'bootstrap'
        $stage = 'state capture'
        $snapshot = Read-CurrentStateSnapshot $transport bootstrap
        $stage = 'state identity'
        if ($snapshot.State.lineage -cne $record.lineage -or $snapshot.State.serial -lt $record.minimumSerial) {
            throw 'State differs from the applied record.'
        }
        Assert-BootstrapStateInventory $snapshot.State $transport.Owner
        $stage = 'temporary files'
        $directory = [IO.Directory]::CreateTempSubdirectory('denz-bootstrap-check-').FullName
        Assert-BootstrapApplyPrivatePath $directory
        if ($directory.StartsWith("$ownerToolingRoot\",[StringComparison]::OrdinalIgnoreCase)) { throw 'Directory is inside the clone.' }
        $working = Initialize-BootstrapCheckRoot $record.revision $snapshot $directory ([ref]$stage)
        $changes = @(Invoke-BootstrapCheckPlan $working $snapshot $transport ([ref]$stage))
        $result = if ($changes.Count) {
            $code = 2
            'Bootstrap drift check: drift. Block ordinary approval; separate correction authority is required.'
            foreach ($change in $changes | Sort-Object -CaseSensitive) { if ($change -ceq 'output') { '- outputs' } else { "- $change" } }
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
        if ($directory) {
            Remove-Item -LiteralPath $directory -Recurse -Force -ErrorAction SilentlyContinue
            if (Test-Path -LiteralPath $directory) {
                $code = 1
                $result = "Bootstrap drift check: incomplete (temporary files). Remove this directory: $directory"
            }
        }
        if ($transport) { $transport.Deadline.Dispose(); $transport.Client.Dispose() }
    }
    $ExitCode.Value = $code
    $result
}
