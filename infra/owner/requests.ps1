#Requires -Version 7.4
. "$PSScriptRoot/../policy/smoke-dev-posture.ps1"

$subscription = '6a803e98-cebf-4e80-abac-1dc32db85b80'
$tenant = '0b79d738-0b74-4be7-b81d-6f8667f3bce5'
$subscriptionPath = "/subscriptions/$subscription"
$sharedGroup = "$subscriptionPath/resourceGroups/rg-denz-shared-swc"
$devGroup = "$subscriptionPath/resourceGroups/rg-denz-dev-swc"
$script:stateId = "$sharedGroup/providers/Microsoft.Storage/storageAccounts/stdenzsharedswc"
$script:storageId = "$devGroup/providers/Microsoft.Storage/storageAccounts/stdenzdevswc"
$script:siteId = "$devGroup/providers/Microsoft.Web/sites/func-denz-dev-swc"
$script:identityId = "$devGroup/providers/Microsoft.ManagedIdentity/userAssignedIdentities/id-denz-dev-swc"
$stateOrigin = 'https://stdenzsharedswc.blob.core.windows.net'
$packageContainer = 'https://stdenzdevswc.blob.core.windows.net/deploymentpackage'
$arm = 'https://management.azure.com'
$graph = 'https://graph.microsoft.com'
$script:infra = (Resolve-Path "$PSScriptRoot/..").Path

function Assert-Identifier {
    param($Value)
    if ($Value -isnot [string] -or $Value -notmatch '^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\z' -or
        [guid]$Value -eq [guid]::Empty) { throw 'Invalid identifier.' }
}

function Read-OwnerJson {
    param([string]$Body, [switch]$AllowArray)
    $element = Read-PublishJson $Body
    $queue = [Collections.Generic.Stack[Text.Json.JsonElement]]::new()
    $queue.Push($element)
    while ($queue.Count) {
        $item = $queue.Pop()
        if ($item.ValueKind -eq 'Object') {
            foreach ($value in (Read-PublishObject $item).psbase.Values) { $queue.Push($value) }
        }
        elseif ($item.ValueKind -eq 'Array') {
            foreach ($value in $item.EnumerateArray()) { $queue.Push($value) }
        }
    }
    if ($element.ValueKind -ne 'Object' -and !($AllowArray -and $element.ValueKind -eq 'Array')) { throw 'Expected object.' }
    return ConvertFrom-Json -InputObject $Body -AsHashtable -NoEnumerate -Depth 100
}

function Assert-OwnerContext {
    param($Account)
    if ($Account -isnot [Collections.IDictionary] -or $Account.user -isnot [Collections.IDictionary] -or
        $Account.id -isnot [string] -or $Account.id -ine $subscription -or
        $Account.tenantId -isnot [string] -or $Account.tenantId -ine $tenant -or
        $Account.state -isnot [string] -or $Account.state -cne 'Enabled' -or
        $Account.user.type -isnot [string] -or $Account.user.type -cne 'user' -or
        $Account.environmentName -isnot [string] -or $Account.environmentName -cne 'AzureCloud') { throw 'Wrong Azure context.' }
}

function Connect-Owner {
    $account = & az account show --only-show-errors -o json 2>$null
    if ($LASTEXITCODE) { throw 'Cannot identify account.' }
    Assert-OwnerContext (Read-OwnerJson ($account -join "`n"))
    $ownerId = & az ad signed-in-user show --query id -o tsv --only-show-errors 2>$null
    if ($LASTEXITCODE) { throw 'Cannot identify user.' }
    Assert-Identifier $ownerId
    $transport = @{
        Token = Get-ManagementToken $subscription
        Owner = $ownerId
        Client = Get-PublishClient
        Deadline = [Threading.CancellationTokenSource]::new([TimeSpan]::FromMinutes(15))
    }
    $transport.Client.MaxResponseContentBufferSize = 16MB
    return $transport
}

function Get-OwnerToken {
    param($Transport, $Resource)
    if (!$Transport.ContainsKey($Resource)) {
        $bearer = & az account get-access-token --subscription $subscription --resource "$Resource/" `
            --query accessToken -o tsv --only-show-errors 2>$null
        if ($LASTEXITCODE -or $bearer -isnot [string] -or $bearer -cnotmatch '\A[A-Za-z0-9._~-]+\z') {
            throw 'Missing delegated token.'
        }
        $Transport[$Resource] = $bearer
    }
    return $Transport[$Resource]
}

function New-StateFirstUseInspectionTransport {
    param($Transport, [ValidateSet('bootstrap','dev')][string]$Key = 'bootstrap')
    $client = Get-PublishClient
    $client.MaxResponseContentBufferSize = 16MB
    return @{ Owner = $Transport.Owner; Client = $client; ReadOnly = $true; InspectionKey = $Key
        Deadline = [Threading.CancellationTokenSource]::new([TimeSpan]::FromSeconds(30))
        'https://storage.azure.com' = $Transport['https://storage.azure.com'] }
}

function Send-OwnerRequest {
    param($Transport, [string]$Url, $Method = 'GET', [switch]$Anonymous, $Headers = @{}, $Body, [switch]$Package, [switch]$StateBytes)
    $recoveryWrite = $Body -is [byte[]]
    if ($recoveryWrite -and ($Transport.ReadOnly -or $Method -cne 'PUT' -or $Anonymous -or $Package -or $StateBytes -or
        $Url -cne "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" -or !$Body.Length -or $Body.Length -gt 16MB -or
        $Headers -isnot [Collections.IDictionary] -or $Headers.psbase.Count -ne 2 -or
        $Headers['x-ms-blob-type'] -isnot [string] -or $Headers['x-ms-blob-type'] -cne 'BlockBlob' -or
        !(($Headers['If-Match'] -is [string] -and $Headers['If-Match'] -cmatch $ownerStateETagPattern) -or
          ($Headers['If-None-Match'] -is [string] -and $Headers['If-None-Match'] -ceq '*')))) {
        throw 'Unverified recovery write request.'
    }
    if ($Transport.ReadOnly) {
        $key = $Transport.InspectionKey
        if ($key -cnotin 'bootstrap','dev') { throw 'Unverified state inspection scope.' }
        $container = "$stateOrigin/tfstate-$key"
        if ($Method -cnotin 'GET','HEAD' -or $Anonymous -or $Headers.psbase.Count -or $null -ne $Body -or
            ($Url -cne "$container/$key.tfstate" -and !$Url.StartsWith("$container`?restype=container&comp=list&prefix=$key.tfstate&",[StringComparison]::Ordinal)) -or
            !$Transport['https://storage.azure.com']) { throw 'Unverified state inspection request.' }
    }
    $request = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::new($Method), $Url)
    $writeClient = $null
    try {
        $request.Headers.Add('Cache-Control', 'no-cache')
        $blob = $Url.StartsWith("$stateOrigin/") -or $Url.StartsWith($packageContainer)
        if ($blob) {
            $request.Headers.Add('x-ms-version', '2023-11-03')
            $request.Headers.Add('x-ms-date', [DateTimeOffset]::UtcNow.ToString('R'))
        }
        if (!$Anonymous) {
            $bearer = if ($Url.StartsWith("$arm/")) { $Transport.Token }
            elseif ($Url.StartsWith("$graph/v1.0/")) { Get-OwnerToken $Transport $graph }
            elseif ($blob -and $request.RequestUri.Host -in 'stdenzsharedswc.blob.core.windows.net','stdenzdevswc.blob.core.windows.net') {
                Get-OwnerToken $Transport 'https://storage.azure.com'
            }
            else { throw 'Unexpected origin.' }
            $request.Headers.Authorization = [Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $bearer)
        }
        foreach ($key in $Headers.psbase.Keys) { $request.Headers.Add($key, $Headers[$key]) }
        if ($recoveryWrite) {
            # The conditional write does not reuse the connection used for inspection.
            $writeClient = Get-PublishClient
            $request.Headers.ConnectionClose = $true
            $request.Content = [Net.Http.ByteArrayContent]::new($Body)
            $request.Content.Headers.ContentType = [Net.Http.Headers.MediaTypeHeaderValue]::new('application/json')
        }
        elseif ($null -ne $Body) { $request.Content = [Net.Http.StringContent]::new($Body, [Text.Encoding]::UTF8, 'application/json') }
        $client = if ($writeClient) { $writeClient } else { $Transport.Client }
        $reply = $client.SendAsync($request, $Transport.Deadline.Token).GetAwaiter().GetResult()
        try {
            if ($reply.Headers.Contains('Location')) { throw 'Unexpected redirect.' }
            $result = @{
                Status = [int]$reply.StatusCode
                Modified = $reply.Content.Headers.LastModified
                Length = $reply.Content.Headers.ContentLength
            }
            if (($Package -or $StateBytes) -and $result.Status -eq 200) {
                $result.Bytes = $reply.Content.ReadAsByteArrayAsync().GetAwaiter().GetResult()
            }
            else { $result.Body = $reply.Content.ReadAsStringAsync().GetAwaiter().GetResult() }
            $headersToRead = @('ETag','x-ms-error-code','x-ms-version-id','x-ms-lease-id','x-ms-lease-status','x-ms-lease-state')
            if ($StateBytes -or $Method -ceq 'HEAD') {
                $headersToRead += @($reply.Headers | Where-Object Key -Like 'x-ms-meta-*' | ForEach-Object Key)
            }
            foreach ($key in $headersToRead) {
                if ($reply.Headers.Contains($key)) {
                    $values = @($reply.Headers.GetValues($key))
                    if ($values.Count -ne 1) { throw 'Ambiguous metadata.' }
                    $result[$key] = $values[0]
                }
            }
            return $result
        }
        finally { $reply.Dispose() }
    }
    finally {
        $request.Dispose()
        if ($writeClient) { $writeClient.Dispose() }
    }
}

function Read-BlobListing {
    param($Transport, [string]$Container, [string]$Prefix, [switch]$Versions, [switch]$Anonymous, [switch]$StrictHistory,
        [switch]$MigrationHistory, [switch]$RecoveryHistory)
    $query = "$Container`?restype=container&comp=list&prefix=$([uri]::EscapeDataString($Prefix))"
    if ($MigrationHistory) { $query += '&include=versions%2Cdeleted%2Cdeletedwithversions%2Csnapshots%2Cuncommittedblobs' }
    elseif ($RecoveryHistory) { $query += '&include=versions%2Cdeleted%2Csnapshots%2Cuncommittedblobs' }
    elseif ($Versions) { $query += '&include=versions,deleted' }
    $containerUri = [uri]$Container
    $attributes = @{ ServiceEndpoint = "$($containerUri.Scheme)://$($containerUri.Authority)/"; ContainerName = $containerUri.AbsolutePath.TrimStart('/') }
    $url = $query
    $marker = ''
    $seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $entries = 0
    $seenVersions = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    do {
        if ($seen.Count -ge 100 -or !$seen.Add($url)) { throw 'Incomplete blob listing.' }
        $reply = Send-OwnerRequest $Transport $url -Anonymous:$Anonymous
        if ($reply.Status -ne 200 -or $reply.Body -isnot [string] -or $reply.Body.Length -gt 16MB) { throw 'Cannot list blobs.' }
        $settings = [Xml.XmlReaderSettings]::new()
        $settings.DtdProcessing = [Xml.DtdProcessing]::Prohibit
        $settings.MaxCharactersInDocument = 16MB
        $reader = [Xml.XmlReader]::Create([IO.StringReader]::new($reply.Body), $settings)
        $xml = [Xml.XmlDocument]::new()
        try { $xml.Load($reader) }
        finally { $reader.Dispose() }
        $root = $xml.DocumentElement
        # Entries are only valid inside Blobs. An omitted or misplaced entry cannot prove absence.
        if ($root.Name -cne 'EnumerationResults' -or $root.NamespaceURI -or $root.SelectNodes('Blobs').Count -ne 1 -or
            $root.SelectNodes('NextMarker').Count -ne 1 -or
            $root.SelectNodes('@*[not(name() = "ServiceEndpoint" or name() = "ContainerName")]').Count -or
            $root.SelectNodes('*[not(self::Blobs or self::NextMarker or self::Prefix or self::Marker or self::MaxResults or self::Delimiter)]').Count -or
            $root.SelectNodes('Blobs/*[not(self::Blob)]|Blobs/@*|text()[normalize-space(.) != ""]|Blobs/text()[normalize-space(.) != ""]').Count -or
            $root.SelectNodes('*[not(self::Blobs)]/*|*[not(self::Blobs)]/@*').Count) {
            throw 'Invalid blob listing.'
        }
        foreach ($field in $attributes.Keys) {
            $attribute = $root.SelectSingleNode("@$field")
            if (($RecoveryHistory -and !$attribute) -or ($attribute -and $attribute.Value -cne $attributes[$field])) {
                throw 'Blob listing does not match the request.'
            }
        }
        $echoes = @{ Prefix = $Prefix; Marker = $marker; MaxResults = '5000'; Delimiter = '' }
        foreach ($field in $echoes.Keys) {
            $echo = $root.SelectNodes($field)
            if ($echo.Count -gt 1) { throw 'Invalid blob listing.' }
            if (($RecoveryHistory -and !$echo.Count -and ($field -ceq 'Prefix' -or ($field -ceq 'Marker' -and $marker))) -or
                ($echo.Count -eq 1 -and $echo[0].InnerText -cne $echoes[$field])) { throw 'Blob listing does not match the request.' }
        }
        foreach ($blob in $root.SelectNodes('Blobs/Blob')) {
            if (++$entries -gt 10000 -or $blob.SelectNodes('Name').Count -ne 1 -or
                $blob.SelectNodes('VersionId').Count -gt 1 -or $blob.SelectNodes('IsCurrentVersion').Count -gt 1) {
                throw 'Invalid blob listing.'
            }
            $name = $blob.SelectSingleNode('Name').InnerText
            if (!$name -or !$name.StartsWith($Prefix, [StringComparison]::Ordinal)) { throw 'Unexpected blob listing.' }
            if (($MigrationHistory -or $RecoveryHistory) -and ($name -cne $Prefix -or $blob.SelectNodes('Snapshot|HasVersionsOnly|DeletionId').Count)) {
                throw 'Unexpected migration history or workspace.'
            }
            $version = $blob.SelectSingleNode('VersionId').InnerText
            $current = $blob.SelectSingleNode('IsCurrentVersion').InnerText
            if ($version.Length -gt 128 -or ($current -and $current -cnotin 'true','false') -or ($current -and !$version)) {
                throw 'Invalid blob listing.'
            }
            $deleted = $blob.SelectSingleNode('Deleted').InnerText
            if (($StrictHistory -or $MigrationHistory) -and ($blob.SelectNodes('Deleted').Count -gt 1 -or
                $blob.SelectNodes('Name/*|VersionId/*|IsCurrentVersion/*|Deleted/*').Count -or
                ($deleted -and $deleted -cnotin 'true','false') -or
                ($version -cnotmatch '^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{7}Z\z' -and !(!$version -and $deleted -ceq 'true')) -or
                ($current -ceq 'true' -and $deleted -ceq 'true') -or !$seenVersions.Add("$name`n$version"))) {
                throw 'Invalid blob version history.'
            }
            $etag = $length = $null
            if ($RecoveryHistory -and $blob.SelectNodes('@*|text()[normalize-space(.) != ""]|*[not(self::Name or self::VersionId or self::IsCurrentVersion or self::Deleted or self::Properties)]|Name/@*|VersionId/@*|IsCurrentVersion/@*|Deleted/@*').Count) {
                throw 'Unexpected recovery history fields.'
            }
            if ($RecoveryHistory -and $blob.SelectNodes('Properties/*/*|Properties/*[namespace-uri() != "" or self::Name or self::VersionId or self::IsCurrentVersion or self::Deleted or self::Snapshot or self::HasVersionsOnly or self::DeletionId]|Properties/@*|Properties/text()[normalize-space(.) != ""]').Count) {
                throw 'Misplaced recovery history fields.'
            }
            if ($current -ceq 'true' -or ($RecoveryHistory -and $version)) {
                if ($blob.SelectNodes('Properties').Count -gt 1 -or $blob.SelectNodes('Properties/Etag').Count -gt 1 -or
                    $blob.SelectNodes('Properties/Content-Length').Count -gt 1 -or
                    $blob.SelectNodes('Properties/Etag/*|Properties/Content-Length/*|Properties/Etag/@*|Properties/Content-Length/@*').Count) {
                    throw 'Invalid current blob properties.'
                }
                $etag = $blob.SelectSingleNode('Properties/Etag').InnerText
                if ($etag -cmatch '\A[A-Za-z0-9]{1,64}\z') { $etag = '"' + $etag + '"' }
                $lengthNode = $blob.SelectSingleNode('Properties/Content-Length')
                if ($lengthNode) {
                    $size = 0L
                    if (![long]::TryParse($lengthNode.InnerText,[Globalization.NumberStyles]::None,
                            [Globalization.CultureInfo]::InvariantCulture,[ref]$size)) { throw 'Invalid current blob properties.' }
                    $length = $size
                }
            }
            if ($RecoveryHistory -and (!$version -or $etag -cnotmatch $ownerStateETagPattern -or $length -isnot [long])) {
                throw 'Incomplete recovery history properties.'
            }
            if ($RecoveryHistory) {
                $null = [DateTimeOffset]::ParseExact($version,"yyyy-MM-dd'T'HH:mm:ss.fffffff'Z'",
                    [Globalization.CultureInfo]::InvariantCulture,[Globalization.DateTimeStyles]::AssumeUniversal)
            }
            @{ Name = $name; Version = $version; Current = $current; Deleted = $deleted; ETag = $etag; Length = $length }
        }
        $marker = $root.SelectSingleNode('NextMarker').InnerText
        if ($marker.Length -gt 4096) { throw 'Invalid blob continuation.' }
        $url = "$query&marker=$([uri]::EscapeDataString($marker))"
    } while ($marker)
}

function Read-OwnerResource {
    param($Transport, $Path, $Api = '2025-06-01')
    $reply = Send-OwnerRequest $Transport "$arm$Path`?api-version=$Api"
    if ($reply.Status -ne 200) { throw 'Resource unavailable.' }
    $item = Read-OwnerJson $reply.Body
    if ($item.id -ne $Path) { throw 'Unexpected resource.' }
    return $item
}

function Read-OwnerCollection {
    param($Transport, [string]$Url)
    $prefix = ($Url -split '\?')[0]
    $query = Get-CollectionQuery $Url
    $directory = $Url.StartsWith("$graph/v1.0/")
    $next = if ($directory) { '@odata.nextLink' } else { 'nextLink' }
    $seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $items = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    $total = $null
    $context = $null
    $collected = 0
    do {
        if ($seen.Count -ge 100 -or !$seen.Add($Url)) { throw 'Incomplete pagination.' }
        $response = Send-OwnerRequest $Transport $Url
        if ($response.Status -ne 200) { throw 'Insufficient visibility.' }
        $page = Read-OwnerJson $response.Body
        if ($page.value -isnot [array] -or @($page.psbase.Keys | Where-Object {
            $_ -cnotin 'value',$next,'@odata.context','@odata.count','totalCount'
        }).Count) { throw 'Incomplete collection.' }
        foreach ($field in '@odata.count','totalCount') {
            if (!$page.Contains($field)) { continue }
            $supplied = $page[$field]
            if ($supplied -isnot [long] -or $supplied -lt 0 -or ($null -ne $total -and $supplied -ne $total)) {
                throw 'Collection count changed or is invalid.'
            }
            $total = $supplied
        }
        if ($page.Contains('@odata.context')) {
            if ($page.'@odata.context' -isnot [string] -or !$page.'@odata.context' -or
                ($context -and ![string]::Equals($context,$page.'@odata.context',[StringComparison]::Ordinal))) {
                throw 'Collection identity changed.'
            }
            $context = $page.'@odata.context'
        }
        foreach ($item in $page.value) {
            if ($item -isnot [Collections.IDictionary] -or $item.id -isnot [string] -or !$item.id -or !$items.Add($item.id)) {
                throw 'Invalid or duplicate collection entry.'
            }
            $collected++
            $item
        }
        if ($null -ne $total -and $collected -gt $total) { throw 'Incomplete collection count.' }
        if ($null -eq $page[$next]) {
            if ($null -ne $total -and $collected -ne $total) { throw 'Incomplete collection count.' }
            return
        }
        $Url = $page[$next]
        if ($Url -isnot [string] -or !$Url.StartsWith("$prefix`?", [StringComparison]::Ordinal) -or
            $Url -match '[#\s]' -or $Url.Length -gt 16384) { throw 'Untrusted continuation.' }
        $continuation = Get-CollectionQuery $Url
        if (!($continuation.ContainsKey('$skiptoken') -xor $continuation.ContainsKey('skiptoken'))) { throw 'Untrusted continuation.' }
        $null = $continuation.Remove('$skiptoken')
        $null = $continuation.Remove('skiptoken')
        if ($continuation.psbase.Count -ne $query.psbase.Count) { throw 'Continuation changed collection query.' }
        foreach ($key in $query.psbase.Keys) {
            if (![string]::Equals($continuation[$key],$query[$key],[StringComparison]::Ordinal)) { throw 'Continuation changed collection query.' }
        }
    } while ($true)
}

function Get-CollectionQuery {
    param([string]$Url)
    $query = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::Ordinal)
    foreach ($part in (($Url -split '\?',2)[1] -split '&')) {
        $pair = $part -split '=',2
        if ($pair.Count -ne 2 -or !$pair[0] -or !$pair[1] -or $part -match '%(?![A-Fa-f0-9]{2})') { throw 'Invalid collection query.' }
        $key = [uri]::UnescapeDataString($pair[0])
        $value = [uri]::UnescapeDataString($pair[1].Replace('+',' '))
        if (!$query.TryAdd($key,$value)) { throw 'Duplicate collection query parameter.' }
    }
    return $query
}
