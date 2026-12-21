#Requires -Version 7.4

function Get-OwnerPlan {
    param([string]$Root, [string[]]$Options)
    Assert-DefaultWorkspace $Root
    $directory = [IO.Directory]::CreateTempSubdirectory('denz-plan-')
    try {
        $path = Join-Path $directory.FullName 'owner.tfplan'
        & terraform "-chdir=$Root" plan -input=false -lock=false -detailed-exitcode "-out=$path" @Options *> $null
        $planExit = $LASTEXITCODE
        if ($planExit -notin 0,2) { throw 'Cannot verify fresh plan.' }
        $text = & terraform "-chdir=$Root" show -json $path 2>$null
        if ($LASTEXITCODE) { throw 'Cannot read fresh plan.' }
        $plan = Read-OwnerJson ($text -join "`n")
        Assert-CredentialFreeJson $plan
        if ($plan.format_version -notmatch '^1\.\d+$' -or $plan.errored -isnot [bool] -or $plan.errored -or
            $plan.complete -isnot [bool] -or !$plan.complete -or $plan.applyable -isnot [bool] -or
            ($plan.Contains('resource_changes') -and $plan.resource_changes -isnot [array]) -or
            (!$plan.Contains('resource_changes') -and ($planExit -ne 0 -or $plan.applyable))) {
            throw 'Incomplete fresh plan.'
        }
        return $plan
    }
    finally { $directory.Delete($true) }
}

function Get-PlanChangedResource {
    param($Plan)
    foreach ($resource in $Plan.resource_changes) {
        $actions = $resource.change.actions
        if ($resource.address -isnot [string] -or !$resource.address -or $actions -isnot [array] -or !$actions.Count -or
            @($actions | Where-Object { $_ -cnotin 'no-op','read','create','update','delete','forget' }).Count) { throw 'Incomplete plan changes.' }
        if ($actions.Count -ne 1 -or $actions[0] -cnotin 'no-op','read') { $resource.address }
    }
    foreach ($change in $Plan.output_changes.psbase.Values) {
        if ($change.actions -isnot [array] -or !$change.actions.Count) { throw 'Incomplete plan changes.' }
        if ($change.actions.Count -ne 1 -or $change.actions[0] -cne 'no-op') { 'output'; break }
    }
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
