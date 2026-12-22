#Requires -Version 7.4

function Get-BootstrapPreparedEvidence {
    param($Checkout, [string]$Owner, [switch]$PreparedMigration)
    $root = $Checkout.Root
    Assert-BootstrapApplyPrivatePath $root
    $backend = Get-BootstrapApplyBackend $Checkout local -AllowRecoveryCopies -MetadataOnly -PreparedMigration:$PreparedMigration
    $metadata = Get-SnapshotFileDigest (Join-Path $root '.terraform/terraform.tfstate') 64KB
    $workspace = Get-BootstrapApplyItem (Join-Path $root '.terraform/environment') -AllowMissing
    $workspaceDigest = if ($workspace) { Get-SnapshotFileDigest $workspace.FullName 1KB } else { 'absent' }
    $override = if ('backend_override.tf' -cin $backend.Files) { 'present' } else { 'removed' }
    $primary = Join-Path $root 'terraform.tfstate'
    Assert-BootstrapApplyPrivatePath $primary
    $body = Read-OwnerOperationFile $primary
    $state = Read-OwnerState $body
    Assert-BootstrapStateInventory $state $Owner
    $primaryDigest = Get-OwnerOperationFingerprint $body
    $copies = Get-VerifiedBootstrapRecoveryCopies $root $state $Owner
    if ($copies['terraform.tfstate'] -cne $primaryDigest) { throw 'Prepared primary changed.' }
    $backup = if ($copies.Contains('terraform.tfstate.backup')) { $copies['terraform.tfstate.backup'] } else { 'absent' }
    $digest = Get-OwnerOperationFingerprint (ConvertTo-Json -Compress -InputObject @($primaryDigest,$metadata,$workspaceDigest,$override,$backup))
    return @{ State = $state; PrimaryDigest = $primaryDigest; MetadataDigest = $metadata; WorkspaceDigest = $workspaceDigest
        Override = $override; BackupDigest = $backup; Digest = $digest; Backend = $backend }
}

function Read-BootstrapReconciliationRecords {
    param($Files)
    $names = @('Review','Execution','Preparation','Export')
    Assert-OwnerEvidenceFields $Files $names
    $records = @{}
    $dateFields = @{ Review = @('ReviewedAt'); Execution = @('StartedAt','ExitedAt'); Preparation = @('PreparedAt') }
    $facts = foreach ($name in $names) {
        $path = $Files[$name]
        Assert-OwnerEvidenceText $path
        if (@($Files.psbase.Values | Where-Object { $_ -ieq $path }).Count -ne 1) { throw 'Conflicting retained paths.' }
        $file = Get-BootstrapApplyItem $path
        Assert-BootstrapApplyPrivatePath $file.FullName
        $limit = if ($name -ceq 'Export') { 16MB } else { 64KB }
        $body = Read-OwnerOperationFile $file.FullName $limit
        $records[$name] = Read-OwnerJson $body
        if ($dateFields.ContainsKey($name)) {
            # Read the original string rather than a date converted by ConvertFrom-Json.
            $json = Read-PublishJson $body
            foreach ($field in $dateFields[$name]) { $records[$name][$field] = $json.GetProperty($field).GetString() }
        }
        $name; $path; Get-OwnerOperationFingerprint $body
    }
    $records.Digest = Get-OwnerOperationFingerprint (ConvertTo-Json -Compress -InputObject $facts)
    $records.ExportDigest = $facts[-1]
    return $records
}

function Read-BootstrapReconciliationEvidence {
    param($Context, $Last, $Files, $Checkout)
    $legacy = $Last.LegacyBootstrap
    if (!$legacy -or $Last.MigrationSeen -or $Last.Status -cne 'succeeded' -or
        $Last.Operation -cnotin 'bootstrap apply','bootstrap provenance reconciliation') { throw 'Legacy apply is unresolved.' }
    $binding = $Last.ReconciledBootstrap
    $historyDigest = if ($binding) { $binding.HistoryDigest } else { $Last.JournalDigest }
    $root = $Checkout.Root
    $primary = Join-Path $root 'terraform.tfstate'
    $scope = Get-OwnerLocalApplyScope $primary $Context.Owner
    if ($Context.Root -cne $root -or $Context.Backend -cne 'local' -or $Context.Environment -cne 'shared/dev' -or
        $Context.Target -cne (Get-BootstrapApplyJournalPath) -or $Context.TargetEvidence -cne $historyDigest -or
        $Context.SourceEvidence -cne $legacy.PlanDigest -or ($legacy.LocalScope -and $legacy.LocalScope -cne $scope)) {
        throw 'Legacy apply context differs.'
    }

    # Independent review must establish custody of these original records before they are used here.
    $records = Read-BootstrapReconciliationRecords $Files
    if ($records.Digest -cne $Context.FileInventoryDigest) { throw 'Retained evidence differs from review.' }
    $review,$execution,$preparation = $records.Review,$records.Execution,$records.Preparation
    Assert-OwnerEvidenceFields $review @('Attempt','Context','ExportDigest','ReviewedAt')
    Assert-OwnerEvidenceFields $execution @('Attempt','Context','StartedAt','ExitedAt','ExitCode','ReadbackDigest','Lineage','Serial')
    Assert-OwnerEvidenceFields $preparation @('Attempt','Context','PreparedAt','PrimaryDigest','MetadataDigest','WorkspaceDigest','Override',
        'BackupDigest','ExternalCopies')
    $expected = @{}
    foreach ($name in 'Checkout','Root','Revision','Environment','Workspace','Backend','Owner','Cloud','Tenant','Subscription','Source','SourceEvidence') {
        $expected[$name] = $Context[$name]
    }
    $expected.Target = $primary
    $expected.TargetEvidence = 'absent'
    foreach ($record in $review,$execution,$preparation) {
        Assert-Identifier $record.Attempt
        if ($record.Attempt -cne $legacy.Id -or !(Test-OwnerJsonEqual $record.Context $expected)) { throw 'Retained apply links conflict.' }
    }
    $reviewed = Read-OwnerReviewTime $review.ReviewedAt
    $started = Read-OwnerReviewTime $execution.StartedAt
    $exited = Read-OwnerReviewTime $execution.ExitedAt
    $preparedAt = Read-OwnerReviewTime $preparation.PreparedAt
    if ($review.ExportDigest -isnot [string] -or ![string]::Equals($review.ExportDigest,$records.ExportDigest,[StringComparison]::Ordinal) -or
        $execution.ExitCode -isnot [long] -or $execution.ExitCode -ne 0 -or
        $reviewed -gt $legacy.ClaimedAt -or $started -lt $legacy.ClaimedAt -or $exited -lt $started -or
        $exited -gt $legacy.CompletedAt -or $preparedAt -lt $legacy.CompletedAt) { throw 'Retained apply chronology differs.' }
    Assert-BootstrapReviewedPlan $records.Export $Context.Owner

    $prepared = Get-BootstrapPreparedEvidence $Checkout $Context.Owner -PreparedMigration
    foreach ($name in 'PrimaryDigest','MetadataDigest','WorkspaceDigest','Override','BackupDigest') {
        if ($preparation[$name] -isnot [string] -or ![string]::Equals($preparation[$name],$prepared[$name],[StringComparison]::Ordinal)) {
            throw 'Prepared state evidence changed.'
        }
    }
    Assert-Identifier $execution.Lineage
    if ($execution.ReadbackDigest -isnot [string] -or
        ![string]::Equals($execution.ReadbackDigest,$prepared.PrimaryDigest,[StringComparison]::Ordinal) -or $execution.Lineage -cne $prepared.State.lineage -or
        $execution.Serial -isnot [long] -or $execution.Serial -ne $prepared.State.serial -or $execution.Serial -le 0) {
        throw 'Post-apply readback differs.'
    }
    # The preparation record's reviewed digest already binds the exact external inventory.
    $null = Get-VerifiedExternalBootstrapRecoveryInventory $preparation.ExternalCopies $Context $prepared.State

    $plan = Get-BootstrapApplyItem $Context.Source
    if ($plan.Extension -cne '.tfplan') { throw 'Retained plan path differs.' }
    Assert-BootstrapApplyPrivatePath $plan.FullName
    $stream = [IO.File]::Open($plan.FullName,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
    try {
        if ($stream.Length -gt 16MB -or (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash -cne $legacy.PlanDigest) {
            throw 'Retained executed plan differs.'
        }
        $backend = $prepared.Backend
        if ($prepared.Override -ceq 'removed') { $backend.Files += 'backend_override.tf' }
        $snapshot = Read-BootstrapPlanSnapshot $stream $root $backend -PreparedMigration:($prepared.Override -ceq 'removed')
        Assert-FirstBootstrapPlan $snapshot
        if ($snapshot.Created -gt $reviewed) { throw 'Retained plan was created after review.' }
    }
    finally { $stream.Dispose() }
    return @{ Id = $legacy.Id; Revision = $Context.Revision; TargetScope = Get-BootstrapAppliedTargetScope $Context.Owner
        Lineage = $prepared.State.lineage; Serial = $prepared.State.serial; PreparedDigest = $prepared.Digest
        LocalScope = $legacy.LocalScope; HistoryDigest = $historyDigest; EvidenceDigest = $records.Digest }
}

function Read-BootstrapMigrationSourceProof {
    param([IO.FileStream]$Journal, $Context, $ReconciliationContext, $Files)
    $last = Read-BootstrapApplyJournal $Journal
    if ($last.MigrationSeen -or $last.RemoteBootstrapSeen -or $last.Status -cne 'succeeded' -or
        $last.Operation -cnotin 'bootstrap apply','bootstrap provenance reconciliation') { throw 'Migration source history unresolved.' }
    Assert-OwnerOperationContext $Context
    $checkout = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
    $primary = Join-Path $checkout.Root 'terraform.tfstate'
    if ($Context.Root -cne $checkout.Root -or $Context.Backend -cne 'local' -or $Context.Environment -cne 'shared/dev' -or
        $Context.Source -cne $primary -or $Context.Target -cne "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" -or
        $Context.TargetEvidence -cne 'absent') { throw 'Migration source or destination differs.' }
    $proof = $last.AppliedBootstrap
    if ($last.ReconciledBootstrap) {
        Assert-OwnerOperationContext $ReconciliationContext
        foreach ($name in 'Checkout','Root','Revision','Environment','Workspace','Backend','Owner','Cloud','Tenant','Subscription') {
            if ($Context[$name] -cne $ReconciliationContext[$name]) { throw 'Reconciled source context differs.' }
        }
        $proof = Read-BootstrapReconciliationEvidence $ReconciliationContext $last $Files $checkout
        $proof.ReconciliationId = $last.ReconciledBootstrap.ReconciliationId
        if (!(Test-OwnerJsonEqual $proof $last.ReconciledBootstrap)) { throw 'Recorded reconciliation differs.' }
    }
    elseif (!$proof -or $proof.LocalScope -cne (Get-OwnerLocalApplyScope $primary $Context.Owner)) {
        throw 'Unverified local apply source.'
    }
    $prepared = Get-BootstrapPreparedEvidence $checkout $Context.Owner -PreparedMigration:([bool]$last.ReconciledBootstrap)
    if ($proof.Revision -cne $Context.Revision -or $proof.TargetScope -cne (Get-BootstrapAppliedTargetScope $Context.Owner) -or
        $proof.PreparedDigest -cne $prepared.Digest -or $proof.Lineage -cne $prepared.State.lineage -or
        $proof.Serial -ne $prepared.State.serial -or $Context.SourceEvidence -cne $prepared.PrimaryDigest) { throw 'Migration source changed.' }
    return $proof
}

function Invoke-BootstrapProvenanceReconciliation {
    param($Context, $Files, $Clearance, $Exclusivity, [string]$CurrentConversation, $Approval, [ref]$Evidence)
    $ErrorActionPreference = 'Stop'
    $PSNativeCommandUseErrorActionPreference = $false
    $ProgressPreference = $VerbosePreference = $DebugPreference = 'SilentlyContinue'
    $procedure = 'bootstrap provenance reconciliation'
    $journal = $transport = $null
    try {
        if ($null -ne $Evidence) { $Evidence.Value = $null }
        Assert-BootstrapApplyShell
        Assert-OwnerOperationClearance $Clearance $procedure
        Assert-OwnerOperationContext $Context
        Assert-OwnerOperationExclusivity $Exclusivity $procedure $Context $CurrentConversation
        if ($null -ne $Approval) { Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation }
        $checkout = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
        $journal = Open-OwnerOperationJournal $checkout.Root
        $last = Read-BootstrapApplyJournal $journal $Approval
        $proof = Read-BootstrapReconciliationEvidence $Context $last $Files $checkout
        $transport = Connect-Owner
        if ($transport.Owner -ine $Context.Owner) { throw 'Retained owner differs from signed-in owner.' }

        Assert-BootstrapApplyShell
        Assert-OwnerOperationClearance $Clearance $procedure
        Assert-OwnerOperationExclusivity $Exclusivity $procedure $Context $CurrentConversation
        $checkout = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
        $current = Read-BootstrapApplyJournal $journal $Approval
        if ($last.JournalDigest -cne $current.JournalDigest -or
            !(Test-OwnerJsonEqual $proof (Read-BootstrapReconciliationEvidence $Context $current $Files $checkout))) {
            throw 'Reconciliation evidence changed.'
        }
        if ($last.ReconciledBootstrap) {
            if ($null -ne $Approval) { throw 'Reconciliation already recorded.' }
            $proof.ReconciliationId = $last.ReconciledBootstrap.ReconciliationId
            if (!(Test-OwnerJsonEqual $proof $last.ReconciledBootstrap)) { throw 'Recorded reconciliation differs.' }
        }
        elseif ($null -ne $Approval) {
            Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
            $claim = "reconcile $($Approval.Id) $([DateTimeOffset]::UtcNow.Ticks) $($proof.Id) $($proof.HistoryDigest) $($proof.EvidenceDigest)"
            $result = "reconciled:$($proof.Revision) $($proof.TargetScope) $($proof.Lineage) $($proof.Serial) $($proof.PreparedDigest)"
            Assert-BootstrapApplyJournalCapacity $journal @($claim,"result succeeded $([DateTimeOffset]::UtcNow.Ticks) $result")
            Write-BootstrapApplyJournal $journal $claim
            Write-BootstrapApplyJournal $journal "result succeeded $([DateTimeOffset]::UtcNow.Ticks) $result"
            $proof.ReconciliationId = $Approval.Id
            $recorded = Read-BootstrapApplyJournal $journal
            if (!(Test-OwnerJsonEqual $proof $recorded.ReconciledBootstrap)) { throw 'Durable reconciliation differs.' }
        }
        if ($null -ne $Evidence) { $Evidence.Value = $proof }
        if ($proof.ReconciliationId) { return 'Bootstrap provenance reconciliation: verified binding.' }
        return 'Bootstrap provenance reconciliation: evidence verified for private review; no binding recorded.'
    }
    catch { return 'Bootstrap provenance reconciliation: incomplete verification.' }
    finally {
        if ($transport) { $transport.Deadline.Dispose(); $transport.Client.Dispose() }
        if ($journal) { $journal.Dispose() }
    }
}
