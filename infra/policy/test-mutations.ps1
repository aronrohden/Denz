#requires -Version 5.1
param([ValidateSet('dev', 'bootstrap', 'both')][string]$Root = 'both')

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/hcl-source.ps1"
$infra = Split-Path $PSScriptRoot
$inventory = Join-Path $PSScriptRoot 'test-authority.ps1'
$temp = Join-Path ([IO.Path]::GetTempPath()) "denz-mutations-$([guid]::NewGuid())"

function Get-MutationIndex {
    param([string]$Source, [string]$Before, [string]$Within)

    $start = 0
    $end = $Source.Length
    if ($Within) {
        $tokens = @(Get-HclSourceToken $Source)
        $first = $Within.Split(' ')[0]
        $context = @($tokens | Where-Object {
            $_.Value -ceq $first -and [string]::CompareOrdinal($Source, $_.Index, $Within, 0, $Within.Length) -eq 0
        })
        if ($context.Count -ne 1) { throw "Missing or ambiguous mutation context: $Within" }
        $start = $context[0].Index + $Within.Length
        if ($Within.EndsWith('{')) {
            $close = $tokens | Where-Object {
                $_.Index -ge $start -and $_.Depth -eq $context[0].Depth -and $_.Value -eq '}'
            } | Select-Object -First 1
            if (!$close) { throw "Unterminated mutation context: $Within" }
            $end = $close.Index
        } else {
            $newline = $Source.IndexOf("`n", $start)
            if ($newline -ge 0) { $end = $newline }
        }
    }
    $index = $Source.IndexOf($Before, $start, $end - $start, [StringComparison]::Ordinal)
    if ($index -lt 0) { throw "Missing mutation target: $Before" }
    return $index
}

function Assert-InventoryRejected {
    param([string]$Label, [string]$Expected)

    try {
        & $inventory -InfraPath $temp -Root $target
        throw "$target accepted $Label."
    } catch {
        if (!$_.Exception.Message.EndsWith(": $Expected")) { throw }
        Write-Output "Rejected: $target $Label"
    }
}

function Assert-Rejected {
    param([string]$File, [string]$Before, [string]$After, [string]$Diagnostic, [string]$Within = '',
        [string]$SourceDiagnostic, [string]$UnexpectedDiagnostic)

    $path = Join-Path $work $File
    $source = [IO.File]::ReadAllText($path).Replace("`r`n", "`n")
    $index = Get-MutationIndex $source $Before $Within
    try {
        [IO.File]::WriteAllText($path, $source.Remove($index, $Before.Length).Insert($index, $After))
        if ($SourceDiagnostic) { Assert-InventoryRejected $Within $SourceDiagnostic }
        $errors = @(& terraform "-chdir=$work" test -json | ConvertFrom-Json | Where-Object {
            $_.type -eq 'diagnostic' -and $_.diagnostic.severity -eq 'error'
        })
        if ($LASTEXITCODE -ne 1 -or !$errors.Count) { throw "Mutation passed: $Within $Before -> $After" }
        foreach ($failure in $errors) {
            if (!$failure.diagnostic.detail.Contains($Diagnostic)) {
                throw "Unexpected failure for $Within $Before -> $After ($($failure.diagnostic.summary))."
            }
            if ($UnexpectedDiagnostic -and $failure.diagnostic.detail.Contains($UnexpectedDiagnostic)) {
                throw "Terraform named an unaffected account for $Within."
            }
        }
        Write-Output "Rejected: $File ($Diagnostic)"
    } finally {
        [IO.File]::WriteAllText($path, $source)
    }
}

function Assert-ExtraDeclarationRejected {
    param([string]$Label, [string]$Source, [string]$Filename = 'extra.tf', [string]$Expected = 'unexpected resource inventory.')

    $path = Join-Path $work $Filename
    if (Test-Path -LiteralPath $path) { throw "Mutation fixture already exists: $Filename" }
    try {
        [IO.File]::WriteAllText($path, $Source)
        Assert-InventoryRejected $Label $Expected
    } finally {
        Remove-Item -LiteralPath $path -Force
    }
}

function Test-ExtraDeclarations {
    $subscription = if ($target -eq 'bootstrap') { '00000000-0000-4000-8000-000000000000' } else { '6a803e98-cebf-4e80-abac-1dc32db85b80' }
    $account = "/subscriptions/$subscription/resourceGroups/rg-denz-dev-swc/providers/Microsoft.Storage/storageAccounts/stdenzdevswc"
    $principal = if ($target -eq 'bootstrap') { 'azurerm_user_assigned_identity.backend.principal_id' } else { 'data.azurerm_user_assigned_identity.backend.principal_id' }
    $benign = Join-Path $work 'inert.tf'
    if (Test-Path -LiteralPath $benign) { throw 'Mutation fixture already exists: inert.tf' }
    try {
        [IO.File]::WriteAllText($benign, @'
/* data "azurerm_storage_account" "ignored" {} */
locals {
  example = "${format("%s", "}")}"
  documentation = <<-END
    ignore_changes = all
    sensitive_body = {}
    data "azapi_resource_action" "ignored" {}
  END
}
'@ + "`n")
        & $inventory -InfraPath $temp -Root $target
    } finally {
        Remove-Item -LiteralPath $benign -Force
    }
    Assert-ExtraDeclarationRejected 'AzureRM third grant' @"
resource "azurerm_role_assignment" "extra" {
  scope                = "$account"
  principal_id         = $principal
  role_definition_name = "Contributor"
}
"@
    foreach ($weakening in 'shared key', 'anonymous blob access') {
        $sharedKeys = ($weakening -eq 'shared key').ToString().ToLowerInvariant()
        $publicBlobs = ($weakening -eq 'anonymous blob access').ToString().ToLowerInvariant()
        Assert-ExtraDeclarationRejected "AzureRM unapproved storage account ($weakening enabled)" @"
resource "azurerm_storage_account" "extra" {
  name                           = "stdenzextradevswc"
  resource_group_name            = "rg-denz-dev-swc"
  location                       = "swedencentral"
  account_tier                   = "Standard"
  account_replication_type       = "LRS"
  shared_access_key_enabled      = $sharedKeys
  allow_nested_items_to_be_public = $publicBlobs
  public_network_access_enabled  = false
  https_traffic_only_enabled     = true
  min_tls_version                = "TLS1_2"
  tags                           = { project = "denz", env = "dev", managed-by = "terraform" }
}
"@
    }
    Assert-ExtraDeclarationRejected 'AzAPI third grant via Terraform JSON' @"
{"resource":{"azapi_resource":{"extra":{
  "type":"Microsoft.Authorization/roleAssignments@2022-04-01",
  "parent_id":"$account",
  "name":"00000000-0000-4000-8000-000000000005",
  "body":{"properties":{
    "roleDefinitionId":"/subscriptions/$subscription/providers/Microsoft.Authorization/roleDefinitions/b24988ac-6180-42a0-ab88-20f7382dd24c",
    "principalId":"`${$principal}"
  }}
}}}}
"@ 'extra.tf.json'
    $override = if ($target -eq 'bootstrap') { 'allowSharedKeyAccess = true' } else { 'httpsOnly = false' }
    Assert-ExtraDeclarationRejected 'write-only backend body' @"
resource "azapi_resource" "backend" {
  sensitive_body = { properties = { $override } }
}
"@ 'extra_override.tf' 'hidden body or drift override.'
    Assert-ExtraDeclarationRejected 'comment-prefixed write-only body' @"
resource "azapi_resource" "backend" {
  /* prefix */ sensitive_body /* separator */ = { properties = { $override } }
}
"@ 'extra_override.tf' 'hidden body or drift override.'
    Assert-ExtraDeclarationRejected 'comment-prefixed drift override' @'
resource "azapi_resource" "backend" {
  lifecycle {
    /* prefix */ ignore_changes = [body]
  }
}
'@ 'extra_override.tf' 'hidden body or drift override.'
    Assert-ExtraDeclarationRejected 'comment-prefixed body exclusions' @'
resource "azapi_resource" "backend" {
  /* prefix */ ignore_body_changes = ["properties"]
}
'@ 'extra_override.tf' 'hidden body or drift override.'
    Assert-ExtraDeclarationRejected 'storage account lookup' @'
data /* prefix */ "azurerm_storage_account" "extra" {
  name                = "stdenzdevswc"
  resource_group_name = "rg-denz-dev-swc"
}
'@ 'extra.tf' 'unexpected data source inventory.'
    Assert-ExtraDeclarationRejected 'AzAPI action lookup' @"
data "azapi_resource_action" "extra" {
  type        = "Microsoft.Storage/storageAccounts@2025-06-01"
  resource_id = "$account"
  action      = "listKeys"
  method      = "POST"
}
"@ 'extra.tf' 'unexpected data source inventory.'
    Assert-ExtraDeclarationRejected 'Terraform JSON storage lookup' @'
{"data":{"azurerm_storage_account":{"extra":{"name":"stdenzdevswc","resource_group_name":"rg-denz-dev-swc"}}}}
'@ 'extra.tf.json' 'unexpected data source inventory.'
    if ($target -eq 'dev') {
        Assert-ExtraDeclarationRejected 'AzureRM identity writer' @'
resource "azurerm_user_assigned_identity" "extra" {
  name                = "id-denz-prod-swc"
  location            = var.location
  resource_group_name = data.azurerm_resource_group.environment.name
}
'@
        Assert-ExtraDeclarationRejected 'AzAPI storage writer' @"
resource "azapi_update_resource" "extra" {
  type        = "Microsoft.Storage/storageAccounts@2025-06-01"
  resource_id = "$account"
  body        = { properties = { allowSharedKeyAccess = true } }
}
"@
    }
}

function Test-Authority {
    $grants = @'
/* first = { role = local.blob_reader } */
first = { nested = { note = "}" } }
second = { role = local.blob_reader }
'@
    try {
        Get-MutationIndex $grants 'local.blob_reader' 'first = {'
        throw 'Mutation crossed into a later grant.'
    } catch {
        if ($_.Exception.Message -ne 'Missing mutation target: local.blob_reader') { throw }
        Write-Output 'Passed: missing mutation target cannot match a later grant.'
    }
    $trust = 'immutable owner and repo'
    Assert-Rejected identity.tf 'aronrohden@16116105/Denz@1496371755' 'aronrohden/Denz' $trust
    Assert-Rejected identity.tf '@16116105' '@16116106' $trust
    Assert-Rejected identity.tf '@1496371755' '@1496371756' $trust
    Assert-Rejected identity.tf ':pull_request' ':environment:dev' $trust
    Assert-Rejected identity.tf ':environment:dev' ':pull_request' $trust
    Assert-Rejected identity.tf 'token.actions.githubusercontent.com' 'example.invalid' $trust
    Assert-Rejected identity.tf 'AzureADTokenExchange' 'other' $trust
    Assert-Rejected identity.tf 'ci[each.key].id' 'ci["plan"].id' $trust

    $matrix = 'principal, scope and role triples'
    $subscriptionScope = '"/subscriptions/${data.azurerm_client_config.owner.subscription_id}"'
    foreach ($grant in 'plan_state', 'deploy_state') {
        Assert-Rejected rbac.tf '["tfstate-dev"]' '["tfstate-bootstrap"]' $matrix "$grant = {"
        Assert-Rejected rbac.tf 'azapi_resource.state_container["tfstate-dev"].id' $subscriptionScope $matrix "$grant = {"
    }
    foreach ($grant in 'backend_blobs', 'backend_tables') {
        Assert-Rejected rbac.tf 'backend.principal_id' 'ci["deploy"].principal_id' $matrix "$grant = {"
        Assert-Rejected rbac.tf 'azapi_resource.backend.id' 'azapi_resource.state.id' $matrix "$grant = {"
    }
    foreach ($grant in 'plan_dev', 'deploy_dev', 'deploy_inventory', 'deploy_compute') {
        Assert-Rejected rbac.tf 'azurerm_resource_group.dev.id' 'azurerm_resource_group.shared.id' $matrix "$grant = {"
        Assert-Rejected rbac.tf 'azurerm_resource_group.dev.id' $subscriptionScope $matrix "$grant = {"
    }
    Assert-Rejected rbac.tf 'azurerm_user_assigned_identity.backend.id' 'azurerm_resource_group.dev.id' $matrix 'deploy_attach = {'
    Assert-Rejected rbac.tf 'azurerm_user_assigned_identity.backend.id' $subscriptionScope $matrix 'deploy_attach = {'
    Assert-Rejected rbac.tf 'ci["deploy"].principal_id' 'ci["plan"].principal_id' $matrix 'deploy_compute = {'
    Assert-Rejected rbac.tf 'azurerm_role_definition.ci["state"].role_definition_resource_id' 'local.blob_contributor' $matrix 'deploy_state = {'
    Assert-Rejected rbac.tf 'azapi_resource.state.id' 'azapi_resource.backend.id' $matrix 'owner_state = {'
    Assert-Rejected rbac.tf 'azapi_resource.deployment.id' 'azapi_resource.backend.id' $matrix 'owner_package = {'
    Assert-Rejected rbac.tf 'local.blob_reader' 'local.blob_contributor' $matrix 'owner_package = {'
    Assert-Rejected rbac.tf 'azapi_resource.backend.id' 'azapi_resource.state.id' $matrix 'owner_tables = {'
    Assert-Rejected rbac.tf 'azapi_resource.backend.id' 'azurerm_resource_group.dev.id' $matrix 'owner_tables = {'
    Assert-Rejected rbac.tf 'local.table_contributor' 'local.blob_owner' $matrix 'owner_tables = {'
    foreach ($ci in 'plan', 'deploy') {
        Assert-Rejected rbac.tf 'data.azurerm_client_config.owner.object_id' "azurerm_user_assigned_identity.ci[`"$ci`"].principal_id" $matrix 'owner_tables = {'
        Assert-Rejected rbac.tf 'data.azurerm_client_config.owner.object_id' "azurerm_user_assigned_identity.ci[`"$ci`"].principal_id" $matrix 'owner_package = {'
    }

    $management = 'exact CI management actions'
    $data = 'only custom data actions'
    $roles = [IO.File]::ReadAllText((Join-Path $work 'rbac.tf'))
    foreach ($action in ([regex]::Matches($roles, '"Microsoft\.[^"]+"').Value | Sort-Object -Unique)) {
        $expected = if ($action.Contains('/blobs/')) { $data } else { $management }
        Assert-Rejected rbac.tf $action '"*"' $expected
    }
    foreach ($action in @(
        'Microsoft.Storage/storageAccounts/listKeys/action'
        'Microsoft.Web/sites/host/listkeys/action'
        'Microsoft.Web/sites/publishxml/action'
        'Microsoft.Web/sites/config/list/action'
        'Microsoft.Web/sites/write'
        'Microsoft.Web/sites/delete'
        'Microsoft.Resources/subscriptions/resourceGroups/write'
        'Microsoft.Storage/storageAccounts/write'
        'Microsoft.Storage/storageAccounts/tableServices/tables/write'
        'Microsoft.Storage/storageAccounts/tableServices/tables/delete'
        'Microsoft.ManagedIdentity/userAssignedIdentities/write'
        'Microsoft.ManagedIdentity/userAssignedIdentities/federatedIdentityCredentials/write'
        'Microsoft.Authorization/roleDefinitions/write'
        'Microsoft.Authorization/roleAssignments/write'
        'Microsoft.Authorization/roleAssignments/delete'
    )) {
        Assert-Rejected rbac.tf '"Microsoft.Web/sites/read"' "`"Microsoft.Web/sites/read`", `"$action`"" $management
    }
    Assert-Rejected rbac.tf 'containers/read"]' 'containers/delete"]' $management 'state = {'
    Assert-Rejected rbac.tf 'blobs/write"' 'blobs/delete"' $data
    Assert-Rejected rbac.tf '[each.value.group]' '[azurerm_resource_group.shared.id]' 'assignable only in its group'
    Assert-Rejected rbac.tf '[each.value.group]' "[$subscriptionScope]" 'assignable only in its group'
    Assert-Rejected rbac.tf 'each.value.group' $subscriptionScope 'assignable only in its group' 'resource "azurerm_role_definition" "ci" {'
}

function Test-Storage {
    foreach ($account in 'state', 'backend') {
        foreach ($setting in 'allowSharedKeyAccess = true', 'allowBlobPublicAccess = true',
            'defaultToOAuthAuthentication = false', 'supportsHttpsTrafficOnly = false', 'minimumTlsVersion = "TLS1_1"') {
            $body = "merge(local.account_body, { properties = merge(local.account_body.properties, { $setting }) })"
            $name = if ($account -eq 'state') { 'stdenzsharedswc' } else { 'stdenzdevswc' }
            $otherName = if ($account -eq 'state') { 'stdenzdevswc' } else { 'stdenzsharedswc' }
            Assert-Rejected storage.tf 'local.account_body' $body "Standard LRS account ${name}:" "resource `"azapi_resource`" `"$account`" {" `
                -UnexpectedDiagnostic "Standard LRS account ${otherName}:"
        }
    }
    foreach ($resource in 'state', 'state_container') {
        $context = "resource `"azapi_resource`" `"$resource`" {"
        Assert-Rejected storage.tf 'prevent_destroy = true' 'prevent_destroy = false' 'Protect the state account' $context
        $protection = "  lifecycle {`n    prevent_destroy = true`n  }"
        Assert-Rejected storage.tf $protection "  /*`n$protection`n  */" 'Protect the state account' $context 'state protection missing.'
    }
    $tenantContext = 'resource "azapi_resource" "external_tenant" {'
    Assert-Rejected tenant.tf 'prevent_destroy = true' 'prevent_destroy = false' 'Protect the customer tenant' $tenantContext 'state protection disabled.'
    $protection = "  lifecycle {`n    prevent_destroy = true`n  }"
    Assert-Rejected tenant.tf $protection "  /*`n$protection`n  */" 'Protect the customer tenant' $tenantContext 'state protection missing.'
    Assert-Rejected storage.tf 'each.key == "state"' 'false' 'Retain blobs'
    Assert-Rejected storage.tf 'days = 30' 'days = 1' 'Retain blobs' 'deleteRetentionPolicy'
    Assert-Rejected storage.tf 'days = 30' 'days = 1' 'Retain blobs' 'containerDeleteRetentionPolicy'
    Assert-Rejected storage.tf 'publicAccess = "None"' 'publicAccess = "Blob"' 'separate private bootstrap'
    Assert-Rejected storage.tf 'publicAccess = "None"' 'publicAccess = "Blob"' 'private package container' '"deployment" {'
    Assert-Rejected storage.tf 'azapi_resource.backend.id}/tableServices' 'azapi_resource.state.id}/tableServices' 'private package container'
    Assert-Rejected storage.tf 'azapi_resource.backend.id}/tableServices' 'azapi_resource.state.id}/tableServices' 'private package container' '"accountdeletion" {'
}

function Test-Compute {
    Assert-Rejected function.tf 'maximumInstanceCount = 3' 'maximumInstanceCount = 1' 'Linux FC1'
    Assert-Rejected function.tf 'maximumInstanceCount = 3' 'maximumInstanceCount = 2' 'Linux FC1'
    Assert-Rejected function.tf 'maximumInstanceCount = 3' 'maximumInstanceCount = 4' 'Linux FC1'
    Assert-Rejected function.tf 'instanceMemoryMB     = 2048' 'instanceMemoryMB     = 512' 'Linux FC1'
    Assert-Rejected function.tf 'instanceMemoryMB     = 2048' 'instanceMemoryMB     = 4096' 'Linux FC1'
    Assert-Rejected function.tf 'alwaysReady          = []' 'alwaysReady = [{name = "http", instanceCount = 1}]' 'Linux FC1'
    Assert-Rejected function.tf 'version = "10.0"' 'version = "9.0"' 'Linux FC1'
    Assert-Rejected function.tf 'deploymentpackage' 'other' 'Only the backend identity'
    Assert-Rejected function.tf '"UserAssignedIdentity"' '"SystemAssignedIdentity"' 'Only the backend identity'
    Assert-Rejected function.tf '"UserAssigned"' '"SystemAssigned, UserAssigned"' 'Only the backend identity'
    Assert-Rejected function.tf 'httpsOnly         = true' 'httpsOnly = false' 'Require HTTPS'
    foreach ($field in 'minTlsVersion', 'scmMinTlsVersion') {
        Assert-Rejected function.tf '"1.2"' '"1.1"' 'Require HTTPS' $field
    }
    foreach ($policy in 'ftp', 'scm') {
        Assert-Rejected function.tf 'allow = false' "allow = each.key == `"$policy`"" 'Both FTP and SCM'
    }
    $settings = 'exact identity-only settings'
    foreach ($name in 'AzureWebJobsStorage', 'APPLICATIONINSIGHTS_CONNECTION_STRING', 'StorageKey', 'FUNCTIONS_WORKER_RUNTIME') {
        Assert-Rejected function.tf 'app_settings = {' "app_settings = {`n    $name = `"fixture`"" $settings
    }
    Assert-Rejected function.tf '"managedidentity"' '"other"' $settings
    Assert-Rejected function.tf 'name = name, value = value' 'name = "duplicate", value = value' $settings
    Assert-Rejected function.tf 'name = name, value = value' 'name = uuid(), value = value' 'could not be evaluated'
    Assert-Rejected function.tf 'name = name, value = value' 'name = name, value = value, unexpected = true' 'properties.siteConfig.appSettings.0.unexpected'
    Assert-Rejected function.tf 'name      = "web"' "name      = `"web`"`n  read_override = { action = `"list`", method = `"POST`" }" 'Require HTTPS'
}

$previousDataDir = $env:TF_DATA_DIR
try {
    foreach ($target in 'bootstrap', 'dev') {
        if ($Root -ne 'both' -and $Root -ne $target) { continue }
        $sourceRoot = if ($target -eq 'bootstrap') { Join-Path $infra 'bootstrap' } else { $infra }
        $work = if ($target -eq 'bootstrap') { Join-Path $temp 'bootstrap' } else { $temp }
        New-Item -ItemType Directory -Path $work -Force | Out-Null
        Copy-Item -Path "$sourceRoot/*.tf", "$sourceRoot/*.tf.json", "$sourceRoot/.terraform.lock.hcl", "$sourceRoot/tests" -Destination $work -Recurse -Force
        if ($target -eq 'dev') { Copy-Item -LiteralPath "$infra/env" -Destination $work -Recurse }
        $env:TF_DATA_DIR = Join-Path $sourceRoot '.terraform'
        & $inventory -InfraPath $temp -Root $target
        Test-ExtraDeclarations
        if ($target -eq 'bootstrap') {
            Test-Authority
            Test-Storage
        } else {
            Test-Compute
        }
    }
} finally {
    $env:TF_DATA_DIR = $previousDataDir
    if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp -Recurse -Force }
}
