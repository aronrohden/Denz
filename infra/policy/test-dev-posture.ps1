#Requires -Version 7.4
. "$PSScriptRoot/smoke-dev-posture.ps1"

$env:AZURE_SUBSCRIPTION_ID = '6a803e98-cebf-4e80-abac-1dc32db85b80'
$env:DEV_RESOURCE_GROUP = 'rg-denz-dev-swc'
$env:DEV_FUNCTION_APP = 'func-denz-dev-swc'
$env:DEV_STORAGE_ACCOUNT = 'stdenzdevswc'
$subscriptionPath = "/subscriptions/$env:AZURE_SUBSCRIPTION_ID/resourceGroups"
$arm = 'https://management.azure.com'
$base = "$subscriptionPath/rg-denz-dev-swc/providers"
$accountId = "$base/Microsoft.Storage/storageAccounts/stdenzdevswc"
$containerId = "$accountId/blobServices/default/containers/deploymentpackage"
$siteId = "$base/Microsoft.Web/sites/func-denz-dev-swc"
$identityId = "$base/Microsoft.ManagedIdentity/userAssignedIdentities/id-denz-dev-swc"
$blob = 'https://stdenzdevswc.blob.core.windows.net/'
$storageStage = 'storage policy, private container or transport'
$inventoryStage = 'resource and diagnostic settings inventory'

function Test-DevPosture {
    param([string] $Case, [string] $Failure, [scriptblock] $Mutate, [switch] $Shared)

    $properties = @{
        allowSharedKeyAccess = $false; defaultToOAuthAuthentication = $true; allowBlobPublicAccess = $false
        supportsHttpsTrafficOnly = $true; minimumTlsVersion = 'TLS1_2'
        primaryEndpoints = @{ blob = $blob; table = 'https://stdenzdevswc.table.core.windows.net/' }
    }
    $storage = @{
        type = 'blobContainer'; value = "${blob}deploymentpackage"
        authentication = @{ type = 'UserAssignedIdentity'; userAssignedIdentityResourceId = $identityId }
    }
    $container = @{ id = $containerId; properties = @{ publicAccess = 'None' } }
    $account = @{ id = $accountId; properties = $properties }
    $site = @{ id = $siteId; properties = @{ functionAppConfig = @{ deployment = @{ storage = $storage } } } }
    $group = if ($Shared) { 'shared' } else { 'dev' }
    $root = "$subscriptionPath/rg-denz-$group-swc"
    $accountPath = "$root/providers/Microsoft.Storage/storageAccounts/stdenz${group}swc"
    $targets = @($accountPath)
    foreach ($service in 'blob', 'file', 'queue', 'table') { $targets += "$accountPath/${service}Services/default" }
    $resources = @(@{ id = $accountPath; type = 'Microsoft.Storage/storageAccounts' })
    if ($Shared) {
        foreach ($purpose in 'plan', 'deploy') {
            $resources += @{ id = "$root/providers/Microsoft.ManagedIdentity/userAssignedIdentities/id-denz-$purpose-dev-swc"
                type = 'Microsoft.ManagedIdentity/userAssignedIdentities' }
        }
        $resources += @{ id = "$root/providers/Microsoft.AzureActiveDirectory/ciamDirectories/ciamdenzdeveu"
            type = 'Microsoft.AzureActiveDirectory/ciamDirectories' }
    }
    else {
        $plan = "$base/Microsoft.Web/serverfarms/asp-denz-dev-swc"
        $targets += $siteId, $plan
        $resources += @{ id = $siteId; type = 'Microsoft.Web/sites' }, @{ id = $plan; type = 'Microsoft.Web/serverfarms' },
            @{ id = $identityId; type = 'Microsoft.ManagedIdentity/userAssignedIdentities' }
    }
    $inventory = "$arm$root/resources?api-version=2021-04-01"
    $next = "$inventory&%24skiptoken=page2"
    $first = @{ value = @($resources[0]); nextLink = $next }
    $last = @{ value = @($resources[1..($resources.Count - 1)]) }
    $responses = @{
        "$arm$accountId`?api-version=2025-06-01" = $account
        "$arm$siteId`?api-version=2025-03-01" = $site
        "$arm$containerId`?api-version=2025-06-01" = $container
        $inventory = $first
        $next = $last
    }
    $diagnostics = foreach ($target in $targets) {
        $path = "$arm$target/providers/Microsoft.Insights/diagnosticSettings?api-version=2021-05-01-preview"
        $responses[$path] = @{ value = @() }
        $path
    }
    $requests = [Collections.Generic.List[string]]::new()
    $unexpected = [Collections.Generic.List[string]]::new()
    $fixture = @{ transport = 0; denied = ''; redirect = ''; interrupted = $false }
    & $Mutate
    function Get-ManagementToken { 'fixture-private' }
    function Send-PublishRequest {
        param($Transport, $Url)
        if ($Transport.Token -cne 'fixture-private' -or !$responses.ContainsKey($Url) -or $args.Count) {
            $unexpected.Add($Url)
            throw 'Unexpected management operation.'
        }
        $requests.Add($Url)
        if ($fixture.denied -eq $Url) { return @{ Status = 403; Body = 'fixture-private'; Locations = @() } }
        if ($fixture.redirect -eq $Url) { return @{ Status = 307; Body = ''; Locations = @('https://other.invalid/') } }
        return @{ Status = 200; Body = (ConvertTo-Json $responses[$Url] -Depth 20 -Compress); Locations = @() }
    }
    function Assert-TransportPosture {
        param($Url, [switch] $Storage)
        if (!$Storage -or $Url -cne "${blob}deploymentpackage?restype=container") { $unexpected.Add($Url) }
        $fixture.transport++
        if ($fixture.interrupted) { throw 'fixture-private' }
    }

    $errorMessage = ''
    $result = ''
    try {
        if ($Shared) { Assert-MonitoringInventory @{ Token = 'fixture-private' } shared }
        else { $result = Invoke-DevPosture }
    }
    catch { $errorMessage = $_.Exception.Message }
    if ($unexpected.Count -or ($Failure -and !$errorMessage) -or (!$Failure -and $errorMessage) -or
        ($Failure -and !$Shared -and $errorMessage -cne "Dev posture verification failed during $Failure.") -or
        "$result$errorMessage" -match 'fixture-private') {
        throw "${Case}: incorrect posture verdict, operation or diagnostics."
    }
    if (!$Failure) {
        foreach ($url in @($inventory, $next) + $diagnostics) {
            if ($url -notin $requests) { throw "${Case}: missing inventory check." }
        }
        if (!$Shared -and ($fixture.transport -ne 1 -or $result -notmatch 'no signed request was made')) {
            throw 'Missing transport check or misrepresented policy evidence.'
        }
    }
    Write-Output "Passed: $group $Case"
}

function Test-SignedDenial {
    param([string] $Authorization, [string] $Case, [scriptblock] $Mutate, [string] $Expected)

    $policy = Read-PublishObject (Read-PublishJson '{"allowSharedKeyAccess":false,"allowBlobPublicAccess":false,"defaultToOAuthAuthentication":true,"supportsHttpsTrafficOnly":true,"minimumTlsVersion":"TLS1_2"}')
    $reply = @{ Authorization = $Authorization; Status = 403; ErrorCode = 'KeyBasedAuthenticationNotPermitted'; Bytes = 0 }
    & $Mutate
    $message = ''
    try { Assert-StoragePolicy $policy -SignedResponse $reply }
    catch { $message = $_.Exception.Message }
    if ($message -cne $Expected) { throw "Incorrect synthetic $Authorization verdict: $Case." }
    Write-Output "Passed: synthetic $Authorization $Case"
}

Test-DevPosture 'verified policy, transport, inventory' '' {}
$refusal = 'Signed storage refusal not verified.'
foreach ($authorization in 'SharedKey', 'account SAS', 'service SAS') {
    Test-SignedDenial $authorization 'denied' {} ''
    Test-SignedDenial $authorization 'unrelated denial' { $reply.ErrorCode = 'AuthenticationFailed' } $refusal
    Test-SignedDenial $authorization 'accepted' { $reply.Status = 200; $reply.ErrorCode = '' } $refusal
    Test-SignedDenial $authorization 'data returned' { $reply.Bytes = 1 } $refusal
    Test-SignedDenial $authorization 'redirect' { $reply.Location = 'https://other.invalid/' } $refusal
    Test-SignedDenial $authorization 'missing policy' { $policy.Remove('allowSharedKeyAccess') } 'Storage policy not verified.'
    Test-SignedDenial $authorization 'enabled policy' { $policy.allowSharedKeyAccess = Read-PublishJson 'true' } 'Storage policy not verified.'
}
foreach ($field in 'allowSharedKeyAccess', 'allowBlobPublicAccess', 'defaultToOAuthAuthentication', 'supportsHttpsTrafficOnly') {
    Test-DevPosture "$field inverted" $storageStage { $properties[$field] = !$properties[$field] }
    Test-DevPosture "$field missing" $storageStage { $properties.Remove($field) }
    Test-DevPosture "$field untyped" $storageStage { $properties[$field] = [string] $properties[$field] }
    Test-DevPosture "$field unknown" $storageStage { $properties[$field] = $null }
}
Test-DevPosture 'insufficient TLS' $storageStage { $properties.minimumTlsVersion = 'TLS1_1' }
Test-DevPosture 'wrong account' $storageStage { $account.id += '2' }
Test-DevPosture 'wrong blob endpoint' $storageStage { $properties.primaryEndpoints.blob = 'https://other.invalid/' }
Test-DevPosture 'untrusted package URL' $storageStage { $storage.value += '?fixture-private' }
Test-DevPosture 'wrong package identity' $storageStage { $storage.authentication.userAssignedIdentityResourceId += '2' }
Test-DevPosture 'public container' $storageStage { $container.properties.publicAccess = 'Blob' }
Test-DevPosture 'unverified access' $storageStage { $container.properties.Remove('publicAccess') }
Test-DevPosture 'wrong container' $storageStage { $container.id += '2' }
Test-DevPosture 'transport failed' $storageStage { $fixture.interrupted = $true }
Test-DevPosture 'unreadable account' $storageStage { $fixture.denied = "$arm$accountId`?api-version=2025-06-01" }
Test-DevPosture 'site diagnostic sink' $inventoryStage { $responses[$diagnostics[-2]].value = @(@{ name = 'fixture-private' }) }
foreach ($shared in $false, $true) {
    Test-DevPosture 'complete paginated inventory' '' {} -Shared:$shared
    foreach ($type in 'Microsoft.Insights/components', 'Microsoft.OperationalInsights/workspaces') {
        Test-DevPosture "forbidden $type" $inventoryStage { $last.value += @{ id = "$root/providers/$type/other"; type = $type } } -Shared:$shared
    }
    Test-DevPosture 'missing resource' $inventoryStage { $first.value = @() } -Shared:$shared
    Test-DevPosture 'duplicate resource' $inventoryStage { $last.value += $first.value } -Shared:$shared
    Test-DevPosture 'unavailable page' $inventoryStage { $fixture.denied = $next } -Shared:$shared
    Test-DevPosture 'untrusted continuation' $inventoryStage { $first.nextLink = 'https://other.invalid/' } -Shared:$shared
    Test-DevPosture 'cyclic continuation' $inventoryStage { $last.nextLink = $next } -Shared:$shared
    Test-DevPosture 'partial result' $inventoryStage { $last.errors = @('fixture-private') } -Shared:$shared
    Test-DevPosture 'unknown continuation' $inventoryStage { $last.'@odata.nextLink' = 'https://other.invalid/' } -Shared:$shared
    Test-DevPosture 'diagnostic sink' $inventoryStage { $responses[$diagnostics[1]].value = @(@{ workspaceId = 'fixture-private' }) } -Shared:$shared
    Test-DevPosture 'malformed settings' $inventoryStage { $responses[$diagnostics[2]].Remove('value') } -Shared:$shared
    Test-DevPosture 'settings denied' $inventoryStage { $fixture.denied = $diagnostics[3] } -Shared:$shared
    Test-DevPosture 'settings redirect' $inventoryStage { $fixture.redirect = $diagnostics[4] } -Shared:$shared
}
