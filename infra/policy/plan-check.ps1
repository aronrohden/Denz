#requires -Version 5.1
param(
    [Parameter(Mandatory = $true, Position = 0)]
    [string]$PlanPath,

    [ValidateSet('dev', 'shared', 'bootstrap', 'identity')]
    [string]$Environment = 'dev',
    [switch]$Summary
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/monitoring-rules.ps1"
. "$PSScriptRoot/plan-shape.ps1"

$stringInstanceKey = '\["(?:\\.|[^"\\\r\n])*"\]'
$instanceKey = "(?:$stringInstanceKey|\[[0-9]+\])?"
$resourceAddress = [regex]"\A(?<module>(?:module\.$terraformIdentifier$instanceKey\.)*)(?<data>data\.)?(?<type>$terraformIdentifier)\.$terraformIdentifier$instanceKey\z"

function Test-UnknownValue {
    param($Value)

    $Value -is [bool] -and $Value
}

try {
    $json = Get-Content -LiteralPath $PlanPath -Raw -Encoding UTF8
    $plan = ConvertFrom-Json -InputObject $json
    if ($json -notmatch '\A\s*\{' -or $plan -isnot [pscustomobject] -or
        $plan.format_version -isnot [string] -or $plan.format_version -notmatch '\A1\.[0-9]+\z' -or
        $plan.planned_values -isnot [pscustomobject]) {
        throw 'Expected a Terraform JSON plan with format version 1.x.'
    }
    if ($plan.errored -isnot [bool] -or $plan.errored -or $plan.complete -isnot [bool] -or -not $plan.complete) {
        throw 'Expected a complete, successful Terraform plan.'
    }

    $desired = [Collections.Generic.Dictionary[string, object]]::new([StringComparer]::Ordinal)
    $changes = @(Get-VerifiedManagedChanges $plan $desired)
    $unknownByAddress = [Collections.Generic.Dictionary[string, object]]::new([StringComparer]::Ordinal)
    foreach ($entry in $changes) {
        if (!$entry.deposed -and $desired.ContainsKey($entry.address)) {
            $unknownByAddress.Add($entry.address, $entry.change.after_unknown)
        }
    }
} catch {
    # Parser errors may include portions of the input, including sensitive values.
    Write-Output 'Cannot read a complete Terraform plan in terraform show -json format (version 1.x).'
    exit 1
}

$environmentName = $Environment.ToLowerInvariant()
# Catalog each supported top-level type with its CAF abbreviation. These types
# all support a location and tags. An unlisted top-level type needs an entry.
$cafAbbreviations = @{
    azurerm_resource_group                = 'rg'
    azurerm_storage_account               = 'st'
    azurerm_user_assigned_identity        = 'id'
    azurerm_service_plan                  = 'asp'
    azurerm_function_app_flex_consumption = 'func'
    azurerm_virtual_network               = 'vnet'
}
$armAliases = @{
    'Microsoft.Resources/resourceGroups'               = 'azurerm_resource_group'
    'Microsoft.Storage/storageAccounts'                = 'azurerm_storage_account'
    'Microsoft.ManagedIdentity/userAssignedIdentities' = 'azurerm_user_assigned_identity'
    'Microsoft.Web/serverfarms'                        = 'azurerm_service_plan'
    'Microsoft.Web/sites'                              = 'azurerm_function_app_flex_consumption'
    'Microsoft.Network/virtualNetworks'                = 'azurerm_virtual_network'
}
$azureRmChildTypes = @(
    'azurerm_storage_container'
    'azurerm_storage_table'
    'azurerm_role_assignment'
    'azurerm_role_definition'
    'azurerm_federated_identity_credential'
)
$azApiChildWithoutTags = '\A(?:Microsoft\.Storage/storageAccounts/(?:blobServices(?:/containers)?|tableServices/tables)|Microsoft\.Authorization/roleAssignments|Microsoft\.ManagedIdentity/userAssignedIdentities/federatedIdentityCredentials|Microsoft\.Web/sites/(?:config|basicPublishingCredentialsPolicies))\z'

$violations = [Collections.Generic.List[string]]::new()

# The identity root allows only the resources of its two secretless app registrations, and nothing else.
$identityTypes = @(
    'azuread_application'
    'azuread_application_identifier_uri'
    'azuread_application_pre_authorized'
    'azuread_service_principal'
    'azuread_service_principal_delegated_permission_grant'
)
if ($environmentName -ceq 'identity') {
    foreach ($entry in $changes) {
        if ($entry.type -cnotin $identityTypes) {
            $address = $entry.address -creplace $stringInstanceKey, '["<redacted>"]'
            $violations.Add("${address}: resource type is not allowed in the identity root.")
        }
    }
    foreach ($resource in $desired.Values) {
        if ($resource.type -cnotin $identityTypes) { continue }
        $values = $resource.values
        $address = $resource.address -creplace $stringInstanceKey, '["<redacted>"]'
        $unknown = $unknownByAddress[$resource.address]
        if (Test-UnknownValue $unknown) {
            $violations.Add("${address}: identity settings must be known in the plan.")
            continue
        }
        if ((Test-UnknownValue $unknown.password) -or @($values.password | Where-Object { $null -ne $_ }).Count) {
            $violations.Add("${address}: a password credential is not allowed.")
        }
        if ($resource.type -cne 'azuread_application') { continue }
        if ((Test-UnknownValue $unknown.sign_in_audience) -or $values.sign_in_audience -isnot [string] -or
            $values.sign_in_audience -cne 'AzureADMyOrg') {
            $violations.Add("${address}: sign-in audience must be AzureADMyOrg.")
        }
        foreach ($platform in 'public_client', 'web', 'single_page_application') {
            $unverified = (Test-UnknownValue $unknown.$platform) -or
                @($unknown.$platform.redirect_uris | Where-Object { Test-UnknownValue $_ }).Count
            $foreign = @($values.$platform.redirect_uris | Where-Object {
                $null -ne $_ -and ($_ -isnot [string] -or !$_.StartsWith('msauth://dk.rohden.denz/', [StringComparison]::Ordinal))
            }).Count
            if ($unverified -or $foreign) {
                $violations.Add("${address}: redirect URIs must be known and start with msauth://dk.rohden.denz/.")
                break
            }
        }
    }
}

$countByType = @{}
$azureResources = @(
    foreach ($resource in $desired.Values) {
        if ($environmentName -ceq 'identity') { break }
        $type = $resource.type
        $values = $resource.values
        $address = $resource.address -creplace $stringInstanceKey, '["<redacted>"]'
        if ($type -match $forbiddenAzureRmType) {
            $violations.Add("${address}: forbidden monitoring resource type.")
            continue
        }

        $unknown = $unknownByAddress[$resource.address]
        $isAzApi = $type -cin 'azapi_resource', 'azapi_update_resource'
        if ($isAzApi) {
            if ((Test-UnknownValue $unknown) -or (Test-UnknownValue $unknown.type) -or
                $values.type -isnot [string] -or $values.type -notmatch '\A[^@/]+/[^@]+@[^@/]+\z') {
                $violations.Add("${address}: the ARM resource type must be known in the plan.")
                continue
            }
            if ($values.type -match $forbiddenArmType) {
                $violations.Add("${address}: forbidden monitoring resource type.")
                continue
            }
            $type = ($values.type -split '@', 2)[0]
        } elseif ($type -match '\A(?:azuread|msgraph)_') {
            $violations.Add("${address}: identity-directory resources belong only to the identity root.")
            continue
        } elseif ($type -clike 'azapi_*') {
            $violations.Add("${address}: Azure resource type is missing from the CAF policy catalog.")
            continue
        } elseif ($type -cnotlike 'azurerm_*') {
            continue
        }

        # The one naming and region exception: the customer tenant, at its reviewed address in the bootstrap root.
        $isCustomerTenant = $environmentName -ceq 'bootstrap' -and $resource.type -ceq 'azapi_resource' -and
            $resource.address -ceq 'azapi_resource.external_tenant' -and $type -ceq 'Microsoft.AzureActiveDirectory/ciamDirectories'
        $knownUntaggedChild = $isAzApi -and $type -match $azApiChildWithoutTags
        $isChild = $type -cin $azureRmChildTypes -or $knownUntaggedChild
        $resourceEnv = $environmentName
        if ($environmentName -ceq 'bootstrap') {
            $resourceEnv = 'dev'
            if ($resource.address -cin 'azurerm_resource_group.shared', 'azapi_resource.state') { $resourceEnv = 'shared' }
        }
        if (-not $isChild -and -not $isCustomerTenant) {
            if ($isAzApi -and $armAliases.ContainsKey($type)) { $type = $armAliases[$type] }
            if (-not $cafAbbreviations.ContainsKey($type)) {
                $violations.Add("${address}: top-level Azure resource type is missing from the CAF policy catalog.")
                continue
            }
            $countByType["$type/$resourceEnv"]++
        }

        $armType = if ($isAzApi) { ($values.type -split '@', 2)[0] }
        [pscustomobject]@{
            Type = $type
            ArmType = $armType
            Environment = $resourceEnv
            Address = $address
            Values = $values
            Unknown = $unknown
            IsChild = $isChild
            KnownUntaggedChild = $knownUntaggedChild
            IsCustomerTenant = $isCustomerTenant
        }
    }
)

foreach ($resource in $azureResources) {
    $address = $resource.Address
    $values = $resource.Values
    $unknown = $resource.Unknown
    $isTopLevel = -not $resource.IsChild
    $resourceEnv = $resource.Environment
    $requiredTags = [ordered]@{ project = 'denz'; env = $resourceEnv; 'managed-by' = 'terraform' }

    $expectedLocation = if ($resource.IsCustomerTenant) { 'Europe' } else { 'swedencentral' }

    if ($resource.IsCustomerTenant) {
        if ((Test-UnknownValue $unknown) -or (Test-UnknownValue $unknown.name) -or $values.name -cne 'ciamdenzdeveu') {
            $violations.Add("${address}: the customer tenant must be named ciamdenzdeveu.")
        }
    } elseif ($isTopLevel) {
        $abbreviation = $cafAbbreviations[$resource.Type]
        $separator = '-'
        if ($abbreviation -eq 'st') { $separator = '' }
        $purpose = ''
        if ($countByType["$($resource.Type)/$resourceEnv"] -gt 1) { $purpose = "(?:[a-z0-9]+$separator)?" }
        $namePattern = "\A$abbreviation${separator}denz$separator$purpose$resourceEnv${separator}swc\z"
        if ((Test-UnknownValue $unknown) -or (Test-UnknownValue $unknown.name) -or
            $values.name -isnot [string] -or $values.name -cnotmatch $namePattern) {
            $violations.Add("${address}: resource name does not match the $resourceEnv/swc naming convention (purpose is only allowed for repeated types).")
        }
    }

    # A child has no name or tags to check, so where it is placed must be inside dev.
    foreach ($property in 'parent_id', 'scope', 'resource_group_name') {
        $value = $values.$property
        $pattern = '\A(?!/)|\A/subscriptions/[^/]+/resourceGroups/rg-denz-(dev|shared)-swc(/|\z)'
        if ($property -eq 'resource_group_name') { $pattern = '\Arg-denz-(dev|shared)-swc\z' }
        if ($environmentName -cne 'shared' -and $value -is [string] -and $value -notmatch $pattern) {
            $violations.Add("${address}: $property must stay inside the dev resource groups.")
        }
    }

    # AzAPI exposes generic location and tags fields even for ARM child types
    # that do not support them. AzureRM schemas expose resource-specific fields.
    $allUnknown = Test-UnknownValue $unknown
    $locationUnknown = $allUnknown -or (Test-UnknownValue $unknown.location)
    if ($locationUnknown -and -not $resource.KnownUntaggedChild) {
        $violations.Add("${address}: location must be known in the plan.")
    } elseif (($isTopLevel -or (-not $resource.KnownUntaggedChild -and $values.PSObject.Properties['location'])) -and
        ($values.location -isnot [string] -or $values.location -cne $expectedLocation)) {
        $violations.Add("${address}: location must be $expectedLocation.")
    }

    if ($isTopLevel -or (-not $resource.KnownUntaggedChild -and
            ($values.PSObject.Properties['tags'] -or $null -ne $unknown.tags))) {
        foreach ($tag in $requiredTags.Keys) {
            $property = $null
            if ($values.tags -is [pscustomobject]) {
                $property = $values.tags.PSObject.Properties[$tag]
            }
            if ($allUnknown -or (Test-UnknownValue $unknown.tags) -or (Test-UnknownValue $unknown.tags.$tag)) {
                $violations.Add("${address}: required tag '$tag' must be known in the plan.")
            } elseif ($null -eq $property -or $property.Name -cne $tag -or
                $property.Value -isnot [string] -or $property.Value -cne $requiredTags[$tag]) {
                $violations.Add("${address}: required tag '$tag' is missing or incorrect.")
            }
        }
    }

    # A key computed by Terraform can evade a source scan for literal keys.
    if ($resource.ArmType -eq 'Microsoft.Storage/storageAccounts') {
        $properties = $values.body.properties
        $unknownProperties = $unknown.body.properties
        foreach ($control in @('allowSharedKeyAccess', 'allowBlobPublicAccess', 'defaultToOAuthAuthentication', 'supportsHttpsTrafficOnly')) {
            $expected = $control -in 'defaultToOAuthAuthentication', 'supportsHttpsTrafficOnly'
            if ($properties.$control -isnot [bool] -or $properties.$control -ne $expected -or
                (Test-UnknownValue $unknownProperties.$control)) {
                $violations.Add("${address}: ARM storage control $control must be known and set to $expected.")
            }
        }
        if ((Test-UnknownValue $unknown.body) -or (Test-UnknownValue $unknownProperties) -or
            (Test-UnknownValue $unknownProperties.minimumTlsVersion) -or $properties.minimumTlsVersion -cne 'TLS1_2') {
            $violations.Add("${address}: ARM storage minimum TLS must be known and set to TLS1_2.")
        }
    } elseif ($resource.ArmType -eq 'Microsoft.Web/sites') {
        $settings = $values.body.properties.siteConfig.appSettings
        $unknownSettings = $unknown.body.properties.siteConfig.appSettings
        $unknownKeys = $allUnknown -or (Test-UnknownValue $unknown.body) -or
            (Test-UnknownValue $unknown.body.properties) -or (Test-UnknownValue $unknown.body.properties.siteConfig) -or
            (Test-UnknownValue $unknownSettings)
        if ($unknownKeys -or $settings -isnot [array] -or
            @($settings | Where-Object { $_ -isnot [pscustomobject] -or $_.name -isnot [string] -or !$_.name }).Count) {
            $violations.Add("${address}: app setting names must be known in the plan.")
        } else {
            $names = @($settings | ForEach-Object { $_.name })
            if (@($unknownSettings | Where-Object { (Test-UnknownValue $_) -or (Test-UnknownValue $_.name) }).Count) {
                $violations.Add("${address}: app setting names must be known in the plan.")
            }
            if ($names -match $forbiddenSetting) { $violations.Add("${address}: forbidden APPLICATIONINSIGHTS_ setting.") }
            if ($names.Count -ne @($names | Sort-Object -Unique).Count -or $names -match '\A(?:AzureWebJobsStorage|DenzStorage)\z') {
                $violations.Add("${address}: duplicate or conflicting storage settings.")
            }
        }
    } elseif ($resource.ArmType -eq 'Microsoft.Web/sites/config') {
        $bodyProperties = $values.body.properties
        $unknownProperties = $unknown.body.properties
        if ($values.name -cne 'web') {
            $violations.Add("${address}: only the readable web configuration may be managed separately.")
        } elseif ((Test-UnknownValue $unknown.body) -or (Test-UnknownValue $unknown.body.properties) -or
            ($null -ne $bodyProperties -and $null -ne $bodyProperties.PSObject.Properties['appSettings']) -or
            ($null -ne $unknownProperties -and $null -ne $unknownProperties.PSObject.Properties['appSettings'])) {
            $violations.Add("${address}: web configuration must not carry application settings.")
        }
    } elseif ($resource.Type -ceq 'azurerm_function_app_flex_consumption') {
        if ($allUnknown -or (Test-UnknownValue $unknown.app_settings)) {
            $violations.Add("${address}: app setting names must be known in the plan.")
        } else {
            $settingNames = $values.app_settings.PSObject.Properties.Name
            $unknownSettingNames = $unknown.app_settings.PSObject.Properties.Name
            if ($settingNames -match $forbiddenSetting -or $unknownSettingNames -match $forbiddenSetting) {
                $violations.Add("${address}: forbidden APPLICATIONINSIGHTS_ setting.")
            }
        }
    }
}

if ($violations.Count -gt 0) {
    if (!$Summary) { $violations }
    exit 1
}
if ($Summary) {
    try { . "$PSScriptRoot/plan-summary.ps1"; Write-PlanSummary $changes }
    catch { Write-Output 'Cannot summarize Terraform plan actions.'; exit 1 }
} else {
    Write-Output 'Terraform plan satisfies the infrastructure policy.'
}
exit 0
