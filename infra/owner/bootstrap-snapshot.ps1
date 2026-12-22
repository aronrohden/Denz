#Requires -Version 7.4

function Invoke-SnapshotTerraform {
    param([string]$Root, [string[]]$Arguments, [switch]$CaptureOutput, [switch]$RequireEmptyError)
    $binary = Get-Command terraform -CommandType Application | Select-Object -First 1
    $info = [Diagnostics.ProcessStartInfo]::new($binary.Source)
    $info.WorkingDirectory = $Root
    foreach ($argument in $Arguments) { $info.ArgumentList.Add($argument) }
    $info.Environment['CHECKPOINT_DISABLE'] = '1'
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardInput = $info.RedirectStandardOutput = $info.RedirectStandardError = $true
    $info.StandardOutputEncoding = [Text.UTF8Encoding]::new($false,$true)
    $clock = [Diagnostics.Stopwatch]::StartNew()
    $process = [Diagnostics.Process]::Start($info)
    try {
        $process.StandardInput.Close()
        if ($RequireEmptyError) {
            $errorBuffer = [byte[]]::new(1MB)
            $errorRead = $process.StandardError.BaseStream.ReadAtLeastAsync([Memory[byte]]::new($errorBuffer),$errorBuffer.Length,$false).AsTask()
        }
        else { $errorRead = $process.StandardError.BaseStream.CopyToAsync([IO.Stream]::Null) }
        $output = $null
        if ($CaptureOutput) {
            $buffer = [char[]]::new(16MB + 1)
            $outputRead = $process.StandardOutput.ReadBlockAsync($buffer,0,$buffer.Length)
        }
        else { $outputRead = $process.StandardOutput.BaseStream.CopyToAsync([IO.Stream]::Null) }
        $reads = @($outputRead,$errorRead)
        while ($reads.Count) {
            $remaining = [int][Math]::Max(0,600000 - $clock.ElapsedMilliseconds)
            $index = [Threading.Tasks.Task]::WaitAny([Threading.Tasks.Task[]]$reads,$remaining)
            if ($index -lt 0) { throw 'Private Terraform command timed out.' }
            $completed = $reads[$index]
            if (!$completed.IsCompletedSuccessfully) { throw 'Private Terraform output could not be read.' }
            if ($completed -eq $errorRead -and $RequireEmptyError -and $errorRead.Result -gt 0) {
                throw 'Unexpected private Terraform diagnostic.'
            }
            if ($completed -eq $outputRead -and $CaptureOutput) {
                if ($outputRead.Result -eq $buffer.Length) { throw 'Private Terraform output exceeded its bound.' }
                $output = [string]::new($buffer,0,$outputRead.Result).TrimEnd("`r","`n")
            }
            $reads = @($reads | Where-Object { $_ -ne $completed })
        }
        $remaining = [int][Math]::Max(0,600000 - $clock.ElapsedMilliseconds)
        if (!$process.WaitForExit($remaining)) { throw 'Private Terraform command timed out.' }
        return @{ ExitCode = $process.ExitCode; Output = $output }
    }
    finally {
        if (!$process.HasExited) { $process.Kill($true); $null = $process.WaitForExit(5000) }
        $process.Dispose()
    }
}

function Get-SnapshotFileDigest {
    param([string]$Path, [int]$Limit = 16MB)
    $file = Get-BootstrapApplyItem $Path
    Assert-BootstrapApplyPrivatePath $file.FullName
    $stream = [IO.File]::Open($file.FullName,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
    try {
        if ($stream.Length -gt $Limit) { throw 'Private snapshot evidence exceeds its bound.' }
        (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash
    }
    finally { $stream.Dispose() }
}

function New-SnapshotWorkDirectory {
    param([IO.FileStream]$Journal, [string[]]$Checkouts)
    $parent = Split-Path $Journal.Name -Parent
    foreach ($checkout in $Checkouts | Where-Object { $_ }) {
        $absolute = [IO.Path]::GetFullPath($checkout)
        if ($parent.Equals($absolute,[StringComparison]::OrdinalIgnoreCase) -or
            $parent.StartsWith("$absolute\",[StringComparison]::OrdinalIgnoreCase)) { throw 'Snapshot directory would be inside a checkout.' }
    }
    $path = Join-Path $parent ('snapshot-' + [guid]::NewGuid().ToString('N'))
    $null = Get-BootstrapApplyItem $path -Directory -AllowMissing
    $directory = New-Item -ItemType Directory -Path $path
    $null = Get-BootstrapApplyItem $directory.FullName -Directory
    Assert-BootstrapApplyPrivatePath $directory.FullName
    return $directory.FullName
}

function Read-SnapshotSourceJournal {
    param([string]$PrivateRoot)
    $records = @{}
    $journal = Get-BootstrapApplyItem (Join-Path $PrivateRoot 'inspection-sources') -AllowMissing
    if ($journal) {
        Assert-BootstrapApplyPrivatePath $journal.FullName
        $lines = (Read-OwnerOperationFile $journal.FullName 1MB) -csplit "`n"
        if ($lines[-1] -cne '') { throw 'Incomplete inspection source journal.' }
        foreach ($line in $lines | Select-Object -SkipLast 1) {
            if ($line -cnotmatch '\A(snapshot-[0-9a-f]{32}) ([A-F0-9]{64})\z' -or $records.Contains($Matches[1])) {
                throw 'Invalid inspection source journal entry.'
            }
            $records.Add($Matches[1],$Matches[2])
        }
    }
    return $records
}

function Write-SnapshotSourceJournal {
    param([IO.FileStream]$OperationJournal, [string]$Root, [string]$Digest)
    # The caller holds the exclusive attempt journal throughout capture. A separate
    # journal keeps inspection receipts out of the apply and approval chain.
    $privateRoot = Split-Path $OperationJournal.Name -Parent
    $directory = Split-Path $Root -Leaf
    if ((Split-Path $Root -Parent) -cne $privateRoot -or $directory -cnotmatch '\Asnapshot-[0-9a-f]{32}\z' -or
        $Digest -cnotmatch '\A[A-F0-9]{64}\z' -or (Read-SnapshotSourceJournal $privateRoot).Contains($directory)) {
        throw 'Unverified inspection source destination.'
    }
    $path = Join-Path $privateRoot 'inspection-sources'
    $existing = Get-BootstrapApplyItem $path -AllowMissing
    $mode = if ($existing) { [IO.FileMode]::Open } else { [IO.FileMode]::CreateNew }
    $journal = [IO.File]::Open($path,$mode,[IO.FileAccess]::Write,[IO.FileShare]::None)
    try {
        Assert-BootstrapApplyPrivatePath $path
        Write-BootstrapApplyJournal $journal "$directory $Digest"
    }
    finally { $journal.Dispose() }
    if ((Read-SnapshotSourceJournal $privateRoot)[$directory] -cne $Digest) { throw 'Inspection source receipt not recorded.' }
}

function Initialize-IsolatedStatePlan {
    param([string]$Source, [string[]]$Files, [string]$Root, $Snapshot, [IO.FileStream]$Journal, [switch]$Dev)
    $key = if ($Dev) { 'dev' } else { 'bootstrap' }
    if ($Snapshot.Target -cne "$stateOrigin/tfstate-$key/$key.tfstate") { throw 'Unexpected snapshot source target.' }
    $digests = @{}
    foreach ($name in $Files + '.terraform.lock.hcl') {
        $from = Join-Path $Source $name
        $to = Join-Path $Root $name
        $null = Get-BootstrapApplyItem $from
        if ($name -ceq 'backend.tf') { [IO.File]::WriteAllText($to,$bootstrapLocalOverride) }
        else { [IO.File]::Copy($from,$to) }
        $digests[$name] = Get-SnapshotFileDigest $to
    }
    if ($Dev) {
        $inputFile = (Get-BootstrapApplyItem (Join-Path $Source 'env/dev.tfvars')).FullName
        [IO.File]::Copy($inputFile,(Join-Path $Root 'dev.tfvars'))
        $digests['dev.tfvars'] = Get-SnapshotFileDigest (Join-Path $Root 'dev.tfvars') 1KB
    }
    $statePath = Join-Path $Root 'terraform.tfstate'
    $state = [IO.File]::Open($statePath,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
    try { $state.Write($Snapshot.Bytes) }
    finally { $state.Dispose() }
    $digests['terraform.tfstate'] = $Snapshot.Digest
    Assert-IsolatedSnapshotFiles $Root $digests
    # Retain the source binding even if initialization or planning fails later.
    $evidencePath = Join-Path $Root 'inspection-source.json'
    $evidence = ConvertTo-Json -Compress @{ Path = $statePath; Target = $Snapshot.Target; Digest = $Snapshot.Digest }
    $evidenceFile = [IO.File]::Open($evidencePath,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
    try { $evidenceFile.Write([Text.Encoding]::UTF8.GetBytes($evidence)); $evidenceFile.Flush($true) }
    finally { $evidenceFile.Dispose() }
    $digests['inspection-source.json'] = Get-SnapshotFileDigest $evidencePath 4KB
    Write-SnapshotSourceJournal $Journal $Root $digests['inspection-source.json']
    $version = Invoke-SnapshotTerraform $Root @('version','-json') -CaptureOutput
    if ($version.ExitCode -ne 0 -or (Read-OwnerJson $version.Output).terraform_version -cne '1.14.9') {
        throw 'Snapshot Terraform version unverified.'
    }
    $init = Invoke-SnapshotTerraform $Root @('init','-input=false','-lockfile=readonly')
    if ($init.ExitCode -ne 0) { throw 'Isolated backend initialization failed.' }
    $metadata = Join-Path $Root '.terraform/terraform.tfstate'
    $metadataDigest = Get-SnapshotFileDigest $metadata 64KB
    $saved = Read-OwnerJson (Read-OwnerOperationFile $metadata 64KB)
    $backend = $saved.backend
    if ($saved.version -ne 3 -or $saved.terraform_version -cne '1.14.9' -or $backend.type -cne 'local' -or
        $backend.config -isnot [Collections.IDictionary] -or $backend.config.psbase.Count -ne 2 -or
        !$backend.config.Contains('path') -or !$backend.config.Contains('workspace_dir') -or
        $null -ne $backend.config.path -or $null -ne $backend.config.workspace_dir) { throw 'Isolated backend is not the expected local backend.' }
    $workspace = Invoke-SnapshotTerraform $Root @('workspace','show') -CaptureOutput
    if ($workspace.ExitCode -ne 0 -or $workspace.Output -cne 'default') { throw 'Isolated workspace unverified.' }
    return @{ Backend = $backend; Files = $Files; Digests = $digests; MetadataDigest = $metadataDigest; Root = $Root }
}

function Assert-IsolatedSnapshotFiles {
    param([string]$Root, $Digests)
    $null = Get-BootstrapApplyItem $Root -Directory
    Assert-BootstrapApplyPrivatePath $Root
    foreach ($name in $Digests.Keys) {
        if ((Get-SnapshotFileDigest (Join-Path $Root $name)) -cne $Digests[$name]) { throw 'Isolated snapshot inputs changed.' }
    }
    foreach ($item in Get-ChildItem -LiteralPath $Root -Force) {
        if ($item.Name -cnotin $Digests.Keys -and $item.Name -cnotin '.terraform','inspection.tfplan' -and
            $item.Name -cnotmatch '\Aplan-[0-9a-f-]{36}\.json\z') { throw 'Unexpected isolated snapshot artifact.' }
    }
}

function Assert-IsolatedSnapshotBackend {
    param($Working)
    Assert-IsolatedSnapshotFiles $Working.Root $Working.Digests
    Assert-BootstrapWorkspaceMetadata $Working.Root
    if ((Get-SnapshotFileDigest (Join-Path $Working.Root '.terraform/terraform.tfstate') 64KB) -cne $Working.MetadataDigest) {
        throw 'Isolated backend metadata changed.'
    }
}

function Invoke-IsolatedStatePlan {
    param($Working, $Snapshot, $Transport, [scriptblock]$CheckInputs, [switch]$Dev, [ref]$InspectionFiles)
    $root = $Working.Root
    $path = Join-Path $root 'inspection.tfplan'
    [IO.File]::Open($path,[IO.FileMode]::CreateNew).Dispose()
    Assert-BootstrapApplyPrivatePath $path
    $stateStream = [IO.File]::Open((Join-Path $root 'terraform.tfstate'),[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
    try {
        $arguments = @('plan','-input=false','-lock=false','-refresh=true','-detailed-exitcode',"-out=$path")
        if ($Dev) { $arguments += '-var-file=dev.tfvars' }
        Assert-IsolatedSnapshotBackend $Working
        if ($CheckInputs) { & $CheckInputs }
        Assert-CurrentStateSnapshot $Transport $Snapshot
        try { $plan = Invoke-SnapshotTerraform $root $arguments }
        finally {
            try { Assert-CurrentStateSnapshot $Transport $Snapshot }
            finally {
                Assert-IsolatedSnapshotBackend $Working
                if ($CheckInputs) { & $CheckInputs }
            }
        }
        if ($plan.ExitCode -notin 0,2) { throw 'Snapshot refresh or planning failed.' }
        $null = Get-BootstrapApplyItem $path
        Assert-BootstrapApplyPrivatePath $path
        $archive = [IO.File]::Open($path,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
        try {
            if ($archive.Length -gt 16MB) { throw 'Snapshot plan exceeds its bound.' }
            if ($null -ne $InspectionFiles) {
                $planDigest = (Get-FileHash -InputStream $archive).Hash
                $archive.Position = 0
            }
            $embedded = Read-BootstrapPlanSnapshot $archive $root $Working
            if ($embedded.Prior.lineage -cne $Snapshot.State.lineage -or $embedded.Prior.serial -ne $Snapshot.State.serial -or
                !(Test-OwnerJsonEqual $embedded.Previous.resources $Snapshot.State.resources) -or
                !(Test-OwnerJsonEqual $embedded.Previous.outputs $Snapshot.State.outputs)) { throw 'Plan was not made from the verified snapshot.' }
            $exportPath = $null
            if ($Dev) { $json = Read-IsolatedDevPlan $root $path $plan.ExitCode }
            else {
                $json = Assert-BootstrapApplyPolicy $root $path $root $Transport.Owner -Snapshot `
                    -AllowNoChanges:($plan.ExitCode -eq 0) -PrivateExportPath ([ref]$exportPath)
            }
            if ($json.applyable -ne ($plan.ExitCode -eq 2) -or
                (@(Get-PlanChangedResource $json).Count -gt 0) -ne ($plan.ExitCode -eq 2)) {
                throw 'Isolated plan disagrees with the detailed exit code.'
            }
        }
        finally { $archive.Dispose() }
        Assert-IsolatedSnapshotBackend $Working
        if ($CheckInputs) { & $CheckInputs }
        Assert-CurrentStateSnapshot $Transport $Snapshot
        if ($null -ne $InspectionFiles) {
            if (!$exportPath -or !(Test-OwnerJsonEqual $json (Read-OwnerJson (Read-OwnerOperationFile $exportPath)))) {
                throw 'Private inspection export differs from verified policy input.'
            }
            $InspectionFiles.Value = @{ $stateStream.Name = $Snapshot.Digest; $path = $planDigest; $exportPath = Get-SnapshotFileDigest $exportPath
                (Join-Path $root 'inspection-source.json') = $Working.Digests['inspection-source.json'] }
        }
        return $json
    }
    finally { $stateStream.Dispose() }
}

function Get-BootstrapSnapshotChanges {
    param($Plan)
    $changes = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($item in Get-PlanChangedResource $Plan) { $null = $changes.Add($item) }
    if ($Plan.Contains('resource_drift')) {
        if ($Plan.resource_drift -isnot [array]) { throw 'Incomplete resource drift evidence.' }
        $targets = Get-BootstrapResourceTarget
        $seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
        foreach ($item in $Plan.resource_drift) {
            $actions = $item.change.actions
            if ($item.address -isnot [string] -or $item.address -cnotin $targets.Keys -or $item.mode -cne 'managed' -or
                !$seen.Add($item.address) -or $item.previous_address -or $item.deposed -or
                $actions -isnot [array] -or $actions.Count -ne 1 -or $actions[0] -cnotin 'update','delete') {
                throw 'Unverified resource drift evidence.'
            }
            $null = $changes.Add($item.address)
        }
    }
    return $changes
}

function Get-BootstrapAppliedTargetScope {
    param([string]$Owner)
    # Local first apply and later migration refer to the same logical foundation target.
    Get-OwnerOperationFingerprint ("$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" + "`n" + $Owner.ToLowerInvariant())
}

function Assert-CurrentBootstrapMigrationReceipt {
    param($Remote, $Migration)
    if ($Remote.State.serial -ne $Migration.Serial -or $Remote.Version -cne $Migration.Version -or
        $Remote.ETag -cne $Migration.ETag -or $Remote.Digest -cne $Migration.Digest) {
        throw 'Snapshot differs from verified migration.'
    }
}

function Read-BootstrapSnapshotSourceProof {
    param([IO.FileStream]$Journal, $Context, [string]$DiagnosedCleanup)
    $last = Read-BootstrapApplyJournal $Journal
    $reviewedPartialCleanup = $DiagnosedCleanup -and $last.Id -ceq $DiagnosedCleanup -and
        $last.Pending -and $last.Operation -ceq 'state cleanup' -and $last.OperationReview
    if (($last.Status -cin 'failed','uncertain' -and !$reviewedPartialCleanup) -or ($last.MigrationSeen -and !$last.VerifiedMigration)) {
        throw 'Owner operation requires diagnosis.'
    }
    $applied = if ($last.AppliedBootstrap) { $last.AppliedBootstrap } else { $last.ReconciledBootstrap }
    if (!$applied -or $applied.Revision -cne $Context.Revision -or
        $applied.TargetScope -cne (Get-BootstrapAppliedTargetScope $Context.Owner)) { throw 'Last successful bootstrap source is unverified.' }
    if ($last.BootstrapRecoverySeen) {
        if (!$last.BootstrapRecovery -or $last.LatestProvenBootstrap.Id -cne $applied.Id) {
            throw 'Verified bootstrap recovery is required.'
        }
        if ($last.BootstrapRecovery.ApplyId -ceq $applied.Id) {
            if ($last.BootstrapRecovery.OriginalSerial -ne $applied.Serial) { throw 'Unverified bootstrap recovery serial.' }
            $proof = (Get-BootstrapRecoveryApply $last $Context).Clone()
            $proof.Recovery = $last.BootstrapRecovery
            return $proof
        }
    }
    $target = "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate"
    if ($applied.RemoteScope -ceq (Get-OwnerOperationFingerprint $target.ToUpperInvariant())) { return $applied }
    $migration = $last.VerifiedMigration
    if (!$migration -or $migration.ApplyId -cne $applied.Id -or $migration.Revision -cne $applied.Revision) {
        throw 'Verified bootstrap migration is required.'
    }
    $proof = $applied.Clone()
    $proof.Migration = $migration
    return $proof
}

function Get-VerifiedBootstrapSnapshot {
    param($Context, $Clearance, $Exclusivity, [string]$CurrentConversation, $ExpectedState, $RecoveryCopies,
        [ref]$PrivateDirectory, $Transport, [IO.FileStream]$Journal, [string[]]$OtherCheckouts)
    $procedure = 'bootstrap snapshot check'
    Assert-BootstrapApplyShell
    Assert-OwnerOperationClearance $Clearance $procedure
    Assert-OwnerOperationContext $Context
    Assert-OwnerOperationExclusivity $Exclusivity $procedure $Context $CurrentConversation
    $sourceProof = Read-BootstrapSnapshotSourceProof $Journal $Context
    Assert-OwnerEvidenceFields $ExpectedState @('Lineage','Serial')
    Assert-Identifier $ExpectedState.Lineage
    if ($ExpectedState.Serial -isnot [long] -or $ExpectedState.Serial -lt 0 -or $Context.Source -or
        $Context.SourceEvidence -cnotmatch '\A[A-F0-9]{64}\z' -or $Context.Backend -cne 'remote' -or
        $Context.Environment -cne 'shared/dev' -or $Context.Target -cne "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" -or
        $Transport.Owner -ine $Context.Owner) { throw 'Unverified bootstrap snapshot context.' }
    $checkout = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
    if ($checkout.Root -cne $Context.Root) { throw 'Unverified bootstrap snapshot root.' }
    Assert-BootstrapApplyPrivatePath $checkout.Root
    $null = Get-BootstrapApplyBackend $checkout remote -AllowRecoveryCopies -MetadataOnly
    $metadata = Join-Path $checkout.Root '.terraform/terraform.tfstate'
    $digest = Get-SnapshotFileDigest $metadata 64KB
    $recovery = $sourceProof.Recovery
    $remote = if ($recovery) {
        if ($Context.TargetEvidence -cne "$($recovery.ETag) $($recovery.Version)") { throw 'Exact restored version must be reviewed.' }
        Assert-BootstrapRecoverySnapshot (Read-BootstrapRecoveryDestination $Transport) $recovery $Context
    }
    else { Read-CurrentStateSnapshot $Transport bootstrap }
    if ($remote.Digest -cne $Context.SourceEvidence -or $remote.State.lineage -cne $ExpectedState.Lineage -or
        $remote.State.serial -ne $ExpectedState.Serial -or $remote.State.lineage -ine $sourceProof.Lineage -or
        ($remote.State.serial -lt $sourceProof.Serial -and !$recovery) -or ($Context.Contains('TargetEvidence') -and
        $Context.TargetEvidence -cne "$($remote.ETag) $($remote.Version)")) { throw 'Snapshot differs from reviewed state.' }
    $migration = $sourceProof.Migration
    if ($migration) { Assert-CurrentBootstrapMigrationReceipt $remote $migration }
    Assert-BootstrapStateInventory $remote.State $Transport.Owner
    $copies = if ($recovery) { Assert-BootstrapSnapshotRecoveryCopies $Journal $recovery $Context $RecoveryCopies }
    else {
        Assert-ExternalBootstrapRecoveryCopies $RecoveryCopies $Context $remote.State
        Get-VerifiedBootstrapRecoveryCopies $checkout.Root $remote.State $Transport.Owner
    }
    if (!(Test-OwnerJsonEqual $sourceProof (Read-BootstrapSnapshotSourceProof $Journal $Context))) { throw 'Bootstrap source proof changed.' }
    $directory = New-SnapshotWorkDirectory $Journal (@($ownerToolingRoot,$Context.Checkout) + $OtherCheckouts)
    if ($null -ne $PrivateDirectory) { $PrivateDirectory.Value = $directory }
    $working = Initialize-IsolatedStatePlan $checkout.Root $checkout.Sources $directory $remote $Journal
    $binding = @{ MetadataDigest = $digest; Copies = $copies; RecoveryCopies = $RecoveryCopies; Remote = $remote
        Working = $working; SourceProof = $sourceProof }
    $json = Invoke-IsolatedStatePlan $working $remote $Transport {
        Assert-BootstrapSnapshotInputs $binding $Context $Clearance $Exclusivity $CurrentConversation $Journal
    }
    $binding.Changes = @(Get-BootstrapSnapshotChanges $json)
    return $binding
}

function Assert-BootstrapSnapshotInputs {
    param($Binding, $Context, $Clearance, $Exclusivity, [string]$CurrentConversation, [IO.FileStream]$Journal)
    Assert-BootstrapApplyShell
    Assert-OwnerOperationClearance $Clearance 'bootstrap snapshot check'
    Assert-OwnerOperationExclusivity $Exclusivity 'bootstrap snapshot check' $Context $CurrentConversation
    if (!(Test-OwnerJsonEqual $Binding.SourceProof (Read-BootstrapSnapshotSourceProof $Journal $Context))) { throw 'Bootstrap source proof changed.' }
    $checkout = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
    $null = Get-BootstrapApplyBackend $checkout remote -AllowRecoveryCopies -MetadataOnly
    $state = $Binding.Remote.State
    if ($checkout.Root -cne $Context.Root -or
        (Get-SnapshotFileDigest (Join-Path $checkout.Root '.terraform/terraform.tfstate') 64KB) -cne $Binding.MetadataDigest) {
        throw 'Bootstrap metadata or recovery bytes changed.'
    }
    if ($Binding.SourceProof.Recovery) {
        $null = Assert-BootstrapSnapshotRecoveryCopies $Journal $Binding.SourceProof.Recovery $Context $Binding.RecoveryCopies
    }
    else {
        if (!(Test-OwnerJsonEqual $Binding.Copies (Get-VerifiedBootstrapRecoveryCopies $checkout.Root $state $Context.Owner))) {
            throw 'Bootstrap metadata or recovery bytes changed.'
        }
        Assert-ExternalBootstrapRecoveryCopies $Binding.RecoveryCopies $Context $state
    }
}

function Get-VerifiedExternalBootstrapRecoveryInventory {
    param($Copies, $Context, $RemoteState)
    if ($Copies -isnot [Collections.IDictionary] -or $Copies.psbase.Count -gt 64) { throw 'Unverified external copy inventory.' }
    $records = @(foreach ($path in $Copies.psbase.Keys | Sort-Object -CaseSensitive) {
        Assert-OwnerEvidenceText $path
        if ($path.StartsWith($Context.Checkout + [IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase) -or
            $Copies[$path] -isnot [string] -or $Copies[$path] -cnotmatch '\A[A-F0-9]{64}\z' -or
            (Get-SnapshotFileDigest $path) -cne $Copies[$path]) { throw 'Unverified external recovery copy.' }
        $copy = Read-OwnerState (Read-OwnerOperationFile $path)
        if ($copy.lineage -cne $RemoteState.lineage -or $copy.serial -gt $RemoteState.serial -or
            ($copy.serial -eq $RemoteState.serial -and (!(Test-OwnerJsonEqual $copy.resources $RemoteState.resources) -or
             !(Test-OwnerJsonEqual $copy.outputs $RemoteState.outputs)))) { throw 'External recovery copy differs.' }
        Assert-BootstrapStateInventory $copy $Context.Owner
        "$path`n$($Copies[$path])"
    })
    return Get-OwnerOperationFingerprint (ConvertTo-Json -InputObject $records -Compress)
}

function Assert-ExternalBootstrapRecoveryCopies {
    param($Copies, $Context, $RemoteState)
    $digest = Get-VerifiedExternalBootstrapRecoveryInventory $Copies $Context $RemoteState
    if ($Context.FileInventoryDigest -cne $digest) { throw 'External recovery inventory differs from review.' }
}

function Invoke-BootstrapSnapshotCheck {
    param($Context, $Clearance, $Exclusivity, [string]$CurrentConversation, $ExpectedState, $RecoveryCopies,
        [ref]$Evidence, [ref]$PrivateDirectory, [ref]$ExitCode)
    $ErrorActionPreference = 'Stop'
    $PSNativeCommandUseErrorActionPreference = $false
    $ProgressPreference = $VerbosePreference = $DebugPreference = 'SilentlyContinue'
    $journal = $transport = $null
    try {
        if ($null -ne $ExitCode) { $ExitCode.Value = 1 }
        if ($null -ne $Evidence) { $Evidence.Value = $null }
        if ($null -ne $PrivateDirectory) { $PrivateDirectory.Value = $null }
        Assert-BootstrapApplyShell
        Assert-OwnerOperationClearance $Clearance 'bootstrap snapshot check'
        Assert-OwnerOperationContext $Context
        Assert-OwnerOperationExclusivity $Exclusivity 'bootstrap snapshot check' $Context $CurrentConversation
        $checkout = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
        if ($checkout.Root -cne $Context.Root) { throw 'Unverified bootstrap snapshot root.' }
        $journal = Open-OwnerOperationJournal $Context.Root
        $null = Read-BootstrapSnapshotSourceProof $journal $Context
        $transport = Connect-Owner
        $result = Get-VerifiedBootstrapSnapshot $Context $Clearance $Exclusivity $CurrentConversation $ExpectedState $RecoveryCopies `
            $PrivateDirectory $transport $journal
        if ($null -ne $Evidence) {
            $Evidence.Value = @{ Target = $result.Remote.Target; Revision = $Context.Revision; Version = $result.Remote.Version
                ETag = $result.Remote.ETag; Digest = $result.Remote.Digest; Lineage = $result.Remote.State.lineage
                Serial = $result.Remote.State.serial; Clean = !$result.Changes.Count }
        }
        if ($result.Changes.Count) {
            if ($null -ne $ExitCode) { $ExitCode.Value = 2 }
            return 'Bootstrap snapshot check: confirmed drift. Block ordinary approval; separate correction authority is required.'
        }
        if ($null -ne $ExitCode) { $ExitCode.Value = 0 }
        return 'Bootstrap snapshot check: no changes.'
    }
    catch {
        if ($_.Exception.Message -cin 'Unexpected credential field.','Unexpected credential material.') {
            return 'Bootstrap snapshot check: incomplete verification. Unexpected credential evidence; notify the owner privately.'
        }
        return 'Bootstrap snapshot check: incomplete verification. Fresh verification required; no approval or sign-off.'
    }
    finally {
        if ($journal) { $journal.Dispose() }
        if ($transport) { $transport.Deadline.Dispose(); $transport.Client.Dispose() }
    }
}
