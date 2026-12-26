#Requires -Version 7.4
[CmdletBinding()]
param(
    [string] $OutputPath = (Join-Path $PSScriptRoot '../openapi/denz-api.json')
)

$ErrorActionPreference = 'Stop'
$InformationPreference = 'Continue'
$contactEmail = 'privacy@example.com'
$project = Join-Path $PSScriptRoot '../src/Denz.Api/Denz.Api.csproj'
$destination = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputPath)

function Get-LoopbackPort {
    param([int] $Count)

    $listeners = [Collections.Generic.List[Net.Sockets.TcpListener]]::new()
    try {
        for ($index = 0; $index -lt $Count; $index++) {
            $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
            $listeners.Add($listener)
            $listener.Start()
            $listener.LocalEndpoint.Port
        }
    }
    finally {
        foreach ($listener in $listeners) { $listener.Stop() }
    }
}

function Invoke-FixtureProcess {
    param([string] $File, [string[]] $Arguments, [string] $Directory, [hashtable] $Settings)

    $start = [Diagnostics.ProcessStartInfo]::new($File)
    $start.WorkingDirectory = $Directory
    $start.UseShellExecute = $false
    $start.RedirectStandardOutput = $true
    $start.RedirectStandardError = $true
    foreach ($argument in $Arguments) { $start.ArgumentList.Add($argument) }
    # Only the fixture's settings can select storage or expose OpenAPI. Local developer
    # settings and cloud credentials are not needed by either of these processes.
    foreach ($key in @($start.Environment.Keys)) {
        if ($key -match '^(AzureWebJobs|AzureFunctionsJobHost|AZURE_|ARM_|APPLICATIONINSIGHTS_|APPINSIGHTS_|FUNCTIONS_|DenzStorage|OpenApi|AZURITE_|AzureAd|Privacy)') {
            [void] $start.Environment.Remove($key)
        }
    }
    $start.Environment['NO_PROXY'] = '127.0.0.1,localhost'
    foreach ($key in $Settings.Keys) { $start.Environment[$key] = $Settings[$key] }

    $process = [Diagnostics.Process]::Start($start)
    return @{
        Process = $process
        Stdout = $process.StandardOutput.BaseStream.CopyToAsync([IO.Stream]::Null)
        Stderr = $process.StandardError.BaseStream.CopyToAsync([IO.Stream]::Null)
    }
}

function Close-FixtureProcess {
    param($Fixture)

    try {
        if (!$Fixture.Process.HasExited) { $Fixture.Process.Kill($true) }
        if (!$Fixture.Process.WaitForExit(5000)) { throw 'A local fixture process did not stop within 5 seconds.' }
        foreach ($stream in @($Fixture.Stdout, $Fixture.Stderr)) {
            if (!$stream.Wait(1000)) { throw 'A local fixture stream did not close.' }
        }
    }
    finally {
        $Fixture.Process.Dispose()
    }
}

function Invoke-AzuriteFixture {
    param([int[]] $Ports)

    # Launch the Node entry point directly. npm/npx can leave an orphaned
    # azurite process when their shell wrapper is terminated on Windows.
    $toolsDir = Join-Path $temp.FullName 'tools'
    & npm install --prefix $toolsDir --no-audit --no-fund --ignore-scripts azurite@3.38.0 *> $null
    if ($LASTEXITCODE -ne 0) { throw 'Could not install pinned Azurite 3.38.0 for the contract fixture.' }
    $packageDir = Join-Path $toolsDir 'node_modules/azurite'
    $package = Get-Content -LiteralPath (Join-Path $packageDir 'package.json') -Raw | ConvertFrom-Json
    $entryPoint = Join-Path $packageDir $package.bin.azurite
    $arguments = @($entryPoint, '--inMemoryPersistence', '--disableTelemetry', '--silent',
        '--blobPort', "$($Ports[0])", '--queuePort', "$($Ports[1])", '--tablePort', "$($Ports[2])")
    return Invoke-FixtureProcess -File node -Arguments $arguments -Directory $temp.FullName -Settings @{}
}

function Get-AzuriteHeaderMap {
    param([uri] $Url)

    if (!$Url.IsLoopback -or $Url.Scheme -ne 'http') { throw 'Only local Azurite requests may be signed.' }
    # Shared Key Lite for Table Storage signs the date and canonicalized resource.
    $date = [DateTime]::UtcNow.ToString('R', [Globalization.CultureInfo]::InvariantCulture)
    $signatureText = "$date`n/$account$($Url.AbsolutePath)"
    $signature = [Convert]::ToBase64String([Security.Cryptography.HMACSHA256]::HashData(
        [Convert]::FromBase64String($developmentKey), [Text.Encoding]::UTF8.GetBytes($signatureText)))
    return @{
        'x-ms-date' = $date
        'x-ms-version' = '2019-02-02'
        Authorization = "SharedKeyLite ${account}:$signature"
        DataServiceVersion = '3.0'
        MaxDataServiceVersion = '3.0'
        Accept = 'application/json;odata=nometadata'
        Prefer = 'return-no-content'
    }
}

function Initialize-HealthTable {
    param([uri] $TableEndpoint)

    $tables = "$($TableEndpoint.AbsoluteUri)/Tables"
    $headers = Get-AzuriteHeaderMap $tables
    $result = Invoke-WebRequest -NoProxy -MaximumRedirection 0 -TimeoutSec 5 -SkipHttpErrorCheck `
        -Method Post -Uri $tables -Headers $headers -ContentType 'application/json' -Body '{"TableName":"health"}'
    if ($result.StatusCode -ne 204) {
        throw "Azurite could not seed the health table (HTTP $($result.StatusCode))."
    }
}

function Assert-EmptyHealthTable {
    param([uri] $TableEndpoint)

    $entities = "$($TableEndpoint.AbsoluteUri)/health()"
    $result = Invoke-WebRequest -NoProxy -MaximumRedirection 0 -TimeoutSec 5 -SkipHttpErrorCheck `
        -Method Get -Uri $entities -Headers (Get-AzuriteHeaderMap $entities)
    $rows = (ConvertFrom-Json -InputObject $result.Content -AsHashtable).value
    if ($result.StatusCode -ne 200 -or $rows -isnot [array] -or $rows.Count -or
        $result.Headers['x-ms-continuation-NextPartitionKey']) {
        throw 'The host requests did not leave the probe table empty.'
    }
}

function Wait-ForAzurite {
    param($Fixture, [int[]] $Ports)

    $timer = [Diagnostics.Stopwatch]::StartNew()
    do {
        if ($Fixture.Process.HasExited) { throw "Azurite exited with code $($Fixture.Process.ExitCode)." }
        $ready = $true
        foreach ($port in $Ports) {
            $tcp = [Net.Sockets.TcpClient]::new()
            try {
                $tcp.Connect([Net.IPAddress]::Loopback, $port)
            }
            catch [Net.Sockets.SocketException] {
                $ready = $false
            }
            finally {
                $tcp.Dispose()
            }
        }
        if ($ready) { return }
        Start-Sleep -Milliseconds 200
    } while ($timer.Elapsed.TotalSeconds -lt 60)
    throw 'Azurite did not start blob, queue and table listeners within 60 seconds.'
}

function Invoke-LocalGet {
    param([string] $Url)

    Invoke-WebRequest -Uri $Url -NoProxy -MaximumRedirection 0 -TimeoutSec 5 -SkipHttpErrorCheck
}

function Assert-LocalAnonymousRefusal {
    param([uri] $HostOrigin)

    foreach ($operation in 'GET /api/me', 'POST /api/sync/push', 'GET /api/sync/pull', 'POST /api/account/deletion') {
        $method, $path = $operation.Split(' ')
        $url = [uri]::new($HostOrigin, $path).AbsoluteUri
        foreach ($headers in @{}, @{ Authorization = 'Bearer denz-untrusted' }) {
            $response = Invoke-WebRequest -Method $method -Uri $url -Headers $headers -NoProxy -MaximumRedirection 0 -TimeoutSec 5 -SkipHttpErrorCheck
            if ($response.StatusCode -ne 401 -or $response.RawContentLength -ne 0 -or
                "$($response.Headers['WWW-Authenticate'])" -cne 'Bearer') {
                throw "$operation without a valid token must return an empty 401; received HTTP $($response.StatusCode)."
            }
        }
        Write-Information "$operation refuses calls without a valid token with an empty 401."
    }
}

function Assert-LocalRequestHandling {
    param([uri] $HostOrigin, [string] $Expected)

    . "$PSScriptRoot/smoke-health.ps1" -BaseUrl $HostOrigin -Local -Expect $Expected
    Assert-LocalAnonymousRefusal $HostOrigin
    $handler = [Net.Http.HttpClientHandler]::new()
    $handler.AllowAutoRedirect = $false
    $handler.UseProxy = $false
    $handler.UseCookies = $false
    $client = [Net.Http.HttpClient]::new($handler)
    $client.MaxResponseContentBufferSize = 65536
    try {
        # Attempt to select the opposite storage state using only this fixture's loopback ports.
        $port = if ($Expected -eq 'ok') { $unreachablePort } else { $tablePort }
        $selector = "http://127.0.0.1:$port/$account"
        $marker = 'denz-untrusted-' + [Guid]::NewGuid().ToString('N')
        foreach ($part in 'query', 'header', 'body') {
            foreach ($size in 'malformed', 'oversized') {
                $padding = if ($size -eq 'oversized') { 'x' * 49152 } else { '' }
                $value = "$marker$padding"
                $url = $healthUrl
                if ($part -eq 'query') {
                    $url += "?DenzStorage__tableServiceUri=$selector&input=$value"
                    if (!$padding) { $url += '%FF' }
                }
                $request = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::Get, $url)
                try {
                    if ($part -eq 'header') {
                        $request.Headers.Add('DenzStorage__tableServiceUri', $selector)
                        # Unterminated entity tag for the malformed case.
                        $tag = if ($padding) { "`"$value`"" } else { "`"$value" }
                        if (!$request.Headers.TryAddWithoutValidation('If-Match', $tag)) { throw 'Header fixture rejected locally.' }
                    }
                    if ($part -eq 'body') {
                        $json = '{"DenzStorage":{"tableServiceUri":"' + $selector + '"},"input":"' + $value
                        if ($padding) { $json += '"}' }
                        $request.Content = [Net.Http.StringContent]::new($json, [Text.Encoding]::UTF8, 'application/json')
                    }
                    $response = $client.SendAsync($request).GetAwaiter().GetResult()
                    try {
                        $body = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
                        $wire = "$($response.Headers)$($response.Content.Headers)$body"
                        if ($wire.Contains($marker) -or $wire.Contains($selector) -or $wire.Contains($account)) {
                            throw 'Local health response echoed untrusted input or storage details.'
                        }
                        $status = [int] $response.StatusCode
                        if ($status -notin 400, 413, 414, 431) {
                            Assert-HealthResponse @{
                                Status = $status; Body = $body; MediaType = $response.Content.Headers.ContentType.MediaType
                                NoStore = $response.Headers.CacheControl.NoStore
                            }
                        }
                        Write-Information "Local $size $part ($Expected): HTTP $status; no echoed values."
                    }
                    finally { $response.Dispose() }
                }
                finally { $request.Dispose() }
            }
        }
        foreach ($method in 'PUT', 'PATCH', 'DELETE') {
            $reply = Invoke-HealthRequest $method $healthUrl
            if ($reply.Status -notin 404, 405) { throw "$method unexpectedly served by local health." }
        }
        Assert-HealthResponse (Invoke-HealthRequest GET $healthUrl)
        Assert-EmptyHealthTable $table
    }
    finally { $client.Dispose() }
}

function Invoke-WithLocalHost {
    param([string] $DenzStorage, [Nullable[bool]] $HideDocs, [scriptblock] $Verify, [string] $Environment = 'Development')

    $port = Get-LoopbackPort 1
    $origin = "http://127.0.0.1:$port"
    $settings = @{
        FUNCTIONS_WORKER_RUNTIME = 'dotnet-isolated'
        AZURE_FUNCTIONS_ENVIRONMENT = $Environment
        AzureWebJobsStorage = $storageConnection
        AzureWebJobsSecretStorageType = 'files'
        DenzStorage = $DenzStorage
        Privacy__ContactEmail = $contactEmail
        FUNCTIONS_CORE_TOOLS_TELEMETRY_OPTOUT = '1'
    }
    if ($null -ne $HideDocs) {
        $settings.OpenApi__HideDocument = $HideDocs.ToString().ToLowerInvariant()
        $settings.OpenApi__HideSwaggerUI = $settings.OpenApi__HideDocument
    }
    $fixture = Invoke-FixtureProcess -File $func -Arguments @('start', '--no-build', '--enableAuth',
        '--address', '127.0.0.1', '--port', "$port") -Directory $publishDir -Settings $settings
    try {
        $timer = [Diagnostics.Stopwatch]::StartNew()
        $lastStatus = 'no response'
        do {
            if ($fixture.Process.HasExited) { throw "Functions host exited with code $($fixture.Process.ExitCode)." }
            try {
                $lastStatus = (Invoke-LocalGet "$origin/api/health").StatusCode
            }
            catch [Net.Http.HttpRequestException], [System.Threading.Tasks.TaskCanceledException] {
                $lastStatus = 'no response'
            }
            if ($lastStatus -in @(200, 503)) {
                return & $Verify $origin
            }
            Start-Sleep -Milliseconds 200
        } while ($timer.Elapsed.TotalSeconds -lt 60)
        throw "Functions host did not serve health within 60 seconds (last result: $lastStatus)."
    }
    finally {
        Close-FixtureProcess -Fixture $fixture
    }
}

function Write-SortedJson {
    param([Text.Json.Utf8JsonWriter] $Writer, [Text.Json.JsonElement] $Value, [switch] $Root)

    switch ($Value.ValueKind) {
        'Object' {
            $properties = [Collections.Generic.SortedDictionary[string, Text.Json.JsonElement]]::new([StringComparer]::Ordinal)
            foreach ($property in $Value.EnumerateObject()) {
                if (!$Root -or $property.Name -cne 'servers') { $properties.Add($property.Name, $property.Value) }
            }
            $Writer.WriteStartObject()
            foreach ($property in $properties.GetEnumerator()) {
                $Writer.WritePropertyName($property.Key)
                Write-SortedJson $Writer $property.Value
            }
            $Writer.WriteEndObject()
        }
        'Array' {
            $Writer.WriteStartArray()
            foreach ($item in $Value.EnumerateArray()) { Write-SortedJson $Writer $item }
            $Writer.WriteEndArray()
        }
        default { $Value.WriteTo($Writer) }
    }
}

function Assert-HealthContract {
    param($Document)

    $health = $Document.paths.'/api/health'.get
    if ($Document.openapi -cnotmatch '^3\.0\.' -or !$health) {
        throw 'The generated OpenAPI 3.0 description must contain GET /api/health.'
    }
    $scope = if ($health.Contains('security')) { $health } else { $Document }
    if ($scope.Contains('security') -and ($scope.security -isnot [array] -or $scope.security.Count)) {
        throw 'GET /api/health must not require a security scheme.'
    }
    foreach ($status in @('200', '503')) {
        $schema = $health.responses.$status.content.'application/json'.schema
        if ($schema.'$ref') {
            if ($schema.'$ref' -cnotmatch '\A#/components/schemas/([A-Za-z0-9._-]+)\z') {
                throw "GET /api/health HTTP $status must use a local response schema."
            }
            $schema = $Document.components.schemas.($Matches[1])
        }
        if ($schema.nullable) {
            throw "GET /api/health HTTP $status must not allow a null response body."
        }
        if ($schema.type -cne 'object' -or $schema.required -isnot [array] -or
            $schema.required.Count -ne 3 -or $schema.properties.psbase.Count -ne 3) {
            throw "GET /api/health HTTP $status must describe the three required JSON fields."
        }
        foreach ($property in @('status', 'storage', 'version')) {
            if ($property -cnotin $schema.required -or $schema.properties[$property].type -cne 'string' -or
                $schema.properties[$property].nullable) {
                throw "GET /api/health HTTP $status must describe '$property' as a required string in the JSON body."
            }
        }
    }
    Write-Information 'OpenAPI describes anonymous GET /api/health with 200 and 503 JSON bodies.'
}

function Assert-AccountContract {
    param($Document)

    $me = $Document.paths.'/api/me'.get
    if (!$me) { throw 'The generated OpenAPI 3.0 description must contain GET /api/me.' }
    $security = @($me.security)
    $scheme = $Document.components.securitySchemes.bearer
    if ($Document.Contains('security') -or $security.Count -ne 1 -or $security[0].psbase.Count -ne 1 -or
        !$security[0].Contains('bearer') -or $scheme.type -cne 'http' -or $scheme.scheme -cne 'bearer') {
        throw 'GET /api/me must require an HTTP bearer token on the operation.'
    }
    if ($me.parameters -or $me.requestBody) { throw 'GET /api/me must take no input.' }
    if (((@($me.responses.psbase.Keys) | Sort-Object) -join ',') -cne '200,401,403,410,503' -or
        $me.responses.'401'.content -or $me.responses.'403'.content -or $me.responses.'410'.content -or $me.responses.'503'.content) {
        throw 'GET /api/me must describe 200 and bodyless 401, 403, 410 and 503 responses.'
    }
    $schema = $me.responses.'200'.content.'application/json'.schema
    if ($schema.'$ref' -cmatch '\A#/components/schemas/([A-Za-z0-9._-]+)\z') {
        $schema = $Document.components.schemas.($Matches[1])
    }
    if ($schema.nullable -or $schema.type -cne 'object' -or $schema.required -isnot [array] -or
        $schema.required.Count -ne 2 -or $schema.properties.psbase.Count -ne 2 -or
        'userId' -cnotin $schema.required -or $schema.properties.userId.type -cne 'string' -or
        'hasCloudData' -cnotin $schema.required -or $schema.properties.hasCloudData.type -cne 'boolean') {
        throw 'GET /api/me HTTP 200 must describe userId and hasCloudData as its required JSON fields.'
    }
    Write-Information 'OpenAPI describes bearer-protected GET /api/me with 200, 401, 403, 410 and 503.'
}

function Assert-PageContract {
    param($Document)

    foreach ($path in '/api/account-deletion', '/api/privacy') {
        $item = $Document.paths.$path
        $page = $item.get
        if (!$page -or $item.psbase.Count -ne 1) { throw "The description must contain GET $path and no other operation there." }
        if ($Document.Contains('security') -or $page.Contains('security')) { throw "GET $path must not require a security scheme." }
        if (((@($page.responses.psbase.Keys) | Sort-Object) -join ',') -cne '200,503' -or
            !$page.responses.'200'.content.Contains('text/html') -or !$page.responses.'503'.content.Contains('text/html')) {
            throw "GET $path must describe text/html 200 and 503 responses."
        }
    }
    Write-Information 'OpenAPI describes both anonymous pages with text/html 200 and 503.'
}

if ($MyInvocation.InvocationName -eq '.') { return }

$func = (Get-Command func -CommandType Application).Source
$funcVersion = & $func --version 2>$null
if ($LASTEXITCODE -ne 0 -or $funcVersion -isnot [string] -or $funcVersion -ne '4.17.0') {
    throw 'OpenAPI generation requires Azure Functions Core Tools 4.17.0 (see docs/dev/setup.md).'
}
$temp = [IO.Directory]::CreateTempSubdirectory('denz-contract-')
$publishDir = Join-Path $temp.FullName 'app'
$account = 'devstoreaccount1'
# Public development key from the Azurite documentation, for loopback only.
$developmentKey = 'Eby8vdM02xNOcqFlqUwJPLlmEtlCDXJ1OUzFT50uSRZ6IFsuFq2UVErCz4I6tq/K1SZFPTOtr/KBHBeksoGMGw=='
$docsPaths = @('/api/openapi/v3.json', '/api/openapi/v2.json', '/api/openapi/v3.yaml',
    '/api/swagger.json', '/api/swagger.yaml', '/api/swagger/ui', '/api/oauth2-redirect.html')
$azurite = $null
try {
    # Separate outputs let this run alongside dotnet test and other local regenerations.
    & dotnet publish $project -c Release -o $publishDir --artifacts-path (Join-Path $temp.FullName 'build') `
        -p:RestoreLockedMode=true --warnaserror *> $null
    if ($LASTEXITCODE -ne 0) { throw 'Backend build for OpenAPI generation failed.' }
    if (Test-Path -LiteralPath (Join-Path $publishDir 'local.settings.json')) {
        throw 'The isolated contract build unexpectedly contains developer settings.'
    }

    $blobPort, $queuePort, $tablePort, $unreachablePort = Get-LoopbackPort 4
    $blob = "http://127.0.0.1:$blobPort/$account"
    $queue = "http://127.0.0.1:$queuePort/$account"
    $table = "http://127.0.0.1:$tablePort/$account"
    $storageConnection = "DefaultEndpointsProtocol=http;AccountName=$account;AccountKey=$developmentKey;BlobEndpoint=$blob;QueueEndpoint=$queue;TableEndpoint=$table"
    # An explicit unreachable, loopback-only table endpoint leaves host storage intact.
    $unavailableConnection = $storageConnection.Replace("TableEndpoint=$table", "TableEndpoint=http://127.0.0.1:$unreachablePort/$account")
    $azurite = Invoke-AzuriteFixture @($blobPort, $queuePort, $tablePort)
    Wait-ForAzurite $azurite @($blobPort, $queuePort, $tablePort)
    Initialize-HealthTable $table

    $rawOpenApi = Invoke-WithLocalHost -DenzStorage $storageConnection -HideDocs $false -Verify {
        param($Origin)
        & "$PSScriptRoot/smoke-health.ps1" -BaseUrl $Origin -Local -Expect ok -ContactEmail $contactEmail
        Assert-LocalRequestHandling $Origin ok
        $document = $null
        foreach ($path in $docsPaths) {
            $response = Invoke-LocalGet "$Origin$path"
            if ($response.StatusCode -ne 200 -or !$response.Content.Length) {
                throw "GET $path should serve documentation locally (received HTTP $($response.StatusCode))."
            }
            if ($path -eq '/api/openapi/v3.json') { $document = [string] $response.Content }
        }
        Assert-HealthContract (ConvertFrom-Json -InputObject $document -AsHashtable)
        Assert-AccountContract (ConvertFrom-Json -InputObject $document -AsHashtable)
        Assert-PageContract (ConvertFrom-Json -InputObject $document -AsHashtable)
        Write-Information 'OpenAPI and Swagger endpoints are served in local development.'
        return $document
    }

    $checkHidden = {
        param($Origin)
        $expected = if ($Environment -ceq 'Development' -and $DenzStorage -eq $storageConnection) { 'ok' } else { 'degraded' }
        & "$PSScriptRoot/smoke-health.ps1" -BaseUrl $Origin -Local -Expect $expected -ContactEmail $contactEmail
        Assert-LocalRequestHandling $Origin $expected
        foreach ($path in $docsPaths) {
            $response = Invoke-LocalGet "$Origin$path"
            if ($response.StatusCode -ne 404 -or ([string] $response.Content).Trim() -cnotin @('', 'Not Found')) {
                throw "GET $path must return a content-free 404; received HTTP $($response.StatusCode)."
            }
        }
        & "$PSScriptRoot/smoke-health.ps1" -BaseUrl $Origin -Local -Expect $expected -ContactEmail $contactEmail
        $flags = if ($null -eq $HideDocs) { 'unset' } else { $HideDocs }
        Write-Information "All seven documentation routes are hidden in $Environment (hide flags: $flags)."
    }
    Invoke-WithLocalHost -DenzStorage $unavailableConnection -HideDocs $true -Verify $checkHidden
    Invoke-WithLocalHost -DenzStorage $storageConnection -HideDocs $true -Verify $checkHidden
    Invoke-WithLocalHost -DenzStorage $unavailableConnection -HideDocs $false -Environment Production -Verify $checkHidden
    # Even reachable emulator settings cannot enable storage outside Development.
    Invoke-WithLocalHost -DenzStorage $storageConnection -Environment Production -Verify $checkHidden
    Assert-EmptyHealthTable $table

    $document = [Text.Json.JsonDocument]::Parse($rawOpenApi)
    $stream = [IO.MemoryStream]::new()
    $options = [Text.Json.JsonWriterOptions]::new()
    $options.Indented = $true
    $writer = [Text.Json.Utf8JsonWriter]::new($stream, $options)
    try {
        Write-SortedJson $writer $document.RootElement -Root
        $writer.Flush()
        $json = [Text.Encoding]::UTF8.GetString($stream.ToArray()).Replace("`r`n", "`n")
        [void] [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($destination))
        [IO.File]::WriteAllText($destination, "$json`n", [Text.UTF8Encoding]::new($false))
    }
    finally {
        $writer.Dispose()
        $stream.Dispose()
        $document.Dispose()
    }
    Write-Information "Generated $destination"
}
finally {
    try {
        if ($azurite) { Close-FixtureProcess -Fixture $azurite }
    }
    finally {
        # On Windows a terminated child can briefly hold its working directory.
        for ($attempt = 1; $attempt -le 5; $attempt++) {
            try {
                if ($temp.Exists) { $temp.Delete($true) }
                break
            }
            catch [IO.IOException] {
                if ($attempt -eq 5) { throw }
                Start-Sleep -Milliseconds 200
                $temp.Refresh()
            }
        }
    }
}
