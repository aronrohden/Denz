#requires -Version 5.1
# Judges the Graph responses that the owner exported from Graph Explorer in the external tenant. Signs in nowhere.
#   FlowsPath         GET /identity/authenticationEventsFlows
#   ApplicationsPath  GET /identity/authenticationEventsFlows/{id}/conditions/applications/includeApplications
# With TenantId and Subdomain it also reads the tenant's public OpenID metadata.
param(
    [Parameter(Mandatory)][string]$FlowsPath,
    [Parameter(Mandatory)][string]$ApplicationsPath,
    [Parameter(Mandatory)][string]$AndroidClientId,
    [string]$TenantId,
    [string]$Subdomain
)

$ErrorActionPreference = 'Stop'

function Read-GraphList {
    param([string]$Path, [string]$Name)

    $file = Get-Item -LiteralPath $Path -ErrorAction SilentlyContinue
    if ($file -isnot [IO.FileInfo]) { throw "The $Name response is missing." }
    if ($file.Length -gt 262144) { throw "The $Name response is too large." }
    $text = [IO.File]::ReadAllText($file.FullName)
    if ($text.Contains('@odata.nextLink')) { throw "The $Name response is paged, so it is incomplete." }
    try { $response = ConvertFrom-Json -InputObject $text } catch { $response = $null }
    if ($text -notmatch '\A\s*\{' -or $response.value -isnot [array]) { throw "The $Name response is malformed." }
    return , $response.value
}

try {
    if ($AndroidClientId -notmatch '\A[0-9a-f]{8}-([0-9a-f]{4}-){3}[0-9a-f]{12}\z') { throw 'AndroidClientId must be a GUID.' }

    $flows = Read-GraphList $FlowsPath 'user flow'
    if ($flows.Count -ne 1) { throw 'Exactly one user flow must exist.' }
    $flow = $flows[0]

    $providers = $flow.onAuthenticationMethodLoadStart.identityProviders
    if ($providers -isnot [array] -or $providers.Count -ne 1 -or $providers[0].id -cne 'EmailOtpSignup-OAUTH') {
        throw 'Email one-time passcode must be the only identity provider.'
    }
    $signUp = $flow.onInteractiveAuthFlowStart.isSignUpAllowed
    if ($signUp -isnot [bool] -or !$signUp) { throw 'Sign-up must be allowed.' }
    $attributes = $flow.onAttributeCollection.attributes
    if ($attributes -isnot [array] -or @($attributes | Where-Object { $_.id -cne 'email' }).Count) {
        throw 'The flow must collect no attribute but the email.'
    }

    $applications = Read-GraphList $ApplicationsPath 'linked application'
    if ($applications.Count -ne 1 -or $applications[0].appId -ne $AndroidClientId) {
        throw 'The Android app must be the only linked application.'
    }

    if ($TenantId -or $Subdomain) {
        if ($TenantId -cnotmatch '\A[0-9a-f]{8}-([0-9a-f]{4}-){3}[0-9a-f]{12}\z' -or $Subdomain -cnotmatch '\A[a-z0-9]{1,26}\z') {
            throw 'Give both TenantId (a lowercase GUID) and Subdomain.'
        }
        try {
            $metadata = Invoke-RestMethod -UseBasicParsing -TimeoutSec 30 -MaximumRedirection 0 `
                -Uri "https://$Subdomain.ciamlogin.com/$TenantId/v2.0/.well-known/openid-configuration"
        }
        catch { throw 'The public OpenID metadata could not be read.' }
        if ($metadata.issuer -cne "https://$TenantId.ciamlogin.com/$TenantId/v2.0") {
            throw 'The issuer differs from the one that the API accepts.'
        }
    }
}
catch {
    Write-Output "User flow check failed: $($_.Exception.Message)"
    exit 1
}
Write-Output 'User flow check passed.'
exit 0
