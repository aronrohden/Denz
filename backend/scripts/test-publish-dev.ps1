#Requires -Version 7.4
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/publish-dev.ps1"

$subscription = '6a803e98-cebf-4e80-abac-1dc32db85b80'
$group = 'rg-denz-dev-swc'
$app = 'func-denz-dev-swc'
$provider = "/subscriptions/$subscription/resourceGroups/$group/providers/Microsoft.Web"
$siteId = "$provider/sites/$app"
$farmId = "$provider/serverfarms/asp-denz-dev-swc"
$api = '?api-version=2025-03-01'
$arm = 'https://management.azure.com'
$public = "$app-ab123.swedencentral-01.azurewebsites.net"
$scm = "$app-ab123.scm.swedencentral-01.azurewebsites.net"
$uploadUrl = "https://$scm/api/publish?RemoteBuild=false"
$statusUrl = "https://$scm/api/deployments/run-123"
$revision = 'a' * 64
$private = 'fixture-private-value'
$workflow = Get-Content "$PSScriptRoot/../../.github/workflows/deploy-dev.yml" -Raw

$handler = Get-PublishHandler
try {
    if ($handler.AllowAutoRedirect -or $handler.UseCookies -or $handler.UseProxy -or $handler.UseDefaultCredentials) {
        throw 'Unsafe automatic HTTP behavior.'
    }
}
finally { $handler.Dispose() }
Write-Output 'Passed: no automatic redirects, cookies, proxy or credentials'

$message = ''
try { Send-PublishRequest @{} 'https://fixture.invalid/api/publish' -Package 'fixture' -DenialProbe }
catch { $message = $_.Exception.Message }
if ($message -cne 'A denial probe cannot carry a package.') { throw 'Denied request could carry package content.' }
Write-Output 'Passed: Basic probe rejects package arguments before transport'

function Test-Publish {
    param([string] $Case, [string] $Failure, [scriptblock] $Mutate, [int] $Uploads = 0)

    $env:AZURE_SUBSCRIPTION_ID = $subscription
    $env:DEV_FUNCTION_APP = $app
    $env:DEV_RESOURCE_GROUP = $group
    $env:DEV_BASE_URL = "https://$public"
    $env:GITHUB_REF = 'refs/heads/main'
    $env:GITHUB_SHA = $revision
    $calls = [Collections.Generic.List[string]]::new()
    $problems = [Collections.Generic.List[string]]::new()
    $pre = @{
        site = @{ id = $siteId; name = $app; kind = 'functionapp,linux'; properties = @{
            sku = 'FlexConsumption'; httpsOnly = $true; defaultHostName = $public; serverFarmId = $farmId
            hostNameSslStates = @(@{ hostType = 'Repository'; name = $scm })
        } }
        farm = @{ id = $farmId; sku = @{ name = 'FC1' } }
        ftp = @{ id = "$siteId/basicPublishingCredentialsPolicies/ftp"; name = 'ftp'; properties = @{ allow = $false } }
        scm = @{ id = "$siteId/basicPublishingCredentialsPolicies/scm"; name = 'scm'; properties = @{ allow = $false } }
    }
    $post = $pre | ConvertTo-Json -Depth 10 | ConvertFrom-Json -AsHashtable
    $fixture = @{
        checkout = $revision; code = 202; id = 'run-123'; location = $null; probe = 401
        challenge = 'Bearer'; statusCode = 200; status = '{"id":"run-123","status":4,"complete":true,"active":true}'
        authExit = 0; polls = 0; build = $true; issued = 0
    }
    & $Mutate

    function git { $global:LASTEXITCODE = 0; $fixture.checkout }
    function dotnet {
        $fixture.directory = Split-Path $args[-1]
        $global:LASTEXITCODE = 1
        Write-Output $private
    }
    function az {
        if (($args -join ' ') -cne "account get-access-token --subscription $subscription --resource https://management.azure.com/ --query accessToken --output tsv --only-show-errors") {
            $problems.Add('unexpected CLI call')
        }
        $fixture.issued++
        $global:LASTEXITCODE = $fixture.authExit
        return $private
    }
    if ($fixture.build) {
        function Invoke-BackendBuild {
            param($Directory, $Revision)
            if ($Revision -cne $env:GITHUB_SHA) { $problems.Add('incorrect SHA') }
            $fixture.directory = $Directory
            [IO.File]::WriteAllText("$Directory/package.zip", 'fixture-package')
        }
    }
    function Wait-PublishPoll {}
    function Get-PublishClient {
        $fake = [pscustomobject] @{}
        $fake | Add-Member ScriptMethod Dispose {}
        $fake | Add-Member ScriptMethod SendAsync {
            param($Request, $Cancellation)

            $url = $Request.RequestUri.AbsoluteUri
            $method = $Request.Method.Method
            $auth = $Request.Headers.Authorization
            $probe = $auth.Scheme -eq 'Basic'
            $operation = if ($probe) { "Basic $method $url" } else { "$method $url" }
            $calls.Add($operation)
            if (!$Cancellation.CanBeCanceled) { $problems.Add('unbounded request') }
            if ($probe) {
                $identity = [Text.Encoding]::ASCII.GetString([Convert]::FromBase64String($auth.Parameter))
                if ($method -cne 'POST' -or $identity -cne 'denz-posture-probe:invalid' -or
                    $url -cne $uploadUrl -or $null -ne $Request.Content -or
                    $calls[-2] -cne "GET $arm$siteId/basicPublishingCredentialsPolicies/scm$api") {
                    $problems.Add('unsafe denial probe')
                }
            }
            elseif ($auth.Scheme -ne 'Bearer' -or $auth.Parameter -cne $private) { $problems.Add('auth fallback') }
            if ($method -ne 'POST' -and $Request.Content) { $problems.Add('unexpected package') }
            $data = if ($calls.Contains("POST $uploadUrl")) { $post } else { $pre }
            $code = 200
            $location = $null
            $body = switch -CaseSensitive ($operation) {
                "GET $arm$siteId$api" { $data.site }
                "GET $arm$farmId$api" { $data.farm }
                "GET $arm$siteId/basicPublishingCredentialsPolicies/ftp$api" { $data.ftp }
                "GET $arm$siteId/basicPublishingCredentialsPolicies/scm$api" { $data.scm }
                "POST $uploadUrl" {
                    if ($Request.Content.Headers.ContentType.MediaType -ne 'application/zip' -or
                        $Request.Content.ReadAsStringAsync().Result -cne 'fixture-package') { $problems.Add('wrong content') }
                    $code = $fixture.code
                    $location = $fixture.location
                    $fixture.id
                }
                "GET $statusUrl" {
                    $fixture.polls++
                    if ($fixture.timeout) { throw [Threading.Tasks.TaskCanceledException]::new($private) }
                    $code = $fixture.statusCode
                    if ($fixture.pending -and $fixture.polls -eq 1) { '{"id":"run-123","status":2}' }
                    else { $fixture.status }
                }
                "Basic POST $uploadUrl" { $code = $fixture.probe; $location = $fixture.probeLocation; $private }
                default { $problems.Add('unexpected destination or method'); throw $private }
            }
            if ($url -eq $fixture.redirect) { $code = 307; $location = 'https://untrusted.invalid/' }
            if ($body -isnot [string]) { $body = ConvertTo-Json -InputObject $body -Depth 10 -Compress }
            $response = [Net.Http.HttpResponseMessage]::new($code)
            if ($probe -and $fixture.challenge) { $response.Headers.Add('WWW-Authenticate', $fixture.challenge) }
            if ($location) { $response.Headers.Add('Location', $location) }
            $response.Content = [Net.Http.StringContent]::new($body)
            return [Threading.Tasks.Task]::FromResult($response)
        }
        return $fake
    }

    $output = [Collections.Generic.List[string]]::new()
    $message = ''
    try { Invoke-DevPublish *>&1 | ForEach-Object { $output.Add("$_") } }
    catch { $message = $_.Exception.Message }
    $expected = if ($Failure) { "Dev deployment failed during $Failure." } else { '' }
    if ($message -cne $expected -or $output.Count -or $problems.Count -or
        ($fixture.directory -and (Test-Path $fixture.directory)) -or $fixture.issued -gt 1 -or
        @($calls | Where-Object { $_ -like 'POST *' }).Count -ne $Uploads) {
        throw "${Case}: unexpected failure category, output, requests or cleanup ($($calls.Count) calls; $problems)."
    }
    if (!$Failure) {
        $checks = @("GET $arm$siteId$api", "GET $arm$farmId$api", "GET $arm$siteId/basicPublishingCredentialsPolicies/ftp$api",
            "GET $arm$siteId/basicPublishingCredentialsPolicies/scm$api")
        $polls = if ($fixture.pending) { 2 } else { 1 }
        $sequence = $checks + "POST $uploadUrl" + (@("GET $statusUrl") * $polls) + $checks + "Basic POST $uploadUrl"
        if (($calls -join ',') -cne ($sequence -join ',') -or $fixture.issued -ne 1) { throw 'Incorrect publish sequence.' }
    }
    elseif (@($calls -match '^Basic ').Count -ne [int] ($Failure -eq 'bodyless Basic refusal check')) {
        throw 'Unexpected Basic fallback or missing probe.'
    }
    if (($Case -like 'wrong status location*' -or $Case -eq 'upload redirect') -and $fixture.polls) {
        throw 'Polled after rejecting a status location.'
    }
    if ($Case -eq 'stale checkout' -and $fixture.directory) { throw 'Built a stale checkout.' }
    if ($Case -eq 'poll timeout' -and $fixture.polls -ne 60) { throw 'Unbounded polling.' }
    if ($Case -like 'invalid deployment:*' -and $fixture.polls -ne 1) { throw 'Ambiguous status was retried.' }
    Write-Output "Passed: $Case"
}

function Test-Health {
    param([string] $Case, [int] $Code, [string] $Sha, [string] $Expected)

    . "$PSScriptRoot/smoke-health.ps1" -BaseUrl "https://$public" -Version $revision -Expect ok
    $clock = @{ ElapsedMilliseconds = 0 }
    function Get-HealthClock { $clock }
    function Wait-HealthBackoff {
        param([int] $Milliseconds)
        $clock.ElapsedMilliseconds += $Milliseconds
    }
    $reply = @{ Status = $Code; MediaType = 'application/json'; NoStore = $true
        Body = '{"status":"ok","storage":"ok","version":"' + $Sha + '"}' }
    function Invoke-HealthRequest {
        param($Method, $Url, $TimeoutMilliseconds)
        if ($Method -cne 'GET' -or $Url -cne "https://$public/api/health" -or $TimeoutMilliseconds -gt 100) {
            throw 'Unexpected health request.'
        }
        if (!$reply.Status) { throw [Net.Http.HttpRequestException]::new($private) }
        return $reply
    }
    $message = ''
    try { Wait-ForHealth -Budget 100 6>$null }
    catch { $message = $_.Exception.Message }
    if (($Expected -and ($clock.ElapsedMilliseconds -ne 100 -or !$message.EndsWith("Last result: $Expected."))) -or (!$Expected -and $message) -or
        $message.Contains($private)) { throw "${Case}: incorrect smoke verdict or unsafe diagnostics." }
    Write-Output "Passed: $Case"
}

$preflight = 'publishing preflight'
$publish = 'Flex upload or status verification'
$postflight = 'publishing posture verification'
Test-Publish 'bearer ZIP and correlated success' '' { $fixture.location = $statusUrl; $fixture.pending = $true } 1
Test-Publish 'quoted upload ID' '' { $fixture.id = '"run-123"'; $fixture.challenge = 'Basic realm="scm"' } 1
Test-Publish 'wrong subscription' 'target validation' { $env:AZURE_SUBSCRIPTION_ID = 'other' }
Test-Publish 'wrong group' 'target validation' { $env:DEV_RESOURCE_GROUP = 'other' }
Test-Publish 'wrong app' 'target validation' { $env:DEV_FUNCTION_APP = 'other' }
Test-Publish 'stale checkout' 'locked build' { $fixture.build = $false; $fixture.checkout = 'b' * 64 }
Test-Publish 'private build failure' 'locked build' { $fixture.build = $false }
Test-Publish 'private authentication failure' 'Entra authentication' { $fixture.authExit = 1 }
Test-Publish 'wrong ARM site' $preflight { $pre.site.id += '2' }
Test-Publish 'wrong plan' $preflight { $pre.site.properties.serverFarmId += '2' }
Test-Publish 'wrong plan SKU' $preflight { $pre.farm.sku.name = 'Y1' }
Test-Publish 'wrong site SKU' $preflight { $pre.site.properties.sku = 'Dynamic' }
Test-Publish 'wrong public origin' $preflight { $env:DEV_BASE_URL = 'https://other.azurewebsites.net' }
Test-Publish 'ambiguous repository' $preflight { $pre.site.properties.hostNameSslStates *= 2 }
foreach ($hostName in 'other.scm.azurewebsites.net', "$scm.evil.invalid", "$scm@evil.invalid", "${scm}:8443", "$scm/path") {
    Test-Publish "untrusted host $hostName" $preflight { $pre.site.properties.hostNameSslStates[0].name = $hostName }
}
foreach ($policy in 'ftp', 'scm') {
    foreach ($allow in $true, 'false', $null) {
        Test-Publish "unsafe $policy before ($allow)" $preflight { $pre[$policy].properties.allow = $allow }
        Test-Publish "unsafe $policy after ($allow)" $postflight { $post[$policy].properties.allow = $allow } 1
    }
    Test-Publish "missing $policy" $preflight { $pre[$policy].properties.Remove('allow') }
    Test-Publish "wrong $policy ID" $preflight { $pre[$policy].id += '2' }
}
Test-Publish 'ARM redirect' $preflight { $fixture.redirect = "$arm$siteId$api" }
Test-Publish 'upload redirect' $publish { $fixture.redirect = $uploadUrl } 1
Test-Publish 'status redirect' $publish { $fixture.redirect = $statusUrl } 1
foreach ($location in 'https://other.invalid/api/deployments/run-123', "http://$scm/api/deployments/run-123",
    "${statusUrl}?sensitive", "https://$scm/api/deployments/latest", "${statusUrl}2") {
    Test-Publish "wrong status location $location" $publish { $fixture.location = $location } 1
}
foreach ($id in '', 'latest', '../other', 'https://other.invalid', '{"id":"run-123"}', ' run-123', '"run-12\u00003"') {
    Test-Publish "ambiguous upload ID ($id)" $publish { $fixture.id = $id } 1
}
foreach ($code in 200, 401, 403, 409, 500) {
    Test-Publish "unverified upload $code" $publish { $fixture.code = $code; $fixture.id = $private } 1
}
foreach ($code in 202, 404, 500) {
    Test-Publish "unverified status $code" $publish { $fixture.statusCode = $code } 1
}
$invalidStatus = [ordered] @{
    'failed' = '{"id":"run-123","status":3}'
    'conflicting' = '{"id":"run-123","status":5}'
    'partial' = '{"id":"run-123","status":6}'
    'incomplete' = '{"id":"run-123","status":4,"complete":false,"active":true}'
    'missing completion' = '{"id":"run-123","status":4,"active":true}'
    'missing activation' = '{"id":"run-123","status":4,"complete":true}'
    'inactive' = '{"id":"run-123","status":4,"complete":true,"active":false}'
    'inactive without completion' = '{"id":"run-123","status":4,"active":false}'
    'string activation' = '{"id":"run-123","status":4,"complete":true,"active":"true"}'
    'null completion' = '{"id":"run-123","status":4,"complete":null,"active":true}'
    'active pending' = '{"id":"run-123","status":2,"active":true}'
    'missing ID' = '{"status":4,"complete":true,"active":true}'
    'different ID' = '{"id":"other","status":4,"complete":true,"active":true}'
    'embedded NUL' = '{"id":"run-12\u00003","status":4,"complete":true,"active":true}'
    'case changed ID' = '{"id":"Run-123","status":4,"complete":true,"active":true}'
    'different URL' = '{"id":"run-123","status":4,"complete":true,"active":true,"url":"https://other.invalid/"}'
    'duplicate field' = '{"id":"run-123","status":6,"status":4,"complete":true,"active":true}'
    'conflicting active' = '{"id":"run-123","status":4,"complete":true,"Active":false,"active":true}'
    'string status' = '{"id":"run-123","status":"4","complete":true,"active":true}'
    'malformed body' = $private
}
foreach ($name in $invalidStatus.Keys) {
    Test-Publish "invalid deployment: $name" $publish { $fixture.status = $invalidStatus[$name] } 1
}
Test-Publish 'transport timeout' $publish { $fixture.timeout = $true } 1
Test-Publish 'poll timeout' $publish { $fixture.status = '{"id":"run-123","status":1}' } 1
$refusal = 'bodyless Basic refusal check'
foreach ($code in 200, 202, 400, 403, 404, 405, 409, 500) {
    Test-Publish "Basic probe unrelated HTTP $code" $refusal { $fixture.probe = $code } 1
}
Test-Publish 'Basic refusal missing challenge' $refusal { $fixture.challenge = '' } 1
Test-Publish 'Basic refusal unrelated challenge' $refusal { $fixture.challenge = 'Negotiate' } 1
Test-Publish 'Basic refusal with redirect' $refusal { $fixture.probeLocation = 'https://other.invalid/' } 1
Test-Health 'deployed SHA' 200 $revision ''
Test-Health 'stale SHA' 200 ('b' * 64) 'HTTP 200'
Test-Health 'unavailable storage' 503 $revision 'HTTP 503'
Test-Health 'no response' 0 '' 'no response'

if ($workflow -notmatch "if: success\(\) && steps\.terraform\.outcome == 'success'" -or
    $workflow -notmatch 'Invoke-DevPublish[\s\S]*smoke-health\.ps1 -BaseUrl \$env:DEV_BASE_URL -Expect ok -Version \$env:GITHUB_SHA' -or
    $workflow -notmatch 'smoke-health\.ps1[\s\S]*run: \./infra/policy/smoke-dev-posture\.ps1' -or
    ($workflow + (Get-Content "$PSScriptRoot/../../infra/policy/smoke-dev-posture.ps1" -Raw) +
        (Get-Content "$PSScriptRoot/publish-dev.ps1" -Raw)) -match 'functions-action|config-zip|func azure|listkeys|keys list|publishingprofiles|upload-artifact|AZURE_STORAGE_KEY|--auth-mode key') {
    throw 'Unsafe workflow publishing path.'
}
Write-Output 'Passed: successful apply required; no credential wrapper, key lookup or artifact upload'
