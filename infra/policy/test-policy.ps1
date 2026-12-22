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

    Remove-Item -LiteralPath $source
    $jsonSource = Join-Path $tempInfra 'dev.tf.json'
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
