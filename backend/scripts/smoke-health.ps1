#Requires -Version 7.4
[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [uri] $BaseUrl,
    [ValidateSet('ok', 'degraded', IgnoreCase = $false)]
    [string] $Expect = 'ok',
    [ValidatePattern('\A(?:dev|[0-9a-f]{40}|[0-9a-f]{64})\z', Options = 'None')]
    [string] $Version,
    # The address both public pages must show; required when the smoke runs.
    [string] $ContactEmail,
    [switch] $Local
)

$ErrorActionPreference = 'Stop'
$InformationPreference = 'Continue'
$PSNativeCommandUseErrorActionPreference = $false

if (!$BaseUrl.IsAbsoluteUri -or $BaseUrl.UserInfo -or $BaseUrl.Query -or $BaseUrl.Fragment -or
    $BaseUrl.AbsolutePath.TrimEnd('/') -cnotin @('', '/api/health')) {
    throw 'BaseUrl must be an origin or /api/health URL without credentials, query or fragment.'
}
if ($Local) {
    if (!$BaseUrl.IsLoopback -or $BaseUrl.Scheme -ne 'http') {
        throw '-Local requires a loopback HTTP URL.'
    }
    if (!$Version) { $Version = 'dev' }
}
elseif ($BaseUrl.Scheme -ne 'https' -or $Expect -ne 'ok' -or $Version -eq 'dev') {
    throw 'Live smoke requires an HTTPS URL, healthy storage and a commit SHA if -Version is supplied.'
}

Add-Type -AssemblyName System.Net.Http
if (!$Local) { . "$PSScriptRoot/../../infra/policy/tls-posture.ps1" }
$docsPaths = @('/api/openapi/v3.json', '/api/openapi/v2.json', '/api/openapi/v3.yaml',
    '/api/swagger.json', '/api/swagger.yaml', '/api/swagger/ui', '/api/oauth2-redirect.html')
$pagePaths = @('/api/account-deletion', '/api/privacy')
$origin = $BaseUrl.GetLeftPart([UriPartial]::Authority)
$healthUrl = "$origin/api/health"
$expectedStatus = if ($Expect -eq 'ok') { 200 } else { 503 }
$expectedStorage = if ($Expect -eq 'ok') { 'ok' } else { 'unavailable' }

function Get-ReplyHeader {
    param([Net.Http.HttpResponseMessage] $Reply, [string] $Name)

    $values = $null
    if ($Reply.Headers.TryGetValues($Name, [ref] $values)) { return $values -join ', ' }
    return ''
}

function Invoke-HealthRequest {
    param([string] $Method, [string] $Url, [int] $TimeoutMilliseconds = 30000)

    $request = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::new($Method), $Url)
    $request.Headers.ConnectionClose = $true
    $deadline = [Threading.CancellationTokenSource]::new($TimeoutMilliseconds)
    try {
        $elapsed = [Diagnostics.Stopwatch]::StartNew()
        $reply = $client.SendAsync($request, $deadline.Token).GetAwaiter().GetResult()
        try {
            $body = $reply.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            return @{
                Status = [int] $reply.StatusCode
                Body = $body
                MediaType = $reply.Content.Headers.ContentType.MediaType
                NoStore = $reply.Headers.CacheControl.NoStore
                CacheControl = "$($reply.Headers.CacheControl)"
                SecurityPolicy = Get-ReplyHeader $reply 'Content-Security-Policy'
                ContentTypeOptions = Get-ReplyHeader $reply 'X-Content-Type-Options'
                ReferrerPolicy = Get-ReplyHeader $reply 'Referrer-Policy'
                Cookie = Get-ReplyHeader $reply 'Set-Cookie'
                Location = $reply.Headers.Location
                Milliseconds = $elapsed.Elapsed.TotalMilliseconds
            }
        }
        finally {
            $reply.Dispose()
        }
    }
    finally {
        $deadline.Dispose()
        $request.Dispose()
    }
}

function Assert-HealthResponse {
    param($Reply)

    if ($Reply.Status -ne $expectedStatus) {
        throw "Expected HTTP $expectedStatus; received HTTP $($Reply.Status)."
    }
    if ($Reply.MediaType -ne 'application/json' -or !$Reply.NoStore) {
        throw 'Health must return application/json and Cache-Control: no-store.'
    }
    $document = $null
    try {
        # Enumerate before looking up values: JSON property lookup alone keeps the last duplicate.
        $document = [Text.Json.JsonDocument]::Parse($Reply.Body)
        $fields = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::Ordinal)
        foreach ($field in $document.RootElement.EnumerateObject()) {
            $fields.Add($field.Name, $field.Value.GetString())
        }
    }
    catch { throw 'Health did not return a unique JSON object of strings.' }
    finally { if ($document) { $document.Dispose() } }
    # A JSON field named Count shadows a PowerShell dictionary's Count property.
    if ($fields.psbase.Count -ne 3 -or !$fields.ContainsKey('status') -or !$fields.ContainsKey('storage') -or
        !$fields.ContainsKey('version') -or ![StringComparer]::Ordinal.Equals($fields['status'], $Expect) -or
        ![StringComparer]::Ordinal.Equals($fields['storage'], $expectedStorage) -or
        ($Version -and ![StringComparer]::Ordinal.Equals($fields['version'], $Version)) -or
        (!$Version -and $fields['version'] -cnotmatch '\A(?:[0-9a-f]{40}|[0-9a-f]{64})\z')) {
        throw 'Health returned an unexpected status, storage state, version or JSON field.'
    }
}

function Get-HealthClock { [Diagnostics.Stopwatch]::StartNew() }

function Wait-HealthBackoff {
    param([int] $Milliseconds)
    Start-Sleep -Milliseconds $Milliseconds
}

function Wait-ForHealth {
    param([int] $Budget)

    $timer = Get-HealthClock
    $backoff = 250
    $lastResult = 'no response'
    $healthyReply = $false
    do {
        $remaining = $budget - $timer.ElapsedMilliseconds
        if ($remaining -le 0) { break }
        try {
            $reply = Invoke-HealthRequest -Method GET -Url $healthUrl -TimeoutMilliseconds ([Math]::Min(30000, $remaining))
            $lastResult = "HTTP $($reply.Status)"
            if ($timer.ElapsedMilliseconds -ge $Budget) { break }
            if ($reply.Status -eq $expectedStatus) {
                try {
                    Assert-HealthResponse $reply
                    $healthyReply = $true
                    break
                }
                catch {
                    if ($Local) { throw }
                }
            }
        }
        catch [Net.Http.HttpRequestException], [Threading.Tasks.TaskCanceledException] {
            Write-Verbose 'Health request failed; retaining the last HTTP status.'
        }
        $remaining = $budget - $timer.ElapsedMilliseconds
        if ($remaining -le 0) { break }
        Wait-HealthBackoff -Milliseconds ([Math]::Min($backoff, $remaining))
        $backoff = [Math]::Min(4000, $backoff * 2)
    } while ($true)
    if (!$healthyReply) {
        throw "GET /api/health did not return HTTP $expectedStatus within $($budget / 1000) seconds. Last result: $lastResult."
    }
    Write-Information "GET /api/health: HTTP $expectedStatus, status $Expect, storage $expectedStorage, version and no-store verified."
}

function Assert-HiddenDocumentation {
    foreach ($path in $docsPaths) {
        $reply = Invoke-HealthRequest GET "$origin$path"
        if ($reply.Status -ne 404 -or $reply.Body.Trim() -cnotin @('', 'Not Found')) {
            throw 'A documentation route did not return a content-free 404.'
        }
    }
    Assert-HealthResponse (Invoke-HealthRequest GET $healthUrl)
}

function Format-Median {
    param([double[]] $Times)

    $sorted = @($Times | Sort-Object)
    if ($sorted.Count -eq 0) { return 'n/a' }
    $middle = ($sorted[[Math]::Floor(($sorted.Count - 1) / 2)] + $sorted[[Math]::Ceiling(($sorted.Count - 1) / 2)]) / 2
    return $middle.ToString('F1', [Globalization.CultureInfo]::InvariantCulture)
}

function Write-Summary {
    param([string] $Summary)

    Write-Information $Summary
    if ($env:GITHUB_STEP_SUMMARY) {
        Add-Content -LiteralPath $env:GITHUB_STEP_SUMMARY -Value $Summary -Encoding utf8
    }
}

function Assert-AnonymousRefused {
    param([string] $Method, [string] $Path, [string] $Name)

    $times = foreach ($call in 1..10) {
        $reply = Invoke-HealthRequest $Method "$origin$Path"
        if ($reply.Status -ne 401 -or $reply.Body -cne '') {
            throw "Anonymous $Method $Path call $call must return HTTP 401 with an empty body; received HTTP $($reply.Status)."
        }
        $reply.Milliseconds
    }
    Write-Summary "$Name latency after deployment (10 anonymous calls, reported only): median $(Format-Median $times) ms."
}

function Assert-PageResponse {
    param($Reply, [string] $Call)

    if ($Reply.Status -ne 200) {
        throw "$Call must return HTTP 200; received HTTP $($Reply.Status)."
    }
    if ($Reply.MediaType -cne 'text/html' -or $Reply.CacheControl -cne 'public, max-age=3600' -or
        $Reply.SecurityPolicy -cne "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'" -or
        $Reply.ContentTypeOptions -cne 'nosniff' -or $Reply.ReferrerPolicy -cne 'no-referrer' -or $Reply.Cookie) {
        throw "$Call returned unexpected page headers."
    }
}

function Assert-PublicPages {
    if (!$ContactEmail) { throw 'ContactEmail is required to check the public pages.' }
    $link = ">$([Net.WebUtility]::HtmlEncode($ContactEmail))</a>"
    foreach ($path in $pagePaths) {
        $times = foreach ($call in 1..10) {
            $reply = Invoke-HealthRequest GET "$origin$path"
            Assert-PageResponse $reply "GET $path"
            if (!$reply.Body.Contains($link) -or $reply.Body -match '<(form|script)') {
                throw "GET $path must show the configured contact address and no form or script."
            }
            $reply.Milliseconds
        }
        Write-Summary "Page $path latency (10 calls, reported only): median $(Format-Median $times) ms."
        Assert-PageResponse (Invoke-HealthRequest HEAD "$origin$path") "HEAD $path"
        $post = Invoke-HealthRequest POST "$origin$path"
        if ($post.Status -notin @(404, 405)) {
            throw "POST $path must return HTTP 404 or 405; received HTTP $($post.Status)."
        }
    }
}

function Invoke-HealthSmoke {
    $script:phase = 'health confirmation'
    Wait-ForHealth -Budget $(if ($Local) { 10000 } else { 180000 })

    if (!$Local) {
        # Instances of the previous version can still answer for a while after a publish, and Azure gives no
        # signal when they are gone. A route the previous version did not have returns 404 there.
        Wait-HealthBackoff -Milliseconds 60000

        $script:phase = 'latency sample'
        $times = [Collections.Generic.List[double]]::new()
        $failed = 0
        foreach ($call in 1..10) {
            try {
                $reply = Invoke-HealthRequest GET $healthUrl
                Assert-HealthResponse $reply
                $times.Add($reply.Milliseconds)
            }
            catch { $failed++ }
        }
        $maximum = 'n/a'
        if ($times.Count -gt 0) {
            $maximum = ($times | Measure-Object -Maximum).Maximum.ToString('F1', [Globalization.CultureInfo]::InvariantCulture)
        }
        Write-Summary "Health latency after deployment (10 calls, reported only): median $(Format-Median $times) ms, maximum $maximum ms, timed out or failed $failed."

        $script:phase = 'anonymous account calls'
        Assert-AnonymousRefused GET /api/me 'Who am I'

        $script:phase = 'anonymous sync calls'
        Assert-AnonymousRefused POST /api/sync/push 'Sync push'
        Assert-AnonymousRefused GET /api/sync/pull 'Sync pull'

        $script:phase = 'anonymous deletion calls'
        Assert-AnonymousRefused POST /api/account/deletion 'Account deletion'

        $script:phase = 'plain HTTP redirect'
        $httpUrl = [UriBuilder]::new($healthUrl)
        $httpUrl.Scheme = 'http'
        $httpUrl.Port = 80
        $redirect = Invoke-HealthRequest GET $httpUrl.Uri.AbsoluteUri
        if ($redirect.Status -notin @(301, 302, 303, 307, 308) -or
            !$redirect.Location.IsAbsoluteUri -or $redirect.Location.AbsoluteUri -cne $healthUrl -or
            $redirect.MediaType -eq 'application/json' -or $redirect.Body -match '"(status|storage|version)"\s*:') {
            throw 'Plain HTTP must redirect to the HTTPS health URL without serving the health payload.'
        }
        Write-Information 'Plain HTTP redirects to HTTPS without a health body.'
        foreach ($path in $pagePaths) {
            $httpUrl.Path = $path
            $redirect = Invoke-HealthRequest GET $httpUrl.Uri.AbsoluteUri
            if ($redirect.Status -notin @(301, 302, 303, 307, 308) -or
                !$redirect.Location.IsAbsoluteUri -or $redirect.Location.AbsoluteUri -cne "$origin$path" -or
                $redirect.Body -match '<h1') {
                throw "Plain HTTP must redirect to the HTTPS URL of $path without serving the page."
            }
        }

        $script:phase = 'TLS posture'
        Assert-TransportPosture $healthUrl
        $script:phase = 'hidden documentation routes'
        Assert-HiddenDocumentation
    }

    $script:phase = 'public pages'
    Assert-PublicPages
    Write-Information 'Both public pages show the contact address with their headers and refuse POST.'

    $script:phase = 'POST and unknown route'
    $post = Invoke-HealthRequest POST $healthUrl
    if ($post.Status -notin @(404, 405)) {
        throw "POST /api/health must return HTTP 404 or 405; received HTTP $($post.Status)."
    }
    Assert-HealthResponse (Invoke-HealthRequest GET $healthUrl)
    $unknown = Invoke-HealthRequest GET "$origin/api/__denz_health_smoke_missing__"
    if ($unknown.Status -ne 404 -or $unknown.Body.Trim() -cnotin @('', 'Not Found')) {
        throw 'An unknown API route must return HTTP 404 without internal detail.'
    }
    Write-Information 'POST is not served; unknown API routes return 404 without internal detail.'
}

if ($MyInvocation.InvocationName -eq '.') { return }

$handler = [Net.Http.HttpClientHandler]::new()
$handler.AllowAutoRedirect = $false
$handler.UseProxy = $false
$handler.UseCookies = $false
$client = [Net.Http.HttpClient]::new($handler)
$client.MaxResponseContentBufferSize = 65536
try {
    try { Invoke-HealthSmoke }
    catch {
        $cause = $_.Exception
        while ($cause.InnerException) { $cause = $cause.InnerException }
        $kind = if ($cause -is [Management.Automation.RuntimeException]) { '' } else { "$($cause.GetType().Name): " }
        $text = (("$kind$($cause.Message)") -replace '[^A-Za-z0-9 .,:;/()_%''-]', ' ') -replace ' {2,}', ' '
        if ($text.Length -gt 200) { $text = $text.Substring(0, 200) }
        throw "[$script:phase] $text"
    }
}
finally {
    $client.Dispose()
}
