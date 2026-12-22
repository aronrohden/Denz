#Requires -Version 7.4
$ownerStateVersionPattern = '^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{7}Z\z'
$ownerStateETagPattern = '^"[a-zA-Z0-9]{1,64}"\z'

function Assert-CurrentStateProperties {
    param($Reply, [switch]$AllowEmpty)
    if ($Reply.Status -ne 200 -or $Reply.Length -isnot [long] -or $Reply.Length -lt 0 -or (!$AllowEmpty -and !$Reply.Length) -or $Reply.Length -gt 16MB -or
        $Reply.ETag -isnot [string] -or $Reply.ETag -cnotmatch $ownerStateETagPattern -or
        $Reply.'x-ms-version-id' -isnot [string] -or $Reply.'x-ms-version-id' -cnotmatch $ownerStateVersionPattern -or
        $Reply.'x-ms-lease-status' -cne 'unlocked' -or $Reply.'x-ms-lease-state' -cne 'available') {
        throw 'Current state or exclusive access unverified.'
    }
    $null = [DateTimeOffset]::ParseExact($Reply.'x-ms-version-id',"yyyy-MM-dd'T'HH:mm:ss.fffffff'Z'",
        [Globalization.CultureInfo]::InvariantCulture,[Globalization.DateTimeStyles]::AssumeUniversal)
}

function Read-CurrentStateSnapshot {
    param($Transport, [ValidateSet('bootstrap','dev')][string]$Target)
    $container = "$stateOrigin/tfstate-$Target"
    $name = "$Target.tfstate"
    $url = "$container/$name"
    $reply = Send-OwnerRequest $Transport $url -StateBytes
    Assert-CurrentStateProperties $reply
    if ($reply.Bytes -isnot [byte[]] -or $reply.Bytes.Length -ne $reply.Length) { throw 'Incomplete snapshot bytes.' }
    $state = Read-OwnerState ([Text.UTF8Encoding]::new($false,$true).GetString($reply.Bytes))
    $current = @(Read-BlobListing $Transport $container $name -Versions -StrictHistory |
        Where-Object { $_.Name -ceq $name -and $_.Current -ceq 'true' })
    if ($current.Count -ne 1 -or $current[0].Version -cne $reply.'x-ms-version-id') { throw 'Current state history unverified.' }
    return @{ Target = $url; Version = $reply.'x-ms-version-id'; ETag = $reply.ETag; Bytes = $reply.Bytes
        Digest = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($reply.Bytes)); State = $state }
}

function Assert-CurrentStateSnapshot {
    param($Transport, $Snapshot)
    $current = Send-OwnerRequest $Transport $Snapshot.Target HEAD
    Assert-CurrentStateProperties $current
    if ($current.'x-ms-version-id' -cne $Snapshot.Version -or $current.ETag -cne $Snapshot.ETag -or
        $current.Length -ne $Snapshot.Bytes.Length) { throw 'Current state snapshot changed.' }
}

function Read-StateFirstUseHistory {
    param($Transport, [ValidateSet('bootstrap','dev')][string]$Key)
    Read-BlobListing $Transport "$stateOrigin/tfstate-$Key" "$Key.tfstate" -MigrationHistory -StrictHistory
}

function Assert-StateFirstUseTargetAbsent {
    param($Transport, [ValidateSet('bootstrap','dev')][string]$Key)
    $Target = "$stateOrigin/tfstate-$Key/$Key.tfstate"
    $before = Send-OwnerRequest $Transport $Target HEAD
    $history = @(Read-StateFirstUseHistory $Transport $Key)
    $after = Send-OwnerRequest $Transport $Target HEAD
    foreach ($reply in $before,$after) {
        if ($reply.Status -ne 404 -or $reply.'x-ms-error-code' -cne 'BlobNotFound' -or
            $reply.ETag -or $reply.'x-ms-version-id' -or $history.Count) { throw 'State target first use is not verified.' }
    }
}

function Read-OwnerStateBlob {
    param($Reply, [switch]$Historical)
    $reply = $Reply
    if ($reply.Status -ne 200 -or $reply.Body -isnot [string] -or !$reply.Body.Length -or $reply.Body.Length -gt 16MB -or
        $reply.ETag -isnot [string] -or $reply.ETag -cnotmatch $ownerStateETagPattern -or
        $reply.'x-ms-version-id' -isnot [string] -or $reply.'x-ms-version-id' -cnotmatch $ownerStateVersionPattern -or
        (!$Historical -and ($reply.'x-ms-lease-status' -cne 'unlocked' -or $reply.'x-ms-lease-state' -cne 'available'))) {
        throw 'Established state or exclusive access unverified.'
    }
    $null = [DateTimeOffset]::ParseExact($reply.'x-ms-version-id',"yyyy-MM-dd'T'HH:mm:ss.fffffff'Z'",
        [Globalization.CultureInfo]::InvariantCulture,[Globalization.DateTimeStyles]::AssumeUniversal)
    return @{ Version = $reply.'x-ms-version-id'; ETag = $reply.ETag; Digest = Get-OwnerOperationFingerprint $reply.Body
        State = Read-OwnerState $reply.Body }
}

function Get-OwnerRemoteOperationEvidence {
    param($Transport, [string]$Url, [switch]$RequireBootstrapInventory)
    $uri = [uri]$Url
    $container = "$stateOrigin/$($uri.Segments[1].TrimEnd('/'))"
    $name = $uri.Segments[2]
    $historical = [bool]$uri.Query
    $reply = Send-OwnerRequest $Transport $Url
    $missing = $reply.Status -eq 404 -and $reply.'x-ms-error-code' -ceq 'BlobNotFound' -and !$reply.ETag -and !$reply.'x-ms-version-id'
    if (!$missing) { $blob = Read-OwnerStateBlob $reply -Historical:$historical }
    if ($blob -and $RequireBootstrapInventory) { Assert-BootstrapStateInventory $blob.State $Transport.Owner }
    $entries = @(Read-BlobListing $Transport $container $name -Versions -StrictHistory | Where-Object Name -CEQ $name)
    $final = Send-OwnerRequest $Transport $Url
    if ($missing) {
        if ($historical -or $entries.Count -or $final.Status -ne 404 -or $final.'x-ms-error-code' -cne 'BlobNotFound' -or
            $final.ETag -or $final.'x-ms-version-id') {
            throw 'Remote state absence is not verified.'
        }
        return 'absent'
    }
    $version = @($entries | Where-Object Version -CEQ $blob.Version)
    $current = @($entries | Where-Object Current -CEQ 'true')
    if ($version.Count -ne 1 -or $version[0].Deleted -ceq 'true' -or $current.Count -ne 1 -or
        (!$historical -and $current[0].Version -cne $blob.Version) -or
        ($historical -and [uri]::UnescapeDataString($uri.Query.Substring(11)) -cne $blob.Version) -or
        !(Test-OwnerJsonEqual $blob (Read-OwnerStateBlob $final -Historical:$historical))) {
        throw 'Remote state evidence changed or is incomplete.'
    }
    $history = @($entries | Sort-Object -Property Version,Current,Deleted | ForEach-Object { "$($_.Version) $($_.Current) $($_.Deleted)" })
    return Get-OwnerOperationFingerprint (ConvertTo-Json @($blob.ETag,$blob.Version,$blob.Digest,$history) -Depth 5 -Compress)
}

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

function Assert-StateStorageAccount {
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
}

function Assert-StateStorage {
    param($Transport)
    Assert-StateStorageAccount $Transport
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
