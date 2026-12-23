#Requires -Version 7.4
. "$PSScriptRoot/monitoring-rules.ps1"

function Read-InventoryItem {
    param($Transport, [string] $Path, [string] $Api)

    $endpoint = "https://management.azure.com$Path"
    $url = "$endpoint`?api-version=$Api"
    $seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    do {
        if ($seen.Count -ge 50 -or !$seen.Add($url)) { throw 'Incomplete inventory pagination.' }
        $page = Read-PublishResponse $Transport $url
        foreach ($field in $page.Keys) {
            if ($field -notin 'value', 'nextLink') { throw 'Incomplete inventory response.' }
        }
        foreach ($item in $page.value.EnumerateArray()) { Read-PublishObject $item }
        if (!$page.ContainsKey('nextLink') -or $page.nextLink.ValueKind -eq 'Null') { return }
        $url = $page.nextLink.GetString()
        # Only forward the token to this exact ARM collection. No new filters or scopes.
        $pattern = '\A' + [regex]::Escape($endpoint) + '\?api-version=' + [regex]::Escape($Api) +
            '&(?:\$|%24)skiptoken=[a-zA-Z0-9%_+./=~-]{1,8192}\z'
        if ($url -notmatch $pattern) { throw 'Untrusted continuation.' }
    } while ($true)
}

function Assert-MonitoringInventory {
    param($Transport, [ValidateSet('dev', 'shared')][string] $Environment)

    $group = "/subscriptions/6a803e98-cebf-4e80-abac-1dc32db85b80/resourceGroups/rg-denz-$Environment-swc"
    $provider = "$group/providers"
    $storage = "$provider/Microsoft.Storage/storageAccounts/stdenz${Environment}swc"
    $identity = "$provider/Microsoft.ManagedIdentity/userAssignedIdentities"
    $expected = @{ $storage = 'Microsoft.Storage/storageAccounts' }
    $diagnostics = @($storage)
    foreach ($service in 'blob', 'file', 'queue', 'table') {
        $diagnostics += "$storage/${service}Services/default"
    }
    if ($Environment -eq 'dev') {
        $site = "$provider/Microsoft.Web/sites/func-denz-dev-swc"
        $plan = "$provider/Microsoft.Web/serverfarms/asp-denz-dev-swc"
        $expected[$site] = 'Microsoft.Web/sites'
        $expected[$plan] = 'Microsoft.Web/serverfarms'
        $expected["$identity/id-denz-dev-swc"] = 'Microsoft.ManagedIdentity/userAssignedIdentities'
        $diagnostics += $site, $plan
    }
    else {
        foreach ($purpose in 'plan', 'deploy') {
            $expected["$identity/id-denz-$purpose-dev-swc"] = 'Microsoft.ManagedIdentity/userAssignedIdentities'
        }
        $expected["$provider/Microsoft.AzureActiveDirectory/ciamDirectories/ciamdenzdeveu"] = 'Microsoft.AzureActiveDirectory/ciamDirectories'
    }
    foreach ($resource in Read-InventoryItem $Transport "$group/resources" '2021-04-01') {
        $id = $resource.id.GetString()
        $type = $resource.type.GetString()
        if ($type -match $forbiddenArmType) { throw 'Forbidden monitoring resource.' }
        if (!$expected.ContainsKey($id) -or $expected[$id] -ne $type) { throw 'Unexpected resource inventory.' }
        $expected.Remove($id)
    }
    if ($expected.Count) { throw 'Missing resources in inventory.' }
    foreach ($target in $diagnostics) {
        $settings = @(Read-InventoryItem $Transport "$target/providers/Microsoft.Insights/diagnosticSettings" '2021-05-01-preview')
        if ($settings.Count) { throw 'Unexpected diagnostic settings.' }
    }
}
