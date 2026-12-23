#Requires -Version 7.4
param([string]$CaseFilter = '*')

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/verify.ps1" StateStorage

$ownerRequestUnderTest = ${function:Send-OwnerRequest}
function Send-OwnerRequest { throw 'External request in fixture.' }
function Send-PublishRequest { throw 'External publishing request in fixture.' }
function Read-GitHubEvidence { throw 'GitHub invoked without a fixture.' }
function Assert-TransportPosture { throw 'Transport invoked without a fixture.' }
function terraform {
    if ($args[1] -cne 'workspace' -or $args[2] -cne 'show') { throw 'Unexpected process invocation in fixture.' }
    $global:LASTEXITCODE = 0
    $selection = Join-Path $args[0].Substring(7) '.terraform/environment'
    if (Test-Path -LiteralPath $selection) { return [IO.File]::ReadAllText($selection) }
    'default'
}

function Test-Case {
    param([string]$Case, [scriptblock]$Check, [string]$Failure, [switch]$AllowSkip)
    if ($Case -notlike $CaseFilter) { return }
    $message = ''
    $result = @()
    try { $result = @(& $Check) }
    catch { $message = $_.Exception.Message }
    if ("$message $result" -match 'fixture-private') { throw "Unredacted diagnostics ($Case)." }
    if ($AllowSkip -and !$message -and $result.Count -eq 1 -and $result[0] -is [hashtable] -and $result[0].SkipReason) {
        return "Skipped: $Case ($($result[0].SkipReason))"
    }
    if ($message -cne $Failure) {
        throw "Unexpected verdict ($Case): $message"
    }
    "Passed: $Case"
}

Test-Case 'state inspection rejects a header named Count' {
    function Get-OwnerToken { throw 'Unexpected token request.' }
    $transport = @{ ReadOnly = $true; InspectionKey = 'dev'; 'https://storage.azure.com' = 'fixture-token' }
    & $ownerRequestUnderTest $transport "$stateOrigin/tfstate-dev/dev.tfstate" -Headers @{ Count = 0 }
} 'Unverified state inspection request.'

Test-Case 'bootstrap recovery request rejects an ambiguous conditional header' {
    function Get-OwnerToken { throw 'Unexpected token request.' }
    $headers = @{ 'x-ms-blob-type' = 'BlockBlob'; 'If-Match' = @('"expected"','*') }
    & $ownerRequestUnderTest @{} "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" PUT -Headers $headers -Body ([byte[]]@(1))
} 'Unverified recovery write request.'

Test-Case 'bootstrap recovery request rejects a header named Count' {
    function Get-OwnerToken { throw 'Unexpected token request.' }
    $headers = @{ 'x-ms-blob-type' = 'BlockBlob'; 'If-None-Match' = '*'; Count = 2 }
    & $ownerRequestUnderTest @{} "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" PUT -Headers $headers -Body ([byte[]]@(1))
} 'Unverified recovery write request.'

Test-Case 'bootstrap recovery request rejects a target outside the approved key' {
    function Get-OwnerToken { throw 'Unexpected token request.' }
    $headers = @{ 'x-ms-blob-type' = 'BlockBlob'; 'If-None-Match' = '*' }
    & $ownerRequestUnderTest @{} "$stateOrigin/tfstate-dev/dev.tfstate" PUT -Headers $headers -Body ([byte[]]@(1))
} 'Unverified recovery write request.'

Test-Case 'collection continuation rejects an extra parameter named Count' {
    $firstPage = "$arm/fixture?api-version=2022-04-01"
    function Send-OwnerRequest {
        param($Transport, $Url)
        if ($Url -cne $firstPage) { throw 'Unexpected continuation request.' }
        @{ Status = 200; Body = (ConvertTo-Json @{ value = @(); nextLink = "$firstPage&Count=1&skiptoken=fixture" } -Compress) }
    }
    Read-OwnerCollection $null $firstPage
} 'Continuation changed collection query.'

$owner = '11111111-1111-4111-8111-111111111111'
$reviewer = '55555555-5555-4555-8555-555555555555'
$transport = @{ Owner = $owner }
$stateJson = '{"serial":1,"version":4,"lineage":"11111111-1111-4111-8111-111111111111","resources":[],"outputs":{}}'
$date = [DateTimeOffset]'2026-12-21T12:00:00Z'
$blobName = 'owner-proof-11111111111141118111111111111111.tfstate'
$basicFixture = 'Basic ' + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes('fixture-private:fixture-private'))

function Read-FixtureBackendConfig {
    param([string]$Target)
    # Schema and field types from Terraform v1.14.9 internal/backend/remote-state/azure/backend.go.
    $metadata = Read-OwnerJson ([IO.File]::ReadAllText("$PSScriptRoot/fixtures-azurerm-backend.json"))
    $metadata.backend.config.container_name = "tfstate-$Target"
    $metadata.backend.config.key = "$Target.tfstate"
    if ($Target -ceq 'dev') { $metadata.backend.config.use_cli = $null }
    return $metadata
}

foreach ($mode in 'bootstrap','dev default CLI','public IDs and empty auth fields','certificate','client secret file','unknown auth field',
    'custom endpoint','wrong tenant','wrong subscription','client ID disguised credential','bootstrap default CLI','CLI disabled','OIDC enabled',
    'non-boolean MSI','invalid empty client certificate','wrong state target') {
    Test-Case "initialized backend $mode" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-backend-shape-')
        try {
            $target = if ($mode -eq 'dev default CLI') { 'dev' } else { 'bootstrap' }
            $metadata = Read-FixtureBackendConfig $target
            $config = $metadata.backend.config
            switch ($mode) {
                'public IDs and empty auth fields' {
                    $config.client_id = $owner; $config.tenant_id = $tenant; $config.subscription_id = $subscription
                    $config.environment = 'public'; $config.use_msi = $false; $config.client_certificate = ''; $config.oidc_request_token = ''
                }
                'certificate' { $config.client_certificate = 'fixture-private' }
                'client secret file' { $config.client_secret_file_path = 'fixture-private' }
                'unknown auth field' { $config.unrecognized_auth_field = 'fixture-private' }
                'custom endpoint' { $config.metadata_host = 'https://fixture-private.invalid' }
                'wrong tenant' { $config.tenant_id = $reviewer }
                'wrong subscription' { $config.subscription_id = $reviewer }
                'client ID disguised credential' { $config.client_id = 'fixture-private' }
                'bootstrap default CLI' { $config.use_cli = $null }
                'CLI disabled' { $config.use_cli = $false }
                'OIDC enabled' { $config.use_oidc = $true }
                'non-boolean MSI' { $config.use_msi = '' }
                'invalid empty client certificate' { $config.client_certificate = @() }
                'wrong state target' { $config.key = 'dev.tfstate' }
            }
            $null = [IO.Directory]::CreateDirectory((Join-Path $dir.FullName '.terraform'))
            [IO.File]::WriteAllText((Join-Path $dir.FullName '.terraform/terraform.tfstate'), (ConvertTo-Json $metadata -Depth 6))
            Assert-RemoteBackend $dir.FullName $target
        }
        finally { $dir.Delete($true) }
    } $(switch ($mode) {
        { $_ -in 'bootstrap','dev default CLI','public IDs and empty auth fields' } { '' }
        'client ID disguised credential' { 'Invalid identifier.' }
        default { 'Unexpected Terraform backend configuration.' }
    })
}

Test-Case 'verified personal tenant and subscription' {
    Assert-OwnerContext @{ id = $subscription; tenantId = $tenant; state = 'Enabled'; environmentName = 'AzureCloud'; user = @{ type = 'user' } }
}
foreach ($field in 'tenantId','id','state','environmentName','user') {
    Test-Case "wrong $field blocked" {
        $account = @{ id = $subscription; tenantId = $tenant; state = 'Enabled'; environmentName = 'AzureCloud'; user = @{ type = 'user' } }
        $account[$field] = 'wrong'
        Assert-OwnerContext $account
    } 'Wrong Azure context.'
}

Test-Case 'array-valued Azure context is rejected' {
    Assert-OwnerContext @{ id = @($subscription); tenantId = $tenant; state = 'Enabled'; environmentName = 'AzureCloud'; user = @{ type = 'user' } }
} 'Wrong Azure context.'

foreach ($collision in '', 'stdenzsharedswc', 'stdenzdevswc', 'func-denz-dev-swc') {
    $errorText = if ($collision) { 'Required global name is unavailable.' } else { '' }
    Test-Case "global names: $collision" {
        $calls = [Collections.Generic.List[string]]::new()
        function Send-OwnerRequest {
            param($Transport, $Url, $Method, $Body)
            if ($Transport.Owner -ne $owner) { throw 'Wrong fixture identity.' }
            $calls.Add($Url)
            if ($Url -match '/providers/(Microsoft\.\w+)\?') {
                return @{ Status = 200; Body = ('{"namespace":"' + $Matches[1] + '","registrationState":"Registered"}') }
            }
            if ($Url -match '/resourceGroups/') { return @{ Status = 404; Body = '{"error":{"code":"ResourceGroupNotFound"}}' } }
            if ($Method -ne 'POST' -or $Url -notmatch '/checkNameAvailability\?') { throw 'Wrong name operation.' }
            $payload = Read-OwnerJson $Body
            if ($payload.name -eq $collision) { return @{ Status = 200; Body = '{"nameAvailable":false}' } }
            @{ Status = 200; Body = '{"nameAvailable":true}' }
        }
        Assert-BootstrapPreflight $transport
        if ($calls.Count -ne 8) { throw 'Missing global name or provider check.' }
    } $errorText
}

Test-Case 'override is exact and only the recognized override is removed' {
    $dir = [IO.Directory]::CreateTempSubdirectory()
    try {
        Set-BootstrapOverride $dir.FullName
        $override = Join-Path $dir.FullName 'backend_override.tf'
        if ([IO.File]::ReadAllText($override) -notmatch '(?s)terraform \{\s+backend "local" \{\}\s+\}') { throw 'Wrong backend override.' }
        [IO.File]::WriteAllText((Join-Path $dir.FullName 'terraform.tfstate'), $stateJson)
        Set-BootstrapOverride $dir.FullName -Remove
        if ((Test-Path $override) -or @(Get-BootstrapLocalFile $dir.FullName).Count -ne 1) { throw 'Unexpected override cleanup.' }
    }
    finally { $dir.Delete($true) }
}

Test-Case 'unexpected override remains untouched' {
    $dir = [IO.Directory]::CreateTempSubdirectory()
    try {
        $path = Join-Path $dir.FullName 'backend_override.tf'
        [IO.File]::WriteAllText($path, 'unexpected')
        try { Set-BootstrapOverride $dir.FullName -Remove }
        finally { if ([IO.File]::ReadAllText($path) -cne 'unexpected') { throw 'Unexpected override changed.' } }
    }
    finally { $dir.Delete($true) }
} 'Unexpected local backend override.'

function Get-BootstrapFixtureState {
    $inventory = @{
        'data.azurerm_client_config.owner' = @(); 'azurerm_resource_group.shared' = @(); 'azurerm_resource_group.dev' = @()
        'azapi_resource.state' = @(); 'azapi_resource.backend' = @(); 'azapi_update_resource.blobs' = @('state','backend')
        'azapi_resource.state_container' = @('tfstate-bootstrap','tfstate-dev'); 'azapi_resource.deployment' = @(); 'azapi_resource.health' = @()
        'azurerm_user_assigned_identity.backend' = @(); 'azurerm_user_assigned_identity.ci' = @('plan','deploy')
        'azurerm_federated_identity_credential.ci' = @('plan','deploy'); 'azurerm_role_definition.ci' = @('read','inventory','compute','attach','state')
        'azurerm_role_assignment.bootstrap' = @('owner_state','owner_package','plan_dev','plan_state','deploy_dev','deploy_inventory',
            'deploy_compute','deploy_attach','deploy_state','backend_blobs','backend_tables')
    }
    $clients = @{ plan = '22222222-2222-4222-8222-222222222222'; deploy = '33333333-3333-4333-8333-333333333333' }
    $principalIds = @{ plan = '22222222-2222-4222-8222-222222222225'; deploy = '33333333-3333-4333-8333-333333333335'
        backend = '44444444-4444-4444-8444-444444444445' }
    $roleIds = @{ read = '60000000-0000-4000-8000-000000000001'; inventory = '60000000-0000-4000-8000-000000000002'
        compute = '60000000-0000-4000-8000-000000000003'; attach = '60000000-0000-4000-8000-000000000004'; state = '60000000-0000-4000-8000-000000000005' }
    $def = "$subscriptionPath/providers/Microsoft.Authorization/roleDefinitions"
    $roles = Get-DenzRoleExpectation
    $privatePackage = "$storageId/blobServices/default/containers/deploymentpackage"
    $privateDevState = "$stateId/blobServices/default/containers/tfstate-dev"
    $reader = '2a2b9908-6ea1-4ae2-8e65-a410df84e7d1'
    $grants = @{
        owner_state = @($stateId,$owner,'ba92f5b4-2d11-453d-a403-e96b0029c9fe'); owner_package = @($privatePackage,$owner,$reader)
        plan_dev = @($devGroup,$principalIds.plan,$roleIds.read); plan_state = @($privateDevState,$principalIds.plan,$reader)
        deploy_dev = @($devGroup,$principalIds.deploy,$roleIds.read); deploy_inventory = @($devGroup,$principalIds.deploy,$roleIds.inventory)
        deploy_compute = @($devGroup,$principalIds.deploy,$roleIds.compute); deploy_attach = @($identityId,$principalIds.deploy,$roleIds.attach)
        deploy_state = @($privateDevState,$principalIds.deploy,$roleIds.state)
        backend_blobs = @($storageId,$principalIds.backend,'b7e6dc6d-f1e8-4753-8033-0f276bb0955b')
        backend_tables = @($storageId,$principalIds.backend,'0a9a7e1f-b9d0-4cc4-a60d-0319b160aaa3')
    }
    $fixed = @{
        'azurerm_resource_group.shared' = $sharedGroup; 'azurerm_resource_group.dev' = $devGroup
        'azapi_resource.state' = $stateId; 'azapi_resource.backend' = $storageId
        'azapi_resource.deployment' = "$storageId/blobServices/default/containers/deploymentpackage"
        'azapi_resource.health' = "$storageId/tableServices/default/tables/health"
        'azurerm_user_assigned_identity.backend' = $identityId
    }
    $state = Read-OwnerJson $stateJson
    $state.resources = @(foreach ($address in ($inventory.Keys | Sort-Object)) {
        $kind = if ($address.StartsWith('data.')) { 'data' } else { 'managed' }
        $type,$name = ($address -replace '^data\.','') -split '\.'
        $instances = if (!$inventory[$address].Count) {
            $id = if ($fixed.ContainsKey($address)) { $fixed[$address] } else { "/synthetic/$type/$name" }
            $attributes = @{ id = $id }
            if ($address -eq 'data.azurerm_client_config.owner') {
                $attributes.object_id = $owner; $attributes.subscription_id = $subscription; $attributes.tenant_id = $tenant
            }
            if ($address -eq 'azurerm_user_assigned_identity.backend') { $attributes.principal_id = $principalIds.backend }
            @{ attributes = $attributes }
        }
        else { foreach ($key in $inventory[$address]) {
            $attributes = @{ id = "/synthetic/$type/$name/$key" }
            $ciIdentity = "$sharedGroup/providers/Microsoft.ManagedIdentity/userAssignedIdentities/id-denz-$key-dev-swc"
            switch ($address) {
                'azurerm_user_assigned_identity.ci' {
                    $attributes.id = $ciIdentity; $attributes.client_id = $clients[$key]; $attributes.principal_id = $principalIds[$key]
                }
                'azurerm_federated_identity_credential.ci' { $attributes.id = "$ciIdentity/federatedIdentityCredentials/github-$key" }
                'azapi_resource.state_container' { $attributes.id = "$stateId/blobServices/default/containers/$key" }
                'azapi_update_resource.blobs' {
                    $account = if ($key -ceq 'state') { $stateId } else { $storageId }
                    $attributes.resource_id = "$account/blobServices/default"
                }
                'azurerm_role_definition.ci' {
                    $role = $roles[$key]
                    $scope = $role.assignableScopes[0]
                    $path = "$def/$($roleIds[$key])"
                    $attributes = @{ id = "$path|$scope"; scope = $scope; name = $role.roleName; assignable_scopes = @($scope)
                        role_definition_id = $roleIds[$key]; role_definition_resource_id = $path; permissions = @(@{
                            actions = $role.permissions.actions; not_actions = @(); data_actions = $role.permissions.dataActions; not_data_actions = @() }) }
                }
                'azurerm_role_assignment.bootstrap' {
                    $scope,$principal,$roleId = $grants[$key]
                    $guid = '80000000-0000-4000-8000-{0:D12}' -f ([array]::IndexOf($inventory[$address],$key) + 1)
                    $attributes = @{ id = "$scope/providers/Microsoft.Authorization/roleAssignments/$guid"; name = $guid; scope = $scope
                        principal_id = $principal; principal_type = $(if ($principal -eq $owner) { 'User' } else { 'ServicePrincipal' })
                        role_definition_id = "$def/$roleId"; condition = ''; condition_version = ''; delegated_managed_identity_resource_id = '' }
                }
            }
            @{ index_key = $key; attributes = $attributes }
        } }
        @{ mode = $kind; type = $type; name = $name; instances = @($instances) }
    })
    $state.outputs = @{
        plan_client_id = @{ value = $clients.plan; sensitive = $false; type = 'string' }
        deploy_client_id = @{ value = $clients.deploy; sensitive = $false; type = 'string' }
    }
    return $state
}

foreach ($mode in 'verify','cleanup','interrupted','wrong lineage','wrong resources','wrong target in both copies','missing output','missing version','wrong version',
    'changed before cleanup','wrong workspace','unrelated recovery','conflicting backup','local changed','new recovery during cleanup','unreadable backup',
    'verify with history','cleanup with history','history cannot replace primary','resume duplicate cleanup','wrong definition ARM ID','wrong definition scope',
    'broader role permissions','wrong assignment ARM ID','wrong assignment role','wrong assignment principal','wrong assignment scope',
    'verify Terraform and AzureRM state shape','null required data actions','empty required data actions','missing permission field',
    'null actions','malformed permission collection','malformed optional permission','malformed data action entry',
    'sensitive output','null sensitive flag','malformed sensitive flag','wrong output type','wrong output identity','malformed identity client ID') {
    Test-Case "bootstrap migration $mode" {
        $dir = [IO.Directory]::CreateTempSubdirectory()
        $state = Get-BootstrapFixtureState
        $role = ($state.resources | Where-Object type -CEQ 'azurerm_role_definition').instances | Where-Object index_key -CEQ 'state'
        $assignment = ($state.resources | Where-Object type -CEQ 'azurerm_role_assignment').instances | Where-Object index_key -CEQ 'owner_package'
        switch ($mode) {
            'verify Terraform and AzureRM state shape' {
                foreach ($output in $state.outputs.Values) { $output.Remove('sensitive') }
                foreach ($definition in ($state.resources | Where-Object type -CEQ 'azurerm_role_definition').instances) {
                    $permission = $definition.attributes.permissions[0]
                    $permission.not_actions = $null
                    $permission.not_data_actions = $null
                    if (!$permission.data_actions.Count) { $permission.data_actions = $null }
                }
            }
            'null required data actions' { $role.attributes.permissions[0].data_actions = $null }
            'empty required data actions' { $role.attributes.permissions[0].data_actions = @() }
            'missing permission field' { $role.attributes.permissions[0].Remove('not_actions') }
            'null actions' { $role.attributes.permissions[0].actions = $null }
            'malformed permission collection' { $role.attributes.permissions = $role.attributes.permissions[0] }
            'malformed optional permission' { $role.attributes.permissions[0].not_data_actions = '' }
            'malformed data action entry' {
                $dataActions = $role.attributes.permissions[0].data_actions
                $dataActions[0] = @($dataActions[0])
            }
            'sensitive output' { $state.outputs.plan_client_id.sensitive = $true }
            'null sensitive flag' { $state.outputs.plan_client_id.sensitive = $null }
            'malformed sensitive flag' { $state.outputs.plan_client_id.sensitive = 'false' }
            'wrong output type' { $state.outputs.plan_client_id.type = @('string') }
            'wrong output identity' { $state.outputs.plan_client_id.value = $state.outputs.deploy_client_id.value }
            'malformed identity client ID' {
                $identity = ($state.resources | Where-Object { $_.type -ceq 'azurerm_user_assigned_identity' -and $_.name -ceq 'ci' }).instances |
                    Where-Object index_key -CEQ 'plan'
                $identity.attributes.client_id = @($identity.attributes.client_id)
            }
            'wrong definition ARM ID' { $role.attributes.role_definition_resource_id = $role.attributes.role_definition_resource_id.Replace('60000000','90000000') }
            'wrong definition scope' { $role.attributes.scope = $devGroup }
            'broader role permissions' { $role.attributes.permissions[0].data_actions += 'Microsoft.Storage/storageAccounts/blobServices/containers/blobs/delete' }
            'wrong assignment ARM ID' { $assignment.attributes.id = $assignment.attributes.id.Replace('80000000','90000000') }
            'wrong assignment role' { $assignment.attributes.role_definition_id = $assignment.attributes.role_definition_id.Replace('2a2b9908-6ea1-4ae2-8e65-a410df84e7d1','ba92f5b4-2d11-453d-a403-e96b0029c9fe') }
            'wrong assignment principal' { $assignment.attributes.principal_id = $reviewer }
            'wrong assignment scope' { $assignment.attributes.scope = $storageId }
        }
        $nonEmpty = ConvertTo-Json $state -Depth 20 -Compress
        if ($mode -eq 'wrong target in both copies') { $nonEmpty = $nonEmpty.Replace('/tables/health','/tables/other') }
        try {
            $null = [IO.Directory]::CreateDirectory((Join-Path $dir.FullName '.terraform'))
            [IO.File]::WriteAllText((Join-Path $dir.FullName '.terraform/terraform.tfstate'),
                (ConvertTo-Json (Read-FixtureBackendConfig 'bootstrap') -Depth 6))
            foreach ($name in 'terraform.tfstate','terraform.tfstate.backup','foundation.tfplan','crash.log') {
                [IO.File]::WriteAllText((Join-Path $dir.FullName $name), $nonEmpty)
            }
            if ($mode -eq 'wrong workspace') { [IO.File]::WriteAllText((Join-Path $dir.FullName '.terraform/environment'), 'sandbox') }
            if ($mode -eq 'unrelated recovery') { [IO.File]::WriteAllText((Join-Path $dir.FullName 'private.tfstate.recovery'), 'keep') }
            if ($mode -eq 'conflicting backup') { [IO.File]::WriteAllText((Join-Path $dir.FullName 'terraform.tfstate.backup'), $nonEmpty.Replace('/synthetic/','/other/')) }
            if ($mode -eq 'unreadable backup') { [IO.File]::WriteAllText((Join-Path $dir.FullName 'terraform.tfstate.backup'), '{fixture-private') }
            $primary = Join-Path $dir.FullName 'terraform.tfstate'
            $backup = Join-Path $dir.FullName 'terraform.tfstate.backup'
            $historical = $nonEmpty.Replace('"serial":1','"serial":0')
            if ($mode -like '*history*') { [IO.File]::WriteAllText($backup,$historical) }
            if ($mode -eq 'history cannot replace primary') { [IO.File]::Delete($primary) }
            if ($mode -eq 'resume duplicate cleanup') { [IO.File]::Delete($backup) }
            function Send-OwnerRequest {
                param($Transport, $Url, $Method)
                if ($Transport.Owner -ne $owner) { throw 'Wrong fixture identity.' }
                if ($Url -like '*comp=list*') {
                    $version = if ($mode -eq 'wrong version') { 'other' } else { 'version' }
                    return @{ Status = 200; Body = "<EnumerationResults><Blobs><Blob><Name>bootstrap.tfstate</Name><VersionId>$version</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob></Blobs><NextMarker /></EnumerationResults>" }
                }
                if ($Url -cne "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate") { throw 'Wrong migration target.' }
                $reply = @{ Status = 200; Body = $nonEmpty; 'x-ms-version-id' = 'version'; ETag = '"state"' }
                if ($Method -eq 'HEAD' -and $mode -eq 'changed before cleanup') { $reply.ETag = '"changed"' }
                if ($Method -eq 'HEAD' -and $mode -eq 'local changed') { [IO.File]::AppendAllText((Join-Path $dir.FullName 'terraform.tfstate'), ' ') }
                if ($Method -eq 'HEAD' -and $mode -eq 'new recovery during cleanup') { [IO.File]::WriteAllText((Join-Path $dir.FullName 'private.tfstate.recovery'), 'keep') }
                switch ($mode) {
                    'interrupted' { $reply.Status = 404 }
                    'wrong lineage' { $reply.Body = $reply.Body.Replace('"lineage":"' + $owner + '"','"lineage":"' + $reviewer + '"') }
                    'wrong resources' { $reply.Body = $reply.Body.Replace('"azurerm_resource_group"','"unexpected_type"') }
                    'missing output' { $reply.Body = $reply.Body.Replace('"plan_client_id"','"other_client_id"') }
                    'missing version' { $null = $reply.Remove('x-ms-version-id') }
                    'resume duplicate cleanup' { $reply.Body = $reply.Body.Replace('"serial":1','"serial":2') }
                }
                $reply
            }
            try { Assert-MigratedState $transport $dir.FullName -Clean:($mode -notin 'verify','verify with history','verify Terraform and AzureRM state shape') }
            finally {
                $names = @((Get-BootstrapLocalFile $dir.FullName).Name)
                $expectedFiles = if ($mode -in 'cleanup','resume duplicate cleanup') { @('foundation.tfplan','crash.log') }
                elseif ($mode -in 'cleanup with history','history cannot replace primary') { @('terraform.tfstate.backup','foundation.tfplan','crash.log') }
                elseif ($mode -in 'unrelated recovery','new recovery during cleanup') { @('terraform.tfstate','terraform.tfstate.backup','foundation.tfplan','crash.log','private.tfstate.recovery') }
                else { @('terraform.tfstate','terraform.tfstate.backup','foundation.tfplan','crash.log') }
                if (Compare-Object $names $expectedFiles) {
                    throw 'Ignored local recovery files were mishandled.'
                }
                if ($mode -eq 'malformed identity client ID' -and
                    ([IO.File]::ReadAllText($primary) -cne $nonEmpty -or [IO.File]::ReadAllText($backup) -cne $nonEmpty)) {
                    throw 'Local recovery state changed after client ID rejection.'
                }
                if ($mode -like '*history*' -and [IO.File]::ReadAllText($backup) -cne $historical) { throw 'Historical backup changed.' }
            }
        }
        finally { $dir.Delete($true) }
    } $(switch ($mode) {
        { $_ -in 'interrupted','missing version' } { 'Remote bootstrap state or version unavailable.' }
        { $_ -in 'wrong lineage','history cannot replace primary' } { 'Remote bootstrap state differs from recovery copy.' }
        { $_ -in 'wrong resources','missing output','broader role permissions','empty required data actions' } { 'Inventory drift.' }
        { $_ -in 'null required data actions','missing permission field','null actions','malformed optional permission','malformed data action entry' } { 'Incomplete role definition.' }
        'malformed permission collection' { 'Unverified role definition.' }
        { $_ -in 'sensitive output','null sensitive flag','malformed sensitive flag','wrong output type','wrong output identity' } { 'Unverified bootstrap output.' }
        'malformed identity client ID' { 'Invalid identifier.' }
        { $_ -like 'wrong definition*' } { 'Bootstrap role definition identity not verified.' }
        { $_ -like 'wrong assignment*' } { 'Bootstrap role assignment not verified.' }
        'wrong target in both copies' { 'Bootstrap resource target differs.' }
        'wrong version' { 'Remote bootstrap version not verified.' }
        'changed before cleanup' { 'Remote state changed during migration verification.' }
        'wrong workspace' { 'Default Terraform workspace not verified.' }
        'unrelated recovery' { 'Unexpected local state artifact.' }
        { $_ -in 'conflicting backup','unreadable backup' } { 'Unknown recovery copy.' }
        'new recovery during cleanup' { 'Inventory drift.' }
        'local changed' { 'Local recovery copy changed.' }
        default { '' }
    })
}

Test-Case 'state contains no credentials' { $null = Read-OwnerState $stateJson }
foreach ($field in 'account_key','sas_token','client_secret','publishing_password','connectionString','client_certificate','Proxy-Authorization') {
    Test-Case "credential field $field is redacted" {
        $null = Read-OwnerState $stateJson.Replace('"resources":[]', ('"resources":[{"' + $field + '":"fixture-private"}]'))
    } 'Unexpected credential field.'
}

foreach ($mode in 'Basic authorization setting','serialized Basic authorization','Basic full value','serialized Basic full value',
    'authorization header full value','serialized client certificate','benign tier and Entra ID') {
    Test-Case "state authentication $mode" {
        $setting = switch ($mode) {
            { $_ -like '*authorization setting' -or $_ -eq 'serialized Basic authorization' } { @{ name = 'Authorization'; value = $basicFixture } }
            { $_ -like '*Basic full value' } { @{ name = 'CustomSetting'; value = $basicFixture } }
            'authorization header full value' { @{ name = 'CustomSetting'; value = "Authorization: $basicFixture" } }
            'serialized client certificate' { @{ name = 'client_certificate'; value = 'fixture-private' } }
            'benign tier and Entra ID' { @{ name = 'AuthorizationPolicy'; value = 'Basic tier' } }
        }
        $body = @{ properties = @{ siteConfig = @{ appSettings = @($setting,@{ name = 'DenzStorage__clientId'; value = $owner }) } } }
        if ($mode -like 'serialized*') { $body = ConvertTo-Json $body -Depth 10 -Compress }
        $state = Read-OwnerJson $stateJson
        $state.resources = @(@{ instances = @(@{ attributes = @{ body = $body } }) })
        $null = Read-OwnerState (ConvertTo-Json $state -Depth 20 -Compress)
    } $(switch ($mode) {
        'benign tier and Entra ID' { '' }
        { $_ -like '*full value' } { 'Unexpected credential material.' }
        default { 'Unexpected credential field.' }
    })
}

foreach ($mode in 'setting list','mixed-case setting list','serialized setting list','double serialized body','designated Entra IDs') {
    Test-Case "state credential shape $mode" {
        $name = if ($mode -ceq 'designated Entra IDs') { 'AzureWebJobsStorage__clientId' } else { 'DenzStorage__SharedAccessSignature' }
        $settings = @(@{ name = $name; value = $(if ($mode -ceq 'designated Entra IDs') { $owner } else { 'fixture-private' }) })
        if ($mode -ceq 'mixed-case setting list') { $settings = @(@{ Name = 'FUNCTIONS_HOST_KEY'; Value = 'fixture-private' }) }
        $body = @{ properties = @{ siteConfig = @{ appSettings = $settings } } }
        if ($mode -in 'serialized setting list','double serialized body') { $body = ConvertTo-Json $body -Depth 10 -Compress }
        if ($mode -ceq 'double serialized body') { $body = ConvertTo-Json $body -Compress }
        $state = Read-OwnerJson $stateJson
        $state.resources = @(@{ mode = 'managed'; type = 'azapi_resource'; name = 'backend'; instances = @(@{ attributes = @{ body = $body } }) })
        $null = Read-OwnerState (ConvertTo-Json $state -Depth 20 -Compress)
    } $(if ($mode -ne 'designated Entra IDs') { 'Unexpected credential field.' })
}

foreach ($mode in 'contended','unrelated','changed','no evidence') {
    Test-Case "disposable lock $mode" {
        $calls = [Collections.Generic.List[string]]::new()
        function Send-OwnerRequest {
            param($Transport, $Url, $Method, $Headers, $Body)
            if ($Transport.Owner -ne $owner -or $Body) { throw 'Wrong fixture identity or request body.' }
            if ($Url -notlike "*$blobName*") { throw 'Unexpected lock target.' }
            if ($Method -eq 'HEAD') {
                $etag = if ($mode -eq 'changed' -and $calls.Count -gt 1) { '"v2"' } else { '"v1"' }
                return @{ Status = 200; ETag = $etag; Modified = $date; Length = 22 }
            }
            $calls.Add($Headers.'x-ms-lease-action')
            if ($Headers.'x-ms-lease-action' -eq 'release' -and $Headers.'x-ms-lease-id' -eq $owner) { return @{ Status = 200 } }
            if ($calls.Count -eq 1) {
                if ($mode -eq 'no evidence') { return @{ Status = 403 } }
                return @{ Status = 201; 'x-ms-lease-id' = $owner }
            }
            $code = if ($mode -eq 'unrelated') { 'Other' } else { 'LeaseAlreadyPresent' }
            @{ Status = 409; 'x-ms-error-code' = $code }
        }
        try { Assert-StateLock $transport $blobName }
        finally {
            if ($mode -ne 'no evidence' -and ($calls -join ',') -cne 'acquire,acquire,release') { throw 'Lease not released.' }
        }
    } $(switch ($mode) { 'contended' { '' } 'changed' { 'Blob changed during verification.' }
        'no evidence' { 'First lock not acquired.' } default { 'Lock contention not verified.' } })
}

foreach ($mode in 'recoverable','missing earlier','unreadable earlier') {
    Test-Case "disposable recovery $mode" {
        $prior = '2026-12-21T12:00:00.001Z'
        $current = '2026-12-21T12:00:01.001Z'
        function Send-OwnerRequest {
            param($Transport, $Url, $Method)
            if ($Transport.Owner -ne $owner) { throw 'Wrong fixture identity.' }
            if ($Method -eq 'HEAD') { return @{ Status = 200; ETag = '"current"'; Modified = $date; Length = 222; 'x-ms-version-id' = $current } }
            if ($Url -like '*comp=list*') {
                $old = if ($mode -ne 'missing earlier') { "<Blob><Name>$blobName</Name><VersionId>$prior</VersionId></Blob>" } else { '' }
                return @{ Status = 200; Body = "<EnumerationResults><Blobs>$old<Blob><Name>$blobName</Name><VersionId>$current</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob></Blobs><NextMarker /></EnumerationResults>" }
            }
            if ($Url -like '*versionid=*') {
                if ($mode -eq 'unreadable earlier') { return @{ Status = 403 } }
                return @{ Status = 200; Body = $stateJson; 'x-ms-version-id' = $prior }
            }
            @{ Status = 200; ETag = '"current"'; Body = $stateJson.Replace('"serial":1','"serial":2') }
        }
        Assert-StateRecovery $transport $blobName
    } $(switch ($mode) { 'recoverable' { '' } 'missing earlier' { 'No earlier version.' } default { 'Earlier version not readable.' } })
}

foreach ($code in 'AuthorizationPermissionMismatch','AuthorizationFailure','AuthenticationFailed') {
    $failure = if ($code -eq 'AuthorizationPermissionMismatch') { '' } else { 'State role denial not verified.' }
    Test-Case "roleless Entra evidence $code" {
        function Send-OwnerRequest { @{ Status = 403; 'x-ms-error-code' = $code; Body = "<Error><Code>$code</Code><Message>denied</Message></Error>" } }
        Assert-EntraStateDenial $transport
    } $failure
}

. "$PSScriptRoot/fixtures-access.ps1"
. "$PSScriptRoot/fixtures-deployment.ps1"
. "$PSScriptRoot/fixtures-dispatcher.ps1"
. "$PSScriptRoot/fixtures-local-apply.ps1"
. "$PSScriptRoot/fixtures-operation-guard.ps1"
. "$PSScriptRoot/fixtures-bootstrap-check.ps1"
. "$PSScriptRoot/fixtures-protected-check.ps1"
. "$PSScriptRoot/fixtures-grant-check.ps1"
. "$PSScriptRoot/fixtures-bootstrap-snapshot.ps1"
. "$PSScriptRoot/fixtures-bootstrap-migration.ps1"
. "$PSScriptRoot/fixtures-bootstrap-reconciliation.ps1"
. "$PSScriptRoot/fixtures-bootstrap-migration-cli.ps1"
. "$PSScriptRoot/fixtures-dev-initialization.ps1"
. "$PSScriptRoot/fixtures-bootstrap-recovery.ps1"
. "$PSScriptRoot/fixtures-bootstrap-cleanup.ps1"
