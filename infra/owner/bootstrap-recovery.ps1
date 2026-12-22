#Requires -Version 7.4

function Get-BootstrapRecoveryApply {
    param($History, $Context)
    $apply = $History.LatestProvenBootstrap
    $target = "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate"
    $scope = Get-OwnerOperationFingerprint $target.ToUpperInvariant()
    if (!$apply -or $apply.Revision -cne $Context.Revision -or
        $apply.TargetScope -cne (Get-BootstrapAppliedTargetScope $Context.Owner) -or
        ($apply.RemoteScope -cne $scope -and ($History.VerifiedMigration.ApplyId -cne $apply.Id -or
         $History.VerifiedMigration.Revision -cne $apply.Revision))) { throw 'Last applied bootstrap revision is unverified.' }
    return $apply
}

function Read-BootstrapRecoveryBlob {
    param($Reply)
    if ($Reply.Status -ne 200 -or $Reply.Bytes -isnot [byte[]] -or $Reply.Length -isnot [long] -or
        $Reply.Length -ne $Reply.Bytes.Length -or $Reply.Length -gt 16MB -or $Reply.ETag -isnot [string] -or
        $Reply.ETag -cnotmatch $ownerStateETagPattern -or $Reply.'x-ms-version-id' -isnot [string] -or
        $Reply.'x-ms-version-id' -cnotmatch $ownerStateVersionPattern) { throw 'Recovery blob is unverified.' }
    $null = [DateTimeOffset]::ParseExact($Reply.'x-ms-version-id',"yyyy-MM-dd'T'HH:mm:ss.fffffff'Z'",
        [Globalization.CultureInfo]::InvariantCulture,[Globalization.DateTimeStyles]::AssumeUniversal)
    return @{ Version = $Reply.'x-ms-version-id'; ETag = $Reply.ETag; Bytes = $Reply.Bytes; Length = $Reply.Length
        Digest = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($Reply.Bytes)) }
}

function Test-BootstrapRecoveryBlobMissing {
    param($Reply)
    return $Reply.Status -eq 404 -and $Reply.'x-ms-error-code' -ceq 'BlobNotFound' -and !$Reply.ETag -and !$Reply.'x-ms-version-id'
}

function Assert-BootstrapRecoveryDestination {
    param($Transport, $Destination)
    $head = Send-OwnerRequest $Transport $Destination.Target HEAD
    if (!$Destination.Blob) {
        if (!(Test-BootstrapRecoveryBlobMissing $head)) { throw 'Recovery destination is no longer missing.' }
        return
    }
    Assert-CurrentStateProperties $head -AllowEmpty
    $blob = $Destination.Blob
    if ($head.'x-ms-version-id' -cne $blob.Version -or $head.ETag -cne $blob.ETag -or $head.Length -ne $blob.Length -or
        @($head.psbase.Keys | Where-Object { $_ -like 'x-ms-meta-*' }).Count) { throw 'Recovery destination changed.' }
}

function Read-BootstrapRecoveryDestination {
    param($Transport)
    $container = "$stateOrigin/tfstate-bootstrap"
    $target = "$container/bootstrap.tfstate"
    $reply = Send-OwnerRequest $Transport $target -StateBytes
    $blob = $null
    if (!(Test-BootstrapRecoveryBlobMissing $reply)) {
        Assert-CurrentStateProperties $reply -AllowEmpty
        $blob = Read-BootstrapRecoveryBlob $reply
        if (@($reply.psbase.Keys | Where-Object { $_ -like 'x-ms-meta-*' }).Count) { throw 'Unexpected recovery destination metadata.' }
    }
    $history = @(Read-BlobListing $Transport $container bootstrap.tfstate -StrictHistory -RecoveryHistory | Sort-Object Version -CaseSensitive)
    $current = @($history | Where-Object Current -CEQ 'true')
    if ($blob) {
        if ($current.Count -ne 1 -or $current[0].Version -cne $blob.Version -or $current[0].ETag -cne $blob.ETag -or
            $current[0].Length -ne $blob.Length -or $history[-1].Version -cne $blob.Version) { throw 'Current recovery history differs from readback.' }
    }
    elseif ($current.Count) { throw 'Missing destination contradicts history.' }
    $destination = @{ Target = $target; Blob = $blob; History = $history; Identity = 'absent' }
    if ($blob) { $destination.Identity = "$($blob.ETag) $($blob.Version)" }
    Assert-BootstrapRecoveryDestination $Transport $destination
    return $destination
}

function Get-BootstrapRecoveryHistoryDigest {
    param($Entries)
    $records = @(foreach ($entry in $Entries) { "$($entry.Version) $($entry.Current -ceq 'true') $($entry.Deleted -ceq 'true') $($entry.ETag) $($entry.Length)" })
    return Get-OwnerOperationFingerprint (ConvertTo-Json -InputObject $records -Compress)
}

function Read-BootstrapRecoveryVersion {
    param($Transport, [string]$Url, $Entry)
    $blob = Read-BootstrapRecoveryBlob (Send-OwnerRequest $Transport $Url -StateBytes)
    if ($blob.Version -cne $Entry.Version -or $blob.ETag -cne $Entry.ETag -or $blob.Length -ne $Entry.Length) {
        throw 'Historical recovery bytes differ from listing.'
    }
    return $blob
}

function Get-BootstrapRecoveryLocalEvidence {
    param($Context, $Copies)
    Assert-OwnerStateOperationTarget 'state recovery' $Context
    if ($Copies -isnot [Collections.IDictionary] -or $Copies.psbase.Count -gt 64) { throw 'Unverified recovery inventory.' }
    $records = @(foreach ($path in $Copies.psbase.Keys | Sort-Object -CaseSensitive) {
        Assert-OwnerEvidenceText $path
        if ($path.StartsWith($Context.Checkout + [IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase) -or
            $Copies[$path] -isnot [string] -or $Copies[$path] -cnotmatch '\A[A-F0-9]{64}\z' -or
            (Get-SnapshotFileDigest $path) -cne $Copies[$path]) { throw 'Recovery copy differs from review.' }
        "$path`n$($Copies[$path])"
    })
    $backendDigest = Get-SnapshotFileDigest (Join-Path $Context.Root '.terraform/terraform.tfstate') 64KB
    $local = @(foreach ($name in '.terraform/environment','terraform.tfstate','terraform.tfstate.backup') {
        $path = Join-Path $Context.Root $name
        if (Get-BootstrapApplyItem $path -AllowMissing) { Get-SnapshotFileDigest $path } else { 'absent' }
    })
    return Get-OwnerOperationFingerprint (ConvertTo-Json -Compress -InputObject (@($backendDigest) + $local + $records))
}

function Get-BootstrapRecoveryRollbackPath {
    param([IO.FileStream]$Journal, $Context, [string]$AttemptId)
    $parent = Split-Path $Journal.Name -Parent
    foreach ($checkout in @($Context.Checkout,$ownerToolingRoot)) {
        if ($parent.Equals($checkout,[StringComparison]::OrdinalIgnoreCase) -or
            $parent.StartsWith($checkout + [IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)) {
            throw 'Recovery directory overlaps a checkout.'
        }
    }
    return Join-Path $parent "rollback-$AttemptId.tfstate"
}

function Assert-BootstrapRecoveryRollback {
    param([string]$Path, [string]$Digest)
    if ($Digest -ceq 'absent') {
        if (Get-BootstrapApplyItem $Path -AllowMissing) { throw 'Unexpected rollback file.' }
    }
    elseif ((Get-SnapshotFileDigest $Path) -cne $Digest) { throw 'Rollback bytes changed.' }
}

function Assert-BootstrapSnapshotRecoveryCopies {
    param([IO.FileStream]$Journal, $Receipt, $Context, $Copies)
    $digest = Get-BootstrapRecoveryLocalEvidence $Context $Copies
    $records = @(foreach ($path in $Copies.psbase.Keys | Sort-Object -CaseSensitive) { "$path`n$($Copies[$path])" })
    if ($Context.FileInventoryDigest -cne (Get-OwnerOperationFingerprint (ConvertTo-Json -InputObject $records -Compress))) {
        throw 'Restored bootstrap recovery inventory differs from review.'
    }
    $cleanup = (Read-BootstrapApplyJournal $Journal).VerifiedCleanup
    $rollback = Get-BootstrapRecoveryRollbackPath $Journal $Context $Receipt.Id
    if ($cleanup.RecoveryId -ceq $Receipt.Id -and $cleanup.ApplyId -ceq $Receipt.ApplyId) {
        if ($Copies.psbase.Count -or $cleanup.BackendDigest -cne (Get-BootstrapCleanupBackend $Context) -or
            (Get-BootstrapApplyItem (Join-Path $Context.Root 'terraform.tfstate') -AllowMissing) -or
            (Get-BootstrapApplyItem (Join-Path $Context.Root 'terraform.tfstate.backup') -AllowMissing)) {
            throw 'Cleaned bootstrap recovery inventory changed.'
        }
        Assert-BootstrapRecoveryRollback $rollback absent
    }
    else {
        if ($digest -cne $Receipt.LocalDigest) { throw 'Restored bootstrap recovery inventory differs from review.' }
        Assert-BootstrapRecoveryRollback $rollback $Receipt.RollbackDigest
    }
    return $digest
}

function Get-BootstrapRecoveryContextDigest {
    param($Context, [switch]$ForReview)
    $fields = @('Checkout','Root','Revision','Environment','Workspace','Backend','Owner','Cloud','Tenant','Subscription',
        'Target','TargetEvidence','Source','SourceEvidence')
    if (!$ForReview) { $fields += 'FileInventoryDigest' }
    return Get-OwnerOperationFingerprint (ConvertTo-Json -Compress -InputObject @($fields | ForEach-Object { $Context[$_] }))
}

function Assert-BootstrapRecoverySnapshot {
    param($Remote, $Receipt, $Context)
    if (!$Remote.Blob -or $Remote.Identity -cne "$($Receipt.ETag) $($Receipt.Version)" -or
        $Remote.Blob.Digest -cne $Receipt.Digest -or $Context.Target -cne $Remote.Target -or
        $Context.Revision -cne $Receipt.Revision -or (Get-BootstrapAppliedTargetScope $Context.Owner) -cne $Receipt.TargetScope -or
        (Get-BootstrapRecoveryHistoryDigest $Remote.History) -cne $Receipt.HistoryDigest) { throw 'Recovery readback is stale.' }
    $state = Read-OwnerState ([Text.UTF8Encoding]::new($false,$true).GetString($Remote.Blob.Bytes))
    if ($state.lineage -cne $Receipt.Lineage -or $state.serial -ne $Receipt.Serial) { throw 'Restored state changed.' }
    Assert-BootstrapStateInventory $state $Context.Owner
    return @{ Target = $Remote.Target; Version = $Receipt.Version; ETag = $Receipt.ETag; Bytes = $Remote.Blob.Bytes
        Digest = $Receipt.Digest; State = $state }
}

function Invoke-BootstrapRecoverySnapshot {
    param([IO.FileStream]$Journal, $Transport, $Context, $Clearance, $SnapshotClearance, $Exclusivity, [string]$Conversation,
        [string]$AttemptId, $RecoveryCopies, $Destination, [ref]$PrivateDirectory)
    $history = Read-BootstrapApplyJournal $Journal
    $receipt = $history.BootstrapRecovery
    if (!$history.Pending -or $history.Id -cne $AttemptId -or $receipt.Id -cne $AttemptId -or
        $receipt.ContextDigest -cne (Get-BootstrapRecoveryContextDigest $Context)) { throw 'No exact pending recovery readback.' }
    $null = Get-BootstrapRecoveryApply $history $Context
    $snapshot = Assert-BootstrapRecoverySnapshot $Destination $receipt $Context
    $rollback = Get-BootstrapRecoveryRollbackPath $Journal $Context $AttemptId
    $checkout = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
    $checkInputs = {
        Assert-BootstrapApplyShell
        Assert-OwnerOperationClearance $Clearance 'state recovery'
        Assert-OwnerOperationClearance $SnapshotClearance 'bootstrap snapshot check'
        Assert-OwnerOperationExclusivity $Exclusivity 'state recovery' $Context $Conversation
        if ((Read-BootstrapApplyJournal $Journal).JournalDigest -cne $history.JournalDigest -or
            (Get-BootstrapRecoveryContextDigest $Context) -cne $receipt.ContextDigest -or
            (Get-BootstrapRecoveryLocalEvidence $Context $RecoveryCopies) -cne $receipt.LocalDigest) { throw 'Recovery evidence changed during verification.' }
        Assert-BootstrapRecoveryRollback $rollback $receipt.RollbackDigest
    }
    & $checkInputs
    $directory = New-SnapshotWorkDirectory $Journal @($ownerToolingRoot,$Context.Checkout)
    if ($null -ne $PrivateDirectory) { $PrivateDirectory.Value = $directory }
    $working = Initialize-IsolatedStatePlan $checkout.Root $checkout.Sources $directory $snapshot $Journal
    $plan = Invoke-IsolatedStatePlan $working $snapshot $Transport $checkInputs
    $drift = @(Get-BootstrapSnapshotChanges $plan).Count -gt 0
    $null = Assert-BootstrapRecoverySnapshot (Read-BootstrapRecoveryDestination $Transport) $receipt $Context
    & $checkInputs
    Assert-CurrentStateSnapshot $Transport $snapshot
    if ($drift) { return $false }
    Write-BootstrapApplyJournal $Journal "result succeeded $([DateTimeOffset]::UtcNow.Ticks) recovered"
    $result = Read-BootstrapApplyJournal $Journal
    if ($result.Status -cne 'succeeded' -or !(Test-OwnerJsonEqual $receipt $result.BootstrapRecovery)) { throw 'Durable recovery result differs.' }
    return $true
}

function Test-BootstrapRecoveryFailureInspection {
    param($Context, $RecoveryCopies, [string]$Rollback, [string]$RollbackDigest)
    $inspection = $null
    try {
        $inspection = Connect-Owner
        if ($inspection.Owner -ine $Context.Owner) { return $false }
        $null = Read-BootstrapRecoveryDestination $inspection
        $null = Get-BootstrapRecoveryLocalEvidence $Context $RecoveryCopies
        Assert-BootstrapRecoveryRollback $Rollback $RollbackDigest
        return $true
    }
    catch { return $false }
    finally { if ($inspection) { $inspection.Deadline.Dispose(); $inspection.Client.Dispose() } }
}

function Invoke-BootstrapRecovery {
    param($Context, $Clearance, $SnapshotClearance, $Exclusivity, [string]$CurrentConversation, [string]$AttemptId,
        $ExpectedState, [string]$DiagnosisDigest, $RecoveryCopies, $Approval, [switch]$Verify,
        [ref]$Evidence, [ref]$PrivateDirectory)
    $ErrorActionPreference = 'Stop'
    $PSNativeCommandUseErrorActionPreference = $false
    $ProgressPreference = $VerbosePreference = $DebugPreference = 'SilentlyContinue'
    $journal = $transport = $rollback = $rollbackDigest = $null
    $attempted = $false
    $procedure = 'state recovery'
    try {
        if ($null -ne $Evidence) { $Evidence.Value = $null }
        if ($null -ne $PrivateDirectory) { $PrivateDirectory.Value = $null }
        Assert-BootstrapApplyShell
        Assert-OwnerOperationClearance $Clearance $procedure
        Assert-OwnerOperationClearance $SnapshotClearance 'bootstrap snapshot check'
        Assert-OwnerOperationContext $Context
        Assert-OwnerOperationExclusivity $Exclusivity $procedure $Context $CurrentConversation
        Assert-Identifier $AttemptId
        $target = "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate"
        if ($AttemptId -cne $AttemptId.ToLowerInvariant() -or $Context.Environment -cne 'shared/dev' -or
            $Context.Backend -cne 'remote' -or $Context.Target -cne $target) { throw 'Unverified recovery target.' }
        if ($null -ne $Approval) {
            Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
            if ($Verify -or $Approval.Id -cne $AttemptId -or !$Context.FileInventoryDigest) { throw 'Unverified recovery authority.' }
        }
        $journal = Open-OwnerOperationJournal $Context.Root
        $history = Read-BootstrapApplyJournal $journal $Approval
        $apply = Get-BootstrapRecoveryApply $history $Context
        if ($Verify) {
            if (!$history.Pending -or $history.Id -cne $AttemptId -or $history.BootstrapRecovery.Id -cne $AttemptId) {
                throw 'No exact pending recovery readback.'
            }
            $attempted = $true
            $rollback = Get-BootstrapRecoveryRollbackPath $journal $Context $AttemptId
            $rollbackDigest = $history.BootstrapRecovery.RollbackDigest
        }
        else {
            $rollback = Get-BootstrapRecoveryRollbackPath $journal $Context $AttemptId
            Assert-BootstrapRecoveryRollback $rollback absent
            $scope = Get-OwnerOperationFingerprint $target.ToUpperInvariant()
            $diagnosed = ''
            if ($history.Status -cin 'failed','uncertain') {
                if ($history.Scope -cne $scope -or ($Approval -and (!$Approval.ReviewedAt -or
                    (Read-OwnerReviewTime $Approval.ReviewedAt) -le $history.Time))) { throw 'Missing exact recovery diagnosis.' }
                $diagnosed = " diagnosed:$($history.Id)"
            }
            elseif ($Approval -and $Approval.Contains('DiagnosedAttempt')) { throw 'Unexpected predecessor diagnosis.' }
            $prefix = "$target`?versionid="
            $version = if ($Context.Source -and $Context.Source.StartsWith($prefix,[StringComparison]::Ordinal)) {
                [uri]::UnescapeDataString($Context.Source.Substring($prefix.Length))
            }
            Assert-OwnerEvidenceFields $ExpectedState @('Lineage','Serial')
            if ($version -cnotmatch $ownerStateVersionPattern -or "$prefix$([uri]::EscapeDataString($version))" -cne $Context.Source -or
                $Context.SourceEvidence -cnotmatch '\A[A-F0-9]{64}\z' -or $DiagnosisDigest -cnotmatch '\A[A-F0-9]{64}\z' -or
                $ExpectedState.Lineage -isnot [string] -or $ExpectedState.Lineage -cne $apply.Lineage -or
                $ExpectedState.Serial -isnot [long] -or $ExpectedState.Serial -lt 0) {
                throw 'Unverified historical recovery source.'
            }
            $localDigest = Get-BootstrapRecoveryLocalEvidence $Context $RecoveryCopies
        }

        $transport = Connect-Owner
        if ($transport.Owner -ine $Context.Owner) { throw 'Signed-in recovery owner differs.' }
        Assert-StateStorageAccount $transport
        if ((Read-OwnerResource $transport "$stateId/blobServices/default/containers/tfstate-bootstrap").properties.publicAccess -cne 'None') {
            throw 'Recovery container privacy is unverified.'
        }
        $destination = Read-BootstrapRecoveryDestination $transport
        if (!$Verify) {
            $entries = @($destination.History | Where-Object Version -CEQ $version)
            if ($destination.Identity -cne $Context.TargetEvidence -or $entries.Count -ne 1 -or $entries[0].Current -ceq 'true' -or
                $entries[0].Deleted -ceq 'true') { throw 'Recovery source or destination differs from review.' }
            $source = Read-BootstrapRecoveryVersion $transport $Context.Source $entries[0]
            $state = Read-OwnerState ([Text.UTF8Encoding]::new($false,$true).GetString($source.Bytes))
            if ($source.Digest -cne $Context.SourceEvidence -or $state.serial -ne $ExpectedState.Serial -or
                $state.lineage -cne $ExpectedState.Lineage) { throw 'Recovery source does not match the approved state.' }
            Assert-BootstrapStateInventory $state $Context.Owner
            $rollbackDigest = if ($destination.Blob) { $destination.Blob.Digest } else { 'absent' }
            $historyDigest = Get-BootstrapRecoveryHistoryDigest $destination.History
            $reviewDigest = Get-OwnerOperationFingerprint (ConvertTo-Json -Compress -InputObject @((Get-BootstrapRecoveryContextDigest $Context -ForReview),
                $history.JournalDigest,$apply.Id,$apply.Serial,$apply.Lineage,$state.serial,$AttemptId,$DiagnosisDigest,
                $historyDigest,$localDigest,$rollback,$rollbackDigest))
            if ($localDigest -cne (Get-BootstrapRecoveryLocalEvidence $Context $RecoveryCopies) -or
                $history.JournalDigest -cne (Read-BootstrapApplyJournal $journal).JournalDigest) { throw 'Recovery evidence changed during review.' }
            Assert-BootstrapRecoveryDestination $transport $destination
            if ($null -eq $Approval) {
                if ($null -ne $Evidence) {
                    $Evidence.Value = @{ ReviewDigest = $reviewDigest; ApplyId = $apply.Id; Revision = $apply.Revision
                        OriginalSerial = $apply.Serial; RestoredSerial = $state.serial; SourceVersion = $source.Version
                        SourceETag = $source.ETag; RollbackPath = $rollback; RollbackDigest = $rollbackDigest }
                }
                return 'Bootstrap recovery: evidence verified for private review; no attempt recorded.'
            }
            if ($reviewDigest -cne $Context.FileInventoryDigest) { throw 'Reviewed recovery evidence differs.' }
            Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
            $contextDigest = Get-BootstrapRecoveryContextDigest $Context
            $claim = "operation state-recovery $scope $AttemptId $([DateTimeOffset]::UtcNow.Ticks)$diagnosed reviewed:$reviewDigest"
            $proof = "$($apply.Id) $($apply.Revision) $($apply.TargetScope) $($apply.Lineage) $($apply.Serial) $($state.serial)"
            $resultShape = "restore-readback $([DateTimeOffset]::UtcNow.Ticks) $proof $('0' * 28) `"$('0' * 64)`" $($source.Digest) $('0' * 64) $localDigest $rollbackDigest $contextDigest"
            Assert-BootstrapApplyJournalCapacity $journal @($claim,$resultShape,"result succeeded $([DateTimeOffset]::UtcNow.Ticks) recovered")
            $attempted = $true
            Write-BootstrapApplyJournal $journal $claim
            $pending = Read-BootstrapApplyJournal $journal
            if (!$pending.Pending -or $pending.Id -cne $AttemptId -or $pending.OperationReview -cne $reviewDigest) { throw 'Recovery claim could not be verified.' }
            if ($destination.Blob) {
                $copy = [IO.File]::Open($rollback,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
                try { $copy.Write($destination.Blob.Bytes); $copy.Flush($true) }
                finally { $copy.Dispose() }
            }
            Assert-BootstrapRecoveryRollback $rollback $rollbackDigest
            Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
            $before = Read-BootstrapRecoveryDestination $transport
            if ($before.Identity -cne $destination.Identity -or $before.Blob.Digest -cne $destination.Blob.Digest -or
                (Get-BootstrapRecoveryHistoryDigest $before.History) -cne $historyDigest -or
                (Read-BootstrapRecoveryVersion $transport $Context.Source $entries[0]).Digest -cne $source.Digest -or
                (Get-BootstrapRecoveryLocalEvidence $Context $RecoveryCopies) -cne $localDigest -or
                (Read-BootstrapApplyJournal $journal).JournalDigest -cne $pending.JournalDigest -or
                (Get-BootstrapRecoveryContextDigest $Context) -cne $contextDigest) { throw 'Recovery evidence changed before write.' }
            Assert-BootstrapRecoveryRollback $rollback $rollbackDigest
            Assert-BootstrapRecoveryDestination $transport $destination
            $headers = @{ 'x-ms-blob-type' = 'BlockBlob' }
            if ($destination.Blob) { $headers['If-Match'] = $destination.Blob.ETag } else { $headers['If-None-Match'] = '*' }
            Assert-OwnerOperationClearance $SnapshotClearance 'bootstrap snapshot check'
            Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
            $written = Send-OwnerRequest $transport $target PUT -Headers $headers -Body $source.Bytes
            if ($written.Status -ne 201 -or $written.Body -or $written.'x-ms-error-code') { throw 'Recovery write is unverified.' }

            $transport.Deadline.Dispose(); $transport.Client.Dispose()
            $transport = $null
            $transport = Connect-Owner
            if ($transport.Owner -ine $Context.Owner) { throw 'Signed-in recovery owner changed.' }
            $restored = Read-BootstrapRecoveryDestination $transport
            $blob = $restored.Blob
            $prior = @($restored.History | Where-Object Version -CNE $blob.Version | ForEach-Object {
                $entry = $_.Clone()
                if ($entry.Version -ceq $destination.Blob.Version) { $entry.Current = 'true' }
                $entry
            })
            if (!$blob -or $blob.Version -cne $written.'x-ms-version-id' -or $blob.ETag -cne $written.ETag -or
                $blob.Version -cle $destination.History[-1].Version -or $blob.ETag -cin $destination.History.ETag -or
                $blob.Digest -cne $source.Digest -or (Get-BootstrapRecoveryHistoryDigest $prior) -cne $historyDigest -or
                (Read-BootstrapRecoveryVersion $transport $Context.Source $entries[0]).Digest -cne $source.Digest -or
                (Get-BootstrapRecoveryLocalEvidence $Context $RecoveryCopies) -cne $localDigest -or
                (Read-BootstrapApplyJournal $journal).JournalDigest -cne $pending.JournalDigest) { throw 'Independent recovery readback differs.' }
            if ($destination.Blob) {
                $priorUrl = "$prefix$([uri]::EscapeDataString($destination.Blob.Version))"
                if ((Read-BootstrapRecoveryVersion $transport $priorUrl $destination.Blob).Digest -cne $rollbackDigest) {
                    throw 'Surviving historical destination differs from rollback copy.'
                }
            }
            Assert-BootstrapRecoveryRollback $rollback $rollbackDigest
            Assert-BootstrapRecoveryDestination $transport $restored
            $restoredHistory = Get-BootstrapRecoveryHistoryDigest $restored.History
            Write-BootstrapApplyJournal $journal "restore-readback $([DateTimeOffset]::UtcNow.Ticks) $proof $($blob.Version) $($blob.ETag) $($blob.Digest) $restoredHistory $localDigest $rollbackDigest $contextDigest"
            $destination = $restored
        }

        if (!(Invoke-BootstrapRecoverySnapshot $journal $transport $Context $Clearance $SnapshotClearance $Exclusivity `
            $CurrentConversation $AttemptId $RecoveryCopies $destination $PrivateDirectory)) {
            return 'Bootstrap recovery: confirmed drift. Preserve recovery evidence; no retry or sign-off.'
        }
        if ($null -ne $Evidence) { $Evidence.Value = (Read-BootstrapApplyJournal $journal).BootstrapRecovery }
        return 'Bootstrap recovery: verified.'
    }
    catch {
        if ($attempted) {
            if (!(Test-BootstrapRecoveryFailureInspection $Context $RecoveryCopies $rollback $rollbackDigest)) {
                return 'Bootstrap recovery: outcome unresolved. Read-only diagnosis incomplete. Preserve recovery evidence; no retry or sign-off.'
            }
            return 'Bootstrap recovery: outcome unresolved. Preserve recovery evidence; no retry or sign-off.'
        }
        return 'Bootstrap recovery: incomplete verification. No restore started.'
    }
    finally {
        if ($transport) { $transport.Deadline.Dispose(); $transport.Client.Dispose() }
        if ($journal) { $journal.Dispose() }
    }
}
