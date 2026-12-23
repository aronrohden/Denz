#Requires -Version 7.4

function Get-PackageRevision {
    param([byte[]]$Bytes)
    $stream = [IO.MemoryStream]::new($Bytes, $false)
    try {
        $zip = [IO.Compression.ZipArchive]::new($stream)
        try {
            $entries = @($zip.Entries | Where-Object FullName -CEQ 'Denz.Api.dll')
            if ($entries.Count -ne 1 -or $entries[0].Length -gt 4MB) { throw 'Unverified package assembly.' }
            $assemblyStream = $entries[0].Open()
            $data = [IO.MemoryStream]::new()
            try {
                $assemblyStream.CopyTo($data)
                $data.Position = 0
                $reader = [Reflection.PortableExecutable.PEReader]::new($data)
                try {
                    $metadata = [Reflection.Metadata.PEReaderExtensions]::GetMetadataReader($reader)
                    $versions = @(foreach ($handle in $metadata.GetAssemblyDefinition().GetCustomAttributes()) {
                        $attribute = $metadata.GetCustomAttribute($handle)
                        if ($attribute.Constructor.Kind -ne 'MemberReference') { continue }
                        $token = [Reflection.Metadata.Ecma335.MetadataTokens]::GetToken($attribute.Constructor)
                        $constructor = $metadata.GetMemberReference([Reflection.Metadata.Ecma335.MetadataTokens]::MemberReferenceHandle($token -band 0xffffff))
                        if ($constructor.Parent.Kind -ne 'TypeReference') { continue }
                        $token = [Reflection.Metadata.Ecma335.MetadataTokens]::GetToken($constructor.Parent)
                        $type = $metadata.GetTypeReference([Reflection.Metadata.Ecma335.MetadataTokens]::TypeReferenceHandle($token -band 0xffffff))
                        if ($metadata.GetString($type.Namespace) -cne 'System.Reflection' -or
                            $metadata.GetString($type.Name) -cne 'AssemblyInformationalVersionAttribute') { continue }
                        $value = $metadata.GetBlobReader($attribute.Value)
                        if ($value.ReadUInt16() -ne 1) { throw 'Unverified assembly metadata.' }
                        $value.ReadSerializedString()
                    })
                    if ($versions.Count -ne 1) { throw 'Package revision unverified.' }
                    return $versions[0]
                }
                finally { $reader.Dispose() }
            }
            finally { $assemblyStream.Dispose(); $data.Dispose() }
        }
        finally { $zip.Dispose() }
    }
    finally { $stream.Dispose() }
}

function Get-DevOrigin {
    param($Site)
    $hostName = $site.properties.defaultHostName
    if ($hostName -isnot [string] -or $hostName -cnotmatch '\Afunc-denz-dev-swc(?:-[a-z0-9]+)?\.(?:[a-z0-9-]+\.)?azurewebsites\.net\z') {
        throw 'Unverified health origin.'
    }
    return "https://$hostName"
}

function Read-RunningRevision {
    param($Transport, [string]$Revision, [switch]$AllowStale)
    $site = Read-OwnerResource $Transport $siteId '2025-03-01'
    $origin = Get-DevOrigin $site
    $response = Send-OwnerRequest $Transport "$origin/api/health" -Anonymous
    if ($response.Status -notin 200,503) { throw 'Applied revision health unavailable.' }
    $health = Read-OwnerJson $response.Body
    Assert-SameInventory @('status','storage','version') @($health.psbase.Keys) -Ordinal
    $healthy = $response.Status -eq 200
    $expectedStatus,$expectedStorage = if ($healthy) { 'ok','ok' } else { 'degraded','unavailable' }
    if ($health.status -isnot [string] -or $health.storage -isnot [string] -or $health.version -isnot [string] -or
        $health.version -cnotmatch '\A(?:[a-f0-9]{40}|[a-f0-9]{64})\z' -or
        ![string]::Equals($health.status,$expectedStatus,[StringComparison]::Ordinal) -or
        ![string]::Equals($health.storage,$expectedStorage,[StringComparison]::Ordinal)) { throw 'Applied revision health unverified.' }
    $current = [string]::Equals($health.version,$Revision,[StringComparison]::Ordinal)
    if (!$current -and !$AllowStale) { throw 'Applied revision not running.' }
    return @{ Site = $site; Healthy = $healthy; Current = $current }
}

function Assert-PackagePrivacy {
    param($Transport, [string]$Revision, $Job)
    $running = Read-RunningRevision $Transport $Revision
    if (!$running.Healthy) { throw 'Package health evidence unavailable.' }
    $site = $running.Site
    $storage = $site.properties.functionAppConfig.deployment.storage
    $policy = Read-OwnerResource $Transport "$storageId/blobServices/default/containers/deploymentpackage"
    if ($storage.type -cne 'blobContainer' -or $storage.value -cne $packageContainer -or
        $storage.authentication.type -cne 'UserAssignedIdentity' -or $storage.authentication.userAssignedIdentityResourceId -ne $identityId -or
        $policy.properties.publicAccess -cne 'None') { throw 'Private package container unverified.' }
    $names = @(Read-BlobListing $Transport $packageContainer '' | Where-Object Name -Match '\.zip\z' | ForEach-Object Name)
    # Flex keeps one zip per deployment attempt, so select the one written inside the verified job window.
    $deployed = @(foreach ($name in $names) {
        if ($name -cnotmatch '\A[A-Za-z0-9][A-Za-z0-9._-]{0,99}\.zip\z') { throw 'Unexpected release package name.' }
        $properties = Read-BlobProperty $Transport "$packageContainer/$name"
        if ($properties.Modified -ge [DateTimeOffset]$Job.started_at -and $properties.Modified -le [DateTimeOffset]$Job.completed_at) {
            @{ Name = $name; Properties = $properties }
        }
    })
    if ($deployed.Count -ne 1) { throw 'Missing or ambiguous release package.' }
    $url = "$packageContainer/$($deployed[0].Name)"
    $first = $deployed[0].Properties
    if ($first.Length -gt 128MB) { throw 'Release package outside verified deployment window or size.' }

    # HttpClient buffer configuration cannot be changed after the first request.
    $blobTransport = $Transport.Clone()
    $blobTransport.Client = Get-PublishClient
    $blobTransport.Client.MaxResponseContentBufferSize = 128MB
    try { $package = Send-OwnerRequest $blobTransport $url -Package -Headers @{ 'If-Match' = $first.ETag } }
    finally { $blobTransport.Client.Dispose() }
    if ($package.Status -ne 200 -or $package.ETag -cne $first.ETag -or $package.Bytes.Length -ne $first.Length -or
        (Get-PackageRevision $package.Bytes) -cne $Revision) { throw 'Release package revision not verified.' }
    Assert-AnonymousBlobDenial (Send-OwnerRequest $Transport $url -Anonymous -Headers @{ Range = 'bytes=0-0' }) -HasErrorBody
    Assert-BlobUnchanged $first (Read-BlobProperty $Transport $url)
    if (!(Read-RunningRevision $Transport $Revision).Healthy) { throw 'Package health evidence unavailable.' }
}
