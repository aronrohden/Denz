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
        meStatus = 401; meBody = ''; meTimes = @(70.0, 10.0, 60.0, 20.0, 50.0, 30.0, 40.0, 80.0, 90.0, 100.0); badCall = 1; mes = 0
        syncs = [Collections.Generic.List[string]]::new(); syncStatus = 401; gets = 0; tls = 0; posts = 0; docs = [Collections.Generic.List[string]]::new()
        waits = [Collections.Generic.List[string]]::new()
        contact = 'contact@health.invalid'; shown = 'contact@health.invalid'; deletionStatus = 401
        pageStatus = 200; privacyStatus = 200; headStatus = 200; pagePost = 405; pageHttp = 301; pageExtra = ''
        pageHeaders = @{
            MediaType = 'text/html'; CacheControl = 'public, max-age=3600'; ContentTypeOptions = 'nosniff'
            ReferrerPolicy = 'no-referrer'; Cookie = ''
            SecurityPolicy = "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
        }
        pages = [Collections.Generic.List[string]]::new()
    }
    & $Mutate
    $ContactEmail = $fixture.contact
    function Invoke-HealthRequest {
        param($Method, $Url, $TimeoutMilliseconds)
        if ($TimeoutMilliseconds -gt 30000) { throw 'Excessive timeout.' }
        if ($Method -eq 'POST' -and $Url -ceq "$base/api/health") {
            $fixture.posts++
            return @{ Status = $fixture.post }
        }
        if ($Url -ceq "$base/api/sync/push" -or $Url -ceq "$base/api/sync/pull") {
            $fixture.syncs.Add("$Method $($Url.Substring($base.Length))")
            return @{ Status = $fixture.syncStatus; Body = ''; Milliseconds = if ($Method -eq 'POST') { 12.0 } else { 8.0 } }
        }
        if ($Url -ceq "$base/api/account/deletion") {
            $fixture.syncs.Add("$Method /api/account/deletion")
            return @{ Status = $fixture.deletionStatus; Body = ''; Milliseconds = 16.0 }
        }
        $path = ([uri] $Url).AbsolutePath
        if ($path -cin '/api/account-deletion', '/api/privacy') {
            if ($Url -ceq "http://health.invalid$path") {
                return @{ Status = $fixture.pageHttp; Location = [uri] "$base$path"; Body = '' }
            }
            if ($Url -cne "$base$path") { throw 'Unexpected destination.' }
            $fixture.pages.Add("$Method $path")
            if ($Method -eq 'POST') { return @{ Status = $fixture.pagePost } }
            $reply = $fixture.pageHeaders.Clone()
            $reply.Status = if ($Method -eq 'HEAD') { $fixture.headStatus }
            elseif ($path -ceq '/api/privacy') { $fixture.privacyStatus } else { $fixture.pageStatus }
            $reply.Body = if ($Method -eq 'HEAD') { '' } else { "<a href=`"mailto:x`">$($fixture.shown)</a>$($fixture.pageExtra)" }
            $reply.Milliseconds = if ($path -ceq '/api/privacy') { 6.0 } else { 4.0 }
            return $reply
        }
        if ($Method -ne 'GET') { throw 'Unexpected method.' }
        if ($Url -ceq "$base/api/health") {
            $fixture.gets++
            $warm = $fixture.gets -in 2..11
            $item = @{ Status = 200; MediaType = 'application/json'; NoStore = $true; Milliseconds = 99999.0 }
            $state = @{ status = 'ok'; storage = 'ok'; version = $revision }
            if ($warm) {
                $sample = $fixture.warm[$fixture.gets - 2]
                if ($sample -lt 0) { throw [Threading.Tasks.TaskCanceledException]::new('fixture-private') }
                $item.Milliseconds = $sample
                $item.Status = $fixture.status
                $item.NoStore = $fixture.noStore
                $state.version = $fixture.version
                $state.storage = $fixture.storage
            }
            $item.Body = ConvertTo-Json $state -Compress
            return $item
        }
        if ($Url -ceq "$base/api/me") {
            $sample = $fixture.meTimes[$fixture.mes]
            $fixture.mes++
            if ($sample -lt 0) { throw [Threading.Tasks.TaskCanceledException]::new('fixture timeout') }
            $bad = $fixture.mes -ge $fixture.badCall
            return @{
                Status = if ($bad) { $fixture.meStatus } else { 401 }
                Body = if ($bad) { $fixture.meBody } else { '' }
                Milliseconds = $sample
            }
        }
        if ($Url -ceq 'http://health.invalid/api/health') {
            return @{ Status = $fixture.http; Location = $fixture.location; Body = $fixture.body }
        }
        if ($Url -ceq "$base/api/__denz_health_smoke_missing__") { return @{ Status = $fixture.unknown; Body = '' } }
        if (!$Url.StartsWith("$base/api/")) { throw 'Unexpected destination.' }
        $fixture.docs.Add($Url.Substring($base.Length))
        return @{ Status = $fixture.hidden; Body = $fixture.content }
    }
    function Wait-HealthBackoff {
        param([int] $Milliseconds)
        $fixture.waits.Add("$Milliseconds after $($fixture.gets) health, $($fixture.mes + $fixture.syncs.Count) protected")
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
        $expectedSummary = if ($fixture.summary) { $fixture.summary } else { 'Health latency after deployment (10 calls, reported only): median 1000.0 ms, maximum 5000.0 ms, timed out or failed 0.' }
        $expectedSummary = if ($fixture.summary) { $fixture.summary } else { 'Health latency after deployment (10 calls, reported only): median 1000.0 ms, maximum 5000.0 ms, timed out or failed 0.' }
        $meSummary = if ($fixture.meSummary) { $fixture.meSummary } else { 'Who am I latency after deployment (10 anonymous calls, reported only): median 55.0 ms.' }
        $syncCalls = @('POST /api/sync/push') * 10 + @('GET /api/sync/pull') * 10 + @('POST /api/account/deletion') * 10
        $pageCalls = foreach ($path in '/api/account-deletion', '/api/privacy') {
            @("GET $path") * 10 + @("HEAD $path", "POST $path")
        }
        $pageSummary = "Account deletion latency after deployment (10 anonymous calls, reported only): median 16.0 ms.`n" +
            "Page /api/account-deletion latency (10 calls, reported only): median 4.0 ms.`n" +
            'Page /api/privacy latency (10 calls, reported only): median 6.0 ms.'
        $syncSummary = "Sync push latency after deployment (10 anonymous calls, reported only): median 12.0 ms.`n" +
            'Sync pull latency after deployment (10 anonymous calls, reported only): median 8.0 ms.'
        if ($fixture.gets -ne 13 -or $fixture.mes -ne 10 -or $fixture.posts -ne 1 -or $fixture.tls -ne 1 -or
            (Compare-Object $routes $fixture.docs -CaseSensitive) -or
            ($fixture.waits -join ',') -cne '60000 after 1 health, 0 protected' -or
            ($fixture.syncs -join ',') -cne ($syncCalls -join ',') -or
            ($fixture.pages -join ',') -cne ($pageCalls -join ',') -or
            ($summary.Trim() -split '\r?\n' -join "`n") -cne "$expectedSummary`n$meSummary`n$syncSummary`n$pageSummary") {
            throw 'Incorrect calls, hidden routes or warm median.'
        }
    }
    Write-Output "Passed: $Case"
}

Test-HealthSmoke 'ten warm calls, median boundary, redirect and hidden routes' '' {}
Test-HealthSmoke 'POST 404' '' { $fixture.post = 404 }
Test-HealthSmoke 'slow samples are reported, not gated' '' {
    $fixture.warm = @(30000.0, 25000.0, 20000.0, 15000.0, 10000.0, 9000.0, 8000.0, 7000.0, 6000.0, 5000.0)
    $fixture.summary = 'Health latency after deployment (10 calls, reported only): median 9500.0 ms, maximum 30000.0 ms, timed out or failed 0.'
}
Test-HealthSmoke 'timed-out samples are counted, not gated' '' {
    $fixture.warm = @(-1.0, 1.0, -1.0, 2.0, 3.0, -1.0, 4.0, 5.0, -1.0, 6.0)
    $fixture.summary = 'Health latency after deployment (10 calls, reported only): median 3.5 ms, maximum 6.0 ms, timed out or failed 4.'
}
Test-HealthSmoke 'every sample times out' '' {
    $fixture.warm = @(-1.0) * 10
    $fixture.summary = 'Health latency after deployment (10 calls, reported only): median n/a ms, maximum n/a ms, timed out or failed 10.'
}
Test-HealthSmoke 'stale SHA in samples is counted, not gated' '' {
    $fixture.version = 'fixture-private'
    $fixture.summary = 'Health latency after deployment (10 calls, reported only): median n/a ms, maximum n/a ms, timed out or failed 10.'
}
Test-HealthSmoke 'degraded storage in samples is counted, not gated' '' {
    $fixture.storage = 'unavailable'
    $fixture.summary = 'Health latency after deployment (10 calls, reported only): median n/a ms, maximum n/a ms, timed out or failed 10.'
}
Test-HealthSmoke 'HTTP 503 in samples is counted, not gated' '' {
    $fixture.status = 503
    $fixture.summary = 'Health latency after deployment (10 calls, reported only): median n/a ms, maximum n/a ms, timed out or failed 10.'
}
Test-HealthSmoke 'cached health in samples is counted, not gated' '' {
    $fixture.noStore = $false
    $fixture.summary = 'Health latency after deployment (10 calls, reported only): median n/a ms, maximum n/a ms, timed out or failed 10.'
}
Test-HealthSmoke 'slow anonymous account calls are reported, not gated' '' {
    $fixture.meTimes = @(29000.0) * 10
    $fixture.meSummary = 'Who am I latency after deployment (10 anonymous calls, reported only): median 29000.0 ms.'
}
foreach ($status in 200, 403, 404, 500) {
    Test-HealthSmoke "anonymous account call answered $status" "call 1 must return HTTP 401 with an empty body; received HTTP $status." { $fixture.meStatus = $status }
}
Test-HealthSmoke 'anonymous account call with a body' 'call 1 must return HTTP 401 with an empty body' { $fixture.meBody = 'fixture-private' }
Test-HealthSmoke 'anonymous account call with a whitespace body' 'call 1 must return HTTP 401 with an empty body' { $fixture.meBody = ' ' }
Test-HealthSmoke 'only the tenth anonymous account call is served' 'call 10 must return HTTP 401' {
    $fixture.meStatus = 200
    $fixture.badCall = 10
}
Test-HealthSmoke 'anonymous account call times out' 'fixture timeout' { $fixture.meTimes = @(-1.0) * 10 }
foreach ($status in 200, 404) {
    Test-HealthSmoke "anonymous sync call answered $status" "Anonymous POST /api/sync/push call 1 must return HTTP 401 with an empty body; received HTTP $status." { $fixture.syncStatus = $status }
}
foreach ($status in 200, 400, 404) {
    Test-HealthSmoke "anonymous deletion call answered $status" "Anonymous POST /api/account/deletion call 1 must return HTTP 401 with an empty body; received HTTP $status." { $fixture.deletionStatus = $status }
}
Test-HealthSmoke 'missing account deletion page' 'GET /api/account-deletion must return HTTP 200; received HTTP 404.' { $fixture.pageStatus = 404 }
Test-HealthSmoke 'missing privacy page' 'GET /api/privacy must return HTTP 200; received HTTP 404.' { $fixture.privacyStatus = 404 }
Test-HealthSmoke 'unconfigured page' 'GET /api/account-deletion must return HTTP 200; received HTTP 503.' { $fixture.pageStatus = 503 }
Test-HealthSmoke 'another contact address on a page' 'must show the configured contact address' { $fixture.shown = 'other@health.invalid' }
Test-HealthSmoke 'contact address in another casing' 'must show the configured contact address' { $fixture.shown = 'Contact@health.invalid' }
Test-HealthSmoke 'no configured address given' 'ContactEmail is required' { $fixture.contact = '' }
Test-HealthSmoke 'form on a page' 'no form or script' { $fixture.pageExtra = '<form></form>' }
Test-HealthSmoke 'script on a page' 'no form or script' { $fixture.pageExtra = '<script></script>' }
foreach ($header in 'MediaType', 'CacheControl', 'SecurityPolicy', 'ContentTypeOptions', 'ReferrerPolicy', 'Cookie') {
    Test-HealthSmoke "unexpected page $header" 'returned unexpected page headers' { $fixture.pageHeaders[$header] = 'fixture-private' }
}
Test-HealthSmoke 'HEAD refused' 'HEAD /api/account-deletion must return HTTP 200' { $fixture.headStatus = 404 }
Test-HealthSmoke 'page POST accepted' 'POST /api/account-deletion must return HTTP 404 or 405' { $fixture.pagePost = 200 }
Test-HealthSmoke 'page served over HTTP' 'HTTPS URL of /api/account-deletion' { $fixture.pageHttp = 200 }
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

function Test-LiveWindow {
    . "$PSScriptRoot/smoke-health.ps1" -BaseUrl $base -Version $revision
    $seen = @{ Budget = 0; Timeout = 0 }
    function Wait-ForHealth { param([int] $Budget) $seen.Budget = $Budget; throw 'stop after budget' }
    try { Invoke-HealthSmoke 6>$null } catch { if ($_.Exception.Message -cne 'stop after budget') { throw } }
    if ($seen.Budget -ne 180000) { throw 'The live reachability window must be 180 seconds.' }

    Remove-Item function:Wait-ForHealth
    . "$PSScriptRoot/smoke-health.ps1" -BaseUrl $base -Version $revision
    function Invoke-HealthRequest {
        param($Method, $Url, $TimeoutMilliseconds)
        $seen.Timeout = $TimeoutMilliseconds
        return @{ Status = 200; MediaType = 'application/json'; NoStore = $true
            Body = '{"status":"ok","storage":"ok","version":"' + $revision + '"}' }
    }
    Wait-ForHealth -Budget 180000 6>$null
    if ($seen.Timeout -ne 30000) { throw 'Each live request must be limited to 30 seconds.' }
    Write-Output 'Passed: 180 s reachability window and 30 s per-request limit'
}
Test-LiveWindow

function Test-FailureNamesCheck {
    $script = "$PSScriptRoot/smoke-health.ps1"
    $env:SMOKE_HEALTH_SCRIPT = $script
    $output = & pwsh -NoProfile -Command 'try { & $env:SMOKE_HEALTH_SCRIPT -BaseUrl http://127.0.0.1:1 -Local; "NO FAILURE" } catch { "MESSAGE:" + $_.Exception.Message }' 2>&1 | Out-String
    if ($output.Trim() -cne 'MESSAGE:[health confirmation] GET /api/health did not return HTTP 200 within 10 seconds. Last result: no response.') {
        throw "The failure must name the failing check and last result: $output"
    }    $workflow = [IO.File]::ReadAllText("$PSScriptRoot/../../.github/workflows/deploy-dev.yml")
    if ($workflow -notmatch "-cmatch '(?<pattern>[^'\r\n]*(?:''[^'\r\n]*)*)'\) \{\r?\n\s+throw ""Deployment health check failed: ") { throw 'Workflow does not print the failing check.' }
    $pattern = $Matches['pattern'].Replace("''", "'")
    $message = '[health confirmation] GET /api/health did not return HTTP 200 within 180 seconds. Last result: HTTP 503.'
    if ($message -cnotmatch $pattern -or "[x] fixture`nprivate" -cmatch $pattern -or ('[x] ' + ('a' * 241)) -cmatch $pattern) {
        throw 'The workflow allowlist accepts or rejects the wrong messages.'
    }
    $source = [IO.File]::ReadAllText("$PSScriptRoot/smoke-health.ps1")
    $found = $source -match '(?m)^\s*\$text = (?<sanitize>[^\r\n]+)'
    $sanitize = $Matches['sanitize']
    if (!$found -or $source -notmatch '(?m)^\s*if \(\$text\.Length -gt 200\) \{ \$text = \$text\.Substring\(0, 200\) \}') {
        throw 'The smoke script does not sanitize its failure message.'
    }
    $kind = 'SocketException: '
    $cause = [pscustomobject] @{ Message = "bad`r`n::error::x `"quoted`" caf$([char]0xE9) $('a' * 400)" }
    Invoke-Expression "`$text = $sanitize"
    if ($text.Length -gt 200) { $text = $text.Substring(0, 200) }
    if ("[latency sample] $text" -cnotmatch $pattern -or $text.Contains('"') -or $text -match '[\r\n]') {
        throw 'A hostile exception message must be cleaned into the workflow allowlist.'
    }
    Write-Output 'Passed: smoke failure names the check and the workflow prints only the allowlisted detail'
}
Test-FailureNamesCheck