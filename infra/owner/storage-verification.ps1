#Requires -Version 7.4

function Assert-AnonymousBlobDenial {
    param($Reply, [switch]$HasErrorBody)
    $code = $Reply.'x-ms-error-code'
    if (!(($Reply.Status -eq 401 -and $code -ceq 'NoAuthenticationInformation') -or
          ($Reply.Status -eq 409 -and $code -ceq 'PublicAccessNotPermitted')) -or $Reply.ETag) {
        throw 'Specific anonymous denial not verified.'
    }
    if ($HasErrorBody) { Assert-BlobErrorBody $Reply }
    elseif ($Reply.Body) { throw 'Unexpected anonymous content.' }
}

function Assert-StateStorage {
    param($Transport)
    $account = Read-PublishResponse $Transport "$arm$stateId`?api-version=2025-06-01"
    $policy = Read-PublishObject $account.properties
    Assert-StoragePolicy $policy
    if ($account.id.GetString() -ne $stateId -or (Read-PublishObject $policy.primaryEndpoints).blob.GetString() -cne "$stateOrigin/") {
        throw 'State account not verified.'
    }
    $service = (Read-OwnerResource $Transport "$stateId/blobServices/default").properties
    if ($service.isVersioningEnabled -isnot [bool] -or !$service.isVersioningEnabled) { throw 'Versioning not verified.' }
    foreach ($retention in $service.deleteRetentionPolicy,$service.containerDeleteRetentionPolicy) {
        if ($retention.enabled -isnot [bool] -or !$retention.enabled -or $retention.days -ne 30) { throw 'Retention not verified.' }
    }
    foreach ($target in 'bootstrap','dev') {
        $container = "tfstate-$target"
        if ((Read-OwnerResource $Transport "$stateId/blobServices/default/containers/$container").properties.publicAccess -cne 'None') {
            throw 'State container privacy not verified.'
        }
        $url = "$stateOrigin/$container/$target.tfstate"
        $state = Send-OwnerRequest $Transport $url
        if ($state.Status -ne 200 -or !$state.'x-ms-version-id') { throw 'State not found.' }
        $null = Read-OwnerState $state.Body
        Assert-AnonymousBlobDenial (Send-OwnerRequest $Transport $url -Anonymous -Headers @{ Range = 'bytes=0-0' }) -HasErrorBody
        Assert-AnonymousBlobDenial (Send-OwnerRequest $Transport "$stateOrigin/$container`?restype=container&comp=list&maxresults=1" -Anonymous) -HasErrorBody
        Assert-TransportPosture "$stateOrigin/$container`?restype=container" -Storage
    }
    Assert-MonitoringInventory $Transport shared
}

function Read-BlobProperty {
    param($Transport, [string]$Url)
    $reply = Send-OwnerRequest $Transport $Url HEAD
    if ($reply.Status -ne 200 -or $reply.ETag -cnotmatch '^"[a-zA-Z0-9]+"$' -or $reply.Length -le 0 -or !$reply.Modified) {
        throw 'Authenticated blob properties unavailable.'
    }
    return $reply
}

function Assert-BlobUnchanged {
    param($Before, $After)
    if ($Before.ETag -cne $After.ETag -or $Before.Modified -ne $After.Modified -or $Before.Length -ne $After.Length) {
        throw 'Blob changed during verification.'
    }
}

function Assert-StateRecovery {
    param($Transport, [string]$DisposableBlob)
    if ($DisposableBlob -cnotmatch '^owner-proof-[0-9a-f]{32}\.tfstate$') { throw 'Disposable blob required.' }
    $container = "$stateOrigin/tfstate-dev"
    $url = "$container/$DisposableBlob"
    $before = Read-BlobProperty $Transport $url
    $versions = @(Read-BlobListing $Transport $container $DisposableBlob -Versions | Where-Object Name -CEQ $DisposableBlob)
    $current = @($versions | Where-Object Current -CEQ 'true')
    if ($current.Count -ne 1 -or $current[0].Version -cne $before.'x-ms-version-id') { throw 'Current version unverified.' }
    $earlier = @($versions | Where-Object { $_.Current -cne 'true' -and $_.Version -cmatch '^\d{4}-\d{2}-\d{2}T[0-9:.]+Z$' })
    if (!$earlier.Count) { throw 'No earlier version.' }
    $snapshot = Send-OwnerRequest $Transport "$url`?versionid=$([uri]::EscapeDataString($earlier[0].Version))"
    $live = Send-OwnerRequest $Transport $url
    if ($snapshot.Status -ne 200 -or $snapshot.'x-ms-version-id' -cne $earlier[0].Version -or $live.ETag -cne $before.ETag) {
        throw 'Earlier version not readable.'
    }
    $old = Read-OwnerState $snapshot.Body
    $new = Read-OwnerState $live.Body
    if ($old.lineage -cne $new.lineage -or $old.serial -ge $new.serial -or $old.resources.Count -or $new.resources.Count) {
        throw 'Recoverable disposable state not verified.'
    }
}

function Assert-StateLock {
    param($Transport, [string]$DisposableBlob)
    if ($DisposableBlob -cnotmatch '^owner-proof-[0-9a-f]{32}\.tfstate$') { throw 'Disposable blob required.' }
    $url = "$stateOrigin/tfstate-dev/$DisposableBlob"
    $before = Read-BlobProperty $Transport $url
    $first = Send-OwnerRequest $Transport "$url`?comp=lease" PUT -Headers @{
        'x-ms-lease-action' = 'acquire'; 'x-ms-lease-duration' = '15'; 'If-Match' = $before.ETag
    } -Body ''
    if ($first.Status -ne 201) { throw 'First lock not acquired.' }
    Assert-Identifier $first.'x-ms-lease-id'
    try {
        $second = Send-OwnerRequest $Transport "$url`?comp=lease" PUT -Headers @{
            'x-ms-lease-action' = 'acquire'; 'x-ms-lease-duration' = '15'; 'If-Match' = $before.ETag
        } -Body ''
        if ($second.Status -ne 409 -or $second.'x-ms-error-code' -cne 'LeaseAlreadyPresent') { throw 'Lock contention not verified.' }
        Assert-BlobUnchanged $before (Read-BlobProperty $Transport $url)
    }
    finally {
        $release = Send-OwnerRequest $Transport "$url`?comp=lease" PUT -Headers @{
            'x-ms-lease-action' = 'release'; 'x-ms-lease-id' = $first.'x-ms-lease-id'
        } -Body ''
        if ($release.Status -ne 200) { throw 'Lock release not verified.' }
    }
}

function Assert-EntraStateDenial {
    param($Transport)
    $reply = Send-OwnerRequest $Transport "$stateOrigin/tfstate-dev/dev.tfstate" -Headers @{ Range = 'bytes=0-0' }
    if ($reply.Status -ne 403 -or $reply.'x-ms-error-code' -cne 'AuthorizationPermissionMismatch' -or $reply.ETag) {
        throw 'State role denial not verified.'
    }
    Assert-BlobErrorBody $reply
}

function Assert-BlobErrorBody {
    param($Reply)
    $pattern = '\A(?:<\?xml[^<>]{1,100}\?>)?\s*<Error>\s*<Code>' + $Reply.'x-ms-error-code' + '</Code>\s*<Message>[^<>]{1,1500}</Message>\s*</Error>\s*\z'
    if ($Reply.Body -cnotmatch $pattern) { throw 'Response is not a storage error.' }
}
