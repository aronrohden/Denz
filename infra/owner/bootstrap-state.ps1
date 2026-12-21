#Requires -Version 7.4
$bootstrapLocalOverride = "terraform {`n  backend `"local`" {}`n}`n"

function Assert-BootstrapPreflight {
    param($Transport)
    $providers = @('Microsoft.Storage','Microsoft.ManagedIdentity','Microsoft.Web')
    foreach ($provider in $providers) {
        $response = Send-OwnerRequest $Transport "$arm$subscriptionPath/providers/${provider}?api-version=2021-04-01"
        if ($response.Status -ne 200) { throw 'Cannot verify provider registration.' }
        $properties = Read-OwnerJson $response.Body
        if ($properties.namespace -ne $provider -or $properties.registrationState -ne 'Registered') {
            throw 'Required provider is not registered.'
        }
    }
    foreach ($group in $sharedGroup,$devGroup) {
        $response = Send-OwnerRequest $Transport "$arm$group`?api-version=2021-04-01"
        if ($response.Status -ne 404 -or (Read-OwnerJson $response.Body).error.code -ne 'ResourceGroupNotFound') {
            throw 'First-run resource group absence not verified.'
        }
    }
    foreach ($accountName in 'stdenzsharedswc','stdenzdevswc','func-denz-dev-swc') {
        $provider = if ($accountName.StartsWith('st')) { 'Microsoft.Storage' } else { 'Microsoft.Web' }
        $payload = if ($provider -eq 'Microsoft.Storage') { @{ name = $accountName; type = 'Microsoft.Storage/storageAccounts' } }
        else { @{ name = $accountName; type = 'Microsoft.Web/sites' } }
        $api = if ($provider -eq 'Microsoft.Storage') { '2025-06-01' } else { '2025-03-01' }
        $response = Send-OwnerRequest $Transport "$arm$subscriptionPath/providers/$provider/checkNameAvailability?api-version=$api" `
            POST -Body (ConvertTo-Json $payload -Compress)
        if ($response.Status -ne 200) { throw 'Cannot verify name availability.' }
        $availability = (Read-OwnerJson $response.Body).nameAvailable
        if ($availability -isnot [bool] -or !$availability) { throw 'Required global name is unavailable.' }
    }
}

function Get-BootstrapLocalFile {
    param([string]$Root)
    if (Test-Path -LiteralPath "$Root/terraform.tfstate.d") { throw 'Non-default workspace data present.' }
    Get-ChildItem -LiteralPath $Root -Force | Where-Object {
        $_.Name -match '(?:^|_)override\.tf(\.json)?$|\.tfstate(?:\..*)?$|\.tfplan(?:\.json)?$|^crash(?:\..*)?\.log$'
    }
}

function Set-BootstrapOverride {
    [CmdletBinding(SupportsShouldProcess)]
    param([string]$Root, [switch]$Remove)
    $path = Join-Path $Root 'backend_override.tf'
    $overrides = @(Get-BootstrapLocalFile $Root | Where-Object Name -Match 'override\.tf(\.json)?$')
    if ($Remove) {
        Assert-DefaultWorkspace $Root
        if ($overrides.Count -ne 1 -or $overrides[0].FullName -ne $path -or
            $overrides[0].LinkType -or $overrides[0].PSIsContainer -or [IO.File]::ReadAllText($path) -cne $bootstrapLocalOverride -or
            !(Test-Path -LiteralPath "$Root/terraform.tfstate" -PathType Leaf)) { throw 'Unexpected local backend override.' }
        if ($PSCmdlet.ShouldProcess('First-run backend override', 'Remove')) { Remove-Item -LiteralPath $path }
    }
    else {
        if (@(Get-BootstrapLocalFile $Root).Count -or (Test-Path -LiteralPath "$Root/.terraform/terraform.tfstate")) {
            throw 'Existing local backend data; investigate before continuing.'
        }
        if ($PSCmdlet.ShouldProcess('First-run backend override', 'Create')) {
            $stream = [IO.File]::Open($path,[IO.FileMode]::CreateNew)
            try { $stream.Write([Text.Encoding]::UTF8.GetBytes($bootstrapLocalOverride)) }
            finally { $stream.Dispose() }
        }
    }
}

function Assert-NonCredentialName {
    param([string]$Name)
    $normalized = $Name -replace '[^a-zA-Z0-9]',''
    if ($normalized -notin 'allowSharedKeyAccess','basicPublishingCredentialsPolicies' -and
        $normalized -match 'connectionstring|(?:access|shared|account|storage|private|functions?|host|master|api|subscription|signing|encryption)key|password|passwd|pwd$|secret|token$|sas$|sastoken|sharedaccesssignature|publishingcredentials|publishingprofile|instrumentationkey|certificate(?:data|password)|(?:clientcertificate|clientcertificatepath)$|^(?:authorization|proxyauthorization|cookie|setcookie|azurewebjobsstorage)$') {
        throw 'Unexpected credential field.'
    }
}

function Assert-CredentialFreeJson {
    param($Value, [int]$Depth = 0, $Limit = @{ Nodes = 0; EmbeddedCharacters = 0 })
    if ($Depth -gt 80 -or ++$Limit.Nodes -gt 200000) { throw 'Credential inspection limit exceeded.' }
    if ($Value -is [Collections.IDictionary]) {
        foreach ($key in $Value.psbase.Keys) {
            Assert-NonCredentialName $key
            if ([string]::Equals($key,'name',[StringComparison]::OrdinalIgnoreCase) -and $Value[$key] -is [string]) {
                Assert-NonCredentialName $Value[$key]
            }
        }
        foreach ($child in $Value.psbase.Values) { Assert-CredentialFreeJson $child ($Depth + 1) $Limit }
    }
    elseif ($Value -is [array]) {
        foreach ($entry in $Value) { Assert-CredentialFreeJson $entry ($Depth + 1) $Limit }
    }
    elseif ($Value -is [string]) {
        if ($Value -match '(?:AccountKey|SharedAccessSignature|ClientSecret|Password)\s*=|[?&]sig=|-----BEGIN (?:[A-Z ]*PRIVATE KEY|PKCS12)-----|\b(?:Proxy-)?Authorization\s*:\s*\S|\bBearer\s+[A-Za-z0-9._~-]{12,}|\A\s*Bearer\s+\S+\s*\z') {
            throw 'Unexpected credential material.'
        }
        if ($Value -match '\A\s*Basic[ \t]+([A-Za-z0-9+/]+={0,2})\s*\z') {
            try { $bytes = [Convert]::FromBase64String($Matches[1]) }
            catch [FormatException] { $bytes = $null }
            if ($bytes -and [Array]::IndexOf($bytes,[byte]58) -ge 0) {
                throw 'Unexpected credential material.'
            }
        }
        if ($Value -match '^\s*[\[{]|^\s*"\s*[\[{]') {
            $Limit.EmbeddedCharacters += $Value.Length
            if ($Limit.EmbeddedCharacters -gt 16MB) { throw 'Credential inspection limit exceeded.' }
            try {
                $decoded = if ($Value -match '^\s*"') { (Read-PublishJson $Value).GetString() }
                else { Read-OwnerJson $Value -AllowArray }
            }
            catch { throw 'Serialized configuration could not be inspected.' }
            Assert-CredentialFreeJson $decoded ($Depth + 1) $Limit
        }
    }
}

function Assert-DefaultWorkspace {
    param([string]$Root)
    $workspace = & terraform "-chdir=$Root" workspace show 2>$null
    if ($LASTEXITCODE -or $workspace -isnot [string] -or ![string]::Equals($workspace,'default',[StringComparison]::Ordinal)) {
        throw 'Default Terraform workspace not verified.'
    }
}

function Read-OwnerState {
    param([string]$Body)
    $state = Read-OwnerJson $Body
    if ($state.version -ne 4 -or $state.serial -isnot [long] -or $state.serial -lt 0 -or
        $state.resources -isnot [array] -or $state.outputs -isnot [Collections.IDictionary]) { throw 'Invalid Terraform state.' }
    Assert-Identifier $state.lineage
    Assert-CredentialFreeJson $state
    return $state
}

function Assert-RemoteBackend {
    param([string]$Root, [ValidateSet('bootstrap','dev')][string]$Target)
    $metadata = Read-OwnerJson ([IO.File]::ReadAllText((Join-Path $Root '.terraform/terraform.tfstate')))
    Assert-RemoteBackendConfig $metadata.backend $Target
}

function Assert-RemoteBackendConfig {
    param($Backend, [ValidateSet('bootstrap','dev')][string]$Target)
    $config = $Backend.config
    $fields = @{
        storage_account_name = 'stdenzsharedswc'; container_name = "tfstate-$Target"; key = "$Target.tfstate"
    }
    if ($Backend.type -cne 'azurerm' -or $Backend.type -isnot [string] -or
        $config -isnot [Collections.IDictionary] -or
        $config.use_azuread_auth -isnot [bool] -or !$config.use_azuread_auth -or
        ($Target -eq 'bootstrap' -and $null -eq $config.use_cli) -or
        ($null -ne $config.use_cli -and ($config.use_cli -isnot [bool] -or !$config.use_cli))) {
        throw 'Unexpected Terraform backend configuration.'
    }
    foreach ($key in $fields.Keys) {
        if ($config[$key] -isnot [string] -or ![string]::Equals($config[$key],$fields[$key],[StringComparison]::Ordinal)) {
            throw 'Unexpected Terraform backend configuration.'
        }
    }
    # Terraform 1.14.9's azurerm backend serializes unset schema fields as null.
    $optional = @{ environment = 'public'; subscription_id = $subscription; tenant_id = $tenant }
    :backendFields foreach ($key in $config.psbase.Keys) {
        $value = $config[$key]
        switch -CaseSensitive ($key) {
            { $_ -cin 'storage_account_name','container_name','key','use_azuread_auth','use_cli' } { continue backendFields }
            { $_ -cin 'environment','subscription_id','tenant_id' } {
                if ($null -eq $value -or ($value -is [string] -and ($value.Length -eq 0 -or
                    [string]::Equals($value,$optional[$key],[StringComparison]::OrdinalIgnoreCase)))) { continue backendFields }
            }
            'client_id' {
                if ($null -ne $value -and !($value -is [string] -and $value.Length -eq 0)) { Assert-Identifier $value }
                continue backendFields
            }
            { $_ -cin 'lookup_blob_endpoint','snapshot','use_oidc','use_msi','use_aks_workload_identity' } {
                if ($null -eq $value -or ($value -is [bool] -and !$value)) { continue backendFields }
            }
            { $_ -cin 'resource_group_name','metadata_host','access_key','sas_token','client_id_file_path','endpoint',
                'client_certificate','client_certificate_path','client_certificate_password','client_secret','client_secret_file_path',
                'ado_pipeline_service_connection_id','oidc_request_token','oidc_request_url','oidc_token','oidc_token_file_path','msi_endpoint' } {
                if ($null -eq $value -or ($value -is [string] -and $value.Length -eq 0)) { continue backendFields }
            }
        }
        throw 'Unexpected Terraform backend configuration.'
    }
}

function Get-BootstrapResourceTarget {
    # Same addresses as the bootstrap authority test, including its separately verified data source.
    $targets = @{
        'data.azurerm_client_config.owner' = $null
        'azurerm_resource_group.shared' = $sharedGroup
        'azurerm_resource_group.dev' = $devGroup
        'azapi_resource.state' = $stateId
        'azapi_resource.backend' = $storageId
        'azapi_update_resource.blobs["state"]' = "$stateId/blobServices/default"
        'azapi_update_resource.blobs["backend"]' = "$storageId/blobServices/default"
        'azapi_resource.state_container["tfstate-bootstrap"]' = "$stateId/blobServices/default/containers/tfstate-bootstrap"
        'azapi_resource.state_container["tfstate-dev"]' = "$stateId/blobServices/default/containers/tfstate-dev"
        'azapi_resource.deployment' = "$storageId/blobServices/default/containers/deploymentpackage"
        'azapi_resource.health' = "$storageId/tableServices/default/tables/health"
        'azurerm_user_assigned_identity.backend' = $identityId
    }
    foreach ($purpose in 'plan','deploy') {
        $identity = "$sharedGroup/providers/Microsoft.ManagedIdentity/userAssignedIdentities/id-denz-$purpose-dev-swc"
        $targets["azurerm_user_assigned_identity.ci[`"$purpose`"]"] = $identity
        $targets["azurerm_federated_identity_credential.ci[`"$purpose`"]"] = "$identity/federatedIdentityCredentials/github-$purpose"
    }
    foreach ($role in 'read','inventory','compute','attach','state') { $targets["azurerm_role_definition.ci[`"$role`"]"] = $null }
    foreach ($grant in 'owner_state','owner_package','plan_dev','plan_state','deploy_dev','deploy_inventory',
        'deploy_compute','deploy_attach','deploy_state','backend_blobs','backend_tables') {
        $targets["azurerm_role_assignment.bootstrap[`"$grant`"]"] = $null
    }
    return $targets
}

function Assert-BootstrapStateInventory {
    param($State, [string]$OwnerId)
    $targets = Get-BootstrapResourceTarget
    $instances = [Collections.Generic.Dictionary[string,object]]::new([StringComparer]::Ordinal)
    foreach ($resource in $State.resources) {
        if ($resource.module -or $resource.mode -cnotin 'managed','data' -or $resource.instances -isnot [array] -or
            !$resource.instances.Count) { throw 'Incomplete bootstrap resource inventory.' }
        $base = "$($resource.type).$($resource.name)"
        if ($resource.mode -ceq 'data') { $base = "data.$base" }
        foreach ($instance in $resource.instances) {
            if ($instance.deposed -or $instance.status -or $instance.attributes.id -isnot [string] -or !$instance.attributes.id) {
                throw 'Unverified bootstrap resource instance.'
            }
            $address = $base
            if ($instance.Contains('index_key')) {
                if ($instance.index_key -cnotmatch '^[a-z_-]+\z') { throw 'Unexpected bootstrap resource index.' }
                $address = "$base[`"$($instance.index_key)`"]"
            }
            $target = $targets[$address]
            $id = if ($resource.type -ceq 'azapi_update_resource') { $instance.attributes.resource_id } else { $instance.attributes.id }
            if ($target -and ![string]::Equals($id,$target,[StringComparison]::OrdinalIgnoreCase)) { throw 'Bootstrap resource target differs.' }
            if (!$instances.TryAdd($address,$instance.attributes)) { throw 'Inventory drift.' }
        }
    }
    Assert-SameInventory @($targets.Keys) @($instances.Keys) -Ordinal
    Assert-SameInventory @('plan_client_id','deploy_client_id') @($State.outputs.psbase.Keys) -Ordinal
    foreach ($purpose in 'plan','deploy') {
        $output = $State.outputs["${purpose}_client_id"]
        Assert-Identifier $output.value
        $identity = $instances["azurerm_user_assigned_identity.ci[`"$purpose`"]"]
        Assert-Identifier $identity.client_id
        # Terraform state v4 omits the sensitive flag when it is false.
        if ($output -isnot [Collections.IDictionary] -or $output['type'] -isnot [string] -or $output['type'] -cne 'string' -or
            ($output.psbase.Keys -contains 'sensitive' -and ($output['sensitive'] -isnot [bool] -or $output['sensitive'])) -or
            ![string]::Equals($identity.client_id,$output.value,[StringComparison]::OrdinalIgnoreCase)) { throw 'Unverified bootstrap output.' }
    }
    Assert-BootstrapStateGrantInventory $instances $OwnerId
}

function Assert-BootstrapStateGrantInventory {
    param($Instances, [string]$OwnerId)
    $ownerContext = $Instances['data.azurerm_client_config.owner']
    $principals = @{
        owner = $ownerContext.object_id
        plan = $Instances['azurerm_user_assigned_identity.ci["plan"]'].principal_id
        deploy = $Instances['azurerm_user_assigned_identity.ci["deploy"]'].principal_id
        backend = $Instances['azurerm_user_assigned_identity.backend'].principal_id
    }
    $principalIds = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($id in $principals.Values) {
        Assert-Identifier $id
        if (!$principalIds.Add($id)) { throw 'Bootstrap grant principal not verified.' }
    }
    $armIdComparison = [StringComparison]::OrdinalIgnoreCase
    if (![string]::Equals($principals.owner,$OwnerId,$armIdComparison) -or
        ![string]::Equals($ownerContext.subscription_id,$subscription,$armIdComparison) -or
        ![string]::Equals($ownerContext.tenant_id,$tenant,$armIdComparison)) {
        throw 'Bootstrap grant principal not verified.'
    }
    $expectations = Get-DenzRoleExpectation
    $roleIds = @{}
    $rolePaths = @{}
    $definitions = '/providers/Microsoft.Authorization/roleDefinitions'
    $permissionFields = @{ actions = 'actions'; notActions = 'not_actions'; dataActions = 'data_actions'; notDataActions = 'not_data_actions' }
    foreach ($key in 'read','inventory','compute','attach','state') {
        $attributes = $Instances["azurerm_role_definition.ci[`"$key`"]"]
        $expected = $expectations[$key]
        $scope = $expected.assignableScopes[0]
        $id = $attributes.role_definition_id
        Assert-Identifier $id
        $path = $attributes.role_definition_resource_id
        if ($path -isnot [string] -or (![string]::Equals($path,"$scope$definitions/$id",$armIdComparison) -and
            ![string]::Equals($path,"$subscriptionPath$definitions/$id",$armIdComparison)) -or
            ![string]::Equals($attributes.id,"$path|$scope",$armIdComparison) -or
            ![string]::Equals($attributes.scope,$scope,$armIdComparison) -or
            $id -in $roleIds.Values -or $expectations.ContainsKey($id)) { throw 'Bootstrap role definition identity not verified.' }
        if ($attributes.permissions -isnot [array]) { throw 'Unverified role definition.' }
        $permissions = @(foreach ($entry in $attributes.permissions) {
            if ($entry -isnot [Collections.IDictionary]) { throw 'Incomplete role definition.' }
            $permission = @{}
            foreach ($list in $permissionFields.Keys) {
                $field = $permissionFields[$list]
                if (!$entry.Contains($field)) { throw 'Incomplete role definition.' }
                $values = $entry[$field]
                # AzureRM persists unused optional permission lists as explicit nulls in state.
                if ($null -eq $values -and $list -cne 'actions' -and !$expected.permissions[$list].Count) { $values = @() }
                if ($values -isnot [array] -or @($values | Where-Object { $_ -isnot [string] }).Count) { throw 'Incomplete role definition.' }
                $permission[$list] = $values
            }
            $permission
        })
        Assert-ReviewedRole @{ roleName = $attributes.name; type = 'CustomRole'; assignableScopes = $attributes.assignable_scopes
            permissions = $permissions } $expected
        $roleIds[$key] = $id
        $rolePaths[$id] = $path
    }
    $grants = Get-DenzDirectGrantMatrix $principals $roleIds
    $assignmentIds = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($key in $grants.Keys) {
        $attributes = $Instances["azurerm_role_assignment.bootstrap[`"$key`"]"]
        $expected = $grants[$key]
        Assert-Identifier $attributes.name
        $roleId = $expected.roleId
        $rolePath = if ($rolePaths.ContainsKey($roleId)) { $rolePaths[$roleId] } else { "$definitions/$roleId" }
        if ($attributes.role_definition_id -isnot [string] -or
            (![string]::Equals($attributes.role_definition_id,$rolePath,$armIdComparison) -and
             ![string]::Equals($attributes.role_definition_id,"$subscriptionPath$definitions/$roleId",$armIdComparison)) -or
            ![string]::Equals($attributes.id,"$($expected.scope)/providers/Microsoft.Authorization/roleAssignments/$($attributes.name)",$armIdComparison) -or
            ![string]::Equals($attributes.scope,$expected.scope,$armIdComparison) -or
            ![string]::Equals($attributes.principal_id,$expected.principalId,$armIdComparison) -or
            ![string]::Equals($attributes.principal_type,$expected.principalType,[StringComparison]::Ordinal) -or
            $attributes.condition -or $attributes.condition_version -or
            $attributes.delegated_managed_identity_resource_id -or !$assignmentIds.Add($attributes.name)) {
            throw 'Bootstrap role assignment not verified.'
        }
    }
}

function Assert-MigratedState {
    param($Transport, [string]$Root, [switch]$Clean)
    Assert-RemoteBackend $Root bootstrap
    Assert-DefaultWorkspace $Root
    $files = @(Get-BootstrapLocalFile $Root)
    $copies = @($files | Where-Object Name -CIn 'terraform.tfstate','terraform.tfstate.backup')
    if (!$copies.Count -or @($files | Where-Object { $_.LinkType -or $_.PSIsContainer -or $_.Name -match 'override\.tf(\.json)?$' }).Count) {
        throw 'Missing recovery copy or unexpected override.'
    }
    $snapshots = [ordered]@{}
    $primaryPath = Join-Path $Root 'terraform.tfstate'
    if ($primaryPath -cnotin $copies.FullName) { $primaryPath = Join-Path $Root 'terraform.tfstate.backup' }
    foreach ($copy in $copies) {
        if ($Clean -or $copy.FullName -ceq $primaryPath) { $snapshots[$copy.FullName] = [IO.File]::ReadAllText($copy.FullName) }
    }
    $localState = Read-OwnerState $snapshots[$primaryPath]
    $remote = Send-OwnerRequest $Transport "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate"
    if ($remote.Status -ne 200 -or $remote.'x-ms-version-id' -isnot [string] -or !$remote.'x-ms-version-id' -or
        $remote.ETag -isnot [string] -or $remote.ETag -cnotmatch '^"[a-zA-Z0-9]+"\z') {
        throw 'Remote bootstrap state or version unavailable.'
    }
    $remoteState = Read-OwnerState $remote.Body
    Assert-BootstrapStateInventory $remoteState $Transport.Owner
    if ($remoteState.lineage -cne $localState.lineage -or $remoteState.serial -lt $localState.serial -or
        (!$snapshots.Contains((Join-Path $Root 'terraform.tfstate')) -and $remoteState.serial -ne $localState.serial) -or
        !(Test-OwnerJsonEqual $remoteState.resources $localState.resources) -or !(Test-OwnerJsonEqual $remoteState.outputs $localState.outputs)) {
        throw 'Remote bootstrap state differs from recovery copy.'
    }
    $current = @(Read-BlobListing $Transport "$stateOrigin/tfstate-bootstrap" 'bootstrap.tfstate' -Versions |
            Where-Object { $_.Name -ceq 'bootstrap.tfstate' -and $_.Current -ceq 'true' })
    if ($current.Count -ne 1 -or ![string]::Equals($current[0].Version,$remote.'x-ms-version-id',[StringComparison]::Ordinal)) {
        throw 'Remote bootstrap version not verified.'
    }
    if ($Clean) {
        $backupPath = Join-Path $Root 'terraform.tfstate.backup'
        $historicalBackup = $false
        if ($snapshots.Contains($backupPath) -and $backupPath -cne $primaryPath) {
            try { $backup = Read-OwnerState $snapshots[$backupPath] }
            catch { throw 'Unknown recovery copy.' }
            if ($backup.lineage -cne $localState.lineage -or $backup.serial -gt $localState.serial) { throw 'Unknown recovery copy.' }
            $historicalBackup = $backup.serial -lt $localState.serial
            if (!$historicalBackup -and (!(Test-OwnerJsonEqual $backup.resources $localState.resources) -or
                !(Test-OwnerJsonEqual $backup.outputs $localState.outputs))) { throw 'Unknown recovery copy.' }
        }
        $unexpected = @($files | Where-Object { $_.Name -match '\.tfstate(?:\..*)?$' -and !$snapshots.Contains($_.FullName) })
        if ($unexpected.Count) { throw 'Unexpected local state artifact.' }
        Assert-DefaultWorkspace $Root
        $final = Send-OwnerRequest $Transport "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" HEAD
        if ($final.Status -ne 200 -or ![string]::Equals($final.ETag,$remote.ETag,[StringComparison]::Ordinal) -or
            ![string]::Equals($final.'x-ms-version-id',$remote.'x-ms-version-id',[StringComparison]::Ordinal)) {
            throw 'Remote state changed during migration verification.'
        }
        Assert-SameInventory @($files.FullName) @((Get-BootstrapLocalFile $Root).FullName)
        foreach ($path in $snapshots.Keys) {
            $file = Get-Item -LiteralPath $path -Force
            if ($file.LinkType -or ![string]::Equals([IO.File]::ReadAllText($path), $snapshots[$path], [StringComparison]::Ordinal)) {
                throw 'Local recovery copy changed.'
            }
        }
        # Remove a duplicate backup before the primary so an interrupted cleanup can be retried with the primary.
        if (!$historicalBackup -and $backupPath -cne $primaryPath -and $snapshots.Contains($backupPath)) {
            Remove-Item -LiteralPath $backupPath -ErrorAction Stop
        }
        Remove-Item -LiteralPath $primaryPath -ErrorAction Stop
        if ($historicalBackup) { 'Historical bootstrap backup preserved for private owner review.' }
    }
}

function Initialize-DevState {
    param($Transport, [switch]$FirstInitialization)
    $url = "$stateOrigin/tfstate-dev/dev.tfstate"
    $response = Send-OwnerRequest $Transport $url
    if ($response.Status -eq 200) {
        $null = Read-OwnerState $response.Body
        return 'Existing dev state verified and preserved.'
    }
    if (!$FirstInitialization -or $response.Status -ne 404 -or $response.'x-ms-error-code' -cne 'BlobNotFound') {
        throw 'Dev state unverified; recover established state before retrying.'
    }
    $versions = @(Read-BlobListing $Transport "$stateOrigin/tfstate-dev" 'dev.tfstate' -Versions)
    if ($versions.Count) { throw 'Dev state history exists; use owner recovery.' }
    $directory = [IO.Directory]::CreateTempSubdirectory('denz-empty-state-')
    try {
        [IO.File]::WriteAllText((Join-Path $directory.FullName 'backend.tf'), @'
terraform {
  backend "azurerm" {
    storage_account_name = "stdenzsharedswc"
    container_name       = "tfstate-dev"
    key                  = "dev.tfstate"
    use_azuread_auth     = true
    use_cli             = true
  }
}
'@)
        Invoke-OwnerTerraform ("-chdir=" + $directory.FullName) init -input=false
        Assert-DefaultWorkspace $directory.FullName
        Invoke-OwnerTerraform ("-chdir=" + $directory.FullName) plan -input=false
        $response = Send-OwnerRequest $Transport $url
        if ($response.Status -ne 200 -or !$response.'x-ms-version-id') { throw 'Cannot verify initialized dev state.' }
        $state = Read-OwnerState $response.Body
        if ($state.resources.Count -or $state.outputs.Count) { throw 'Initial dev state is not empty.' }
    }
    finally { $directory.Delete($true) }
    return 'Empty dev state initialized and verified.'
}

function Invoke-OwnerTerraform {
    & terraform @args *> $null
    if ($LASTEXITCODE) { throw 'Terraform command failed; retain recovery copies.' }
}
