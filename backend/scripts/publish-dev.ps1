#Requires -Version 7.4

function Invoke-BackendBuild {
    param([string] $Directory, [string] $Revision)

    $head = & git rev-parse --verify HEAD 2>$null
    if ($LASTEXITCODE -or $head -isnot [string] -or $head -cne $Revision) { throw 'Wrong checkout.' }
    & dotnet publish "$PSScriptRoot/../src/Denz.Api/Denz.Api.csproj" -c Release --warnaserror `
        -p:RestoreLockedMode=true "-p:SourceRevisionId=$Revision" --artifacts-path "$Directory/build" `
        --output "$Directory/app" *> $null
    if ($LASTEXITCODE -or (Test-Path "$Directory/app/local.settings.json") -or
        !(Test-Path "$Directory/app/host.json") -or
        [Diagnostics.FileVersionInfo]::GetVersionInfo("$Directory/app/Denz.Api.dll").ProductVersion -cne $Revision) {
        throw 'Unverified package.'
    }
    [IO.Compression.ZipFile]::CreateFromDirectory("$Directory/app", "$Directory/package.zip")
}

function Get-PublishHandler {
    $handler = [Net.Http.HttpClientHandler]::new()
    $handler.AllowAutoRedirect = $false
    $handler.UseCookies = $false
    $handler.UseProxy = $false
    return $handler
}

function Get-PublishClient {
    $client = [Net.Http.HttpClient]::new((Get-PublishHandler))
    $client.MaxResponseContentBufferSize = 1MB
    $client.Timeout = [TimeSpan]::FromSeconds(90)
    return $client
}

function Send-PublishRequest {
    param($Transport, [string] $Url, [string] $Package, [switch] $DenialProbe)

    if ($DenialProbe -and $Package) { throw 'A denial probe cannot carry a package.' }
    $method = if ($DenialProbe -or $Package) { 'POST' } else { 'GET' }
    $request = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::new($method), $Url)
    try {
        if ($DenialProbe) {
            # A separate, bodyless negative check after successful deployment only.
            $invalid = [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes('denz-posture-probe:invalid'))
            $request.Headers.Authorization = [Net.Http.Headers.AuthenticationHeaderValue]::new('Basic', $invalid)
        }
        else {
            $request.Headers.Authorization = [Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $Transport.Token)
            if ($Package) {
                $request.Content = [Net.Http.StreamContent]::new([IO.File]::OpenRead($Package))
                $request.Content.Headers.ContentType = [Net.Http.Headers.MediaTypeHeaderValue]::new('application/zip')
            }
        }
        $request.Headers.Add('Cache-Control', 'no-cache')
        $response = $Transport.Client.SendAsync($request, $Transport.Deadline.Token).GetAwaiter().GetResult()
        try {
            $locations = @()
            if ($response.Headers.Contains('Location')) { $locations = @($response.Headers.GetValues('Location')) }
            return @{
                Status = [int] $response.StatusCode
                Body = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
                Locations = $locations
                Challenges = @($response.Headers.WwwAuthenticate | ForEach-Object { $_.Scheme })
            }
        }
        finally { $response.Dispose() }
    }
    finally { $request.Dispose() }
}

function Read-PublishObject {
    param([Text.Json.JsonElement] $Object)

    # Reject duplicate and case-ambiguous names without culture-sensitive comparisons.
    $fields = [Collections.Hashtable]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($field in $Object.EnumerateObject()) { $fields.Add($field.Name, $field.Value) }
    return $fields
}

function Read-PublishJson {
    param([string] $Body)

    $document = [Text.Json.JsonDocument]::Parse($Body)
    try { return $document.RootElement.Clone() }
    finally { $document.Dispose() }
}

function Read-PublishResponse {
    param($Transport, [string] $Url)

    $reply = Send-PublishRequest $Transport $Url
    if ($reply.Status -ne 200 -or $reply.Locations.Count) { throw 'Unexpected metadata response.' }
    return Read-PublishObject (Read-PublishJson $reply.Body)
}

function Get-VerifiedScmOrigin {
    param($Transport, [string] $Subscription, [string] $BaseUrl)

    $provider = "/subscriptions/$Subscription/resourceGroups/rg-denz-dev-swc/providers/Microsoft.Web"
    $siteId = "$provider/sites/func-denz-dev-swc"
    $farmId = "$provider/serverfarms/asp-denz-dev-swc"
    $arm = 'https://management.azure.com'
    $api = '?api-version=2025-03-01'
    $site = Read-PublishResponse $Transport "$arm$siteId$api"
    $properties = Read-PublishObject $site.properties
    $farm = Read-PublishResponse $Transport "$arm$farmId$api"
    $sku = Read-PublishObject $farm.sku
    if ($site.id.GetString() -ne $siteId -or $site.name.GetString() -ne 'func-denz-dev-swc' -or
        $site.kind.GetString() -ne 'functionapp,linux' -or !$properties.httpsOnly.GetBoolean() -or
        $properties.serverFarmId.GetString() -ne $farmId -or $properties.sku.GetString() -ne 'FlexConsumption' -or
        $farm.id.GetString() -ne $farmId -or $sku.name.GetString() -ne 'FC1') { throw 'Wrong Flex site.' }

    $hostname = $properties.defaultHostName.GetString()
    if ($hostname -cnotmatch '\A(func-denz-dev-swc(?:-[a-z0-9]+)?)(\.(?:[a-z0-9-]+\.)?azurewebsites\.net)\z' -or
        ![StringComparer]::Ordinal.Equals($BaseUrl, "https://$hostname")) { throw 'Wrong public host.' }
    $expected = "$($Matches[1]).scm$($Matches[2])"
    $hosts = @(foreach ($state in $properties.hostNameSslStates.EnumerateArray()) {
        $fields = Read-PublishObject $state
        if ($fields.hostType.GetString() -eq 'Repository') { $fields.name.GetString() }
    })
    if ($hosts.Count -ne 1 -or ![StringComparer]::Ordinal.Equals($hosts[0], $expected)) { throw 'Unverified SCM origin.' }

    foreach ($name in 'ftp', 'scm') {
        $id = "$siteId/basicPublishingCredentialsPolicies/$name"
        $policy = Read-PublishResponse $Transport "$arm$id$api"
        $settings = Read-PublishObject $policy.properties
        if ($policy.id.GetString() -ne $id -or $policy.name.GetString() -ne $name -or $settings.allow.GetBoolean()) {
            throw 'Unsafe publishing policy.'
        }
    }
    return "https://$expected"
}

function Wait-PublishPoll {
    param($Transport)
    if ($Transport.Deadline.Token.WaitHandle.WaitOne(5000)) { throw 'Deployment timed out.' }
}

function Publish-FlexPackage {
    param($Transport, [string] $Origin, [string] $Package)

    $upload = Send-PublishRequest $Transport "$Origin/api/publish?RemoteBuild=false" -Package $Package
    if ($upload.Status -ne 202) { throw 'Upload not accepted.' }
    $id = $upload.Body
    if ($id.StartsWith('"')) { $id = (Read-PublishJson $id).GetString() }
    if ($id -cnotmatch '\A[a-zA-Z0-9][a-zA-Z0-9_-]{0,127}\z' -or $id -eq 'latest') { throw 'Missing deployment ID.' }
    $url = "$Origin/api/deployments/$id"
    if ($upload.Locations.Count -and ($upload.Locations.Count -ne 1 -or ![StringComparer]::Ordinal.Equals($upload.Locations[0], $url))) {
        throw 'Untrusted status URL.'
    }
    for ($poll = 0; $poll -lt 60; $poll++) {
        $status = Read-PublishResponse $Transport $url
        if (![StringComparer]::Ordinal.Equals($status.id.GetString(), $id) -or
            ($status.ContainsKey('url') -and ![StringComparer]::Ordinal.Equals($status.url.GetString(), $url))) {
            throw 'Unrelated deployment.'
        }
        $code = $status.status.GetInt32()
        # Flex status 4 means success. Require independent, affirmative completion
        # and activation evidence as well; absent or non-Boolean fields fail closed.
        if ($code -eq 4 -and $status.complete.GetBoolean() -and $status.active.GetBoolean()) { return }
        if ($code -notin 0, 1, 2 -or ($status.ContainsKey('complete') -and $status.complete.GetBoolean()) -or
            ($status.ContainsKey('active') -and $status.active.GetBoolean())) {
            throw 'Unverified deployment.'
        }
        Wait-PublishPoll $Transport
    }
    throw 'Deployment timed out.'
}

function Get-ManagementToken {
    param([string] $Subscription)

    $token = & az account get-access-token --subscription $Subscription --resource https://management.azure.com/ `
        --query accessToken --output tsv --only-show-errors 2>$null
    if ($LASTEXITCODE -or $token -isnot [string] -or $token -cnotmatch '\A[A-Za-z0-9._~-]+\z') {
        throw 'No bearer token.'
    }
    return $token
}

function Invoke-DevPublish {
    $ErrorActionPreference = 'Stop'
    $stage = 'target validation'
    try {
        $subscription = '6a803e98-cebf-4e80-abac-1dc32db85b80'
        if ($env:GITHUB_REF -cne 'refs/heads/main' -or $env:GITHUB_SHA -cnotmatch '\A(?:[0-9a-f]{40}|[0-9a-f]{64})\z' -or
            $env:AZURE_SUBSCRIPTION_ID -cne $subscription -or $env:DEV_RESOURCE_GROUP -cne 'rg-denz-dev-swc' -or
            $env:DEV_FUNCTION_APP -cne 'func-denz-dev-swc') { throw 'Wrong target.' }

        $stage = 'locked build'
        $temp = [IO.Directory]::CreateTempSubdirectory('denz-dev-')
        try {
            Invoke-BackendBuild $temp.FullName $env:GITHUB_SHA
            $stage = 'Entra authentication'
            $token = Get-ManagementToken $subscription
            if (!$token) { throw 'Unverified identity.' }
            $transport = @{
                Client = Get-PublishClient
                Token = $token
                Deadline = [Threading.CancellationTokenSource]::new([TimeSpan]::FromMinutes(7))
            }
            try {
                $stage = 'publishing preflight'
                $origin = Get-VerifiedScmOrigin $transport $subscription $env:DEV_BASE_URL
                $stage = 'Flex upload or status verification'
                Publish-FlexPackage $transport $origin "$($temp.FullName)/package.zip"
                $stage = 'publishing posture verification'
                if ((Get-VerifiedScmOrigin $transport $subscription $env:DEV_BASE_URL) -cne $origin) { throw 'Origin changed.' }
                # ARM proves the policies. This independent, invalid Basic POST can
                # only establish refusal of this request. Never retry the upload.
                $stage = 'bodyless Basic refusal check'
                $probe = Send-PublishRequest $transport "$origin/api/publish?RemoteBuild=false" -DenialProbe
                if ($probe.Status -ne 401 -or $probe.Locations.Count -or
                    ('Bearer' -notin $probe.Challenges -and 'Basic' -notin $probe.Challenges)) {
                    throw 'Missing authentication refusal.'
                }
            }
            finally {
                $transport.Deadline.Dispose()
                $transport.Client.Dispose()
            }
        }
        finally { $temp.Delete($true) }
    }
    catch { throw "Dev deployment failed during $stage." }
}
