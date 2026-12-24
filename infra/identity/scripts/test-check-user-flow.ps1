#requires -Version 5.1
$ErrorActionPreference = 'Stop'
$check = Join-Path $PSScriptRoot 'check-user-flow.ps1'
$client = '44444444-4444-4444-8444-444444444444'
$tenant = '88888888-8888-4888-8888-888888888888'
$issuer = "https://$tenant.ciamlogin.com/$tenant/v2.0"

$flows = @'
{"@odata.context":"https://graph.microsoft.com/v1.0/$metadata#identity/authenticationEventsFlows","value":[{
  "@odata.type":"#microsoft.graph.externalUsersSelfServiceSignUpEventsFlow",
  "id":"11111111-1111-4111-8111-111111111111","displayName":"Denz sign-up and sign-in",
  "onInteractiveAuthFlowStart":{"isSignUpAllowed":true},
  "onAuthenticationMethodLoadStart":{"identityProviders":[{"id":"EmailOtpSignup-OAUTH","identityProviderType":"EmailOTP"}]},
  "onAttributeCollection":{"attributes":[{"id":"email","displayName":"Email Address"}]}
}]}
'@
$applications = "{`"value`":[{`"appId`":`"$client`"}]}"

# Replaces the cmdlet, so no test reaches the network.
function Invoke-RestMethod {
    param($Uri, $TimeoutSec, $MaximumRedirection, [switch]$UseBasicParsing)

    if ($metadataIssuer -ceq 'unreachable' -or
        $Uri -cne "https://ciamdenzdeveu.ciamlogin.com/$tenant/v2.0/.well-known/openid-configuration") {
        throw 'fixture-private-value'
    }
    return [pscustomobject]@{ issuer = $metadataIssuer }
}

function Assert-CheckResult {
    param([string]$Test, [hashtable]$Arguments, [string]$Failure)

    $output = (& $check @Arguments *>&1) -join "`n"
    $expected = if ($Failure) { "User flow check failed: $Failure" } else { 'User flow check passed.' }
    if ($LASTEXITCODE -ne [int][bool]$Failure -or $output -cne $expected) { throw "${Test}: unexpected verdict '$output'." }
    Write-Output "Passed: $Test"
}

$temp = Join-Path ([IO.Path]::GetTempPath()) "denz-user-flow-$([guid]::NewGuid())"
New-Item -ItemType Directory -Path $temp | Out-Null
$flowsPath = Join-Path $temp 'flows.json'
$applicationsPath = Join-Path $temp 'applications.json'
$arguments = @{ FlowsPath = $flowsPath; ApplicationsPath = $applicationsPath; AndroidClientId = $client }
$live = $arguments + @{ TenantId = $tenant; Subdomain = 'ciamdenzdeveu' }

try {
    Set-Content -LiteralPath $flowsPath -Encoding UTF8 -Value $flows
    Set-Content -LiteralPath $applicationsPath -Encoding UTF8 -Value $applications
    Assert-CheckResult 'Expected flow and application' $arguments ''
    $metadataIssuer = $issuer
    Assert-CheckResult 'Expected issuer' $live ''

    $oneFlow = 'Exactly one user flow must exist.'
    $onlyOtp = 'Email one-time passcode must be the only identity provider.'
    $signUp = 'Sign-up must be allowed.'
    $emailOnly = 'The flow must collect no attribute but the email.'
    $onlyApp = 'The Android app must be the only linked application.'
    $second = ($flows | ConvertFrom-Json).value[0] | ConvertTo-Json -Depth 10 -Compress
    $cases = @(
        @{ Name = 'no flow'; Flows = '{"value":[]}'; Failure = $oneFlow }
        @{ Name = 'two flows'; Flows = "{`"value`":[$second,$second]}"; Failure = $oneFlow }
        @{ Name = 'a password provider'; Flows = $flows.Replace('EmailOtpSignup-OAUTH', 'EmailPassword-OAUTH'); Failure = $onlyOtp }
        @{ Name = 'an added social provider'; Flows = $flows.Replace('"identityProviders":[', '"identityProviders":[{"id":"Google-OAUTH"},'); Failure = $onlyOtp }
        @{ Name = 'no provider list'; Flows = $flows.Replace('"identityProviders"', '"other"'); Failure = $onlyOtp }
        @{ Name = 'sign-in only'; Flows = $flows.Replace('"isSignUpAllowed":true', '"isSignUpAllowed":false'); Failure = $signUp }
        @{ Name = 'an unstated sign-up'; Flows = $flows.Replace('"isSignUpAllowed":true', '"isSignUpAllowed":"true"'); Failure = $signUp }
        @{ Name = 'an added attribute'; Flows = $flows.Replace('"attributes":[', '"attributes":[{"id":"country"},'); Failure = $emailOnly }
        @{ Name = 'no attribute list'; Flows = $flows.Replace('"attributes"', '"other"'); Failure = $emailOnly }
        @{ Name = 'no linked application'; Applications = '{"value":[]}'; Failure = $onlyApp }
        @{ Name = 'another application'; Applications = $applications.Replace($client, $tenant); Failure = $onlyApp }
        @{ Name = 'a second application'; Applications = $applications.Replace('[{', "[{`"appId`":`"$tenant`"},{"); Failure = $onlyApp }
        @{ Name = 'malformed flows'; Flows = '{"value":['; Failure = 'The user flow response is malformed.' }
        @{ Name = 'an error response'; Flows = '{"error":{"code":"Forbidden"}}'; Failure = 'The user flow response is malformed.' }
        @{ Name = 'malformed applications'; Applications = '[]'; Failure = 'The linked application response is malformed.' }
        @{ Name = 'oversized flows'; Flows = $flows + (' ' * 262144); Failure = 'The user flow response is too large.' }
        @{ Name = 'oversized applications'; Applications = $applications + (' ' * 262144); Failure = 'The linked application response is too large.' }
        @{ Name = 'paged flows'; Flows = $flows.Replace('"value":', '"@odata.nextLink":"https://graph.microsoft.com/next","value":')
            Failure = 'The user flow response is paged, so it is incomplete.' }
        @{ Name = 'paged applications'; Applications = $applications.Replace('"value":', '"@odata.nextLink":"https://graph.microsoft.com/next","value":')
            Failure = 'The linked application response is paged, so it is incomplete.' }
    )
    foreach ($case in $cases) {
        $changedFlows = if ($case.ContainsKey('Flows')) { $case.Flows } else { $flows }
        $changedApplications = if ($case.ContainsKey('Applications')) { $case.Applications } else { $applications }
        if ($changedFlows -ceq $flows -and $changedApplications -ceq $applications) { throw "Fixture unchanged: $($case.Name)" }
        Set-Content -LiteralPath $flowsPath -Encoding UTF8 -Value $changedFlows
        Set-Content -LiteralPath $applicationsPath -Encoding UTF8 -Value $changedApplications
        Assert-CheckResult "Rejects $($case.Name)" $arguments $case.Failure
    }

    Set-Content -LiteralPath $flowsPath -Encoding UTF8 -Value $flows
    Set-Content -LiteralPath $applicationsPath -Encoding UTF8 -Value $applications
    foreach ($name in 'FlowsPath', 'ApplicationsPath') {
        $absent = $arguments.Clone()
        $absent[$name] = Join-Path $temp 'absent.json'
        $response = if ($name -ceq 'FlowsPath') { 'user flow' } else { 'linked application' }
        Assert-CheckResult "Rejects a missing $response response" $absent "The $response response is missing."
    }
    $metadataIssuer = 'https://ciamdenzdeveu.ciamlogin.com/' + "$tenant/v2.0"
    Assert-CheckResult 'Rejects another issuer' $live 'The issuer differs from the one that the API accepts.'
    $metadataIssuer = 'unreachable'
    Assert-CheckResult 'Rejects unreadable metadata' $live 'The public OpenID metadata could not be read.'
    Assert-CheckResult 'Rejects a tenant without a subdomain' ($arguments + @{ TenantId = $tenant }) `
        'Give both TenantId (a lowercase GUID) and Subdomain.'
}
finally {
    Remove-Item -LiteralPath $temp -Recurse -Force
}
