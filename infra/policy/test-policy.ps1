#requires -Version 5.1
$ErrorActionPreference = 'Stop'
$scan = Join-Path $PSScriptRoot 'forbidden-resources.ps1'
$checkPlan = Join-Path $PSScriptRoot 'plan-check.ps1'
$fixtures = Join-Path $PSScriptRoot 'fixtures'
$planPass = 'Terraform plan satisfies the infrastructure policy.'
$invalidPlan = 'Cannot read a complete Terraform plan'

function Assert-PolicyResult {
    param(
        [string]$Test,
        [string]$ScriptPath,
        [hashtable]$Arguments,
        [int]$ExpectedExit,
        [string[]]$ExpectedOutput,
        [string[]]$UnexpectedOutput
    )

    $output = (& $ScriptPath @Arguments *>&1) -join "`n"
    if ($LASTEXITCODE -ne $ExpectedExit) {
        throw "${Test}: expected exit $ExpectedExit, got $LASTEXITCODE."
    }
    foreach ($message in $ExpectedOutput) {
        if (-not $output.Contains($message)) {
            throw "${Test}: missing diagnostic '$message'."
        }
    }
    if ($output.Contains('fixture-private-value')) {
        throw "${Test}: policy exposed fixture data."
    }
    foreach ($message in $UnexpectedOutput) {
        if ($output.Contains($message)) {
            throw "${Test}: unexpected diagnostic '$message'."
        }
    }
    Write-Output "Passed: $Test"
}

$tempInfra = Join-Path ([IO.Path]::GetTempPath()) "denz-policy-$([guid]::NewGuid())"
$bootstrap = Join-Path $tempInfra 'bootstrap'
$cache = Join-Path $tempInfra '.terraform/modules'
New-Item -ItemType Directory -Path $bootstrap, $cache | Out-Null

function New-FixtureValuesModule {
    param($Module, $Prior)

    $result = @{}
    if ($Module.address) { $result.address = $Module.address }
    $result.resources = @(foreach ($resource in $Module.resources) {
        if ($Prior.ContainsKey($resource.address)) { $Prior[$resource.address] }
    })
    if ($Module.child_modules) {
        $result.child_modules = @(foreach ($child in $Module.child_modules) { New-FixtureValuesModule $child $Prior })
    }
    return $result
}

function Get-FixtureManagedResources {
    param($Module)

    $Module.resources | Where-Object mode -CEQ 'managed'
    foreach ($child in $Module.child_modules) { Get-FixtureManagedResources $child }
}

function ConvertTo-ShowFixture {
    param([string]$Json)

    # Expand the scenario inputs into both sides of Terraform's show format.
    # Preserve explicit action sequences, before images and unknown masks.
    $plan = ConvertFrom-Json $Json
    $root = $plan.planned_values.root_module
    $operations = @{}
    foreach ($entry in $plan.resource_changes) { $operations.Add($entry.address, $entry) }
    $prior = @{}
    foreach ($resource in (Get-FixtureManagedResources $root)) {
        $address = $resource.address
        if (!$operations.ContainsKey($address)) {
            $operations.Add($address, [pscustomobject]@{ address = $address; mode = 'managed'; type = $resource.type
                change = [pscustomobject]@{ actions = @('no-op') } })
        }
        $change = $operations[$address].change
        $change | Add-Member -Force NoteProperty after $resource.values
        $before = switch ($change.actions -join ',') {
            'create' { $null }
            'no-op' { $resource.values }
            default { if ($change.before) { $change.before } else { [pscustomobject]@{} } }
        }
        $change | Add-Member -Force NoteProperty before $before
    }
    $removed = @()
    foreach ($entry in $operations.Values) {
        if (!$entry.change.PSObject.Properties['after_unknown']) {
            $entry.change | Add-Member NoteProperty after_unknown ([pscustomobject]@{})
        }
        if ($null -ne $entry.change.before) {
            $resource = @{ address = $entry.address; mode = 'managed'; type = $entry.type; values = $entry.change.before }
            $prior.Add($entry.address, $resource)
            if (($entry.change.actions -join ',') -ceq 'delete') { $removed += $resource }
        }
    }
    $priorRoot = New-FixtureValuesModule $root $prior
    $priorRoot.resources += $removed
    $plan | Add-Member -Force NoteProperty prior_state @{ values = @{ root_module = $priorRoot } }
    $plan | Add-Member -Force NoteProperty resource_changes @($operations.Values)
    return ($plan | ConvertTo-Json -Depth 90)
}

try {
    foreach ($name in 'clean-dev', 'repeated-type', 'clean-shared', 'delete-only', 'wrong-location',
        'unknown-network-values', 'instance-key-redaction', 'dynamic-monitoring-setting', 'policy-violations') {
        ConvertTo-ShowFixture (Get-Content "$fixtures/$name.json.fixture" -Raw -Encoding UTF8) |
            Set-Content "$tempInfra/$name.json.fixture" -Encoding UTF8
    }
    Assert-PolicyResult 'Clean dev and child names' $checkPlan @{ PlanPath = "$tempInfra/clean-dev.json.fixture" } 0 $planPass
    Assert-PolicyResult 'Purpose segments on repeated types' $checkPlan @{ PlanPath = "$tempInfra/repeated-type.json.fixture" } 0 $planPass
    Assert-PolicyResult 'Shared environment names and tags' $checkPlan @{
        PlanPath = "$tempInfra/clean-shared.json.fixture"; Environment = 'shared'
    } 0 $planPass
    Assert-PolicyResult 'Delete-only remediation' $checkPlan @{ PlanPath = "$tempInfra/delete-only.json.fixture" } 0 $planPass
    Assert-PolicyResult 'Malformed JSON' $checkPlan @{ PlanPath = "$fixtures/malformed-plan.json.invalid" } 1 $invalidPlan
    Assert-PolicyResult 'Malformed module' $checkPlan @{ PlanPath = "$fixtures/malformed-module.json.fixture" } 1 $invalidPlan

    Assert-PolicyResult 'Missing env tag' $checkPlan @{ PlanPath = "$fixtures/missing-tag.json.fixture" } 1 `
        "azurerm_resource_group.missing_env: required tag 'env' is missing or incorrect."
    Assert-PolicyResult 'Update to the wrong region in a child module' $checkPlan @{ PlanPath = "$tempInfra/wrong-location.json.fixture" } 1 `
        'module.backend.module.storage.azurerm_storage_account.wrong_region: location must be swedencentral.'
    Assert-PolicyResult 'Unknown network location and tags' $checkPlan @{ PlanPath = "$tempInfra/unknown-network-values.json.fixture" } 1 @(
        'module.network.azurerm_virtual_network.backend: location must be known in the plan.'
        "module.network.azurerm_virtual_network.backend: required tag 'env' must be known in the plan."
        "module.network.azurerm_virtual_network.secondary: required tag 'env' must be known in the plan."
    ) @(
        "module.network.azurerm_virtual_network.secondary: required tag 'project'"
        "module.network.azurerm_virtual_network.secondary: required tag 'managed-by'"
    )
    Assert-PolicyResult 'Resource and module string instance keys are redacted' $checkPlan @{
        PlanPath = "$tempInfra/instance-key-redaction.json.fixture"
    } 1 'module.backend["<redacted>"].azurerm_application_insights.example["<redacted>"]: forbidden monitoring resource type.'
    Assert-PolicyResult 'Computed monitoring app setting in the desired plan' $checkPlan @{
        PlanPath = "$tempInfra/dynamic-monitoring-setting.json.fixture"
    } 1 'azurerm_function_app_flex_consumption.dynamic_settings: forbidden APPLICATIONINSIGHTS_ setting.'
    Assert-PolicyResult 'Violations across the desired plan' $checkPlan @{ PlanPath = "$tempInfra/policy-violations.json.fixture" } 1 @(
        "azurerm_resource_group.incorrect_tags: required tag 'project' is missing or incorrect."
        "azurerm_resource_group.incorrect_tags: required tag 'env' is missing or incorrect."
        "azurerm_resource_group.incorrect_tags: required tag 'managed-by' is missing or incorrect."
        "azurerm_resource_group.tags_omitted: required tag 'env' is missing or incorrect."
        'azurerm_service_plan.wrong_name: resource name does not match'
        'azurerm_storage_account.hyphenated: resource name does not match'
        'azurerm_function_app_flex_consumption.wrong_abbreviation: resource name does not match'
        'azurerm_virtual_network.wrong_abbreviation: resource name does not match'
        'azurerm_public_ip.unlisted_type: top-level Azure resource type is missing from the CAF policy catalog.'
        'azurerm_user_assigned_identity.wrong_environment: resource name does not match'
        'azurerm_resource_group.unchanged_wrong_region: location must be swedencentral.'
        'azurerm_application_insights.backend: forbidden monitoring resource type.'
        'azurerm_application_insights_web_test.backend: forbidden monitoring resource type.'
        'azurerm_log_analytics_workspace.backend: forbidden monitoring resource type.'
        'azurerm_monitor_diagnostic_setting.backend: forbidden monitoring resource type.'
        'azapi_resource.monitoring: forbidden monitoring resource type.'
    )

    $arguments = @{ InfraPath = $tempInfra }
    $source = Join-Path $bootstrap 'policy-fixture.tf'
    $tempPlan = Join-Path $tempInfra 'plan.json'
    $cleanPlan = Get-Content -LiteralPath "$fixtures/clean-dev.json.fixture" -Raw -Encoding UTF8
    $invalidStatuses = [ordered]@{
        'Missing complete'   = $cleanPlan.Replace('"complete": true,', '')
        'Missing errored'    = $cleanPlan.Replace('"errored": false,', '')
        'Nonboolean complete' = $cleanPlan.Replace('"complete": true', '"complete": 1')
        'Nonboolean errored'  = $cleanPlan.Replace('"errored": false', '"errored": 0')
        'Incomplete plan'    = $cleanPlan.Replace('"complete": true', '"complete": false')
        'Errored plan'       = $cleanPlan.Replace('"errored": false', '"errored": true')
    }
    foreach ($test in $invalidStatuses.Keys) {
        Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $invalidStatuses[$test])
        Assert-PolicyResult $test $checkPlan @{ PlanPath = $tempPlan } 1 $invalidPlan
    }
    $singleton = $cleanPlan.Replace('id-denz-dev-swc', 'id-denz-backend-dev-swc')
    Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $singleton)
    Assert-PolicyResult 'Purpose segment on a singleton type' $checkPlan @{ PlanPath = $tempPlan } 1 `
        'azurerm_user_assigned_identity.backend: resource name does not match'

    Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $cleanPlan.Replace('stdenzdevswc', 'stdenzprodswc'))
    Assert-PolicyResult 'Dev plan refuses a resource named for production' $checkPlan @{ PlanPath = $tempPlan } 1 `
        'azurerm_storage_account.data: resource name does not match the dev/swc naming convention'
    Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $cleanPlan.Replace('"env": "dev"', '"env": "prod"'))
    Assert-PolicyResult 'Dev plan refuses a resource tagged for production' $checkPlan @{ PlanPath = $tempPlan } 1 `
        "azurerm_service_plan.backend: required tag 'env' is missing or incorrect."

    $ordinaryAppSettingValues = $cleanPlan.Replace('"AzureWebJobsStorage__credential": "managedidentity"',
        '"name": "APPLICATIONINSIGHTS_CONNECTION_STRING", "value": "documentation"')
    Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $ordinaryAppSettingValues)
    Assert-PolicyResult 'AzureRM plan accepts ordinary map keys with a monitoring-looking value' $checkPlan @{ PlanPath = $tempPlan } 0 $planPass

    $unknownAppSettingValue = $cleanPlan.Replace('AzureWebJobsStorage__clientId', 'APPLICATIONINSIGHTS_CONNECTION_STRING')
    Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $unknownAppSettingValue)
    Assert-PolicyResult 'Forbidden app setting key with an unknown value' $checkPlan @{ PlanPath = $tempPlan } 1 `
        'azurerm_function_app_flex_consumption.backend: forbidden APPLICATIONINSIGHTS_ setting.'

    $unknownAppSettingKeys = $cleanPlan.Replace('{ "app_settings": { "AzureWebJobsStorage__clientId": true } }', '{ "app_settings": true }')
    Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $unknownAppSettingKeys)
    Assert-PolicyResult 'App setting keys unavailable at plan time' $checkPlan @{ PlanPath = $tempPlan } 1 `
        'azurerm_function_app_flex_consumption.backend: app setting names must be known in the plan.'

    $validAddressPlan = Get-Content -LiteralPath "$fixtures/instance-key-redaction.json.fixture" -Raw -Encoding UTF8
    Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $validAddressPlan.Replace('.example[', '.fixture-private-value/invalid['))
    Assert-PolicyResult 'Malformed address is rejected without printing input' $checkPlan @{ PlanPath = $tempPlan } 1 $invalidPlan

    $arm = Get-Content -LiteralPath "$fixtures/arm-dev.json.fixture" -Raw -Encoding UTF8
    Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value $arm
    Assert-PolicyResult 'AzAPI site and readable drift with hostile instance key' $checkPlan @{ PlanPath = $tempPlan; Summary = $true } 0 @(
        'change azapi_update_resource.web (1)', 'Plan: 0 to add, 1 to change, 0 to destroy.'
    ) @('<script>', '@mention', 'ssl3')
    $shapeFailures = [ordered]@{
        'Managed plan omits its operations' = { param($p) $p.PSObject.Properties.Remove('resource_changes') }
        'Managed plan replaces its operations with an empty array' = { param($p) $p.resource_changes = @() }
        'Managed plan omits an unchanged operation' = { param($p) $p.resource_changes = @($p.resource_changes[1]) }
        'Changes-only managed resource' = { param($p) $p.planned_values.root_module.resources = @($p.planned_values.root_module.resources[1]) }
        'Managed plan omits prior state' = { param($p) $p.PSObject.Properties.Remove('prior_state') }
        'Managed operation omits before or after evidence' = { param($p) $p.resource_changes[1].change.PSObject.Properties.Remove('after') }
        'Managed operation omits unknown-value evidence' = { param($p) $p.resource_changes[1].change.PSObject.Properties.Remove('after_unknown') }
        'Managed operation disagrees with planned values' = { param($p) $p.resource_changes[1].change.after.body.properties.minTlsVersion = '1.3' }
        'Managed operation disagrees with prior state' = { param($p) $p.resource_changes[1].change.before.body.properties.minTlsVersion = '1.3' }
        'Managed operation uses malformed actions' = { param($p) $p.resource_changes[1].change.actions = @('delete,create') }
        'Managed operation claims deletion for a desired resource' = { param($p) $p.resource_changes[1].change.actions = @('delete'); $p.resource_changes[1].change.after = $null }
        'Managed operation claims a no-op with different before and after' = { param($p) $p.resource_changes[1].change.actions = @('no-op') }
        'Managed operation duplicates an instance' = { param($p) $p.resource_changes += $p.resource_changes[0] }
        'Managed addresses cannot be disguised as data' = { param($p)
            $p.resource_changes[0].mode = 'data'
            $p.planned_values.root_module.resources[0].mode = 'data'
            $p.prior_state.values.root_module.resources[0].mode = 'data'
        }
        'Managed operation claims a deposed object absent from prior state' = { param($p)
            $entry = $p.resource_changes[1]
            $entry | Add-Member NoteProperty deposed 'deadbeef'
            $entry.change.actions = @('delete')
            $entry.change.after = $null
            $p.planned_values.root_module.resources = @($p.planned_values.root_module.resources[0])
            $p.prior_state.values.root_module.resources = @($p.prior_state.values.root_module.resources[0])
        }
    }
    foreach ($name in $shapeFailures.Keys) {
        $shape = ConvertFrom-Json $arm
        & $shapeFailures[$name] $shape
        $shape | ConvertTo-Json -Depth 90 | Set-Content -LiteralPath $tempPlan -Encoding UTF8
        Assert-PolicyResult $name $checkPlan @{ PlanPath = $tempPlan } 1 $invalidPlan
        Assert-PolicyResult "$name with summary" $checkPlan @{ PlanPath = $tempPlan; Summary = $true } 1 $invalidPlan `
            @('No infrastructure changes.', 'Plan: ')
    }

    # Purely local Terraform plans for built-in resources. No providers, backend,
    # refresh, or apply are needed to assert the actual show JSON encoding.
    $native = Join-Path $tempInfra 'native'
    New-Item -ItemType Directory -Path "$native/child" | Out-Null
    Set-Content -LiteralPath "$native/main.tf" -Encoding ASCII -Value 'terraform {}'
    $previousDataDir = $env:TF_DATA_DIR
    $env:TF_DATA_DIR = "$native/data"
    try {
        & terraform "-chdir=$native" init -backend=false -input=false -no-color | Out-Null
        if ($LASTEXITCODE) { throw 'Cannot initialize the built-in Terraform fixture.' }
        & terraform "-chdir=$native" plan -refresh=false -lock=false -input=false '-out=empty.tfplan' -no-color | Out-Null
        if ($LASTEXITCODE) { throw 'Cannot produce the empty Terraform fixture.' }
        & terraform "-chdir=$native" show -json empty.tfplan | Set-Content -LiteralPath $tempPlan -Encoding UTF8
        if ($LASTEXITCODE) { throw 'Cannot render the empty Terraform fixture.' }
        Assert-PolicyResult 'Actual empty Terraform plan omits an empty changes array' $checkPlan @{ PlanPath = $tempPlan; Summary = $true } 0 `
            @('No infrastructure changes.', 'Plan: 0 to add, 0 to change, 0 to destroy.')

        Set-Content -LiteralPath "$native/main.tf" -Encoding ASCII -Value @'
module "child" {
  source = "./child"
}
moved {
  from = module.child.terraform_data.old
  to   = module.child.terraform_data.current
}
'@
        Set-Content -LiteralPath "$native/child/main.tf" -Encoding ASCII -Value @'
resource "terraform_data" "current" {
  input = "kept"
}
'@
        Set-Content -LiteralPath "$native/terraform.tfstate" -Encoding ASCII -Value @'
{"version":4,"terraform_version":"1.14.9","serial":1,"lineage":"00000000-0000-4000-8000-000000000000","outputs":{},"resources":[
  {"module":"module.child","mode":"managed","type":"terraform_data","name":"old","provider":"provider[\"terraform.io/builtin/terraform\"]","instances":[
    {"schema_version":0,"attributes":{"id":"current","input":{"value":"kept","type":"string"},"output":{"value":"kept","type":"string"},"triggers_replace":null}},
    {"schema_version":0,"deposed":"deadbeef","attributes":{"id":"deposed","input":null,"output":null,"triggers_replace":null}}
  ]}
]}
'@
        & terraform "-chdir=$native" init -backend=false -input=false -no-color | Out-Null
        if ($LASTEXITCODE) { throw 'Cannot initialize the nested Terraform fixture.' }
        & terraform "-chdir=$native" plan -refresh=false -lock=false -input=false '-out=moved.tfplan' -no-color | Out-Null
        if ($LASTEXITCODE) { throw 'Cannot produce the moved Terraform fixture.' }
        & terraform "-chdir=$native" show -json moved.tfplan | Set-Content -LiteralPath $tempPlan -Encoding UTF8
        if ($LASTEXITCODE) { throw 'Cannot render the moved Terraform fixture.' }
        Assert-PolicyResult 'Actual nested move and deposed delete reconcile with Terraform prior state' $checkPlan @{
            PlanPath = $tempPlan; Summary = $true
        } 0 @('move other managed resource (1)', 'destroy other managed resource (1)', 'Plan: 0 to add, 0 to change, 1 to destroy.') `
            @('module.child', 'deadbeef')
    } finally {
        $env:TF_DATA_DIR = $previousDataDir
    }
    foreach ($case in @(
        @{ Name = 'Computed ARM monitoring name'; Old = 'DenzStorage__clientId'; New = 'APPLICATIONINSIGHTS_CONNECTION_STRING'; Diagnostic = 'forbidden APPLICATIONINSIGHTS_ setting.' }
        @{ Name = 'Unknown ARM setting name'; Old = '"name": false'; New = '"name": true'; Diagnostic = 'app setting names must be known in the plan.' }
        @{ Name = 'Unknown ARM type'; Old = '"type": false'; New = '"type": true'; Diagnostic = 'ARM resource type must be known' }
        @{ Name = 'ARM tag absent'; Old = '"env": "dev", '; New = ''; Diagnostic = "required tag 'env' is missing or incorrect." }
        @{ Name = 'ARM wrong region'; Old = '"swedencentral"'; New = '"westeurope"'; Diagnostic = 'location must be swedencentral.' }
        @{ Name = 'Separate opaque ARM settings writer'; Old = '"name": "web"'; New = '"name": "appsettings"'; Diagnostic = 'only the readable web configuration may be managed separately.' }
    )) {
        Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value $arm.Replace($case.Old, $case.New)
        Assert-PolicyResult $case.Name $checkPlan @{ PlanPath = $tempPlan } 1 $case.Diagnostic
    }
    $storage = @'
{"format_version":"1.2","complete":true,"errored":false,"planned_values":{"root_module":{"resources":[
  {"address":"azapi_resource.state","mode":"managed","type":"azapi_resource","values":{
    "type":"Microsoft.Storage/storageAccounts@2025-06-01","name":"stdenzsharedswc","location":"swedencentral",
    "tags":{"project":"denz","env":"shared","managed-by":"terraform"},
    "body":{"properties":{"allowSharedKeyAccess":false,"allowBlobPublicAccess":false,"defaultToOAuthAuthentication":true,"supportsHttpsTrafficOnly":true,"minimumTlsVersion":"TLS1_2"}}
  }}
]}}}
'@
    foreach ($account in 'state', 'backend') {
        $config = $storage
        if ($account -eq 'backend') { $config = $config.Replace('azapi_resource.state', 'azapi_resource.backend').Replace('shared', 'dev') }
        Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $config)
        $bootstrapPlan = @{ PlanPath = $tempPlan; Environment = 'bootstrap' }
        Assert-PolicyResult "Bootstrap ARM storage plan ($account)" $checkPlan $bootstrapPlan 0 $planPass
        foreach ($control in 'allowSharedKeyAccess', 'allowBlobPublicAccess', 'defaultToOAuthAuthentication', 'supportsHttpsTrafficOnly') {
            Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture ($config -replace "`"$control`":(true|false),", ''))
            Assert-PolicyResult "ARM plan rejects missing $control ($account)" $checkPlan $bootstrapPlan 1 `
                "azapi_resource.${account}: ARM storage control $control"
        }
        Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $config.Replace('TLS1_2', 'TLS1_1'))
        Assert-PolicyResult "ARM plan rejects weak TLS ($account)" $checkPlan $bootstrapPlan 1 "azapi_resource.${account}: ARM storage minimum TLS"
        Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture ($config -replace 'stdenz(shared|dev)swc', 'stdenzprodswc'))
        Assert-PolicyResult "Bootstrap plan refuses a resource named for production ($account)" $checkPlan $bootstrapPlan 1 `
            "azapi_resource.${account}: resource name does not match"
        Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture ($config -replace '"env":"(shared|dev)"', '"env":"prod"'))
        Assert-PolicyResult "Bootstrap plan refuses a resource tagged for production ($account)" $checkPlan $bootstrapPlan 1 `
            "azapi_resource.${account}: required tag 'env' is missing or incorrect."
    }

    $placed = @'
{"format_version":"1.2","complete":true,"errored":false,"planned_values":{"root_module":{"resources":[
  {"address":"azapi_resource.table","mode":"managed","type":"azapi_resource","values":{
    "type":"Microsoft.Storage/storageAccounts/tableServices/tables@2025-06-01","name":"prod",
    "parent_id":"/subscriptions/x/resourceGroups/rg-denz-dev-swc/providers/Microsoft.Storage/storageAccounts/stdenzdevswc/tableServices/default"}},
  {"address":"azurerm_role_assignment.probe","mode":"managed","type":"azurerm_role_assignment","values":{
    "scope":"/subscriptions/x/resourceGroups/rg-denz-shared-swc"}},
  {"address":"azurerm_federated_identity_credential.ci","mode":"managed","type":"azurerm_federated_identity_credential","values":{
    "resource_group_name":"rg-denz-shared-swc"}}
]}}}
'@
    foreach ($environment in 'dev', 'bootstrap') {
        $placedPlan = @{ PlanPath = $tempPlan; Environment = $environment }
        Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $placed)
        Assert-PolicyResult "Children inside the dev resource groups ($environment)" $checkPlan $placedPlan 0 $planPass
        foreach ($case in @(
            @{ Name = 'a table in a production account'; Old = 'rg-denz-dev-swc/providers/Microsoft.Storage/storageAccounts/stdenzdevswc'
                New = 'rg-denz-prod-swc/providers/Microsoft.Storage/storageAccounts/stdenzprodswc'; Diagnostic = 'azapi_resource.table: parent_id' }
            @{ Name = 'a grant on a production group'; Old = '"scope":"/subscriptions/x/resourceGroups/rg-denz-shared-swc"'
                New = '"scope":"/subscriptions/x/resourceGroups/rg-denz-prod-swc"'; Diagnostic = 'azurerm_role_assignment.probe: scope' }
            @{ Name = 'a grant on the subscription'; Old = '"scope":"/subscriptions/x/resourceGroups/rg-denz-shared-swc"'
                New = '"scope":"/subscriptions/x"'; Diagnostic = 'azurerm_role_assignment.probe: scope' }
            @{ Name = 'a production resource group name'; Old = '"resource_group_name":"rg-denz-shared-swc"'
                New = '"resource_group_name":"rg-denz-prod-swc"'; Diagnostic = 'azurerm_federated_identity_credential.ci: resource_group_name' }
        )) {
            Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $placed.Replace($case.Old, $case.New))
            Assert-PolicyResult "Plan refuses $($case.Name) ($environment)" $checkPlan $placedPlan 1 "$($case.Diagnostic) must stay inside the dev resource groups."
        }
    }
    $tenant = @'
{"format_version":"1.2","complete":true,"errored":false,"planned_values":{"root_module":{"resources":[
  {"address":"azapi_resource.external_tenant","mode":"managed","type":"azapi_resource","values":{
    "type":"Microsoft.AzureActiveDirectory/ciamDirectories@2023-05-17-preview","name":"ciamdenzdeveu","location":"Europe",
    "tags":{"project":"denz","env":"dev","managed-by":"terraform"},
    "body":{"sku":{"name":"Base","tier":"A0"}}
  }}
]}}}
'@
    $create = $tenant.Replace(']}}}', ']}},"resource_changes":[{"address":"azapi_resource.external_tenant","mode":"managed","type":"azapi_resource","change":{"actions":["create"],"after_unknown":{"id":true,"output":true}}}]}')
    $import = $tenant.Replace(']}}}', ']}},"resource_changes":[{"address":"azapi_resource.external_tenant","mode":"managed","type":"azapi_resource","change":{"actions":["no-op"],"importing":{"id":"/subscriptions/x/resourceGroups/rg-denz-shared-swc/providers/Microsoft.AzureActiveDirectory/ciamDirectories/ciamdenzdeveu"}}}]}')
    $bootstrapPlan = @{ PlanPath = $tempPlan; Environment = 'bootstrap' }
    foreach ($case in @(@{ Name = 'creating'; Plan = $create }, @{ Name = 'importing'; Plan = $import })) {
        Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $case.Plan)
        Assert-PolicyResult "Customer tenant exception accepts a plan $($case.Name) the tenant" $checkPlan $bootstrapPlan 0 $planPass
    }
    $unlisted = 'top-level Azure resource type is missing from the CAF policy catalog.'
    $second = $tenant.Replace(']}}}', ',{"address":"azapi_resource.second_tenant","mode":"managed","type":"azapi_resource","values":{"type":"Microsoft.AzureActiveDirectory/ciamDirectories@2023-05-17-preview","name":"ciamdenzdeveu","location":"Europe","tags":{"project":"denz","env":"dev","managed-by":"terraform"}}}]}}}')
    foreach ($case in @(
        @{ Name = 'a second tenant'; Plan = $second; Diagnostic = "azapi_resource.second_tenant: $unlisted" }
        @{ Name = 'another tenant name'; Plan = $tenant.Replace('"name":"ciamdenzdeveu"', '"name":"ciamdenzprodeu"')
            Diagnostic = 'azapi_resource.external_tenant: the customer tenant must be named ciamdenzdeveu.' }
        @{ Name = 'another address'; Plan = $tenant.Replace('azapi_resource.external_tenant', 'azapi_resource.tenant')
            Diagnostic = "azapi_resource.tenant: $unlisted" }
        @{ Name = 'a module address'; Plan = $tenant.Replace('"resources":[', '"child_modules":[{"address":"module.tenant","resources":[').Replace('azapi_resource.external_tenant', 'module.tenant.azapi_resource.external_tenant').Replace(']}}}', ']}]}}}')
            Diagnostic = "module.tenant.azapi_resource.external_tenant: $unlisted" }
        @{ Name = 'another data location'; Plan = $tenant.Replace('"location":"Europe"', '"location":"United States"')
            Diagnostic = 'azapi_resource.external_tenant: location must be Europe.' }
        @{ Name = 'the regional location'; Plan = $tenant.Replace('"location":"Europe"', '"location":"swedencentral"')
            Diagnostic = 'azapi_resource.external_tenant: location must be Europe.' }
        @{ Name = 'a missing tag'; Plan = $tenant.Replace('"env":"dev",', '')
            Diagnostic = "azapi_resource.external_tenant: required tag 'env' is missing or incorrect." }
        @{ Name = 'another environment tag'; Plan = $tenant.Replace('"env":"dev"', '"env":"shared"')
            Diagnostic = "azapi_resource.external_tenant: required tag 'env' is missing or incorrect." }
        @{ Name = 'another resource type'; Plan = $tenant.Replace('Microsoft.AzureActiveDirectory/ciamDirectories@2023-05-17-preview', 'Microsoft.AzureActiveDirectory/b2cDirectories@2023-05-17-preview')
            Diagnostic = "azapi_resource.external_tenant: $unlisted" }
        @{ Name = 'a storage account at the tenant address'; Plan = $tenant.Replace('Microsoft.AzureActiveDirectory/ciamDirectories@2023-05-17-preview', 'Microsoft.Storage/storageAccounts@2025-06-01')
            Diagnostic = 'azapi_resource.external_tenant: location must be swedencentral.' }
    )) {
        Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $case.Plan)
        Assert-PolicyResult "Customer tenant exception refuses $($case.Name)" $checkPlan $bootstrapPlan 1 $case.Diagnostic
    }
    Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $tenant)
    foreach ($environment in 'dev', 'shared') {
        Assert-PolicyResult "Customer tenant exception does not apply to $environment plans" $checkPlan @{
            PlanPath = $tempPlan; Environment = $environment
        } 1 "azapi_resource.external_tenant: $unlisted"
    }

    $identity = @'
{"format_version":"1.2","complete":true,"errored":false,"planned_values":{"root_module":{"resources":[
  {"address":"azuread_application.api","mode":"managed","type":"azuread_application","values":{"sign_in_audience":"AzureADMyOrg","password":[],"public_client":[],"web":[],"single_page_application":[]}},
  {"address":"azuread_application.android","mode":"managed","type":"azuread_application","values":{"sign_in_audience":"AzureADMyOrg","password":[],"web":[],"single_page_application":[],
    "public_client":[{"redirect_uris":["msauth://dk.rohden.denz/fixture%3D"]}]}},
  {"address":"azuread_application_identifier_uri.api","mode":"managed","type":"azuread_application_identifier_uri","values":{}},
  {"address":"azuread_application_pre_authorized.android","mode":"managed","type":"azuread_application_pre_authorized","values":{}},
  {"address":"azuread_service_principal.api","mode":"managed","type":"azuread_service_principal","values":{}},
  {"address":"azuread_service_principal_delegated_permission_grant.android_api","mode":"managed","type":"azuread_service_principal_delegated_permission_grant","values":{}}
]}},"resource_changes":[{"address":"azuread_application.android","mode":"managed","type":"azuread_application","change":{"actions":["create"],
  "after_unknown":{"id":true,"client_id":true,"password":[],"web":[],"public_client":[{"redirect_uris":[false]}]}}}]}
'@
    $identityPlan = @{ PlanPath = $tempPlan; Environment = 'identity' }
    Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $identity)
    Assert-PolicyResult 'Identity plan with only the secretless registrations' $checkPlan $identityPlan 0 $planPass

    $redirect = '"msauth://dk.rohden.denz/fixture%3D"'
    $foreignRedirect = 'azuread_application.android: redirect URIs must be known and start with msauth://dk.rohden.denz/.'
    $audience = 'azuread_application.api: sign-in audience must be AzureADMyOrg.'
    $apiAudience = '"azuread_application","values":{"sign_in_audience":"AzureADMyOrg","password":[],"public_client":[]'
    $disallowed = 'resource type is not allowed in the identity root.'
    $cases = @(
        @{ Name = 'another identity resource type'; Plan = $identity.Replace('azuread_service_principal.api', 'azuread_group.api').Replace('"type":"azuread_service_principal","values"', '"type":"azuread_group","values"')
            Diagnostic = "azuread_group.api: $disallowed" }
        @{ Name = 'an Azure resource'; Plan = $identity.Replace('azuread_service_principal.api', 'azurerm_resource_group.api').Replace('"type":"azuread_service_principal","values"', '"type":"azurerm_resource_group","values"')
            Diagnostic = "azurerm_resource_group.api: $disallowed" }
        @{ Name = 'a password resource'; Plan = $identity.Replace('azuread_application_identifier_uri.api', 'azuread_application_password.api').Replace('"type":"azuread_application_identifier_uri"', '"type":"azuread_application_password"')
            Diagnostic = "azuread_application_password.api: $disallowed" }
        @{ Name = 'a certificate resource'; Plan = $identity.Replace('azuread_application_identifier_uri.api', 'azuread_application_certificate.api').Replace('"type":"azuread_application_identifier_uri"', '"type":"azuread_application_certificate"')
            Diagnostic = "azuread_application_certificate.api: $disallowed" }
        @{ Name = 'a password block'; Plan = $identity.Replace($apiAudience, $apiAudience.Replace('"password":[]', '"password":[{"display_name":"fixture-private-value"}]'))
            Diagnostic = 'azuread_application.api: a password credential is not allowed.' }
        @{ Name = 'a wider audience'; Plan = $identity.Replace($apiAudience, $apiAudience.Replace('AzureADMyOrg', 'AzureADMultipleOrgs'))
            Diagnostic = $audience }
        @{ Name = 'a redirect to another app'; Plan = $identity.Replace($redirect, '"msauth://dk.rohden.other/fixture-private-value"')
            Diagnostic = $foreignRedirect }
        @{ Name = 'an added web address redirect'; Plan = $identity.Replace($redirect, "$redirect,`"https://fixture-private-value.invalid/`"").Replace('"after_unknown":{"id":true,"client_id":true,"password":[],"web":[],"public_client":[{"redirect_uris":[false]}]}', '"after_unknown":{}')
            Diagnostic = $foreignRedirect }
        @{ Name = 'a web platform redirect'; Plan = $identity.Replace('"password":[],"web":[],"single_page_application":[],
    "public_client"', '"password":[],"web":[{"redirect_uris":["https://fixture-private-value.invalid/"]}],"single_page_application":[],
    "public_client"')
            Diagnostic = $foreignRedirect }
        @{ Name = 'a single-page redirect'; Plan = $identity.Replace('"single_page_application":[],
    "public_client"', '"single_page_application":[{"redirect_uris":["https://fixture-private-value.invalid/"]}],
    "public_client"')
            Diagnostic = $foreignRedirect }
        @{ Name = 'an unknown redirect'; Plan = $identity.Replace('"redirect_uris":[false]', '"redirect_uris":true')
            Diagnostic = $foreignRedirect }
        @{ Name = 'unknown settings'; Plan = $identity.Replace('"after_unknown":{"id":true,"client_id":true,"password":[],"web":[],"public_client":[{"redirect_uris":[false]}]}', '"after_unknown":true')
            Diagnostic = 'azuread_application.android: identity settings must be known in the plan.' }
        @{ Name = 'destroying an unexpected resource'; Plan = $identity.Replace('"resource_changes":[', '"resource_changes":[{"address":"azuread_group.old","mode":"managed","type":"azuread_group","change":{"actions":["delete"],"before":{},"after":null,"after_unknown":{}}},')
            Diagnostic = "azuread_group.old: $disallowed" }
    )
    foreach ($case in $cases) {
        if ($case.Plan -ceq $identity) { throw "Identity fixture unchanged: $($case.Name)" }
        Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $case.Plan)
        Assert-PolicyResult "Identity plan rejects $($case.Name)" $checkPlan $identityPlan 1 $case.Diagnostic
    }
    Set-Content -LiteralPath $tempPlan -Encoding UTF8 -Value (ConvertTo-ShowFixture $identity)
    foreach ($environment in 'dev', 'shared', 'bootstrap') {
        Assert-PolicyResult "Identity resource outside the identity root ($environment)" $checkPlan @{
            PlanPath = $tempPlan; Environment = $environment
        } 1 'azuread_application.api: identity-directory resources belong only to the identity root.'
    }

    Set-Content -LiteralPath (Join-Path $cache 'ignored.tf') -Encoding UTF8 -Value @'
resource "azurerm_log_analytics_workspace" "cached" {}
'@
    Set-Content -LiteralPath $source -Encoding UTF8 -Value @'
# resource "azurerm_application_insights" "comment" {}
// APPLICATIONINSIGHTS_CONNECTION_STRING = "comment"
/* resource "azurerm_monitor_diagnostic_setting" "comment" {} */
data "azurerm_log_analytics_workspace" "external" {}
resource "azurerm_function_app_flex_consumption" "backend" {
  app_settings = { DenzStorage__credential = "managedidentity", Example = "APPLICATIONINSIGHTS_EXAMPLE" }
}
locals {
  documentation = {
    name  = "APPLICATIONINSIGHTS_CONNECTION_STRING"
    value = "Do not configure this setting"
    child = {
      name = "APPLICATIONINSIGHTS_CONNECTION_STRING"
      nested = { value = "different object", name = "APPLICATIONINSIGHTS_CONNECTION_STRING" }
    }
  }
  example = <<-TEXT
    resource "azurerm_application_insights" "heredoc" {}
    APPLICATIONINSIGHTS_CONNECTION_STRING = "heredoc"
  TEXT
}
'@
    Assert-PolicyResult 'Clean source with comments, a heredoc, a data entry and a cache' $scan $arguments 0 'No forbidden monitoring resources or settings found.'

    $site = @'
locals {
  manual = [{name = "APPLICATIONINSIGHTS_CONNECTION_STRING", value = "Do not configure this setting"}]
}
resource "azapi_resource" "inline_site" {
  type = "Microsoft.Web/sites@2025-03-01"
  body = { properties = { siteConfig = {
    documentation = { name = "APPLICATIONINSIGHTS_CONNECTION_STRING", value = "Do not configure this setting" }
    appSettings = local.manual
  } } }
}
'@
    Set-Content -LiteralPath $source -Encoding UTF8 -Value $site
    Assert-PolicyResult 'Indirect site settings and nested documentation are left to evaluated plan policy' $scan $arguments 0 `
        'No forbidden monitoring resources or settings found.'
    foreach ($pair in 'name = "APPLICATIONINSIGHTS_CONNECTION_STRING", value = "fixture-private-value"',
        '"value": "fixture-private-value", "name": "APPLICATIONINSIGHTS_CONNECTION_STRING"') {
        Set-Content -LiteralPath $source -Encoding UTF8 -Value $site.Replace('appSettings = local.manual', "appSettings = [{ $pair }]")
        Assert-PolicyResult "Source rejects inline ARM settings in declared attribute order: $($pair.Split(' ')[0])" $scan $arguments 1 `
            'Forbidden APPLICATIONINSIGHTS_ setting in bootstrap/policy-fixture.tf: azapi_resource.inline_site'
    }
    Set-Content -LiteralPath $source -Encoding UTF8 -Value $site.Replace('appSettings = local.manual',
        'appSettings = { name = "APPLICATIONINSIGHTS_CONNECTION_STRING", value = "documentation" }')
    Assert-PolicyResult 'HCL ARM name/value detection requires a list entry' $scan $arguments 0 'No forbidden monitoring resources or settings found.'
    Set-Content -LiteralPath $source -Encoding UTF8 -Value $site.Replace('appSettings = local.manual',
        'appSettings = [{ name = "APPLICATIONINSIGHTS_${var.suffix}", value = "fixture-private-value" }]')
    Assert-PolicyResult 'Computed inline ARM name is left to evaluated plan policy' $scan $arguments 0 `
        'No forbidden monitoring resources or settings found.'

    Copy-Item -LiteralPath "$fixtures/clean-template.tf.fixture" -Destination $source
    Assert-PolicyResult 'Clean quoted templates with nested interpolation' $scan $arguments 0 'No forbidden monitoring resources or settings found.'

    Copy-Item -LiteralPath "$fixtures/forbidden-zipmap.tf.fixture" -Destination $source
    Assert-PolicyResult 'Source rejects a literal monitoring key supplied through zipmap' $scan $arguments 1 `
        'Forbidden APPLICATIONINSIGHTS_ setting in bootstrap/policy-fixture.tf'

    foreach ($type in @(
        'azurerm_application_insights'
        'azurerm_application_insights_web_test'
        'azurerm_log_analytics_workspace'
    )) {
        Set-Content -LiteralPath $source -Encoding UTF8 -Value @"
resource /* comment between tokens */ "$type" added {}
"@
        Assert-PolicyResult "Source rejects $type" $scan $arguments 1 "bootstrap/policy-fixture.tf: $type.added"
    }

    Set-Content -LiteralPath $source -Encoding UTF8 -Value @'
resource "azurerm_monitor_diagnostic_setting" "workspace_sink" {
  name                       = "workspace-sink"
  target_resource_id         = var.target_resource_id
  log_analytics_workspace_id = var.workspace_resource_id
}
'@
    Assert-PolicyResult 'Source rejects a diagnostic setting targeting a workspace' $scan $arguments 1 `
        'bootstrap/policy-fixture.tf: azurerm_monitor_diagnostic_setting.workspace_sink'

    Set-Content -LiteralPath $source -Encoding UTF8 -Value @'
resource "azapi_resource" "monitoring" {
  type = "Microsoft.Insights/diagnosticSettings@2021-05-01-preview"
}
'@
    Assert-PolicyResult 'Source rejects an AzAPI diagnostic setting' $scan $arguments 1 'bootstrap/policy-fixture.tf: azapi_resource.monitoring'

    $settings = @{
        'unquoted map key' = 'APPLICATIONINSIGHTS_CONNECTION_STRING = "fixture-private-value"'
        'quoted map key'   = '"applicationinsights_connection_string": "fixture-private-value"'
    }
    foreach ($form in ($settings.Keys | Sort-Object)) {
        Set-Content -LiteralPath $source -Encoding UTF8 -Value @"
resource "azurerm_function_app_flex_consumption" "backend" {
  app_settings = { $($settings[$form]) }
}
"@
        Assert-PolicyResult "Source rejects monitoring setting ($form)" $scan $arguments 1 `
            'Forbidden APPLICATIONINSIGHTS_ setting in bootstrap/policy-fixture.tf: azurerm_function_app_flex_consumption.backend'
    }
    Set-Content -LiteralPath $source -Encoding UTF8 -Value @'
resource "azurerm_function_app_flex_consumption" "backend" {
  app_settings = { name = "APPLICATIONINSIGHTS_CONNECTION_STRING", value = "documentation" }
}
'@
    Assert-PolicyResult 'HCL AzureRM app_settings accepts ordinary name and value keys' $scan $arguments 0 `
        'No forbidden monitoring resources or settings found.'

    $clean = 'No forbidden monitoring resources or settings found.'
    foreach ($type in 'azuread_application_password', 'azuread_service_principal_password', 'azuread_application_certificate',
        'azuread_service_principal_certificate') {
        Set-Content -LiteralPath $source -Encoding UTF8 -Value "resource `"$type`" `"added`" {}"
        Assert-PolicyResult "Source rejects $type" $scan $arguments 1 "Forbidden identity credential in bootstrap/policy-fixture.tf: $type.added"
    }
    $application = @'
resource "azuread_application" "android" {
  display_name = "password"
  public_client {
    redirect_uris = [for hash in var.hashes : "msauth://dk.rohden.denz/${urlencode(replace(hash, "a:", ""))}"]
  }
}
'@
    Set-Content -LiteralPath $source -Encoding UTF8 -Value $application
    Assert-PolicyResult 'Source accepts the secretless Android registration' $scan $arguments 0 $clean
    foreach ($block in 'password { display_name = "fixture-private-value" }',
        'dynamic "password" {
    for_each = ["fixture-private-value"]
    content { display_name = password.value }
  }') {
        Set-Content -LiteralPath $source -Encoding UTF8 -Value $application.Replace('public_client {', "$block`n  public_client {")
        Assert-PolicyResult "Source rejects a password block: $($block.Split(' ')[0])" $scan $arguments 1 `
            'Forbidden identity credential in bootstrap/policy-fixture.tf: azuread_application.android'
    }
    $foreign = 'Foreign redirect URI in bootstrap/policy-fixture.tf: azuread_application.android'
    foreach ($redirects in '["https://fixture-private-value.invalid/"]', '["msauth://dk.rohden.other/fixture-private-value"]',
        '["msauth://dk.rohden.denz/a", "urn:ietf:wg:oauth:2.0:oob"]', 'toset(concat(local.uris, ["http://localhost"]))',
        'var.enabled == true ? [format("https://%s", var.host)] : []') {
        Set-Content -LiteralPath $source -Encoding UTF8 -Value ($application -replace 'redirect_uris = .*', "redirect_uris = $redirects")
        Assert-PolicyResult "Source rejects the redirect $redirects" $scan $arguments 1 $foreign
    }
    Set-Content -LiteralPath $source -Encoding UTF8 -Value $application.Replace('display_name = "password"',
        "web {`n    redirect_uris = [`"msauth://dk.rohden.denz/a`"]`n    homepage_url  = `"https://denz.invalid/`"`n  }")
    Assert-PolicyResult 'Source reads only redirect values as redirects' $scan $arguments 0 $clean

    Remove-Item -LiteralPath $source
    $jsonSource = Join-Path $tempInfra 'dev.tf.json'
    Set-Content -LiteralPath $jsonSource -Encoding UTF8 -Value '{"resource":{"azuread_application":{"android":{"public_client":{"redirect_uris":["msauth://dk.rohden.denz/a"]}}}}}'
    Assert-PolicyResult 'Terraform JSON accepts the Denz redirect' $scan $arguments 0 $clean
    Set-Content -LiteralPath $jsonSource -Encoding UTF8 -Value '{"resource":{"azuread_application":{"android":{"public_client":{"redirect_uris":["https://fixture-private-value.invalid/"]}}}}}'
    Assert-PolicyResult 'Terraform JSON rejects a foreign redirect' $scan $arguments 1 'Foreign redirect URI in dev.tf.json'
    Set-Content -LiteralPath $jsonSource -Encoding UTF8 -Value '{"resource":{"azuread_application":{"android":{"password":{"display_name":"fixture-private-value"}}}}}'
    Assert-PolicyResult 'Terraform JSON rejects a password block' $scan $arguments 1 'Forbidden identity credential in dev.tf.json: azuread_application.android'
    Set-Content -LiteralPath $jsonSource -Encoding UTF8 -Value '{"resource":{"azuread_application_password":{"added":{}}}}'
    Assert-PolicyResult 'Terraform JSON rejects a password resource' $scan $arguments 1 'Forbidden identity credential in dev.tf.json: azuread_application_password.added'
    $jsonMap = @'
{"resource":{"azurerm_function_app_flex_consumption":{"backend":{"app_settings":{"name":"APPLICATIONINSIGHTS_CONNECTION_STRING","value":"documentation"}}}}}
'@
    Set-Content -LiteralPath $jsonSource -Encoding UTF8 -Value $jsonMap
    Assert-PolicyResult 'Terraform JSON AzureRM app_settings accepts ordinary name and value keys' $scan $arguments 0 `
        'No forbidden monitoring resources or settings found.'
    Set-Content -LiteralPath $jsonSource -Encoding UTF8 -Value $jsonMap.Replace('"name":"APPLICATIONINSIGHTS_CONNECTION_STRING"',
        '"APPLICATIONINSIGHTS_CONNECTION_STRING":"fixture-private-value"')
    Assert-PolicyResult 'Terraform JSON AzureRM app_settings rejects a forbidden map key' $scan $arguments 1 `
        'Forbidden APPLICATIONINSIGHTS_ setting in dev.tf.json'

    Set-Content -LiteralPath $jsonSource -Encoding UTF8 -Value @'
{"locals":{"documentation":{"name":"APPLICATIONINSIGHTS_CONNECTION_STRING","value":"Do not configure this setting"}},"resource":{"azapi_update_resource":{"sink":{"type":"Microsoft.Insights/diagnosticSettings@2021-05-01-preview"}}}}
'@
    Assert-PolicyResult 'Source rejects an ARM update resource in Terraform JSON' $scan $arguments 1 `
        'azapi_update_resource.sink' 'Forbidden APPLICATIONINSIGHTS_ setting'
    $jsonSite = @'
{"locals":{"documentation":{"name":"APPLICATIONINSIGHTS_CONNECTION_STRING","value":"Do not configure this setting","nested":[{"value":"note","name":"APPLICATIONINSIGHTS_CONNECTION_STRING"}]}},"resource":{"azapi_resource":{"inline_site":{"type":"Microsoft.Web/sites@2025-03-01","body":{"properties":{"siteConfig":{"appSettings":[]}}}}}}}
'@
    Set-Content -LiteralPath $jsonSource -Encoding UTF8 -Value $jsonSite
    Assert-PolicyResult 'Terraform JSON accepts unrelated name/value pairs, including nested documentation' $scan $arguments 0 `
        'No forbidden monitoring resources or settings found.'
    foreach ($pair in '{"name":"APPLICATIONINSIGHTS_CONNECTION_STRING","value":"fixture-private-value"}',
        '{"value":"fixture-private-value","name":"APPLICATIONINSIGHTS_CONNECTION_STRING"}') {
        Set-Content -LiteralPath $jsonSource -Encoding UTF8 -Value $jsonSite.Replace('"appSettings":[]', "`"appSettings`":[$pair]")
        Assert-PolicyResult 'Terraform JSON rejects an inline ARM name/value setting' $scan $arguments 1 `
            'Forbidden APPLICATIONINSIGHTS_ setting in dev.tf.json: azapi_resource.inline_site'
    }
    Set-Content -LiteralPath $jsonSource -Encoding UTF8 -Value $jsonSite.Replace('"appSettings":[]',
        '"appSettings":{"name":"APPLICATIONINSIGHTS_CONNECTION_STRING","value":"documentation"}')
    Assert-PolicyResult 'Terraform JSON ARM name/value detection requires a list entry' $scan $arguments 0 `
        'No forbidden monitoring resources or settings found.'
    Set-Content -LiteralPath $jsonSource -Encoding UTF8 -Value '{"locals":{"settings":{"APPLICATIONINSIGHTS_CONNECTION_STRING":"fixture-private-value"}}}'
    Assert-PolicyResult 'Source rejects a Terraform JSON setting key' $scan $arguments 1 'Forbidden APPLICATIONINSIGHTS_ setting in dev.tf.json'
    Set-Content -LiteralPath $jsonSource -Encoding UTF8 -Value '{"locals":{"documentation":"APPLICATIONINSIGHTS_CONNECTION_STRING"}}'
    Assert-PolicyResult 'Source accepts Terraform JSON documentation values' $scan $arguments 0 'No forbidden monitoring resources or settings found.'
} finally {
    Remove-Item -LiteralPath $tempInfra -Recurse -Force
}
exit 0
