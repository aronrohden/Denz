#requires -Version 5.1
param(
    [string]$InfraPath = (Split-Path $PSScriptRoot),
    [ValidateSet('dev', 'bootstrap', 'both')][string]$Root = 'both',
    [switch]$CheckPlanPolicy
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/hcl-source.ps1"

# Plan JSON omits reads completed during planning, lifecycle metadata and write-only bodies.
function Assert-SourceInventory {
    param([string]$Path, [string]$Run, [string[]]$ExpectedData)

    $protected = @()
    $data = @(foreach ($source in Get-ChildItem -LiteralPath $Path -File -Force) {
        if ($source.Name -notmatch '\.tf(\.json)?$') { continue }
        $text = [IO.File]::ReadAllText($source.FullName)
        if ($source.Name.EndsWith('.json')) {
            $json = $text | ConvertFrom-Json
            if (($json | ConvertTo-Json -Depth 100) -match '"(sensitive_body|ignore_body_changes|ignore_changes|prevent_destroy)"\s*:') {
                throw "${Run}: hidden body or drift override."
            }
            if ($json.module) { throw "${Run}: unreviewed module." }
            foreach ($declarations in $json.data) {
                foreach ($type in $declarations.PSObject.Properties) {
                    foreach ($instances in $type.Value) {
                        foreach ($name in $instances.PSObject.Properties.Name) { "$($type.Name).$name" }
                    }
                }
            }
            continue
        }

        $tokens = @(Get-HclSourceToken $text)
        $state = $null
        $lifecycle = $false
        for ($i = 0; $i -lt $tokens.Count; $i++) {
            $token = $tokens[$i]
            $next = $tokens[$i + 1].Value
            if ($token.Value -in 'sensitive_body', 'ignore_body_changes', 'ignore_changes' -and $next -eq '=') {
                throw "${Run}: hidden body or drift override."
            }
            if ($token.Depth -eq 0) {
                if ($token.Value -ceq 'module') { throw "${Run}: unreviewed module." }
                if ($token.Value -ceq 'data') {
                    "$($next.Trim('"')).$($tokens[$i + 2].Value.Trim('"'))"
                }
                if ($token.Value -ceq 'resource' -and $next.Trim('"') -ceq 'azapi_resource') {
                    $state = $tokens[$i + 2].Value.Trim('"')
                }
                if ($token.Value -eq '}') { $state = $null }
            }
            if ($state -cnotin 'state', 'state_container', 'external_tenant') { continue }
            if ($token.Depth -eq 1) {
                if ($token.Value -ceq 'lifecycle' -and $next -eq '{') { $lifecycle = $true }
                if ($token.Value -eq '}') { $lifecycle = $false }
            }
            if ($lifecycle -and $token.Depth -eq 2 -and $token.Value -ceq 'prevent_destroy' -and $next -eq '=') {
                if ($tokens[$i + 2].Value -cne 'true') { throw "${Run}: state protection disabled." }
                $protected += $state
            }
        }
    })
    if ($data.Count -ne $ExpectedData.Count -or (Compare-Object $ExpectedData $data -CaseSensitive)) {
        throw "${Run}: unexpected data source inventory."
    }
    if ($Run -eq 'names_tags_and_region' -and ($protected.Count -ne 3 -or
        (Compare-Object @('external_tenant', 'state', 'state_container') $protected -CaseSensitive))) {
        throw "${Run}: state protection missing."
    }
}

# A Terraform assert can inspect a named collection, but cannot enumerate unrelated writers.
function Assert-Inventory {
    param([string]$Path, [string]$Run, [string[]]$Expected, [string[]]$ExpectedData, [string[]]$Options)

    Assert-SourceInventory $Path $Run $ExpectedData
    $plans = @(& terraform "-chdir=$Path" test -json -verbose @Options | Where-Object {
        $_.Contains('"test_plan":') -and $_.Contains('"@testrun":"' + $Run + '"')
    })
    if ($LASTEXITCODE -ne 0 -or $plans.Count -ne 1) {
        throw "${Run}: expected one passing mocked plan."
    }
    $changes = ($plans[0] | ConvertFrom-Json).test_plan.resource_changes
    $actual = @(foreach ($change in $changes) {
        if ($change.mode -ne 'managed' -or $change.change.actions -join ',' -ne 'create') {
            throw "${Run}: unexpected mock operation."
        }
        $change.address
    })
    if ($actual.Count -ne $Expected.Count -or (Compare-Object $Expected $actual -CaseSensitive)) {
        throw "${Run}: unexpected resource inventory."
    }

    Write-Output "Passed: $Run approved resources: $($actual.Count); declared data sources: $($ExpectedData.Count)."
    if ($CheckPlanPolicy) {
        # The verbose test format exposes mocked changes, not terraform show JSON.
        $resources = @(foreach ($change in $changes) {
            @{ address = $change.address; mode = $change.mode; type = $change.type; values = $change.change.after }
        })
        $temp = [IO.Path]::GetTempFileName()
        try {
            @{
                format_version = '1.2'; complete = $true; errored = $false
                planned_values = @{ root_module = @{ resources = $resources } }
                resource_changes = $changes
            } | ConvertTo-Json -Depth 100 | Set-Content -LiteralPath $temp -Encoding UTF8
            $policyEnvironment = if ($Run -eq 'names_tags_and_region') { 'bootstrap' } else { 'dev' }
            & "$PSScriptRoot/plan-check.ps1" -PlanPath $temp -Environment $policyEnvironment
            if ($LASTEXITCODE) { throw "${Run}: mocked plan failed policy." }
        } finally {
            Remove-Item -LiteralPath $temp -Force
        }
    }
}

if ($Root -ne 'dev') {
    Assert-Inventory (Join-Path $InfraPath 'bootstrap') 'names_tags_and_region' @(
        'azurerm_resource_group.shared'
        'azurerm_resource_group.dev'
        'azapi_resource.state'
        'azapi_resource.backend'
        'azapi_update_resource.blobs["state"]'
        'azapi_update_resource.blobs["backend"]'
        'azapi_resource.state_container["tfstate-bootstrap"]'
        'azapi_resource.state_container["tfstate-dev"]'
        'azapi_resource.deployment'
        'azapi_resource.health'
        'azapi_resource.userdata'
        'azapi_resource.accountdeletion'
        'azapi_resource.external_tenant'
        'azurerm_user_assigned_identity.backend'
        foreach ($identity in 'plan', 'deploy') {
            'azurerm_user_assigned_identity.ci["{0}"]' -f $identity
            'azurerm_federated_identity_credential.ci["{0}"]' -f $identity
        }
        foreach ($name in 'read', 'inventory', 'compute', 'attach', 'state') {
            'azurerm_role_definition.ci["{0}"]' -f $name
        }
        foreach ($name in 'owner_state', 'owner_package', 'owner_tables', 'plan_dev', 'plan_state', 'deploy_dev',
            'deploy_inventory', 'deploy_compute', 'deploy_attach', 'deploy_state', 'backend_blobs', 'backend_tables') {
            'azurerm_role_assignment.bootstrap["{0}"]' -f $name
        }
    ) @('azurerm_client_config.owner')
}

if ($Root -ne 'bootstrap') {
    Assert-Inventory $InfraPath 'dev_resource_plan' @(
        'azurerm_service_plan.backend'
        'azapi_resource.backend'
        'azapi_update_resource.web'
        'azapi_update_resource.publishing["scm"]'
        'azapi_update_resource.publishing["ftp"]'
    ) @(
        'azurerm_resource_group.environment'
        'azurerm_user_assigned_identity.backend'
        'azapi_resource.storage'
    ) @('-var-file=env/dev.tfvars')
}
