#Requires -Version 7.4

function Get-PlanChangedResource {
    param($Plan)
    foreach ($resource in $Plan.resource_changes) {
        $actions = $resource.change.actions
        if ($resource.address -isnot [string] -or !$resource.address -or $actions -isnot [array] -or !$actions.Count -or
            @($actions | Where-Object { $_ -cnotin 'no-op','read','create','update','delete','forget' }).Count) { throw 'Incomplete plan changes.' }
        if ($actions.Count -ne 1 -or $actions[0] -cnotin 'no-op','read') { $resource.address }
    }
    if ($Plan.Contains('output_changes') -and $Plan.output_changes -isnot [Collections.IDictionary]) { throw 'Incomplete plan changes.' }
    $outputChanged = $false
    foreach ($change in $Plan.output_changes.psbase.Values) {
        if ($change.actions -isnot [array] -or $change.actions.Count -ne 1 -or
            $change.actions[0] -cnotin 'no-op','create','update','delete') { throw 'Incomplete plan changes.' }
        if ($change.actions[0] -ceq 'no-op') {
            if (!(Test-OwnerJsonEqual $change.before $change.after)) { throw 'Unverified snapshot output changes.' }
        }
        else { $outputChanged = $true }
    }
    if ($outputChanged) { 'output' }
}

function Get-ProtectedExpectation {
    param($Plan, $Principals)
    $resources = $Plan.planned_values.root_module.resources
    $site = @($resources | Where-Object address -CEQ 'azapi_resource.backend')
    $web = @($resources | Where-Object address -CEQ 'azapi_update_resource.web')
    if ($site.Count -ne 1 -or $web.Count -ne 1 -or $site[0].values.name -cne 'func-denz-dev-swc' -or
        $site[0].values.parent_id -ne $devGroup -or $web[0].values.name -cne 'web' -or
        $web[0].values.parent_id -ne $siteId) { throw 'Expected site or web configuration unavailable.' }
    $entries = $site[0].values.body.properties.siteConfig.appSettings
    if ($entries -isnot [array] -or !$entries.Count) { throw 'No expected settings.' }
    $map = [Collections.Hashtable]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($entry in $entries) {
        if ($entry.name -isnot [string] -or $entry.value -isnot [string] -or !$entry.name -or !$entry.value) { throw 'Unknown expected setting.' }
        $map.Add($entry.name,$entry.value)
    }
    if (![string]::Equals($map.AzureWebJobsStorage__clientId,$Principals.backendClient,[StringComparison]::Ordinal) -or
        ![string]::Equals($map.DenzStorage__clientId,$Principals.backendClient,[StringComparison]::Ordinal)) {
        throw 'Expected identity not verified.'
    }
    $fields = $web[0].values.body.properties
    if ($fields.minTlsVersion -isnot [string] -or $fields.scmMinTlsVersion -isnot [string] -or
        $fields.http20Enabled -isnot [bool] -or $fields.cors.allowedOrigins -isnot [array]) { throw 'Expected web settings unavailable.' }
    return @{ Settings = $map; Web = $fields }
}

function Compare-ProtectedSetting {
    param($Transport, $Expected)
    $id = "$siteId/config/appsettings"
    $reply = Send-OwnerRequest $Transport "$arm$id/list?api-version=2025-03-01" POST
    if ($reply.Status -ne 200) { throw 'Protected configuration unavailable.' }
    $envelope = Read-PublishObject (Read-PublishJson $reply.Body)
    if ($envelope.id.GetString() -ne $id -or $envelope.properties.ValueKind -ne 'Object') { throw 'Protected configuration unverified.' }
    $actual = [Collections.Hashtable]::new([StringComparer]::OrdinalIgnoreCase)
    $categories = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($entry in $envelope.properties.EnumerateObject()) {
        if ($actual.ContainsKey($entry.Name)) { $null = $categories.Add('duplicate settings'); continue }
        if ($entry.Value.ValueKind -ne 'String') { throw 'Protected configuration unverified.' }
        $actual.Add($entry.Name, $entry.Value.GetString())
    }
    foreach ($category in Get-SettingDifference $Expected.Settings $actual) { $null = $categories.Add($category) }
    $web = (Read-OwnerResource $Transport "$siteId/config/web" '2025-03-01').properties
    if ($web.minTlsVersion -isnot [string] -or $web.scmMinTlsVersion -isnot [string] -or
        $web.http20Enabled -isnot [bool] -or !$web.Contains('cors') -or ($null -ne $web.cors -and
         $web.cors.allowedOrigins -isnot [array])) { throw 'Ordinary site configuration unverified.' }
    if (!(Test-WebExpectation $Expected.Web $web)) {
        $null = $categories.Add('changed web configuration')
    }
    $categories | Sort-Object
}

function Get-SettingDifference {
    param($Expected, $Actual)
    $names = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($key in $Actual.psbase.Keys) { $null = $names.Add($key) }
    $differences = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($key in $Expected.psbase.Keys) {
        if (!$Actual.ContainsKey($key)) { $null = $differences.Add('missing settings') }
        elseif (!$names.Contains($key) -or ![string]::Equals($Actual[$key],$Expected[$key],[StringComparison]::Ordinal)) {
            $null = $differences.Add('changed settings')
        }
    }
    foreach ($key in $Actual.psbase.Keys) {
        if (!$Expected.ContainsKey($key)) { $null = $differences.Add('unexpected settings') }
    }
    $differences
}

function Test-WebExpectation {
    param($Expected, $Actual)
    if (![string]::Equals($Actual.minTlsVersion,$Expected.minTlsVersion,[StringComparison]::Ordinal) -or
        ![string]::Equals($Actual.scmMinTlsVersion,$Expected.scmMinTlsVersion,[StringComparison]::Ordinal) -or
        $Actual.http20Enabled -ne $Expected.http20Enabled) { return $false }
    $expectedOrigins = @()
    $actualOrigins = @()
    if ($Expected.cors) { $expectedOrigins = $Expected.cors.allowedOrigins }
    if ($Actual.cors) { $actualOrigins = $Actual.cors.allowedOrigins }
    foreach ($origin in $expectedOrigins + $actualOrigins) {
        if ($origin -isnot [string] -or !$origin) { return $false }
    }
    try { Assert-SameInventory $expectedOrigins $actualOrigins -Ordinal }
    catch { return $false }
    return $true
}

function Test-OwnerJsonEqual {
    param($Expected, $Actual)
    $first = [Text.Json.Nodes.JsonNode]::Parse((ConvertTo-Json -InputObject $Expected -Depth 100 -Compress))
    $second = [Text.Json.Nodes.JsonNode]::Parse((ConvertTo-Json -InputObject $Actual -Depth 100 -Compress))
    return [Text.Json.Nodes.JsonNode]::DeepEquals($first,$second)
}

function Assert-CorrectivePlan {
    param($Reference, $Candidate, [string[]]$ProtectedDrift, $Principals, [switch]$Dev)
    $allowed = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($address in Get-PlanChangedResource $Reference) { $null = $allowed.Add($address) }
    $siteRepair = $Dev -and @($ProtectedDrift -clike '* settings').Count -gt 0
    if ($siteRepair) { $null = $allowed.Add('azapi_resource.backend') }
    if ($Dev -and 'changed web configuration' -cin $ProtectedDrift) { $null = $allowed.Add('azapi_update_resource.web') }
    $changes = @(Get-PlanChangedResource $Candidate)
    Assert-SameInventory @($allowed) $changes -Ordinal
    if ($Dev) {
        $old = Get-ProtectedExpectation $Reference $Principals
        $new = Get-ProtectedExpectation $Candidate $Principals
        if (@(Get-SettingDifference $old.Settings $new.Settings).Count -or !(Test-WebExpectation $old.Web $new.Web)) {
            throw 'Correction changes reviewed protected intent.'
        }
    }
    foreach ($address in $changes) {
        if ($address -ceq 'output') {
            if (!(Test-OwnerJsonEqual $Reference.output_changes $Candidate.output_changes)) { throw 'Correction changes unrelated outputs.' }
            continue
        }
        $proposed = @($Candidate.resource_changes | Where-Object address -CEQ $address)
        $previous = @($Reference.resource_changes | Where-Object address -CEQ $address)
        if ($proposed.Count -ne 1 -or $previous.Count -ne 1) { throw 'Correction resource evidence incomplete.' }
        $next = $proposed[0].change
        $oldChange = $previous[0].change
        $nextAfter = $next.after
        $oldAfter = $oldChange.after
        if ($siteRepair -and $address -ceq 'azapi_resource.backend') {
            $plannedSite = $Candidate.planned_values.root_module.resources | Where-Object address -CEQ $address
            $plannedSettings = $plannedSite.values.body.properties.siteConfig.appSettings
            $beforeSettings = $next.before.body.properties.siteConfig.appSettings
            $afterSettings = $next.after.body.properties.siteConfig.appSettings
            if ($next.actions.Count -ne 1 -or $next.actions[0] -cne 'update' -or
                $afterSettings -isnot [array] -or !(Test-OwnerJsonEqual $plannedSettings $afterSettings) -or
                (Test-OwnerJsonEqual $beforeSettings $afterSettings)) {
                throw 'Correction must resubmit the site settings in place.'
            }
            $nextAfter = Read-OwnerJson (ConvertTo-Json $next.after -Depth 100)
            $oldAfter = Read-OwnerJson (ConvertTo-Json $oldChange.after -Depth 100)
            $null = $nextAfter.body.properties.siteConfig.Remove('appSettings')
            $null = $oldAfter.body.properties.siteConfig.Remove('appSettings')
        }
        elseif ($oldChange.actions[0] -cne 'no-op' -and !(Test-OwnerJsonEqual $oldChange.actions $next.actions)) {
            throw 'Correction changes the reviewed resource action.'
        }
        elseif ($oldChange.actions[0] -ceq 'no-op' -and ($next.actions.Count -ne 1 -or $next.actions[0] -cne 'update')) {
            throw 'Correction must use an in-place update.'
        }
        if (!(Test-OwnerJsonEqual $oldAfter $nextAfter) -or
            !(Test-OwnerJsonEqual $oldChange.after_unknown $next.after_unknown)) { throw 'Correction changes unrelated resource values.' }
    }
}

function Get-OwnerDisposition {
    param($BootstrapChanges, $DevChanges, $ProtectedDrift)
    if (!$BootstrapChanges.Count -and !$DevChanges.Count -and !$ProtectedDrift.Count) { return 'Clean: fresh plans and protected comparison passed.' }
    'Confirmed drift: block ordinary approval; only an owner-reviewed correction limited to the confirmed drift can proceed.'
    if ($BootstrapChanges.Count) { 'Bootstrap plan changes.' }
    if ($DevChanges.Count) { 'Dev plan changes.' }
    foreach ($category in $ProtectedDrift) { "Protected configuration: $category." }
}

function Read-IsolatedDevPlan {
    param([string]$Root, [string]$Path, [int]$PlanExit)
    $result = Invoke-SnapshotTerraform $Root @('show','-json',$Path) -CaptureOutput
    if ($result.ExitCode -ne 0) { throw 'Private dev plan export unavailable.' }
    $plan = Read-OwnerJson $result.Output
    Assert-CredentialFreeJson $plan
    if ($plan.applyable -isnot [bool] -or $plan.applyable -ne ($PlanExit -eq 2) -or
        ($PlanExit -eq 0 -and @(Get-PlanChangedResource $plan).Count) -or $plan.variables.env.value -cne 'dev' -or
        $plan.configuration.root_module.module_calls -or $plan.planned_values.root_module.child_modules) { throw 'Private dev plan unverified.' }
    $export = Join-Path $Root ('plan-' + [guid]::NewGuid() + '.json')
    $retained = $null
    Write-BootstrapPolicyExport $export $result.Output ([ref]$retained)
    Invoke-OwnerPlanPolicy $export dev
    return $plan
}

function Get-ProtectedDevCheckout {
    param([string]$Checkout, [string]$Revision)
    Assert-OwnerPinnedCheckout $Checkout $Revision
    $root = (Get-BootstrapApplyItem (Join-Path $Checkout 'infra') -Directory).FullName
    Assert-BootstrapApplyPrivatePath $root
    $tracked = @(& git -C $root ls-files -v -- . 2>$null)
    if ($LASTEXITCODE -or @($tracked | Where-Object { $_ -cnotlike 'H *' }).Count) { throw 'Unverified dev sources.' }
    $sources = @($tracked | Where-Object { $_ -cmatch '^H [a-z][a-z0-9_.-]*\.tf\z' } | ForEach-Object { $_.Substring(2) })
    if ('H .terraform.lock.hcl' -cnotin $tracked -or 'H env/dev.tfvars' -cnotin $tracked -or 'backend.tf' -cnotin $sources) {
        throw 'Missing dev sources or inputs.'
    }
    $actual = @(Get-ChildItem -LiteralPath $root -Force | Where-Object Name -Match '\.tf(\.json)?\z')
    Assert-SameInventory $sources @($actual.Name) -Ordinal
    if (@(Get-BootstrapLocalFile $root).Count -or @(Get-ChildItem -LiteralPath $root -Force | Where-Object Name -Match '\.tfvars(\.json)?\z').Count) {
        throw 'Unexpected dev inputs or state artifacts.'
    }
    Assert-BootstrapWorkspaceMetadata $root
    $metadata = Join-Path $root '.terraform/terraform.tfstate'
    $digest = Get-SnapshotFileDigest $metadata 64KB
    $saved = Read-OwnerJson (Read-OwnerOperationFile $metadata 64KB)
    Assert-RemoteBackendConfig $saved.backend dev
    if ($saved.version -ne 3 -or $saved.terraform_version -cne '1.14.9' -or $saved.backend.config.client_id) {
        throw 'Unverified dev backend metadata.'
    }
    return @{ Root = $root; Sources = $sources; MetadataDigest = $digest }
}

function Get-ProtectedCorrectiveCheckout {
    param([string]$Checkout, [string]$Candidate, [string]$Applied)
    if ($Candidate -cnotmatch '\A(?:[a-f0-9]{40}|[a-f0-9]{64})\z' -or $Candidate -ceq $Applied) {
        throw 'A fresh corrective revision is required.'
    }
    $dev = Get-ProtectedDevCheckout $Checkout $Candidate
    & git --no-replace-objects -C $Checkout merge-base --is-ancestor $Applied $Candidate *> $null
    if ($LASTEXITCODE) { throw 'Corrective revision is not based on the applied revision.' }
    $paths = @(& git --no-replace-objects -C $Checkout diff --no-renames --name-only $Applied $Candidate -- 2>$null)
    if ($LASTEXITCODE -or !$paths.Count -or @($paths | Where-Object { $_ -cnotmatch '\Ainfra/[^/]+\.tf\z' }).Count) {
        throw 'Correction includes unrelated source changes.'
    }
    return $dev
}

function Invoke-OwnerProtectedVerification {
    param([string]$DevCheckout, [string]$Revision, [string]$RunId, $Clearance, $BootstrapContext, $SnapshotClearance,
        $Exclusivity, [string]$CurrentConversation, $ExpectedState, $RecoveryCopies, [string]$CorrectionCheckout,
        [string]$CorrectionRevision, [ref]$ExitCode)
    $ErrorActionPreference = 'Stop'
    $PSNativeCommandUseErrorActionPreference = $false
    $ProgressPreference = $VerbosePreference = $DebugPreference = 'SilentlyContinue'
    $journal = $transport = $null
    try {
        if ($null -ne $ExitCode) { $ExitCode.Value = 1 }
        Assert-BootstrapApplyShell
        Assert-OwnerOperationClearance $Clearance 'protected verification'
        Assert-OwnerOperationClearance $SnapshotClearance 'bootstrap snapshot check'
        Assert-OwnerOperationContext $BootstrapContext
        Assert-OwnerOperationExclusivity $Exclusivity 'bootstrap snapshot check' $BootstrapContext $CurrentConversation
        $null = Get-BootstrapApplyItem $BootstrapContext.Root -Directory
        $journal = Open-OwnerOperationJournal $BootstrapContext.Root
        $null = Read-BootstrapSnapshotSourceProof $journal $BootstrapContext
        $job = Assert-DeploymentRevision $Revision $RunId
        $dev = Get-ProtectedDevCheckout $DevCheckout $Revision
        $bootstrap = Get-BootstrapApplyCheckout $BootstrapContext.Checkout $BootstrapContext.Revision
        $null = Get-BootstrapApplyBackend $bootstrap remote -AllowRecoveryCopies -MetadataOnly
        $transport = Connect-Owner
        if ($transport.Owner -ine $BootstrapContext.Owner) { throw 'Signed-in owner differs.' }
        $initialHealth = Read-RunningRevision $transport $Revision -AllowStale
        $snapshot = Get-VerifiedBootstrapSnapshot $BootstrapContext $SnapshotClearance $Exclusivity $CurrentConversation `
            $ExpectedState $RecoveryCopies $null $transport $journal @($DevCheckout,$CorrectionCheckout)
        $devSnapshot = Read-CurrentStateSnapshot $transport dev
        $checkouts = @($ownerToolingRoot,$BootstrapContext.Checkout,$DevCheckout,$CorrectionCheckout)
        $working = Initialize-IsolatedStatePlan $dev.Root $dev.Sources (New-SnapshotWorkDirectory $journal $checkouts) $devSnapshot $journal -Dev
        $devPlan = Invoke-IsolatedStatePlan $working $devSnapshot $transport -Dev
        $devChanges = @(Get-PlanChangedResource $devPlan)
        $principals = Get-DenzPrincipal $transport
        $expected = Get-ProtectedExpectation $devPlan $principals
        $drift = @(Compare-ProtectedSetting $transport $expected)
        $finalHealth = Read-RunningRevision $transport $Revision -AllowStale
        $currentJob = Assert-DeploymentRevision $Revision $RunId
        if (!(Test-OwnerJsonEqual $job $currentJob)) { throw 'Applied job evidence changed.' }
        $noDrift = !$snapshot.Changes.Count -and !$devChanges.Count -and !$drift.Count
        $correcting = $CorrectionCheckout -or $CorrectionRevision
        $reviewingCorrection = $correcting -and !$snapshot.Changes.Count
        if ($reviewingCorrection) {
            if ($noDrift) { throw 'No eligible drift correction.' }
            $candidate = Get-ProtectedCorrectiveCheckout $CorrectionCheckout $CorrectionRevision $Revision
            $candidateWork = Initialize-IsolatedStatePlan $candidate.Root $candidate.Sources `
                (New-SnapshotWorkDirectory $journal $checkouts) $devSnapshot $journal -Dev
            $candidatePlan = Invoke-IsolatedStatePlan $candidateWork $devSnapshot $transport -Dev
            Assert-CorrectivePlan $devPlan $candidatePlan $drift $principals -Dev
            Assert-SameInventory $drift @(Compare-ProtectedSetting $transport $expected) -Ordinal
            $null = Read-RunningRevision $transport $Revision -AllowStale
            $currentJob = Assert-DeploymentRevision $Revision $RunId
            if (!(Test-OwnerJsonEqual $job $currentJob) -or !(Test-OwnerJsonEqual $candidate `
                (Get-ProtectedCorrectiveCheckout $CorrectionCheckout $CorrectionRevision $Revision))) { throw 'Correction context changed.' }
            Assert-IsolatedSnapshotBackend $candidateWork
        }
        Assert-OwnerOperationClearance $Clearance 'protected verification'
        Assert-BootstrapSnapshotInputs $snapshot $BootstrapContext $SnapshotClearance $Exclusivity $CurrentConversation $journal
        if (!(Test-OwnerJsonEqual $dev (Get-ProtectedDevCheckout $DevCheckout $Revision))) { throw 'Applied dev checkout changed.' }
        Assert-IsolatedSnapshotBackend $snapshot.Working
        Assert-IsolatedSnapshotBackend $working
        Assert-CurrentStateSnapshot $transport $devSnapshot
        Assert-CurrentStateSnapshot $transport $snapshot.Remote
        if ($reviewingCorrection) {
            if ($null -ne $ExitCode) { $ExitCode.Value = 2 }
            return 'Correction plan limited to confirmed drift; owner review and fresh post-apply verification still required.'
        }
        if ($noDrift -and (!$initialHealth.Healthy -or !$initialHealth.Current -or !$finalHealth.Healthy -or !$finalHealth.Current)) {
            throw 'Readiness of the applied revision not verified.'
        }
        if ($null -ne $ExitCode) { $ExitCode.Value = if ($noDrift) { 0 } else { 2 } }
        Get-OwnerDisposition $snapshot.Changes $devChanges $drift
        if ($snapshot.Changes.Count) { 'Bootstrap correction remains blocked while native remote planning is disabled.' }
    }
    catch {
        if ($_.Exception.Message -cin 'Unexpected credential field.','Unexpected credential material.') {
            return 'Incomplete verification: Protected. Unexpected credential evidence; notify the owner privately.'
        }
        return 'Incomplete verification: Protected. No approval or sign-off.'
    }
    finally {
        if ($journal) { $journal.Dispose() }
        if ($transport) { $transport.Deadline.Dispose(); $transport.Client.Dispose() }
    }
}
