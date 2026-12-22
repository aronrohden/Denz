#Requires -Version 7.4

function Invoke-TerraformMigrationPrompt {
    param([Diagnostics.ProcessStartInfo]$Info, [ValidateSet('azurerm','local','http')][string]$Destination,
        [scriptblock]$Confirm, [int]$TimeoutMilliseconds = 600000)
    $prompt = @"
Do you want to copy existing state to the new backend?
  Pre-existing state was found while migrating the previous "local" backend to the
  newly configured "$Destination" backend. No existing state was found in the newly
  configured "$Destination" backend. Do you want to copy this state to the new "$Destination"
  backend? Enter "yes" to copy and "no" to start with an empty state.

  Enter a value:
"@.Replace("`r`n","`n") + ' '
    $Info.UseShellExecute = $false
    $Info.CreateNoWindow = $true
    $Info.RedirectStandardInput = $Info.RedirectStandardOutput = $Info.RedirectStandardError = $true
    $Info.StandardOutputEncoding = [Text.UTF8Encoding]::new($false,$true)
    $Info.StandardErrorEncoding = $Info.StandardOutputEncoding
    $inputRequest = [regex]::new('(?im)^[ \t]*enter a value[ \t]*:')
    $process = [Diagnostics.Process]::Start($Info)
    $deadline = [Threading.CancellationTokenSource]::new($TimeoutMilliseconds)
    $shutdown = [Threading.CancellationTokenSource]::new()
    $waitToken = $deadline.Token
    try {
        $errors = [char[]]::new(32KB + 1)
        $stderr = $process.StandardError.ReadBlockAsync($errors,0,$errors.Length)
        $buffer = [char[]]::new(1024)
        $stdout = [Text.StringBuilder]::new()
        $answered = $closed = $confirmationFailed = $false
        while ($count = $process.StandardOutput.ReadAsync($buffer,0,$buffer.Length).WaitAsync($waitToken).GetAwaiter().GetResult()) {
            $null = $stdout.Append($buffer,0,$count)
            if ($stdout.Length -gt 32KB -or ($stderr.IsCompletedSuccessfully -and $stderr.Result -eq $errors.Length)) {
                throw 'Migration output exceeds its bound.'
            }
            $text = $stdout.ToString().Replace("`r`n","`n")
            if ($text -match '[\x00-\x08\x0B\x0C\x0E-\x1F\x7F]|\r(?!\z)') { throw 'Malformed migration output.' }
            if (!$closed -and $text.Contains('  Enter a value: ',[StringComparison]::Ordinal)) {
                try {
                    if (($text -ceq $prompt -or $text.EndsWith("`n$prompt",[StringComparison]::Ordinal)) -and
                        $inputRequest.Matches($text).Count -eq 1 -and !$process.HasExited) {
                        try {
                            $approved = & $Confirm
                            $deadline.Token.ThrowIfCancellationRequested()
                        }
                        catch {
                            $confirmationFailed = $true
                            $shutdown.CancelAfter(5000)
                            $waitToken = $shutdown.Token
                        }
                        if (!$confirmationFailed -and $approved -ceq $true -and $approved -is [bool] -and !$process.HasExited) {
                            $process.StandardInput.WriteLine('yes')
                            $answered = $true
                        }
                    }
                }
                finally { $process.StandardInput.Close(); $closed = $true }
            }
        }
        $null = $process.WaitForExitAsync($waitToken).GetAwaiter().GetResult()
        $prompts = $inputRequest.Matches($stdout.ToString()).Count
        $errorLength = $stderr.WaitAsync($waitToken).GetAwaiter().GetResult()
        if ($confirmationFailed) { throw 'Migration confirmation evidence is unverified.' }
        return @{ Exit = $process.ExitCode; Answers = [int]$answered; Prompts = $prompts; ErrorLength = $errorLength }
    }
    finally {
        $process.StandardInput.Close()
        if (!$process.HasExited) { $process.Kill($true); $null = $process.WaitForExit(5000) }
        $shutdown.Dispose()
        $deadline.Dispose()
        $process.Dispose()
    }
}

function Get-BootstrapMigrationProcessInfo {
    param([string]$Root)
    $binary = Get-Command terraform -CommandType Application | Select-Object -First 1
    $info = [Diagnostics.ProcessStartInfo]::new($binary.Source)
    $info.WorkingDirectory = $Root
    $info.Environment['CHECKPOINT_DISABLE'] = '1'
    foreach ($argument in 'init','-migrate-state','-lock=true','-input=true','-no-color','-lockfile=readonly') {
        $info.ArgumentList.Add($argument)
    }
    return $info
}

function Invoke-BootstrapMigrationProcess {
    param([string]$Root, [scriptblock]$Confirm)
    Invoke-TerraformMigrationPrompt (Get-BootstrapMigrationProcessInfo $Root) azurerm $Confirm
}

function Get-BootstrapMigrationBackendDigest {
    param($Checkout)
    if ($Checkout.Sources -match '(?:^|_)override\.tf\z') { throw 'Tracked Terraform override could change the migration backend.' }
    $body = Read-OwnerOperationFile (Join-Path $Checkout.Root 'backend.tf') 1KB
    $expected = '\Aterraform\s*\{\s*backend\s+"azurerm"\s*\{\s*' +
        'storage_account_name\s*=\s*"stdenzsharedswc"\s+' +
        'container_name\s*=\s*"tfstate-bootstrap"\s+key\s*=\s*"bootstrap\.tfstate"\s+' +
        'use_azuread_auth\s*=\s*true\s+use_cli\s*=\s*true\s*(?:snapshot\s*=\s*false\s*)?\}\s*\}\s*\z'
    if ($body -cnotmatch $expected) { throw 'Migration backend or snapshot setting is unverified.' }
    Get-OwnerOperationFingerprint $body
}

function Read-StateFirstUseBlob {
    param($Reply, [ValidateSet('bootstrap','dev')][string]$Key = 'bootstrap')
    if ($Reply.Status -ne 200 -or $Reply.Length -isnot [long] -or $Reply.Length -lt 0 -or $Reply.Length -gt 16MB -or
        $Reply.Bytes -isnot [byte[]] -or $Reply.Bytes.Length -ne $Reply.Length -or
        $Reply.ETag -isnot [string] -or $Reply.ETag -cnotmatch $ownerStateETagPattern -or
        $Reply.'x-ms-version-id' -isnot [string] -or $Reply.'x-ms-version-id' -cnotmatch $ownerStateVersionPattern) {
        throw 'First-use history bytes are unverified.'
    }
    $null = [DateTimeOffset]::ParseExact($Reply.'x-ms-version-id',"yyyy-MM-dd'T'HH:mm:ss.fffffff'Z'",
        [Globalization.CultureInfo]::InvariantCulture,[Globalization.DateTimeStyles]::AssumeUniversal)
    $metadata = @($Reply.psbase.Keys | Where-Object { $_ -like 'x-ms-meta-*' })
    $raw = $lock = $null
    if ($metadata.Count) {
        $raw = $Reply.'x-ms-meta-terraformlockid'
        if ($metadata.Count -ne 1 -or $raw -isnot [string] -or !$raw.Length -or $raw.Length -gt 4096 -or
            $raw -cnotmatch '\A[A-Za-z0-9+/]+={0,2}\z') { throw 'Unexpected first-use blob metadata.' }
        $lock = Read-OwnerJson ([Text.UTF8Encoding]::new($false,$true).GetString([Convert]::FromBase64String($raw)))
        Assert-OwnerEvidenceFields $lock @('ID','Operation','Info','Who','Version','Created','Path')
        Assert-Identifier $lock.ID
        $operations = if ($Key -ceq 'bootstrap') { 'init','migration destination state' } else { 'init' }
        if ($lock.Path -cne "tfstate-$Key/$Key.tfstate" -or $lock.Version -cne '1.14.9' -or
            $lock.Operation -cnotin $operations -or $lock.Info -isnot [string] -or $lock.Info.Length -or
            $lock.Created -isnot [datetime] -or $lock.Created.Kind -ne [DateTimeKind]::Utc) { throw 'First-use lock metadata is unverified.' }
        Assert-OwnerEvidenceText $lock.Who 256
    }
    $state = if ($Reply.Length) { Read-OwnerState ([Text.UTF8Encoding]::new($false,$true).GetString($Reply.Bytes)) }
    return @{ Version = $Reply.'x-ms-version-id'; ETag = $Reply.ETag; Bytes = $Reply.Bytes; State = $state; Lock = $lock
        Digest = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($Reply.Bytes)); LockMetadata = $raw }
}

function Read-BootstrapMigrationVersions {
    param($Transport, [string]$Target, $Current, $Source, $Prompt)
    $entries = @(Read-StateFirstUseHistory $Transport bootstrap | Sort-Object Version -CaseSensitive)
    $currentEntry = @($entries | Where-Object Current -CEQ 'true')
    if ($currentEntry.Count -ne 1 -or $currentEntry[0].Version -cne $Current.Version -or $entries[-1].Version -cne $Current.Version -or
        @($entries | Where-Object { $_.Deleted -ceq 'true' }).Count) { throw 'Incomplete migration version history.' }

    # Terraform's zero-byte Put and the empty-state Put under the init lease
    # must each be present. Metadata-only transitions cannot stand in for them.
    $lastStage = -1
    $initialDigest = $initialLock = $null
    $proof = @(foreach ($entry in $entries) {
        $version = [uri]::EscapeDataString($entry.Version)
        $blob = Read-StateFirstUseBlob (Send-OwnerRequest $Transport "$Target`?versionid=$version" -StateBytes)
        if ($blob.Version -cne $entry.Version -or ($entry.Current -ceq 'true' -and
            ($blob.ETag -cne $Current.ETag -or $blob.Digest -cne $Current.Digest -or $blob.LockMetadata -cne $Current.LockMetadata))) {
            throw 'Migration version differs from current or listed evidence.'
        }
        $kind = $blob.Lock.Operation
        $state = $blob.State
        if ($state -and !$state.resources.Count -and !$state.outputs.Count) {
            if ($state.lineage -ceq $Source.lineage -or $state.serial -ne 1L -or $state.terraform_version -cne '1.14.9' -or
                $state.check_results -or ($initialDigest -and $initialDigest -cne $blob.Digest)) { throw 'Unexpected empty state history.' }
            $initialDigest = $blob.Digest
            $stage = switch -CaseSensitive ($kind) { 'init' { 2 } 'migration destination state' { 4 } default { 3 } }
        }
        elseif (!$state) {
            if ($kind -and $kind -cne 'init') { throw 'Unexpected zero-byte state history.' }
            $stage = [int][bool]$kind
        }
        else {
            if (!$Prompt -or $blob.Digest -cne $Current.Digest -or ($kind -and $kind -cne 'migration destination state')) {
                throw 'Unexplained populated state history.'
            }
            $stage = if ($kind) { 5 } else { 6 }
        }
        if ($kind -ceq 'init') {
            if ($initialLock -and $initialLock.LockMetadata -cne $blob.LockMetadata) { throw 'Conflicting initialization leases.' }
            $initialLock = $blob
        }
        elseif ($kind -ceq 'migration destination state') {
            $expectedLock = if ($Prompt) { $Prompt.LockMetadata } else { $Current.LockMetadata }
            if ($blob.LockMetadata -cne $expectedLock -or ($initialLock -and ($blob.Lock.ID -ceq $initialLock.Lock.ID -or
                $blob.Lock.Who -cne $initialLock.Lock.Who -or $blob.Lock.Created -lt $initialLock.Lock.Created))) {
                throw 'Conflicting migration leases.'
            }
        }
        if ($stage -le $lastStage) { throw 'Unexplained migration version transition.' }
        $lastStage = $stage
        [ordered]@{
            Version = $blob.Version; ETag = $blob.ETag; Digest = $blob.Digest; Stage = $stage
            MetadataDigest = Get-OwnerOperationFingerprint $blob.LockMetadata
        }
    })
    if (0 -notin $proof.Stage -or 2 -notin $proof.Stage -or (!$Prompt -and $lastStage -ne 4) -or
        ($Prompt -and ($lastStage -ne 6 -or 5 -notin $proof.Stage))) {
        throw 'Migration history does not show the confirmed first-use transition.'
    }
    if ($Prompt) {
        $precopy = @($proof | Where-Object Stage -LE 4)
        if (!(Test-OwnerJsonEqual $precopy $Prompt.History)) { throw 'Pre-confirmation history changed.' }
    }
    return ,$proof
}

function Read-BootstrapMigrationPromptEvidence {
    param($Transport, [string]$Target, $Source)
    $reply = Send-OwnerRequest $Transport $Target -StateBytes
    $current = Read-StateFirstUseBlob $reply
    if ($reply.'x-ms-lease-status' -cne 'locked' -or $reply.'x-ms-lease-state' -cne 'leased' -or
        $current.Lock.Operation -cne 'migration destination state') { throw 'Migration lease at confirmation is unverified.' }
    $current.History = Read-BootstrapMigrationVersions $Transport $Target $current $Source
    $held = Send-OwnerRequest $Transport $Target HEAD -Headers @{ 'If-Match' = $current.ETag; 'x-ms-lease-id' = $current.Lock.ID }
    if ($held.Status -ne 200 -or $held.'x-ms-lease-status' -cne 'locked' -or $held.'x-ms-lease-state' -cne 'leased' -or
        $held.'x-ms-version-id' -cne $current.Version -or $held.ETag -cne $current.ETag -or
        $held.'x-ms-meta-terraformlockid' -cne $current.LockMetadata -or $held.Length -ne $current.Bytes.Length) {
        throw 'Migration state or lease changed before the response.'
    }
    return $current
}

function Read-VerifiedBootstrapMigration {
    param($Transport, [string]$Target, $Source, $Prompt)
    $reply = Send-OwnerRequest $Transport $Target -StateBytes
    Assert-CurrentStateProperties $reply
    $remote = Read-StateFirstUseBlob $reply
    $state = $remote.State
    if ($remote.Lock -or $state.lineage -cne $Source.lineage -or $state.serial -ne ($Source.serial + 1L) -or
        $state.terraform_version -cne '1.14.9' -or !(Test-OwnerJsonEqual $state.resources $Source.resources) -or
        !(Test-OwnerJsonEqual $state.outputs $Source.outputs)) { throw 'Migrated state differs from the verified source.' }
    Assert-BootstrapStateInventory $state $Transport.Owner
    $remote.Target = $Target
    $remote.History = Read-BootstrapMigrationVersions $Transport $Target $remote $Source $Prompt
    Assert-CurrentStateSnapshot $Transport $remote
    return $remote
}

function Assert-BootstrapMigrationCopies {
    param($Context, $Reviewed, $RecoveryCopies, [string]$RecoveryPath)
    $source = $Reviewed.State
    $copies = Get-VerifiedBootstrapRecoveryCopies $Context.Root $source $Context.Owner
    $backup = if ($copies.Contains('terraform.tfstate.backup')) { $copies['terraform.tfstate.backup'] } else { 'absent' }
    if ($copies['terraform.tfstate'] -cne $Reviewed.PrimaryDigest -or $backup -cne $Reviewed.BackupDigest -or
        (Get-SnapshotFileDigest $RecoveryPath) -cne $Reviewed.PrimaryDigest -or
        (Get-VerifiedExternalBootstrapRecoveryInventory $RecoveryCopies $Context $source) -cne $Reviewed.ExternalDigest) {
        throw 'Migration recovery material changed.'
    }
}

function Assert-BootstrapMigrationPending {
    param([IO.FileStream]$Journal, $Approval, $Reviewed)
    $current = Read-BootstrapApplyJournal $Journal
    $proof = if ($current.AppliedBootstrap) { $current.AppliedBootstrap } else { $current.ReconciledBootstrap }
    if (!$current.Pending -or $current.Id -cne $Approval.Id -or $current.Operation -cne 'bootstrap migration' -or
        $current.OperationReview -cne $Reviewed.Digest -or !(Test-OwnerJsonEqual $proof $Reviewed.Proof)) {
        throw 'Migration attempt or applied provenance changed.'
    }
    return $current
}

function Read-BootstrapMigrationReview {
    param([IO.FileStream]$Journal, $Context, $ReconciliationContext, $Files, $RecoveryCopies, [string]$RecoveryPath)
    $proof = Read-BootstrapMigrationSourceProof $Journal $Context $ReconciliationContext $Files
    $checkout = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
    $prepared = Get-BootstrapPreparedEvidence $checkout $Context.Owner -PreparedMigration
    if ($proof.PreparedDigest -cne $prepared.Digest -or $prepared.State.serial -eq [long]::MaxValue) { throw 'Invalid prepared source.' }
    $parent = Split-Path $Journal.Name -Parent
    if ((Split-Path $RecoveryPath -Parent) -cne $parent -or
        (Split-Path $RecoveryPath -Leaf) -cnotmatch '\Amigration-[0-9a-f-]{36}\.tfstate\z' -or
        @(@($Context.Checkout,$ownerToolingRoot) | Where-Object {
            $parent.Equals($_,[StringComparison]::OrdinalIgnoreCase) -or
            $parent.StartsWith($_ + [IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)
        }).Count -or
        (Get-BootstrapApplyItem $RecoveryPath -AllowMissing)) { throw 'Migration recovery destination is unverified.' }
    $prepared.Proof = $proof
    $prepared.BackendDigest = Get-BootstrapMigrationBackendDigest $checkout
    $prepared.ExternalDigest = Get-VerifiedExternalBootstrapRecoveryInventory $RecoveryCopies $Context $prepared.State
    if ($proof.ReconciliationId) {
        $retained = (Read-BootstrapReconciliationRecords $Files).Preparation.ExternalCopies
        foreach ($path in $retained.psbase.Keys) {
            if ($RecoveryCopies[$path] -cne $retained[$path]) { throw 'Retained migration inventory is incomplete.' }
        }
    }
    $prepared.Digest = Get-OwnerOperationFingerprint (ConvertTo-Json -Compress -InputObject @($prepared.Digest,
        (Read-BootstrapApplyJournal $Journal).JournalDigest,$RecoveryPath,$prepared.ExternalDigest,$prepared.BackendDigest))
    return $prepared
}

function Test-BootstrapMigrationFailureInspection {
    param($Context, [string]$RecoveryPath, $Transport)
    $complete = $true
    $metadata = Join-Path $Context.Root '.terraform/terraform.tfstate'
    foreach ($path in $Context.Source,$metadata,$RecoveryPath) {
        $limit = if ($path -ceq $metadata) { 64KB } else { 16MB }
        try { $null = Get-SnapshotFileDigest $path $limit } catch { $complete = $false }
    }
    try {
        $backup = Get-BootstrapApplyItem (Join-Path $Context.Root 'terraform.tfstate.backup') -AllowMissing
        if ($backup) { $null = Get-SnapshotFileDigest $backup.FullName }
    }
    catch { $complete = $false }
    $inspection = $null
    try {
        $inspection = New-StateFirstUseInspectionTransport $Transport
        $state = $null
        try {
            $reply = Send-OwnerRequest $inspection $Context.Target -StateBytes
            if ($reply.Status -eq 200) { $state = Read-StateFirstUseBlob $reply }
            elseif ($reply.Status -ne 404 -or $reply.'x-ms-error-code' -cne 'BlobNotFound') { $complete = $false }
        }
        catch { $complete = $false }
        try {
            $head = Send-OwnerRequest $inspection $Context.Target HEAD
            if ($state) {
                if ($head.Status -ne 200 -or $head.ETag -cne $state.ETag -or $head.'x-ms-version-id' -cne $state.Version -or
                    $head.Length -ne $state.Bytes.Length -or $head.'x-ms-lease-status' -cnotin 'locked','unlocked' -or
                    $head.'x-ms-lease-state' -cnotin 'leased','available','expired','breaking','broken') { $complete = $false }
            }
            elseif ($head.Status -ne 404 -or $head.'x-ms-error-code' -cne 'BlobNotFound') { $complete = $false }
        }
        catch { $complete = $false }
        try {
            $current = @(Read-StateFirstUseHistory $inspection bootstrap | Where-Object Current -CEQ 'true')
            if ($state) {
                if ($current.Count -ne 1 -or $current[0].Version -cne $state.Version) { $complete = $false }
            }
            elseif ($current.Count) { $complete = $false }
        }
        catch { $complete = $false }
    }
    catch { $complete = $false }
    finally {
        if ($inspection) { $inspection.Deadline.Dispose(); $inspection.Client.Dispose() }
    }
    return $complete
}

function Invoke-BootstrapMigration {
    param($Context, $Clearance, $Exclusivity, [string]$CurrentConversation, $RecoveryCopies, [string]$RecoveryPath,
        $Approval, $ReconciliationContext, $Files, [ref]$Evidence, [ref]$PrivateDirectory)
    $ErrorActionPreference = 'Stop'
    $PSNativeCommandUseErrorActionPreference = $false
    $ProgressPreference = $VerbosePreference = $DebugPreference = 'SilentlyContinue'
    $journal = $transport = $null
    $attempted = $false
    $procedure = 'bootstrap migration'
    try {
        if ($null -ne $Evidence) { $Evidence.Value = $null }
        if ($null -ne $PrivateDirectory) { $PrivateDirectory.Value = $null }
        Assert-BootstrapApplyShell
        Assert-OwnerOperationClearance $Clearance $procedure
        Assert-OwnerOperationContext $Context
        Assert-OwnerOperationExclusivity $Exclusivity $procedure $Context $CurrentConversation
        if ($null -ne $Approval) {
            Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
            if ((Split-Path $RecoveryPath -Leaf) -cne "migration-$($Approval.Id).tfstate" -or $Approval.Contains('DiagnosedAttempt')) {
                throw 'Unverified first-use approval.'
            }
        }
        $journal = Open-OwnerOperationJournal $Context.Root
        $null = Read-BootstrapApplyJournal $journal $Approval
        $reviewed = Read-BootstrapMigrationReview $journal $Context $ReconciliationContext $Files $RecoveryCopies $RecoveryPath
        $transport = Connect-Owner
        if ($transport.Owner -ine $Context.Owner) { throw 'Signed-in owner differs.' }
        Assert-StateStorageAccount $transport
        if ((Read-OwnerResource $transport "$stateId/blobServices/default/containers/tfstate-bootstrap").properties.publicAccess -cne 'None') {
            throw 'Migration container privacy is unverified.'
        }
        Assert-StateFirstUseTargetAbsent $transport bootstrap
        if ((Read-BootstrapMigrationReview $journal $Context $ReconciliationContext $Files $RecoveryCopies $RecoveryPath).Digest -cne $reviewed.Digest) {
            throw 'Migration evidence changed during preflight.'
        }
        if ($null -eq $Approval) {
            if ($null -ne $Evidence) {
                $Evidence.Value = @{ ReviewDigest = $reviewed.Digest; ApplyId = $reviewed.Proof.Id; Revision = $reviewed.Proof.Revision
                    SourceSerial = $reviewed.State.serial; ExpectedSerial = $reviewed.State.serial + 1L; Override = $reviewed.Override }
            }
            return 'Bootstrap migration: first-use evidence verified for private review; no attempt recorded.'
        }
        if ($Context.FileInventoryDigest -cne $reviewed.Digest) { throw 'Reviewed migration evidence differs.' }
        $version = Invoke-SnapshotTerraform $Context.Root @('version','-json') -CaptureOutput
        if ($version.ExitCode -ne 0 -or (Read-OwnerJson $version.Output).terraform_version -cne '1.14.9') { throw 'Pinned Terraform required.' }
        $transport.Deadline.Dispose()
        $transport.Client.Dispose()
        $transport = Connect-Owner
        if ($transport.Owner -ine $Context.Owner) { throw 'Signed-in owner changed.' }
        Assert-BootstrapApplyShell
        Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
        if ((Read-BootstrapMigrationReview $journal $Context $ReconciliationContext $Files $RecoveryCopies $RecoveryPath).Digest -cne $reviewed.Digest) {
            throw 'Migration evidence changed before claim.'
        }
        $scope = Get-OwnerOperationFingerprint $Context.Target.ToUpperInvariant()
        $entry = "operation bootstrap-migration $scope $($Approval.Id) $([DateTimeOffset]::UtcNow.Ticks) reviewed:$($reviewed.Digest)"
        $sourceIdentity = "$($reviewed.Proof.Id) $($reviewed.Proof.Revision) $($reviewed.State.serial + 1L)"
        $maxResult = "result succeeded $([DateTimeOffset]::UtcNow.Ticks) migrated:$sourceIdentity $('0' * 28) `"$('0' * 64)`" $('0' * 64) $('0' * 64)"
        Assert-BootstrapApplyJournalCapacity $journal @($entry,$maxResult)
        $attempted = $true
        Write-BootstrapApplyJournal $journal $entry
        $claim = Assert-BootstrapMigrationPending $journal $Approval $reviewed
        $bytes = [Text.Encoding]::UTF8.GetBytes((Read-OwnerOperationFile $Context.Source))
        if ([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)) -cne $reviewed.PrimaryDigest) {
            throw 'Source bytes changed before recovery copy.'
        }
        $copy = [IO.File]::Open($RecoveryPath,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
        try { $copy.Write($bytes); $copy.Flush($true) }
        finally { $copy.Dispose() }
        Assert-BootstrapMigrationCopies $Context $reviewed $RecoveryCopies $RecoveryPath

        $checkout = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
        $prepared = Get-BootstrapPreparedEvidence $checkout $Context.Owner -PreparedMigration
        if ($prepared.Digest -cne $reviewed.Proof.PreparedDigest -or
            (Get-BootstrapMigrationBackendDigest $checkout) -cne $reviewed.BackendDigest) { throw 'Prepared source changed before migration.' }
        if ($prepared.Override -ceq 'present') { [IO.File]::Delete((Join-Path $checkout.Root 'backend_override.tf')) }
        $withoutOverride = Get-BootstrapPreparedEvidence $checkout $Context.Owner -PreparedMigration
        if ($withoutOverride.Override -cne 'removed' -or $withoutOverride.MetadataDigest -cne $reviewed.MetadataDigest -or
            $withoutOverride.WorkspaceDigest -cne $reviewed.WorkspaceDigest) { throw 'Prepared backend changed before migration.' }
        Assert-BootstrapApplyShell
        Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
        Assert-StateFirstUseTargetAbsent $transport bootstrap
        $pinned = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
        $currentSource = Get-BootstrapPreparedEvidence $pinned $Context.Owner -PreparedMigration
        if ($withoutOverride.Digest -cne $currentSource.Digest -or (Get-BootstrapMigrationBackendDigest $pinned) -cne $reviewed.BackendDigest) {
            throw 'Prepared backend or source changed before launch.'
        }
        Assert-BootstrapMigrationCopies $Context $reviewed $RecoveryCopies $RecoveryPath
        $null = Assert-BootstrapMigrationPending $journal $Approval $reviewed
        $transition = @{}
        $result = Invoke-BootstrapMigrationProcess $checkout.Root {
            Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
            $null = Assert-BootstrapMigrationPending $journal $Approval $reviewed
            if ((Get-SnapshotFileDigest $RecoveryPath) -cne $reviewed.PrimaryDigest) { throw 'Protected recovery copy changed.' }
            $transition.Prompt = Read-BootstrapMigrationPromptEvidence $transport $Context.Target $reviewed.State
            return $true
        }
        if ($result.Exit -ne 0 -or $result.Answers -ne 1 -or $result.Prompts -ne 1 -or $result.ErrorLength -ne 0 -or !$transition.Prompt) {
            throw 'Migration did not complete exactly one expected confirmation.'
        }

        $checkout = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
        $null = Get-BootstrapApplyBackend $checkout remote -AllowRecoveryCopies -MetadataOnly
        $metadata = Join-Path $checkout.Root '.terraform/terraform.tfstate'
        $metadataDigest = Get-SnapshotFileDigest $metadata 64KB
        $remote = Read-VerifiedBootstrapMigration $transport $Context.Target $reviewed.State $transition.Prompt
        Assert-BootstrapMigrationCopies $Context $reviewed $RecoveryCopies $RecoveryPath
        $directory = New-SnapshotWorkDirectory $journal @($ownerToolingRoot,$Context.Checkout)
        if ($null -ne $PrivateDirectory) { $PrivateDirectory.Value = $directory }
        $working = Initialize-IsolatedStatePlan $checkout.Root $checkout.Sources $directory $remote $journal

        $checkInputs = {
            Assert-BootstrapApplyShell
            Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
            $pending = Assert-BootstrapMigrationPending $journal $Approval $reviewed
            $pinned = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
            $null = Get-BootstrapApplyBackend $pinned remote -AllowRecoveryCopies -MetadataOnly
            if ($pending.JournalDigest -cne $claim.JournalDigest -or (Get-SnapshotFileDigest $metadata 64KB) -cne $metadataDigest) {
                throw 'Migration readback evidence changed.'
            }
            Assert-BootstrapMigrationCopies $Context $reviewed $RecoveryCopies $RecoveryPath
        }
        $plan = Invoke-IsolatedStatePlan $working $remote $transport $checkInputs
        if (@(Get-BootstrapSnapshotChanges $plan).Count) { throw 'Migration refresh is not clean.' }
        if ($plan.Contains('output_changes')) {
            if ($plan.output_changes -isnot [Collections.IDictionary]) { throw 'Unverified migration output changes.' }
            foreach ($output in $plan.output_changes.psbase.Values) {
                if ($output.actions.Count -ne 1 -or $output.actions[0] -cne 'no-op' -or !(Test-OwnerJsonEqual $output.before $output.after)) {
                    throw 'Migration output refresh is not clean.'
                }
            }
        }
        $final = Read-VerifiedBootstrapMigration $transport $Context.Target $reviewed.State $transition.Prompt
        if ($final.Version -cne $remote.Version -or $final.ETag -cne $remote.ETag -or !(Test-OwnerJsonEqual $final.History $remote.History)) {
            throw 'Migration readback changed after policy.'
        }
        & $checkInputs
        Assert-CurrentStateSnapshot $transport $remote
        $historyDigest = Get-OwnerOperationFingerprint (ConvertTo-Json -InputObject $remote.History -Depth 5 -Compress)
        Write-BootstrapApplyJournal $journal "result succeeded $([DateTimeOffset]::UtcNow.Ticks) migrated:$sourceIdentity $($remote.Version) $($remote.ETag) $($remote.Digest) $historyDigest"
        $recorded = Read-BootstrapApplyJournal $journal
        $verified = @{ Id = $Approval.Id; ApplyId = $reviewed.Proof.Id; Revision = $reviewed.Proof.Revision; Serial = $remote.State.serial; Version = $remote.Version
            ETag = $remote.ETag; Digest = $remote.Digest; HistoryDigest = $historyDigest; Review = $reviewed.Digest }
        if ($recorded.Status -cne 'succeeded' -or !(Test-OwnerJsonEqual $recorded.VerifiedMigration $verified)) {
            throw 'Durable migration result differs.'
        }
        if ($null -ne $Evidence) { $Evidence.Value = $verified }
        return 'Bootstrap migration: verified.'
    }
    catch {
        if ($attempted) {
            if (!(Test-BootstrapMigrationFailureInspection $Context $RecoveryPath $transport)) {
                return 'Bootstrap migration: outcome unresolved. Read-only diagnosis incomplete. Preserve recovery evidence; no retry or sign-off.'
            }
            return 'Bootstrap migration: outcome unresolved. Preserve recovery evidence; no retry or sign-off.'
        }
        return 'Bootstrap migration: incomplete verification. No migration started.'
    }
    finally {
        if ($transport) { $transport.Deadline.Dispose(); $transport.Client.Dispose() }
        if ($journal) { $journal.Dispose() }
    }
}
