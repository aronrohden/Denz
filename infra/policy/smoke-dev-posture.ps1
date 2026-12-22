#Requires -Version 7.4
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
. "$PSScriptRoot/../../backend/scripts/publish-dev.ps1"
. "$PSScriptRoot/monitoring-inventory.ps1"
. "$PSScriptRoot/tls-posture.ps1"

function Assert-StoragePolicy {
    param($Properties, [hashtable] $SignedResponse)

    if ($Properties.allowSharedKeyAccess.ValueKind -ne 'False' -or $Properties.allowBlobPublicAccess.ValueKind -ne 'False' -or
        $Properties.defaultToOAuthAuthentication.ValueKind -ne 'True' -or $Properties.supportsHttpsTrafficOnly.ValueKind -ne 'True' -or
        $Properties.minimumTlsVersion.GetString() -cne 'TLS1_2') {
        throw 'Storage policy not verified.'
    }
    # Offline response validation only. Never request signing material or infer
    # the account's policy from an HTTP error. CI supplies ARM evidence alone.
    if ($null -ne $SignedResponse -and (
        $SignedResponse.Authorization -cnotin 'SharedKey', 'account SAS', 'service SAS' -or
        $SignedResponse.Status -isnot [int] -or $SignedResponse.Status -ne 403 -or
        ![StringComparer]::Ordinal.Equals($SignedResponse.ErrorCode, 'KeyBasedAuthenticationNotPermitted') -or
        $SignedResponse.Bytes -isnot [int] -or $SignedResponse.Bytes -ne 0 -or $SignedResponse.Location)) {
        throw 'Signed storage refusal not verified.'
    }
}

function Assert-DevStorage {
    param($Transport)
    $provider = '/subscriptions/6a803e98-cebf-4e80-abac-1dc32db85b80/resourceGroups/rg-denz-dev-swc/providers'
    $accountId = "$provider/Microsoft.Storage/storageAccounts/stdenzdevswc"
    $containerId = "$accountId/blobServices/default/containers/deploymentpackage"
    $siteId = "$provider/Microsoft.Web/sites/func-denz-dev-swc"
    $arm = 'https://management.azure.com'
    $account = Read-PublishResponse $Transport "$arm$accountId`?api-version=2025-06-01"
    $properties = Read-PublishObject $account.properties
    Assert-StoragePolicy $properties
    $endpoints = Read-PublishObject $properties.primaryEndpoints
    $blob = 'https://stdenzdevswc.blob.core.windows.net/'
    if ($account.id.GetString() -ne $accountId -or $endpoints.blob.GetString() -cne $blob -or
        $endpoints.table.GetString() -cne 'https://stdenzdevswc.table.core.windows.net/') {
        throw 'Unverified storage endpoints.'
    }

    $site = Read-PublishResponse $Transport "$arm$siteId`?api-version=2025-03-01"
    $config = Read-PublishObject (Read-PublishObject $site.properties).functionAppConfig
    $storage = Read-PublishObject (Read-PublishObject $config.deployment).storage
    $authentication = Read-PublishObject $storage.authentication
    $container = Read-PublishResponse $Transport "$arm$containerId`?api-version=2025-06-01"
    $policy = Read-PublishObject $container.properties
    if ($site.id.GetString() -ne $siteId -or $storage.type.GetString() -ne 'blobContainer' -or
        $storage.value.GetString() -cne "${blob}deploymentpackage" -or
        $authentication.type.GetString() -ne 'UserAssignedIdentity' -or
        $authentication.userAssignedIdentityResourceId.GetString() -ne "$provider/Microsoft.ManagedIdentity/userAssignedIdentities/id-denz-dev-swc" -or
        $container.id.GetString() -ne $containerId -or $policy.publicAccess.GetString() -ne 'None') {
        throw 'Unverified private deployment container.'
    }
    Assert-TransportPosture "${blob}deploymentpackage?restype=container" -Storage
}

function Invoke-DevPosture {
    $stage = 'target validation'
    try {
        $subscription = '6a803e98-cebf-4e80-abac-1dc32db85b80'
        if ($env:AZURE_SUBSCRIPTION_ID -cne $subscription -or $env:DEV_RESOURCE_GROUP -cne 'rg-denz-dev-swc' -or
            $env:DEV_FUNCTION_APP -cne 'func-denz-dev-swc' -or $env:DEV_STORAGE_ACCOUNT -cne 'stdenzdevswc') {
            throw 'Unexpected dev target.'
        }
        $stage = 'Entra authentication'
        $token = Get-ManagementToken $subscription
        if (!$token) { throw 'Unverified identity.' }
        $transport = @{
            Client = Get-PublishClient
            Token = $token
            Deadline = [Threading.CancellationTokenSource]::new([TimeSpan]::FromMinutes(3))
        }
        try {
            $stage = 'storage policy, private container or transport'
            Assert-DevStorage $transport
            $stage = 'resource and diagnostic settings inventory'
            Assert-MonitoringInventory $transport dev
        }
        finally {
            $transport.Deadline.Dispose()
            $transport.Client.Dispose()
        }
    }
    catch { throw "Dev posture verification failed during $stage." }
    Write-Output 'Dev storage policy disables shared keys; no signed request was made. Container policy, transport and dev monitoring inventory verified.'
}

if ($MyInvocation.InvocationName -ne '.') { Invoke-DevPosture }
