#Requires -Version 7.4
$ErrorActionPreference = 'Stop'
$revision = 'd' * 64
$base = 'https://health.invalid'

function Test-HealthSmoke {
    param([string] $Case, [string] $Expected, [scriptblock] $Mutate)

    . "$PSScriptRoot/smoke-health.ps1" -BaseUrl $base -Version $revision
    $fixture = @{
        warm = @(5000.0, 1.0, 999.9, 2.0, 1001.0, 3.0, 1000.1, 1002.0, 4.0, 1003.0)
        status = 200; version = $revision; storage = 'ok'; noStore = $true
        http = 301; location = [uri] "$base/api/health"; body = ''
        hidden = 404; content = ''; post = 405; unknown = 404
        gets = 0; tls = 0; posts = 0; docs = [Collections.Generic.List[string]]::new()
    }
    & $Mutate
    function Invoke-HealthRequest {
        param($Method, $Url, $TimeoutMilliseconds)
        if ($TimeoutMilliseconds -gt 10000) { throw 'Excessive timeout.' }
        if ($Method -eq 'POST' -and $Url -ceq "$base/api/health") {
            $fixture.posts++
            return @{ Status = $fixture.post }
        }
        if ($Method -ne 'GET') { throw 'Unexpected method.' }
        if ($Url -ceq "$base/api/health") {
            $fixture.gets++
            $warm = $fixture.gets -in 2..11
            $item = @{ Status = 200; MediaType = 'application/json'; NoStore = $true; Milliseconds = 99999.0 }
            $state = @{ status = 'ok'; storage = 'ok'; version = $revision }
            if ($warm) {
                $item.Milliseconds = $fixture.warm[$fixture.gets - 2]
                $item.Status = $fixture.status
                $item.NoStore = $fixture.noStore
                $state.version = $fixture.version
                $state.storage = $fixture.storage
            }
            $item.Body = ConvertTo-Json $state -Compress
            return $item
        }
        if ($Url -ceq 'http://health.invalid/api/health') {
            return @{ Status = $fixture.http; Location = $fixture.location; Body = $fixture.body }
        }
        if ($Url -ceq "$base/api/__denz_health_smoke_missing__") { return @{ Status = $fixture.unknown; Body = '' } }
        if (!$Url.StartsWith("$base/api/")) { throw 'Unexpected destination.' }
        $fixture.docs.Add($Url.Substring($base.Length))
        return @{ Status = $fixture.hidden; Body = $fixture.content }
    }
    function Assert-TransportPosture {
        param($Url)
        if ($Url -cne "$base/api/health") { throw 'Wrong TLS target.' }
        $fixture.tls++
    }

    $file = [IO.Path]::GetTempFileName()
    $original = $env:GITHUB_STEP_SUMMARY
    $env:GITHUB_STEP_SUMMARY = $file
    $message = ''
    try {
        try { Invoke-HealthSmoke 6>$null }
        catch { $message = $_.Exception.Message }
        $summary = [IO.File]::ReadAllText($file)
    }
    finally {
        $env:GITHUB_STEP_SUMMARY = $original
        Remove-Item -LiteralPath $file
    }
    if (($Expected -and !$message.Contains($Expected)) -or (!$Expected -and $message) -or
        "$message$summary" -match 'fixture-private') { throw "${Case}: incorrect smoke verdict: $message" }
    if (!$Expected) {
        $routes = @('/api/openapi/v3.json', '/api/openapi/v2.json', '/api/openapi/v3.yaml',
            '/api/swagger.json', '/api/swagger.yaml', '/api/swagger/ui', '/api/oauth2-redirect.html')
        if ($fixture.gets -ne 13 -or $fixture.posts -ne 1 -or $fixture.tls -ne 1 -or
            (Compare-Object $routes $fixture.docs -CaseSensitive) -or
            $summary.Trim() -cne 'Warm GET /api/health: median 1000.0 ms over 10 requests (budget: 1,000 ms).') {
            throw 'Incorrect calls, hidden routes or warm median.'
        }
    }
    if ($Case -eq 'over budget' -and ($fixture.gets -ne 11 -or $summary -notmatch 'median 1000.1 ms')) {
        throw 'Missing failing latency measurement.'
    }
    Write-Output "Passed: $Case"
}

Test-HealthSmoke 'ten warm calls, median boundary, redirect and hidden routes' '' {}
Test-HealthSmoke 'POST 404' '' { $fixture.post = 404 }
Test-HealthSmoke 'over budget' 'latency exceeded' { $fixture.warm[6] = 1000.3 }
Test-HealthSmoke 'stale warm SHA' 'unexpected status' { $fixture.version = 'fixture-private' }
Test-HealthSmoke 'warm storage degraded' 'unexpected status' { $fixture.storage = 'unavailable' }
Test-HealthSmoke 'warm failure' 'received HTTP 503' { $fixture.status = 503 }
Test-HealthSmoke 'cached health' 'no-store' { $fixture.noStore = $false }
Test-HealthSmoke 'HTTP health served' 'Plain HTTP' { $fixture.http = 200 }
Test-HealthSmoke 'HTTP health body' 'Plain HTTP' { $fixture.body = '{"storage":"ok"}' }
Test-HealthSmoke 'other redirect' 'Plain HTTP' { $fixture.location = [uri] 'https://other.invalid/api/health' }
Test-HealthSmoke 'docs served' 'documentation route' { $fixture.hidden = 200 }
Test-HealthSmoke 'docs content on 404' 'documentation route' { $fixture.content = 'fixture-private' }
Test-HealthSmoke 'POST accepted' 'POST /api/health' { $fixture.post = 200 }
Test-HealthSmoke 'unknown served' 'unknown API route' { $fixture.unknown = 200 }

function Test-HealthJson {
    . "$PSScriptRoot/smoke-health.ps1" -BaseUrl $base -Version $revision
    $valid = '{"version":"' + $revision + '","storage":"ok","status":"ok"}'
    $reply = @{ Status = 200; MediaType = 'application/json'; NoStore = $true; Body = $valid }
    Assert-HealthResponse $reply
    $invalid = [ordered] @{
        'duplicate version' = $valid.Replace('{', '{"version":"fixture-private",')
        'escaped duplicate storage' = $valid.Replace('{', '{"stor\u0061ge":"unavailable",')
        'duplicate status' = $valid.Replace('}', ',"status":"ok"}')
        'case variant' = $valid.Replace('storage', 'Storage')
        'extra field' = $valid.Replace('}', ',"other":"fixture-private"}')
        'shadowed count' = $valid.Replace('}', ',"Count":"3"}')
        'missing field' = $valid.Replace(',"status":"ok"', '')
        'singleton array' = "[$valid]"
        'trailing comma' = $valid.Replace('}', ',}')
        'comment' = "/*fixture-private*/$valid"
        'multiple documents' = "$valid$valid"
        'non-string' = $valid.Replace('"ok"', 'true')
        'null' = $valid.Replace('"ok"', 'null')
        'NUL field name' = $valid.Replace('storage', 'stor\u0000age')
        'NUL status' = $valid.Replace('"status":"ok"', '"status":"o\u0000k"')
        'NUL storage' = $valid.Replace('"storage":"ok"', '"storage":"o\u0000k"')
        'NUL SHA' = $valid.Replace($revision, ('\u0000' + $revision))
        'uppercase SHA' = $valid.Replace($revision, $revision.ToUpperInvariant())
    }
    foreach ($name in $invalid.Keys) {
        $reply.Body = $invalid[$name]
        $message = ''
        try { Assert-HealthResponse $reply }
        catch { $message = $_.Exception.Message }
        if ($message -notmatch '^Health (did not return|returned an unexpected)' -or $message.Contains('fixture-private')) {
            throw "Incorrect JSON verdict or private output: $name."
        }
        Write-Output "Passed: strict JSON rejects $name"
    }
}
Test-HealthJson

function Test-RetryWindow {
    param([switch] $Recover, [switch] $Late)

    . "$PSScriptRoot/smoke-health.ps1" -BaseUrl $base -Version $revision
    $attempts = [Collections.Generic.List[int]]::new()
    $clock = @{ ElapsedMilliseconds = 0 }
    function Get-HealthClock { $clock }
    function Wait-HealthBackoff {
        param([int] $Milliseconds)
        if ($Milliseconds -le 0) { throw 'Invalid delay.' }
        $clock.ElapsedMilliseconds += $Milliseconds
    }
    function Invoke-HealthRequest {
        param($Method, $Url, $TimeoutMilliseconds)
        if ($Method -cne 'GET' -or $Url -cne "$base/api/health") { throw 'Unexpected probe.' }
        $attempts.Add($TimeoutMilliseconds)
        if ($attempts.Count -eq 1) { return @{ Status = 503 } }
        if ($Late) { $clock.ElapsedMilliseconds += $TimeoutMilliseconds }
        elseif (!$Recover) { throw [Net.Http.HttpRequestException]::new('fixture-private') }
        return @{ Status = 200; MediaType = 'application/json'; NoStore = $true
            Body = '{"status":"ok","storage":"ok","version":"' + $revision + '"}' }
    }
    $failure = ''
    try { Wait-ForHealth -Budget 600 6>$null }
    catch { $failure = $_.Exception.Message }
    $last = if ($Late) { 200 } else { 503 }
    if (($attempts -join ',') -ne '600,350' -or ($Recover -and $failure) -or
        (!$Recover -and ($clock.ElapsedMilliseconds -ne 600 -or !$failure.EndsWith("Last result: HTTP $last.")))) {
        throw 'Incorrect retry deadline or last HTTP status.'
    }
    Write-Output "Passed: retry expiry and recovery (recover=$Recover, late=$Late)"
}
Test-RetryWindow
Test-RetryWindow -Recover
Test-RetryWindow -Late
