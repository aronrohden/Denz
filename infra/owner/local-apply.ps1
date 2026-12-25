#Requires -Version 7.4
$ownerToolingRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$ownerToolingRevision = & git -C $ownerToolingRoot rev-parse --verify HEAD 2>$null
$ownerToolingFiles = @(
    'infra/owner/local-apply.ps1','infra/owner/operation-guard.ps1','infra/owner/bootstrap-snapshot.ps1','infra/owner/check-common.ps1',
    'infra/owner/verify.ps1','infra/owner/requests.ps1','infra/owner/bootstrap-state.ps1','infra/owner/storage-verification.ps1',
    'infra/owner/grants.ps1','infra/owner/protected-settings.ps1','infra/owner/github-configuration.ps1','infra/owner/package-verification.ps1',
    'infra/policy/smoke-dev-posture.ps1','infra/policy/monitoring-inventory.ps1','infra/policy/tls-posture.ps1',
    'infra/policy/plan-check.ps1','infra/policy/monitoring-rules.ps1','infra/policy/plan-shape.ps1','infra/policy/plan-summary.ps1',
    'backend/scripts/publish-dev.ps1'
)
$ownerToolingDigests = @{}
$ownerToolingStreams = [Collections.Generic.List[IO.FileStream]]::new()
try {
    foreach ($ownerToolingFile in $ownerToolingFiles) {
        $stream = [IO.File]::Open((Join-Path $ownerToolingRoot $ownerToolingFile),[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
        $ownerToolingStreams.Add($stream)
        $ownerToolingDigests[$ownerToolingFile] = (Get-FileHash -InputStream $stream).Hash
    }
    # PowerShell may have parsed the entry script before we opened the files.
    if (![string]::Equals($MyInvocation.MyCommand.ScriptBlock.Ast.Extent.Text,[IO.File]::ReadAllText($PSCommandPath),[StringComparison]::Ordinal)) {
        throw 'Unverified loaded tooling.'
    }
    . "$PSScriptRoot/verify.ps1" StateStorage
    . "$PSScriptRoot/operation-guard.ps1"
    . "$PSScriptRoot/bootstrap-snapshot.ps1"
}
finally {
    foreach ($stream in $ownerToolingStreams) { $stream.Dispose() }
}

function Assert-BootstrapFoundationIdentity {
    param($State)
    $targets = Get-BootstrapResourceTarget
    foreach ($target in 'azurerm_resource_group.shared','azapi_resource.state','azapi_resource.state_container["tfstate-bootstrap"]') {
        $type,$name = ($target -creplace '\[.*\]$','') -csplit '\.',2
        $resources = @($State.resources | Where-Object { !$_.module -and $_.mode -ceq 'managed' -and $_.type -ceq $type -and $_.name -ceq $name })
        if ($resources.Count -ne 1 -or $resources[0].instances -isnot [array]) { throw 'Established bootstrap identity unavailable.' }
        $key = if ($target.EndsWith(']')) { 'tfstate-bootstrap' }
        $instances = @($resources[0].instances | Where-Object { $_.index_key -ceq $key -and !$_.deposed -and !$_.status })
        if ($instances.Count -ne 1 -or $instances[0].attributes.id -isnot [string] -or $instances[0].attributes.id -ine $targets[$target]) {
            throw 'Established bootstrap identity differs.'
        }
    }
}

function Get-BootstrapApplyState {
    param([string]$Root, [string]$Mode, $Transport, $Snapshot, [switch]$LocalContinuation)
    if ($Mode -ceq 'remote') {
        $remote = Read-OwnerStateBlob (Send-OwnerRequest $Transport "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate")
        $current = $remote.State
        Assert-BootstrapFoundationIdentity $current
    }
    else {
        $path = Join-Path $Root 'terraform.tfstate'
        if (!(Get-BootstrapApplyItem $path -AllowMissing)) {
            Assert-FirstBootstrapPlan $Snapshot
            return ''
        }
        $body = Read-OwnerOperationFile $path
        $current = Read-OwnerState $body
        if (!$LocalContinuation -and ($current.resources.Count -or $current.outputs.Count -or
            $Snapshot.Prior.resources.Count -or $Snapshot.Prior.outputs.Count)) { throw 'Populated local state requires a diagnosed continuation.' }
    }
    if ($Snapshot.Prior.lineage -cne $current.lineage -or $Snapshot.Prior.serial -cne $current.serial -or
        !(Test-OwnerJsonEqual $Snapshot.Previous.resources $current.resources) -or
        !(Test-OwnerJsonEqual $Snapshot.Previous.outputs $current.outputs)) {
        throw 'The state changed since planning.'
    }
    if ($Mode -ceq 'remote') { return "$($remote.ETag) $($remote.Version)" }
    return Get-OwnerOperationFingerprint $body
}

function Assert-FirstBootstrapPlan {
    param($Snapshot)
    if ($Snapshot.Prior.lineage.Length -ne 0 -or $Snapshot.Prior.serial -ne 0 -or $Snapshot.Prior.outputs.Count -or
        $Snapshot.Previous.resources.Count -or $Snapshot.Previous.outputs.Count) { throw 'First bootstrap state differs.' }
    # Refresh can read data sources before there is any persisted state.
    foreach ($resource in $Snapshot.Prior.resources) {
        if ($resource -isnot [Collections.IDictionary] -or $resource['mode'] -isnot [string] -or
            ![string]::Equals($resource['mode'], 'data', [StringComparison]::Ordinal)) { throw 'First bootstrap state differs.' }
    }
}

function Get-BootstrapApplyProcessInfo {
    param([string]$Root, [string]$Plan)
    $binary = Get-Command terraform -CommandType Application | Select-Object -First 1
    $info = [Diagnostics.ProcessStartInfo]::new($binary.Source)
    foreach ($argument in "-chdir=$Root",'apply','-input=false',$Plan) { $info.ArgumentList.Add($argument) }
    return $info
}

# Longer than the customer tenant's 45-minute create timeout.
function Get-BootstrapApplyTimeoutMilliseconds { 3600000 }

function Invoke-BootstrapApplyProcess {
    param([string]$Root, [string]$Plan)
    $info = Get-BootstrapApplyProcessInfo $Root $Plan
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardInput = $info.RedirectStandardOutput = $info.RedirectStandardError = $true
    $process = [Diagnostics.Process]::Start($info)
    try {
        $process.StandardInput.Close()
        $null = $process.StandardOutput.BaseStream.CopyToAsync([IO.Stream]::Null)
        $null = $process.StandardError.BaseStream.CopyToAsync([IO.Stream]::Null)
        if (!$process.WaitForExit((Get-BootstrapApplyTimeoutMilliseconds))) {
            $process.Kill($true)
            $null = $process.WaitForExit(5000)
            return 'uncertain'
        }
        switch ($process.ExitCode) { 0 { 'succeeded' } 1 { 'failed' } default { 'uncertain' } }
    }
    finally { $process.Dispose() }
}

function Assert-BootstrapAppliedState {
    param($Checkout, $Approval, $Transport, $Snapshot)
    $verifiedCheckout = Get-BootstrapApplyCheckout $Approval.Checkout $Approval.Revision
    if ($verifiedCheckout.Root -cne $Checkout.Root) { throw 'Applied checkout changed.' }
    $null = Get-BootstrapApplyBackend $verifiedCheckout $Approval.Backend -AllowRecoveryCopies:($Approval.Backend -ceq 'local')
    if ($Approval.Backend -ceq 'remote') {
        $remote = Read-OwnerStateBlob (Send-OwnerRequest $Transport $Approval.StateTarget)
        if ([string]::CompareOrdinal($remote.Version,$Approval.StateVersion) -le 0 -or $remote.ETag -ceq $Approval.StateETag) {
            throw 'Remote result did not advance.'
        }
        $state = $remote.State
        Assert-BootstrapStateInventory $state $Transport.Owner
    }
    else {
        $root = $verifiedCheckout.Root
        Assert-BootstrapApplyPrivatePath $root
        $primary = Join-Path $root 'terraform.tfstate'
        Assert-BootstrapApplyPrivatePath $primary
        $body = Read-OwnerOperationFile $primary
        $state = Read-OwnerState $body
        Assert-BootstrapStateInventory $state $Transport.Owner
        $copies = Get-VerifiedBootstrapRecoveryCopies $root $state $Transport.Owner
        if ($copies['terraform.tfstate'] -cne (Get-OwnerOperationFingerprint $body)) { throw 'Applied local state changed.' }
    }
    if ($state.serial -le $Snapshot.Prior.serial -or
        ($Snapshot.Prior.lineage -and $state.lineage -cne $Snapshot.Prior.lineage)) { throw 'Applied state identity did not advance.' }
    return $state
}

function Invoke-BootstrapSavedPlan {
    param($Approval, [string]$CurrentConversation, $Clearance, $Exclusivity)
    $ErrorActionPreference = 'Stop'
    $PSNativeCommandUseErrorActionPreference = $false
    $ProgressPreference = 'SilentlyContinue'
    $VerbosePreference = 'SilentlyContinue'
    $DebugPreference = 'SilentlyContinue'
    $journal = $plan = $transport = $null
    $stage = 'owner authority'
    try {
        # The caller must inspect the original owner message and any withdrawal in this conversation.
        $fields = @('Status','Source','Conversation','Intent','Environment','Cloud','Workspace','Backend','Tenant','Subscription',
            'StateTarget','Revision','Digest','PlanName','PlanPath','Checkout','Root','Id','Owner')
        Assert-OwnerEvidenceFields $Approval ($fields + 'SecurityCleared') @('DiagnosedAttempt','StateVersion','StateETag','StateDigest')
        foreach ($key in $fields) { Assert-OwnerEvidenceText $Approval[$key] }
        if ($null -ne $Approval.DiagnosedAttempt) { Assert-Identifier $Approval.DiagnosedAttempt }
        if ($Approval.Status -cne 'explicit' -or
            $Approval.Source -cne 'owner' -or $Approval.SecurityCleared -cne $true -or $Approval.SecurityCleared -isnot [bool] -or
            $CurrentConversation -cnotmatch '^[A-Za-z0-9_-]{1,128}\z' -or $Approval.Conversation -cne $CurrentConversation -or
            $Approval.Intent -cne 'bootstrap apply' -or $Approval.Environment -cne 'shared/dev' -or $Approval.Cloud -cne 'AzureCloud' -or
            $Approval.Workspace -cne 'default' -or $Approval.Backend -cnotin 'local','remote' -or
            $Approval.Tenant -ne $tenant -or $Approval.Subscription -ne $subscription -or
            $Approval.Revision -cnotmatch '^(?:[a-f0-9]{40}|[a-f0-9]{64})\z' -or $Approval.Digest -cnotmatch '^[A-F0-9]{64}\z' -or
            $Approval.PlanName -cnotmatch '^[a-zA-Z0-9][a-zA-Z0-9_.-]{0,127}\.tfplan\z') { throw 'No matching attestation.' }
        Assert-Identifier $Approval.Id
        Assert-Identifier $Approval.Owner
        if ($Approval.Backend -ceq 'remote') {
            if ($Approval.StateVersion -isnot [string] -or $Approval.StateVersion -cnotmatch $ownerStateVersionPattern -or
                $Approval.StateETag -isnot [string] -or $Approval.StateETag -cnotmatch $ownerStateETagPattern -or $Approval.Contains('StateDigest')) {
                throw 'Missing reviewed remote state identity.'
            }
            $reviewedState = "$($Approval.StateETag) $($Approval.StateVersion)"
        }
        else {
            if ($Approval.StateDigest -isnot [string] -or $Approval.StateDigest -cnotmatch '\A(?:absent|[A-F0-9]{64})\z' -or
                $Approval.Contains('StateVersion') -or $Approval.Contains('StateETag')) { throw 'Missing reviewed local state identity.' }
            $reviewedState = if ($Approval.StateDigest -ceq 'absent') { '' } else { $Approval.StateDigest }
        }
        if ($Approval.Id -cne $Approval.Id.ToLowerInvariant()) { throw 'Unverified authorization ID.' }
        $stage = 'checkout or shell'
        Assert-BootstrapApplyShell
        $stage = 'operation clearance'
        Assert-OwnerOperationClearance $Clearance 'bootstrap apply'
        $stage = 'checkout or shell'
        $checkout = Get-BootstrapApplyCheckout $Approval.Checkout $Approval.Revision
        $root = $checkout.Root
        if ($Approval.Root -cne $root) { throw 'Approved root differs.' }
        $target = if ($Approval.Backend -ceq 'local') { Join-Path $root 'terraform.tfstate' } else { "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" }
        if ($Approval.StateTarget -cne $target) { throw 'Approved state target differs.' }
        $context = @{}
        foreach ($key in 'Checkout','Root','Revision','Environment','Workspace','Backend','Owner','Cloud','Tenant','Subscription') {
            $context[$key] = $Approval[$key]
        }
        $context.Target = $target
        $context.Source = $Approval.PlanPath
        $context.SourceEvidence = $Approval.Digest
        $context.TargetEvidence = if ($Approval.Backend -ceq 'remote') { $reviewedState } else { $Approval.StateDigest }
        $stage = 'exclusive access'
        Assert-OwnerOperationExclusivity $Exclusivity 'bootstrap apply' $context $CurrentConversation
        Assert-BootstrapApplyPrivatePath $root
        $stage = 'private attempt record'
        $journal = Open-OwnerOperationJournal $root
        $last = Read-BootstrapApplyJournal $journal $Approval
        $localScope = ''
        $remoteScope = ''
        if ($Approval.Backend -ceq 'local') {
            $stage = 'local backup destination'
            Assert-BootstrapBackupDestination $root
            $localScope = Get-OwnerLocalApplyScope $target $Approval.Owner
        }
        else { $remoteScope = Get-OwnerOperationFingerprint $target.ToUpperInvariant() }
        $localContinuation = $localScope -and $last.Status -cin 'failed','uncertain' -and $last.LocalScope -ceq $localScope
        $stage = 'saved plan or backend'
        $path = (Get-BootstrapApplyItem (Join-Path $root $Approval.PlanName)).FullName
        if ($Approval.PlanPath -cne $path) { throw 'Approved saved plan path differs.' }
        Assert-BootstrapApplyPrivatePath $path
        & git -C $root check-ignore --quiet -- $Approval.PlanName *> $null
        if ($LASTEXITCODE) { throw 'Saved plan is not private to the checkout.' }
        $plan = [IO.File]::Open($path,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
        if ($plan.Length -gt 16MB -or (Get-FileHash -InputStream $plan -Algorithm SHA256).Hash -cne $Approval.Digest) { throw 'Saved plan differs.' }
        $stage = 'native plan provenance'
        if (!$last.NativePlans.Contains((Get-BootstrapNativePlanProof $context))) { throw 'No matching native planning evidence.' }
        $stage = 'saved plan or backend'
        $backend = Get-BootstrapApplyBackend $checkout $Approval.Backend
        $snapshot = Read-BootstrapPlanSnapshot $plan $root $backend
        if ($snapshot.Created -gt [DateTimeOffset]::UtcNow -or
            ($last.Status -cin 'failed','uncertain' -and $snapshot.Created -le $last.Time)) { throw 'A fresh plan is required.' }
        $stage = 'Azure context or state'
        $transport = Connect-Owner
        if ($transport.Owner -ne $Approval.Owner) { throw 'Signed-in owner differs.' }
        $state = Get-BootstrapApplyState $root $Approval.Backend $transport $snapshot -LocalContinuation:$localContinuation
        if ($last.Status -cin 'failed','uncertain' -and !$localContinuation -and
            (!$remoteScope -or $last.Scope -cne $remoteScope)) { throw 'Diagnosed execution context differs.' }
        if ($state -cne $reviewedState) { throw 'State differs from reviewed evidence.' }
        $stage = 'saved plan policy'
        Assert-BootstrapApplyPolicy $root $path (Split-Path $journal.Name -Parent) $transport.Owner
        $stage = 'execution context changed'
        Assert-BootstrapApplyShell
        Assert-OwnerOperationClearance $Clearance 'bootstrap apply'
        Assert-OwnerOperationExclusivity $Exclusivity 'bootstrap apply' $context $CurrentConversation
        $checkout = Get-BootstrapApplyCheckout $Approval.Checkout $Approval.Revision
        $finalBackend = Get-BootstrapApplyBackend $checkout $Approval.Backend
        $null = Read-BootstrapPlanSnapshot $plan $root $finalBackend
        $transport.Deadline.Dispose()
        $transport.Client.Dispose()
        $transport = Connect-Owner
        if ($transport.Owner -ne $Approval.Owner) { throw 'Signed-in owner changed.' }
        if ($localScope) {
            $stage = 'local backup destination'
            Assert-BootstrapBackupDestination $root
        }
        $stage = 'execution context changed'
        if ((Get-BootstrapApplyState $root $Approval.Backend $transport $snapshot -LocalContinuation:$localContinuation) -cne $reviewedState) {
            throw 'State changed before execution.'
        }
        $stage = 'private attempt record'
        $scope = if ($localScope) { " local:$localScope" }
        else { " remote:$remoteScope" }
        Write-BootstrapApplyJournal $journal "claim $($Approval.Digest) $($Approval.Id) $([DateTimeOffset]::UtcNow.Ticks)$scope"
        $stage = 'apply outcome uncertain'
        $status = Invoke-BootstrapApplyProcess $root $path
        $applied = $null
        if ($status -ceq 'succeeded') {
            try {
                # A long apply outlives the connection's deadline and tokens.
                $transport.Deadline.Dispose()
                $transport.Client.Dispose()
                $transport = Connect-Owner
                if ($transport.Owner -ne $Approval.Owner) { throw 'Signed-in owner changed.' }
                $readback = Assert-BootstrapAppliedState $checkout $Approval $transport $snapshot
                $applied = @{ Revision = $Approval.Revision; TargetScope = Get-BootstrapAppliedTargetScope $transport.Owner
                    Lineage = $readback.lineage; Serial = $readback.serial }
            }
            catch { $status = 'uncertain' }
        }
        Complete-OwnerOperationAttempt $journal $Approval.Id $status $applied
        return "Bootstrap saved-plan apply: $status."
    }
    catch { return "Bootstrap saved-plan apply stopped: $stage." }
    finally {
        if ($transport) { $transport.Deadline.Dispose(); $transport.Client.Dispose() }
        if ($plan) { $plan.Dispose() }
        if ($journal) { $journal.Dispose() }
    }
}

function Assert-BootstrapPlanDestination {
    param([string]$Root, [string]$PlanName, $Source)
    $path = Join-Path $Root $PlanName
    if ($Source -cne $path) { throw 'Plan destination differs.' }
    & git -C $Root check-ignore --quiet -- $PlanName *> $null
    if ($LASTEXITCODE) { throw 'Plan destination is not ignored.' }
    if (Get-ChildItem -LiteralPath $Root -Force | Where-Object { $_.Name.TrimEnd(' ','.') -ieq $PlanName }) {
        throw 'Plan destination is occupied.'
    }
    $null = Get-BootstrapApplyItem $path -AllowMissing
    return $path
}

function Assert-UnchangedPlanningState {
    param($Transport, $Current, [ref]$Stage)
    $previous = $Stage.Value
    $Stage.Value = 'established state changed'
    Assert-CurrentStateSnapshot $Transport $Current
    $Stage.Value = $previous
}

function Invoke-OwnerStateInspection {
    param([string]$Procedure, $Context, $Clearance, $Exclusivity, [string]$CurrentConversation, [string]$PlanName,
        [string]$DiagnosedAttempt, [ref]$PrivateExportPath, [ref]$PrivateStateIdentity)
    $ErrorActionPreference = 'Stop'
    $PSNativeCommandUseErrorActionPreference = $false
    $ProgressPreference = 'SilentlyContinue'
    $VerbosePreference = 'SilentlyContinue'
    $DebugPreference = 'SilentlyContinue'
    $transport = $journal = $plan = $unrecordedPlan = $null
    $stage = 'inspection authority'
    try {
        if ($null -ne $PrivateExportPath) { $PrivateExportPath.Value = $null }
        if ($null -ne $PrivateStateIdentity) { $PrivateStateIdentity.Value = $null }
        Assert-BootstrapApplyShell
        Assert-OwnerOperationContext $Context
        $local = $Procedure -ceq 'bootstrap local plan'
        $native = $Procedure -ceq 'bootstrap native remote plan'
        if (!$local -and !$native -and $Procedure -cne 'bootstrap remote verification') { throw 'Unknown inspection procedure.' }
        if (!$local -and $Context.Contains('TargetEvidence')) { throw 'Remote capture does not accept reviewed target evidence.' }
        Assert-OwnerOperationClearance $Clearance $Procedure
        Assert-OwnerOperationExclusivity $Exclusivity $Procedure $Context $CurrentConversation
        $stage = 'inspection context'
        $checkout = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
        $root = $checkout.Root
        $mode = if ($local) { 'local' } else { 'remote' }
        $target = if ($local) { Join-Path $root 'terraform.tfstate' } else { "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" }
        $planning = $local -or $native
        if ($Context.Root -cne $root -or $Context.Target -cne $target -or $Context.Backend -cne $mode -or
            $Context.Environment -cne 'shared/dev' -or ($planning -and $PlanName -cnotmatch '^[a-zA-Z0-9][a-zA-Z0-9_.-]{0,127}\.tfplan\z') -or
            (!$planning -and $PlanName)) { throw 'Inspection context differs.' }
        Assert-BootstrapApplyPrivatePath $root
        if ($native) {
            & git --no-replace-objects -C $root merge-base --is-ancestor $Context.Revision refs/remotes/origin/main *> $null
            if ($LASTEXITCODE) { throw 'Revision is not on main.' }
            $path = Assert-BootstrapPlanDestination $root $PlanName $Context.Source
        }
        $journal = Open-OwnerOperationJournal $root
        $last = Read-BootstrapApplyJournal $journal
        $localContinuation = $false
        if ($last.Status -cin 'failed','uncertain') {
            if ($local) {
                $scope = Get-OwnerLocalApplyScope $target $Context.Owner
                if ($last.LocalScope -cne $scope -or $DiagnosedAttempt -cne $last.Id) { throw 'Private diagnosis required.' }
                $localContinuation = $true
            }
            elseif (!$native) { throw 'Unresolved state operation.' }
            elseif ($last.Scope -cne (Get-OwnerOperationFingerprint $target.ToUpperInvariant()) -or $DiagnosedAttempt -cne $last.Id) {
                throw 'Private diagnosis required.'
            }
        }
        $metadata = Join-Path $root '.terraform/terraform.tfstate'
        if ($native) {
            # Terraform opens the state during init, so the root is checked before that.
            $null = Get-BootstrapLocalFile $root
            Assert-BootstrapRootFile $root $checkout.Sources
            if (Get-BootstrapApplyItem (Join-Path $root '.terraform') -Directory -AllowMissing) {
                $null = Get-BootstrapApplyBackend $checkout $mode -MetadataOnly
            }
        }
        else { $before = Read-OwnerOperationFile $metadata 64KB }
        $transport = Connect-Owner
        if ($transport.Owner -ine $Context.Owner) { throw 'Signed-in owner differs.' }
        $stage = 'backend or state'
        if (!$planning) {
            $remote = Read-OwnerStateBlob (Send-OwnerRequest $transport $target)
            Assert-BootstrapStateInventory $remote.State $transport.Owner
            $null = Get-BootstrapApplyBackend $checkout $mode -AllowRecoveryCopies -MetadataOnly
            $copies = Get-VerifiedBootstrapRecoveryCopies $root $remote.State $transport.Owner
            if (!(Test-OwnerJsonEqual $remote (Read-OwnerStateBlob (Send-OwnerRequest $transport $target))) -or
                (Read-OwnerOperationFile $metadata 64KB) -cne $before -or
                !(Test-OwnerJsonEqual $copies (Get-VerifiedBootstrapRecoveryCopies $root $remote.State $transport.Owner))) {
                throw 'Verified target changed.'
            }
            return 'Bootstrap remote state verification: stable.'
        }
        if ($native) {
            $current = Read-CurrentStateSnapshot $transport bootstrap
            Assert-BootstrapStateInventory $current.State $transport.Owner -AllowMissing
            Assert-BootstrapFoundationIdentity $current.State
            $stage = 'initialization'
            $version = Invoke-SnapshotTerraform $root @('version','-json') -CaptureOutput
            if ($version.ExitCode -ne 0 -or (Read-OwnerJson $version.Output).terraform_version -cne '1.14.9') { throw 'Terraform version unverified.' }
            try {
                $init = Invoke-SnapshotTerraform $root @('init','-input=false','-lockfile=readonly')
                if ($init.ExitCode -ne 0) { throw 'Private initialization failed.' }
            }
            finally { Assert-UnchangedPlanningState $transport $current ([ref]$stage) }
            $backend = Get-BootstrapApplyBackend $checkout $mode -MetadataOnly
            $before = Read-OwnerOperationFile $metadata 64KB
            $stage = 'planning'
        }
        else {
            $backend = Get-BootstrapApplyBackend $checkout $mode
            $state = Get-OwnerLocalStateEvidence $root
            if ($Context.TargetEvidence -cne $state) { throw 'Local state differs from inspection evidence.' }
            $stage = 'private plan or policy'
            $path = Assert-BootstrapPlanDestination $root $PlanName $Context.Source
        }
        [IO.File]::Open($path,[IO.FileMode]::CreateNew).Dispose()
        if ($native) { $unrecordedPlan = $path }
        Assert-BootstrapApplyPrivatePath $path
        if ($native) {
            $transport.Deadline.CancelAfter([TimeSpan]::FromMinutes(15))
            try { $planExit = (Invoke-SnapshotTerraform $root @('plan','-input=false','-lock=false','-detailed-exitcode',"-out=$path")).ExitCode }
            finally { Assert-UnchangedPlanningState $transport $current ([ref]$stage) }
        }
        else {
            & terraform "-chdir=$root" plan '-input=false' '-lock=false' '-detailed-exitcode' "-out=$path" *> $null
            $planExit = $LASTEXITCODE
        }
        if ($planExit -notin 0,2) { throw 'Private planning failed.' }
        $file = Get-BootstrapApplyItem $path
        Assert-BootstrapApplyPrivatePath $file.FullName
        $plan = [IO.File]::Open($file.FullName,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
        if ($plan.Length -gt 16MB) { throw 'Private plan exceeds its bound.' }
        $snapshot = Read-BootstrapPlanSnapshot $plan $root $backend
        if ($native) {
            $stage = 'established state changed'
            $identity = "$($current.ETag) $($current.Version)"
            if ((Get-BootstrapApplyState $root $mode $transport $snapshot) -cne $identity) { throw 'Plan was not made from the captured state.' }
            $stage = 'policy'
        }
        else { $null = Get-BootstrapApplyState $root $mode $null $snapshot -LocalContinuation:$localContinuation }
        $retainedExport = $null
        if ($null -eq $PrivateExportPath) { $PrivateExportPath = [ref]$retainedExport }
        try {
            $null = Assert-BootstrapApplyPolicy $root $path (Split-Path $journal.Name -Parent) $transport.Owner `
                -AllowNoChanges:($planExit -eq 0) -PrivateExportPath $PrivateExportPath -Snapshot:$native
        }
        finally { if ($native) { Assert-UnchangedPlanningState $transport $current ([ref]$stage) } }
        $stage = 'inspection context changed'
        $null = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
        $null = Get-BootstrapApplyBackend $checkout $mode -MetadataOnly:$native
        if ((Read-OwnerOperationFile $metadata 64KB) -cne $before -or (!$native -and (Get-OwnerLocalStateEvidence $root) -cne $state)) {
            throw 'Verified target changed.'
        }
        $label = if ($native) { 'native remote' } else { 'local' }
        if ($planExit -eq 0) { return "Bootstrap $label plan: no changes; private review required." }
        $proof = @{}
        foreach ($key in $Context.psbase.Keys) { $proof[$key] = $Context[$key] }
        if ($native) { $proof.TargetEvidence = $identity }
        $plan.Position = 0
        $proof.SourceEvidence = (Get-FileHash -InputStream $plan -Algorithm SHA256).Hash
        $receipt = Get-BootstrapNativePlanProof $proof
        if (!$last.NativePlans.Contains($receipt)) { Write-BootstrapApplyJournal $journal "native-plan $receipt" }
        $unrecordedPlan = $null
        if ($native -and $null -ne $PrivateStateIdentity) { $PrivateStateIdentity.Value = $identity }
        return "Bootstrap $label plan: changes; private review required."
    }
    catch { return "Owner state inspection stopped: $stage." }
    finally {
        if ($plan) { $plan.Dispose() }
        # Without a recorded fingerprint the apply refuses the plan, also if this removal fails.
        if ($unrecordedPlan) { Remove-Item -LiteralPath $unrecordedPlan -Force -ErrorAction SilentlyContinue }
        if ($journal) { $journal.Dispose() }
        if ($transport) { $transport.Deadline.Dispose(); $transport.Client.Dispose() }
    }
}

$ownerToolingFunctions = @{}
foreach ($command in Get-Command -CommandType Function) {
    $scriptBlock = $command.ScriptBlock
    if ($scriptBlock.File -and $scriptBlock.File.StartsWith("$ownerToolingRoot\",[StringComparison]::OrdinalIgnoreCase)) {
        $relative = [IO.Path]::GetRelativePath($ownerToolingRoot,$scriptBlock.File).Replace('\','/')
        if ($ownerToolingDigests.ContainsKey($relative)) { $ownerToolingFunctions[$command.Name] = $scriptBlock }
    }
}
