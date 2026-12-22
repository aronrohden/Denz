#Requires -Version 7.4

function Get-DevInitializationBackend {
    param($Context)
    Assert-OwnerPinnedCheckout $Context.Checkout $Context.Revision
    Assert-OwnerStateOperationTarget 'dev initialization' $Context
    $root = $Context.Root
    $data = Get-BootstrapApplyItem (Join-Path $root '.terraform') -Directory -AllowMissing
    if (($data -and (Get-BootstrapApplyItem (Join-Path $data.FullName 'terraform.tfstate') -AllowMissing)) -or
        (Get-ChildItem -LiteralPath $root -Force | Where-Object Name -Match '(?i)\.tfstate(?:\..*)?\z|\Aterraform\.tfstate\.d\z')) {
        throw 'Existing dev state evidence requires diagnosis.'
    }
    $config = Read-OwnerOperationFile (Join-Path $root 'env/dev.backend.hcl') 1KB
    $settings = ($config.Trim() -split '\r?\n' | ForEach-Object { '    ' + $_.Trim() }) -join "`n"
    @"
terraform {
  backend "azurerm" {
$settings
    environment          = "public"
    tenant_id            = "$($Context.Tenant)"
    subscription_id      = "$($Context.Subscription)"
    use_azuread_auth      = true
    use_cli              = true
    snapshot             = false
  }
}
"@
}

function Assert-DevInitializationRoot {
    param([string]$Root, [string]$Backend, $Context, [switch]$Initialized)
    $null = Get-BootstrapApplyItem $Root -Directory
    Assert-BootstrapApplyPrivatePath $Root
    $source = Join-Path $Root 'backend.tf'
    if ((Read-OwnerOperationFile $source 2KB) -cne $Backend) { throw 'Isolated dev backend input changed.' }
    Assert-BootstrapApplyPrivatePath $source
    $expected = @('backend.tf')
    if ($Initialized) { $expected += '.terraform' }
    Assert-SameInventory $expected @((Get-ChildItem -LiteralPath $Root -Force).Name) -Ordinal
    if (!$Initialized) { return }
    Assert-BootstrapWorkspaceMetadata $Root
    $metadata = Join-Path $Root '.terraform/terraform.tfstate'
    $digest = Get-SnapshotFileDigest $metadata 64KB
    $saved = Read-OwnerJson (Read-OwnerOperationFile $metadata 64KB)
    Assert-RemoteBackendConfig $saved.backend dev
    $config = $saved.backend.config
    if ($saved.version -ne 3 -or $saved.terraform_version -cne '1.14.9' -or $config.client_id -or
        $config.use_cli -cne $true -or $config.snapshot -isnot [bool] -or $config.snapshot -or
        $config.tenant_id -cne $Context.Tenant -or $config.subscription_id -cne $Context.Subscription -or $config.environment -cne 'public') {
        throw 'Isolated dev backend metadata is unverified.'
    }
    return $digest
}

function Assert-InitialDevState {
    param($State)
    Assert-OwnerEvidenceFields $State @('version','terraform_version','serial','lineage','resources','outputs') @('check_results')
    if ($State.terraform_version -cne '1.14.9' -or $State.serial -ne 1L -or $State.resources.Count -or
        $State.outputs.psbase.Count -or $null -ne $State.check_results) { throw 'Initial dev state is not empty.' }
}

function Read-VerifiedDevInitialization {
    param($Transport, $Receipt)
    $target = "$stateOrigin/tfstate-dev/dev.tfstate"
    $reply = Send-OwnerRequest $Transport $target -StateBytes
    Assert-CurrentStateProperties $reply
    $current = Read-StateFirstUseBlob $reply dev
    Assert-InitialDevState $current.State
    if ($current.Lock) { throw 'Dev initialization lease metadata was not cleared.' }
    $current.Target = $target
    if ($Receipt) {
        foreach ($field in 'Version','ETag','Digest') {
            if ($current[$field] -cne $Receipt[$field]) { throw 'Current dev state differs from the receipt.' }
        }
    }

    # The pinned Azure backend creates a block blob, sets lock metadata, puts the
    # empty state under that lease, then clears metadata before releasing it.
    $entries = @(Read-StateFirstUseHistory $Transport dev | Sort-Object Version -CaseSensitive)
    if ($entries.Count -ne 4 -or $entries[-1].Version -cne $current.Version) { throw 'Incomplete dev initialization history.' }
    $lockMetadata = $null
    $history = @(for ($index = 0; $index -lt $entries.Count; $index++) {
        $entry = $entries[$index]
        $isCurrent = $index -eq ($entries.Count - 1)
        if ($entry.Deleted -ceq 'true' -or ($entry.Current -ceq 'true') -ne $isCurrent) { throw 'Unexplained dev state version.' }
        $version = [uri]::EscapeDataString($entry.Version)
        $blob = Read-StateFirstUseBlob (Send-OwnerRequest $Transport "$target`?versionid=$version" -StateBytes) dev
        $expectedDigest = if ($index -lt 2) { Get-OwnerOperationFingerprint '' } else { $current.Digest }
        $expectedLock = $index -in 1,2
        if ($blob.Version -cne $entry.Version -or $blob.Digest -cne $expectedDigest -or [bool]$blob.Lock -ne $expectedLock -or
            ($index -eq 2 -and $blob.LockMetadata -cne $lockMetadata) -or ($isCurrent -and $blob.ETag -cne $current.ETag)) {
            throw 'Dev initialization history does not match the native transition.'
        }
        if ($index -eq 1) { $lockMetadata = $blob.LockMetadata }
        @($blob.Version,$blob.ETag,$blob.Digest,(Get-OwnerOperationFingerprint $blob.LockMetadata)) -join ' '
    })
    $current.HistoryDigest = Get-OwnerOperationFingerprint ($history -join "`n")
    if ($Receipt -and $current.HistoryDigest -cne $Receipt.HistoryDigest) { throw 'Current dev history differs from the receipt.' }
    Assert-CurrentStateSnapshot $Transport $current
    return $current
}

function Assert-DevInitializationTranscript {
    param($Result)
    # The pinned native no-color output for first init of a provider-free Azure backend.
    $expected = @'
Initializing the backend...

Successfully configured the backend "azurerm"! Terraform will automatically
use this backend unless the backend configuration changes.
Initializing provider plugins...

Terraform has been successfully initialized!

You may now begin working with Terraform. Try running "terraform plan" to see
any changes that are required for your infrastructure. All Terraform commands
should now work.

If you ever set or change modules or backend configuration for Terraform,
rerun this command to reinitialize your working directory. If you forget, other
commands will detect it and remind you to do so if necessary.
'@
    if ($Result.ExitCode -ne 0 -or $Result.Output -isnot [string] -or
        $Result.Output.Replace("`r`n","`n").Trim("`n") -cne $expected.Replace("`r`n","`n")) {
        throw 'Dev backend init did not complete without input.'
    }
}

function Read-DevInitializationBootstrap {
    param($Context, [IO.FileStream]$Journal, $Last, $Transport)
    $receipt = $Last.VerifiedMigration
    if (!$receipt -or $Last.RemoteBootstrapSeen -or $Last.Status -cne 'succeeded') { throw 'Verified bootstrap migration required.' }
    $source = Read-BootstrapSnapshotSourceProof $Journal @{ Revision = $receipt.Revision; Owner = $Context.Owner }
    if (!(Test-OwnerJsonEqual $source.Migration $receipt)) { throw 'Bootstrap migration provenance changed.' }
    $bootstrap = Read-CurrentStateSnapshot $Transport bootstrap
    Assert-CurrentBootstrapMigrationReceipt $bootstrap $receipt
    if ($bootstrap.State.lineage -cne $source.Lineage) { throw 'Bootstrap migration lineage changed.' }
    Assert-BootstrapStateInventory $bootstrap.State $Context.Owner
    Assert-CurrentStateSnapshot $Transport $bootstrap
    return $bootstrap
}

function Test-DevInitializationFailureInspection {
    param($Transport)
    $inspection = $null
    try {
        $inspection = New-StateFirstUseInspectionTransport $Transport dev
        $reply = Send-OwnerRequest $inspection "$stateOrigin/tfstate-dev/dev.tfstate" -StateBytes
        $blob = $null
        if ($reply.Status -eq 200) { $blob = Read-StateFirstUseBlob $reply dev }
        elseif ($reply.Status -ne 404 -or $reply.'x-ms-error-code' -cne 'BlobNotFound' -or $reply.ETag -or $reply.'x-ms-version-id') { return $false }
        $current = @(Read-StateFirstUseHistory $inspection dev | Where-Object Current -CEQ 'true')
        if (!$blob) { return $current.Count -eq 0 }
        return $current.Count -eq 1 -and $current[0].Version -ceq $blob.Version -and $current[0].ETag -ceq $blob.ETag -and
            $null -ne $current[0].Length -and $current[0].Length -eq $blob.Bytes.LongLength
    }
    catch { return $false }
    finally {
        if ($inspection) { $inspection.Deadline.Dispose(); $inspection.Client.Dispose() }
    }
}

function Invoke-DevStateInitialization {
    param($Context, $Clearance, $Exclusivity, [string]$CurrentConversation, [string]$AttemptId,
        [ValidateSet('verified first use','established','unverified')][string]$RolloutHistory = 'unverified',
        $Approval, [switch]$VerifyForCi, [ref]$Evidence, [ref]$PrivateDirectory)
    $ErrorActionPreference = 'Stop'
    $PSNativeCommandUseErrorActionPreference = $false
    $ProgressPreference = $VerbosePreference = $DebugPreference = 'SilentlyContinue'
    $journal = $transport = $configStream = $null
    $claimed = $false
    $procedure = 'dev initialization'
    try {
        if ($null -ne $Evidence) { $Evidence.Value = $null }
        if ($null -ne $PrivateDirectory) { $PrivateDirectory.Value = $null }
        Assert-BootstrapApplyShell
        Assert-OwnerOperationClearance $Clearance $procedure
        Assert-OwnerOperationContext $Context
        Assert-OwnerOperationExclusivity $Exclusivity $procedure $Context $CurrentConversation
        Assert-Identifier $AttemptId
        if ($AttemptId -cne $AttemptId.ToLowerInvariant()) { throw 'Unverified initialization attempt ID.' }
        if ($null -ne $Approval) {
            Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
            if ($VerifyForCi -or $Approval.Id -cne $AttemptId -or $Approval.Contains('DiagnosedAttempt')) {
                throw 'Unverified first-use approval.'
            }
        }
        $backend = Get-DevInitializationBackend $Context
        $journal = Open-OwnerOperationJournal $Context.Root
        $last = Read-BootstrapApplyJournal $journal $Approval
        if (!$VerifyForCi -and ($last.DevStateSeen -or $RolloutHistory -ceq 'established')) {
            return 'Dev initialization: earlier state or attempt evidence. Preserve existing state; missing established state requires recovery.'
        }
        if ((!$VerifyForCi -and $RolloutHistory -cne 'verified first use') -or $last.Status -cne 'succeeded' -or !$last.VerifiedMigration) {
            throw 'First use or bootstrap migration is unverified.'
        }
        $parent = Split-Path $journal.Name -Parent
        foreach ($checkout in $ownerToolingRoot,$Context.Checkout) {
            if ($parent -ieq $checkout -or $parent.StartsWith("$checkout\",[StringComparison]::OrdinalIgnoreCase)) {
                throw 'Dev initialization work directory would be inside a checkout.'
            }
        }
        $work = Join-Path $parent "dev-init-$AttemptId"
        $facts = @($Context.Checkout,$Context.Root,$Context.Revision,$Context.Environment,$Context.Workspace,$Context.Backend,
            $Context.Owner,$Context.Cloud,$Context.Tenant,$Context.Subscription,$Context.Target,$work,(Get-OwnerOperationFingerprint $backend))
        $contextDigest = Get-OwnerOperationFingerprint (ConvertTo-Json -InputObject $facts -Compress)
        $result = $last.VerifiedDevInitialization
        if ($VerifyForCi) {
            if (!$result -or $result.Id -cne $AttemptId -or $result.MigrationId -cne $last.VerifiedMigration.Id -or
                $result.Review -cne $Context.FileInventoryDigest -or $result.ContextDigest -cne $contextDigest) {
                throw 'Verified dev initialization receipt required.'
            }
            $metadataDigest = Assert-DevInitializationRoot $work $backend $Context -Initialized
        }
        elseif (Get-BootstrapApplyItem $work -Directory -AllowMissing) { throw 'Dev initialization work directory already exists.' }

        $transport = Connect-Owner
        if ($transport.Owner -ine $Context.Owner) { throw 'Signed-in owner differs.' }
        Assert-StateStorageAccount $transport
        if ((Read-OwnerResource $transport "$stateId/blobServices/default/containers/tfstate-dev").properties.publicAccess -cne 'None') {
            throw 'Dev container privacy is unverified.'
        }
        $bootstrap = Read-DevInitializationBootstrap $Context $journal $last $transport
        if ($VerifyForCi) {
            $remote = Read-VerifiedDevInitialization $transport $result
            if ((Assert-DevInitializationRoot $work $backend $Context -Initialized) -cne $metadataDigest) { throw 'Dev backend metadata changed.' }
            Assert-OwnerOperationExclusivity $Exclusivity $procedure $Context $CurrentConversation
            Assert-CurrentStateSnapshot $transport $bootstrap
            Assert-CurrentStateSnapshot $transport $remote
            if ($null -ne $Evidence) { $Evidence.Value = $result }
            return 'Dev initialization: verified empty state for CI handoff.'
        }

        Assert-StateFirstUseTargetAbsent $transport dev
        $review = Get-OwnerOperationFingerprint (ConvertTo-Json -Compress -InputObject @($contextDigest,$last.JournalDigest,
            $RolloutHistory,$Clearance.ToolingRevision,$CurrentConversation))
        if ($null -eq $Approval) {
            if ($null -ne $Evidence) { $Evidence.Value = @{ ReviewDigest = $review; MigrationId = $last.VerifiedMigration.Id; WorkingRoot = $work } }
            return 'Dev initialization: first-use evidence verified for private review; no attempt recorded.'
        }
        if ($Context.FileInventoryDigest -cne $review) { throw 'Reviewed initialization evidence differs.' }
        $version = Invoke-SnapshotTerraform $Context.Root @('version','-json') -CaptureOutput -RequireEmptyError
        if ($version.ExitCode -ne 0 -or (Read-OwnerJson $version.Output).terraform_version -cne '1.14.9') { throw 'Pinned Terraform required.' }
        Assert-BootstrapApplyShell
        Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
        if ((Get-DevInitializationBackend $Context) -cne $backend) { throw 'Pinned dev backend changed.' }
        Assert-CurrentStateSnapshot $transport $bootstrap
        Assert-StateFirstUseTargetAbsent $transport dev
        $scope = Get-OwnerOperationFingerprint $Context.Target.ToUpperInvariant()
        $entry = "operation dev-initialization $scope $AttemptId $([DateTimeOffset]::UtcNow.Ticks) reviewed:$review"
        $migrationId = $last.VerifiedMigration.Id
        $maxResult = "result succeeded $([DateTimeOffset]::UtcNow.Ticks) initialized:$migrationId $('0' * 28) `"$('0' * 64)`" $('0' * 64) $('0' * 64) $contextDigest"
        Assert-BootstrapApplyJournalCapacity $journal @($entry,$maxResult)
        $claimed = $true
        Write-BootstrapApplyJournal $journal $entry
        $pending = Read-BootstrapApplyJournal $journal
        if (!$pending.Pending -or $pending.Id -cne $AttemptId -or $pending.Operation -cne $procedure -or $pending.OperationReview -cne $review) {
            throw 'Durable initialization claim differs.'
        }

        $null = New-Item -ItemType Directory -Path $work
        $null = Get-BootstrapApplyItem $work -Directory
        Assert-BootstrapApplyPrivatePath $work
        if ($null -ne $PrivateDirectory) { $PrivateDirectory.Value = $work }
        $path = Join-Path $work 'backend.tf'
        $stream = [IO.File]::Open($path,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
        try { $stream.Write([Text.Encoding]::UTF8.GetBytes($backend)); $stream.Flush($true) }
        finally { $stream.Dispose() }
        $configStream = [IO.File]::Open($path,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
        Assert-DevInitializationRoot $work $backend $Context
        Assert-BootstrapApplyShell
        Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
        Assert-CurrentStateSnapshot $transport $bootstrap
        Assert-StateFirstUseTargetAbsent $transport dev
        # Terraform 1.14.9 init opens Azure StateMgr to discover providers in state.
        # This is the only write-capable backend open in the procedure.
        $init = Invoke-SnapshotTerraform $work @('init','-input=false','-lock=true','-no-color','-lockfile=readonly','-get=false','-plugin-dir=.') `
            -CaptureOutput -RequireEmptyError
        Assert-DevInitializationTranscript $init
        $metadataDigest = Assert-DevInitializationRoot $work $backend $Context -Initialized
        $workspace = Invoke-SnapshotTerraform $work @('workspace','show') -CaptureOutput -RequireEmptyError
        if ($workspace.ExitCode -ne 0 -or $workspace.Output -cne 'default') { throw 'Isolated dev workspace unverified.' }
        $currentTransport = Connect-Owner
        if ($currentTransport.Owner -ine $Context.Owner) {
            $currentTransport.Deadline.Dispose()
            $currentTransport.Client.Dispose()
            throw 'Signed-in owner changed.'
        }
        $transport.Deadline.Dispose()
        $transport.Client.Dispose()
        $transport = $currentTransport
        Assert-BootstrapApplyShell
        $remote = Read-VerifiedDevInitialization $transport
        if ($remote.State.lineage -ceq $bootstrap.State.lineage -or
            (Assert-DevInitializationRoot $work $backend $Context -Initialized) -cne $metadataDigest -or
            (Get-DevInitializationBackend $Context) -cne $backend -or
            (Read-BootstrapApplyJournal $journal).JournalDigest -cne $pending.JournalDigest) { throw 'Dev initialization evidence changed.' }
        Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
        Assert-CurrentStateSnapshot $transport $bootstrap
        Assert-CurrentStateSnapshot $transport $remote
        Write-BootstrapApplyJournal $journal "result succeeded $([DateTimeOffset]::UtcNow.Ticks) initialized:$migrationId $($remote.Version) $($remote.ETag) $($remote.Digest) $($remote.HistoryDigest) $contextDigest"
        $recorded = Read-BootstrapApplyJournal $journal
        $expected = @{ Id = $AttemptId; MigrationId = $migrationId; Review = $review; ContextDigest = $contextDigest; Version = $remote.Version
            ETag = $remote.ETag; Digest = $remote.Digest; HistoryDigest = $remote.HistoryDigest }
        if ($recorded.Status -cne 'succeeded' -or !(Test-OwnerJsonEqual $expected $recorded.VerifiedDevInitialization)) {
            throw 'Durable initialization result differs.'
        }
        if ($null -ne $Evidence) { $Evidence.Value = $expected }
        return 'Dev initialization: verified.'
    }
    catch {
        if ($claimed) {
            if (!(Test-DevInitializationFailureInspection $transport)) {
                return 'Dev initialization: outcome unresolved. Read-only diagnosis incomplete. Preserve evidence; no retry or CI handoff.'
            }
            return 'Dev initialization: outcome unresolved. Preserve evidence; no retry or CI handoff.'
        }
        return 'Dev initialization: incomplete verification. No initialization or CI handoff.'
    }
    finally {
        if ($configStream) { $configStream.Dispose() }
        if ($transport) { $transport.Deadline.Dispose(); $transport.Client.Dispose() }
        if ($journal) { $journal.Dispose() }
    }
}
