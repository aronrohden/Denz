#Requires -Version 7.4

function Assert-SameInventory {
    param([AllowEmptyCollection()][string[]]$Expected, [AllowEmptyCollection()][string[]]$Actual, [switch]$Ordinal)
    $comparer = if ($Ordinal) { [StringComparer]::Ordinal } else { [StringComparer]::OrdinalIgnoreCase }
    $names = [Collections.Generic.HashSet[string]]::new($comparer)
    foreach ($entry in $Expected) { if (!$names.Add($entry)) { throw 'Inventory drift.' } }
    foreach ($entry in $Actual) { if (!$names.Remove($entry)) { throw 'Inventory drift.' } }
    if ($names.Count) { throw 'Inventory drift.' }
}

function Get-DenzGrantScope {
    param([switch]$FoundationOnly)
    foreach ($group in $sharedGroup,$devGroup) { $group }
    foreach ($account in $stateId,$storageId) {
        $account
        foreach ($service in 'blob','file','queue','table') { "$account/${service}Services/default" }
    }
    foreach ($container in 'tfstate-bootstrap','tfstate-dev') { "$stateId/blobServices/default/containers/$container" }
    "$storageId/blobServices/default/containers/deploymentpackage"
    "$storageId/tableServices/default/tables/health"
    $identityId
    foreach ($purpose in 'plan','deploy') {
        $path = "$sharedGroup/providers/Microsoft.ManagedIdentity/userAssignedIdentities/id-denz-$purpose-dev-swc"
        $path
        "$path/federatedIdentityCredentials/github-$purpose"
    }
    if (!$FoundationOnly) {
        $siteId
        "$siteId/config/web"
        "$siteId/config/appsettings"
        "$siteId/basicPublishingCredentialsPolicies/scm"
        "$siteId/basicPublishingCredentialsPolicies/ftp"
        "$devGroup/providers/Microsoft.Web/serverfarms/asp-denz-dev-swc"
    }
}

function Assert-DenzFederation {
    param($Transport)
    $subjects = @{ plan = 'pull_request'; deploy = 'environment:dev' }
    foreach ($purpose in 'plan','deploy','backend') {
        $identity = if ($purpose -eq 'backend') { $identityId }
        else { "$sharedGroup/providers/Microsoft.ManagedIdentity/userAssignedIdentities/id-denz-$purpose-dev-swc" }
        $path = "$identity/federatedIdentityCredentials"
        $credentials = @(Read-OwnerCollection $Transport "$arm$path`?api-version=2023-01-31")
        if ($purpose -eq 'backend') {
            if ($credentials.Count) { throw 'Unexpected backend federation.' }
            continue
        }
        $fields = $credentials[0].properties
        if ($credentials.Count -ne 1 -or $credentials[0].id -ne "$path/github-$purpose" -or
            $fields.issuer -cne 'https://token.actions.githubusercontent.com' -or
            $fields.subject -cne "repo:aronrohden@16116105/Denz@1496371755:$($subjects[$purpose])" -or
            $fields.audiences -isnot [array] -or $fields.audiences.Count -ne 1 -or
            $fields.audiences[0] -cne 'api://AzureADTokenExchange') { throw 'Federated identity mismatch.' }
    }
}

function Get-DenzPrincipal {
    param($Transport)
    $principals = @{ owner = $Transport.Owner }
    foreach ($purpose in 'plan','deploy','backend') {
        $path = if ($purpose -eq 'backend') { $identityId }
        else { "$sharedGroup/providers/Microsoft.ManagedIdentity/userAssignedIdentities/id-denz-$purpose-dev-swc" }
        $identity = (Read-OwnerResource $Transport $path '2023-01-31').properties
        Assert-Identifier $identity.principalId
        Assert-Identifier $identity.clientId
        if ($identity.tenantId -ne $tenant) { throw 'Identity tenant mismatch.' }
        $principals[$purpose] = $identity.principalId
        $principals["${purpose}Client"] = $identity.clientId
    }
    if (@('owner','plan','deploy','backend' | ForEach-Object { $principals[$_] } | Sort-Object -Unique).Count -ne 4) {
        throw 'Distinct principals not verified.'
    }
    return $principals
}

function Get-DenzDirectGrantMatrix {
    param($Principals, $Roles)
    $devState = "$stateId/blobServices/default/containers/tfstate-dev"
    $reader = '2a2b9908-6ea1-4ae2-8e65-a410df84e7d1'
    $entries = @{
        owner_state = @('owner',$stateId,'ba92f5b4-2d11-453d-a403-e96b0029c9fe')
        owner_package = @('owner',"$storageId/blobServices/default/containers/deploymentpackage",$reader)
        plan_dev = @('plan',$devGroup,$Roles.read)
        plan_state = @('plan',$devState,$reader)
        deploy_dev = @('deploy',$devGroup,$Roles.read)
        deploy_inventory = @('deploy',$devGroup,$Roles.inventory)
        deploy_compute = @('deploy',$devGroup,$Roles.compute)
        deploy_attach = @('deploy',$identityId,$Roles.attach)
        deploy_state = @('deploy',$devState,$Roles.state)
        backend_blobs = @('backend',$storageId,'b7e6dc6d-f1e8-4753-8033-0f276bb0955b')
        backend_tables = @('backend',$storageId,'0a9a7e1f-b9d0-4cc4-a60d-0319b160aaa3')
    }
    $grants = @{}
    foreach ($key in $entries.Keys) {
        $principal,$scope,$roleId = $entries[$key]
        Assert-Identifier $roleId
        $grants[$key] = @{ scope = $scope; principalId = $Principals[$principal]; roleId = $roleId
            principalType = $(if ($principal -eq 'owner') { 'User' } else { 'ServicePrincipal' }) }
    }
    return $grants
}

function Get-DenzDirectGrant {
    param($Principals, $Roles)
    foreach ($grant in (Get-DenzDirectGrantMatrix $Principals $Roles).Values) {
        "$($grant.scope)|$($grant.principalId)|$($grant.roleId)|$($grant.principalType)"
    }
}

function ConvertTo-GrantIdentity {
    param($Properties)
    $role = ($Properties.roleDefinitionId -split '/')[-1]
    Assert-Identifier $role
    Assert-Identifier $Properties.principalId
    if ($Properties.scope -notmatch '^/(?:providers/Microsoft.Management/managementGroups|subscriptions)/[a-z0-9_.()/\-]+$' -or
        $Properties.principalType -notin 'User','Group','ServicePrincipal','ForeignGroup' -or
        $Properties.condition -or $Properties.conditionVersion -or $Properties.delegatedManagedIdentityResourceId) {
        throw 'Unsupported assignment evidence.'
    }
    "$($Properties.scope)|$($Properties.principalId)|$role|$($Properties.principalType)"
}

function ConvertTo-LiveGrantIdentity {
    param($Assignment)
    Assert-Identifier $Assignment.name
    if (![string]::Equals($Assignment.id,"$($Assignment.properties.scope)/providers/Microsoft.Authorization/roleAssignments/$($Assignment.name)",
            [StringComparison]::OrdinalIgnoreCase) -or $Assignment.type -ne 'Microsoft.Authorization/roleAssignments' -or
        $Assignment.properties.roleDefinitionId -notmatch '(?i)\A(?:/subscriptions/[a-f0-9-]+|/providers/Microsoft.Management/managementGroups/[a-z0-9_.()\-]+)?/providers/Microsoft.Authorization/roleDefinitions/[a-f0-9-]+\z') {
        throw 'Role assignment identity unverified.'
    }
    ConvertTo-GrantIdentity $Assignment.properties
}

function Assert-ReviewedRole {
    param($Role, $Expected)
    if (!$Expected -or $role.roleName -cne $Expected.roleName -or $role.type -ne $Expected.type -or
        $role.permissions -isnot [array] -or $role.permissions.Count -ne 1) { throw 'Unverified role definition.' }
    Assert-SameInventory $Expected.assignableScopes $role.assignableScopes
    foreach ($list in 'actions','notActions','dataActions','notDataActions') {
        if ($Expected.permissions[$list] -isnot [array] -or $role.permissions[0][$list] -isnot [array]) { throw 'Incomplete role definition.' }
        Assert-SameInventory $Expected.permissions[$list] $role.permissions[0][$list]
    }
}

function Get-RoleExpectation {
    param($Name, $Scope, $Action, $DataAction = @())
    @{ roleName = $Name; assignableScopes = @($Scope); type = $(if ($Scope -eq '/') { 'BuiltInRole' } else { 'CustomRole' })
        permissions = @{ actions = @($Action); notActions = @(); dataActions = @($DataAction); notDataActions = @() } }
}

function Get-DenzRoleExpectation {
    # D4 custom roles are pinned to bootstrap/rbac.tf. Built-in roles use the published definitions and fixed IDs.
    $blobs = 'Microsoft.Storage/storageAccounts/blobServices'
    $containers = "$blobs/containers"
    $blob = "$containers/blobs"
    $tables = 'Microsoft.Storage/storageAccounts/tableServices/tables'
    $delegation = "$blobs/generateUserDelegationKey/action"
    @{
        read = Get-RoleExpectation 'denz-dev-read' $devGroup @(
            'Microsoft.Resources/subscriptions/resourceGroups/read','Microsoft.Web/serverfarms/read','Microsoft.Web/sites/read',
            'Microsoft.Web/sites/config/read','Microsoft.Web/sites/basicPublishingCredentialsPolicies/read',
            'Microsoft.ManagedIdentity/userAssignedIdentities/read','Microsoft.Storage/storageAccounts/read',"$containers/read")
        inventory = Get-RoleExpectation 'denz-dev-inventory' $devGroup @('Microsoft.Resources/subscriptions/resourceGroups/resources/read','Microsoft.Insights/diagnosticSettings/read')
        compute = Get-RoleExpectation 'denz-dev-compute' $devGroup @(
            'Microsoft.Web/serverfarms/write','Microsoft.Web/serverfarms/join/action','Microsoft.Web/sites/write',
            'Microsoft.Web/sites/config/write','Microsoft.Web/sites/basicPublishingCredentialsPolicies/write',
            'Microsoft.Web/sites/publish/action','Microsoft.Web/sites/deployments/read')
        attach = Get-RoleExpectation 'denz-dev-attach' $devGroup @('Microsoft.ManagedIdentity/userAssignedIdentities/assign/action')
        state = Get-RoleExpectation 'denz-dev-state' $sharedGroup @("$containers/read") @("$blob/read","$blob/write")
        '2a2b9908-6ea1-4ae2-8e65-a410df84e7d1' = Get-RoleExpectation 'Storage Blob Data Reader' '/' @("$containers/read",$delegation) @("$blob/read")
        'ba92f5b4-2d11-453d-a403-e96b0029c9fe' = Get-RoleExpectation 'Storage Blob Data Contributor' '/' @(
            "$containers/delete","$containers/read","$containers/write",$delegation) @("$blob/delete","$blob/read","$blob/write","$blob/move/action","$blob/add/action")
        'b7e6dc6d-f1e8-4753-8033-0f276bb0955b' = Get-RoleExpectation 'Storage Blob Data Owner' '/' @("$containers/*",$delegation) @("$blob/*")
        '0a9a7e1f-b9d0-4cc4-a60d-0319b160aaa3' = Get-RoleExpectation 'Storage Table Data Contributor' '/' @(
            "$tables/read","$tables/write","$tables/delete") @("$tables/entities/read","$tables/entities/write","$tables/entities/delete",
            "$tables/entities/add/action","$tables/entities/update/action")
    }
}

function Read-DenzRole {
    param($Transport)
    $expected = Get-DenzRoleExpectation
    $roleIds = @{}
    foreach ($scope in $devGroup,$sharedGroup) {
        $path = "$scope/providers/Microsoft.Authorization/roleDefinitions"
        $entries = @(Read-OwnerCollection $Transport "$arm$path`?api-version=2022-04-01")
        foreach ($name in 'read','inventory','compute','attach','state') {
            $target = $expected[$name]
            if ($target.assignableScopes[0] -ne $scope) { continue }
            $matchesForRole = @($entries | Where-Object { $_.properties.roleName -ceq $target.roleName })
            if ($matchesForRole.Count -ne 1) { throw 'Custom role identity unverified.' }
            $entry = $matchesForRole[0]
            Assert-Identifier $entry.name
            if ($entry.id -notin "$path/$($entry.name)", "$subscriptionPath/providers/Microsoft.Authorization/roleDefinitions/$($entry.name)" -or
                $entry.type -ne 'Microsoft.Authorization/roleDefinitions' -or $entry.name -in $roleIds.Values) { throw 'Custom role identity unverified.' }
            Assert-ReviewedRole $entry.properties $target
            $roleIds[$name] = $entry.name
        }
    }
    foreach ($id in $expected.Keys -match '^[0-9a-f-]{36}$') {
        $role = Read-RoleDefinition $Transport $id $subscriptionPath
        Assert-ReviewedRole $role $expected[$id]
    }
    return $roleIds
}

function Read-RoleDefinition {
    param($Transport, [string]$Id, [string]$Scope)
    Assert-Identifier $Id
    $path = "/providers/Microsoft.Authorization/roleDefinitions/$Id"
    $reply = Send-OwnerRequest $Transport "$arm$Scope$path`?api-version=2022-04-01"
    if ($reply.Status -ne 200) { throw 'Role definition unavailable.' }
    $role = Read-OwnerJson $reply.Body
    if ($role.id -notin "$Scope$path",$path,"$subscriptionPath$path" -or $role.name -ne $Id -or
        $role.type -ne 'Microsoft.Authorization/roleDefinitions') { throw 'Unverified role definition identity.' }
    return $role.properties
}

function Assert-DenzGrantInventory {
    param($Transport, $Review, $Principals, [switch]$FoundationOnly)
    if ($Review.inherited -isnot [array] -or $Review.definitions -isnot [Collections.IDictionary] -or
        $Review.groups -isnot [Collections.IDictionary]) { throw 'Missing reviewed inventory.' }
    Assert-SameInventory @('inherited','definitions','groups') @($Review.psbase.Keys) -Ordinal
    $direct = @(Get-DenzDirectGrant $Principals (Read-DenzRole $Transport))
    $parent = @(foreach ($grant in $Review.inherited) {
        if ($grant.scope -ne $subscriptionPath -and $grant.scope -notmatch '^/providers/Microsoft.Management/managementGroups/[a-z0-9_.()\-]+$') {
            throw 'Unexpected inherited scope in review.'
        }
        ConvertTo-GrantIdentity $grant
    })
    $reviewedRoles = @($Review.inherited | ForEach-Object { ($_.roleDefinitionId -split '/')[-1] } | Sort-Object -Unique)
    Assert-SameInventory $reviewedRoles @($Review.definitions.psbase.Keys)
    foreach ($grant in $Review.inherited) {
        $id = ($grant.roleDefinitionId -split '/')[-1]
        $role = Read-RoleDefinition $Transport $id $grant.scope
        Assert-ReviewedRole $role $Review.definitions[$id]
        if ($role.permissions[0].dataActions.Count) { throw 'Inherited data access is outside the reviewed foundation.' }
    }
    $groupIds = @(foreach ($grant in $Review.inherited) {
        if ($grant.principalType -eq 'ForeignGroup') { throw 'Foreign group visibility unverified.' }
        if ($grant.principalType -eq 'Group') { $grant.principalId }
    })
    $groups = @($groupIds | Sort-Object -Unique)
    Assert-SameInventory $groups @($Review.groups.psbase.Keys)
    foreach ($id in $groups) {
        $reply = Send-OwnerRequest $Transport "$graph/v1.0/groups/$id`?`$select=id,visibility"
        if ($reply.Status -ne 200) { throw 'Group visibility unavailable.' }
        $group = Read-OwnerJson $reply.Body
        if ($group.id -ne $id -or $group.visibility -notin 'Private','Public') { throw 'Group member visibility unverified.' }
        $memberIds = @(foreach ($member in Read-OwnerCollection $Transport "$graph/v1.0/groups/$id/transitiveMembers?`$top=100") {
            Assert-Identifier $member.id
            if ($member.'@odata.type' -notin '#microsoft.graph.user','#microsoft.graph.group','#microsoft.graph.servicePrincipal' -or
                !$member.displayName) { throw 'Incomplete group member visibility.' }
            if ($member.id -in $Principals.plan,$Principals.deploy,$Principals.backend) { throw 'Managed identity has inherited group access.' }
            $member.id
        })
        if ($Review.groups[$id] -isnot [array]) { throw 'Missing reviewed group.' }
        Assert-SameInventory $Review.groups[$id] $memberIds
    }
    foreach ($grant in $Review.inherited) {
        if ($grant.principalId -in $Principals.plan,$Principals.deploy,$Principals.backend) { throw 'Managed identity has inherited access.' }
    }
    foreach ($scope in Get-DenzGrantScope -FoundationOnly:$FoundationOnly) {
        $expected = @($parent) + @($direct | Where-Object {
            $at = ($_ -split '\|')[0]
            $scope -eq $at -or $scope.StartsWith("$at/", [StringComparison]::OrdinalIgnoreCase)
        })
        $uri = "$arm$scope/providers/Microsoft.Authorization/roleAssignments?api-version=2022-04-01&%24filter=atScope()"
        $actual = @(foreach ($assignment in Read-OwnerCollection $Transport $uri) { ConvertTo-LiveGrantIdentity $assignment })
        Assert-SameInventory $expected $actual
    }
    foreach ($group in $sharedGroup,$devGroup) {
        $expected = @($direct | Where-Object { $_.StartsWith("$group|") -or $_.StartsWith("$group/") })
        $uri = "$arm$group/providers/Microsoft.Authorization/roleAssignments?api-version=2022-04-01"
        $actual = @(foreach ($assignment in Read-OwnerCollection $Transport $uri) {
            $identity = ConvertTo-LiveGrantIdentity $assignment
            $scope = $assignment.properties.scope
            if ($scope -eq $group -or $scope.StartsWith("$group/", [StringComparison]::OrdinalIgnoreCase)) {
                $identity
            }
            elseif ($identity -notin $parent) { throw 'Inventory drift.' }
        })
        Assert-SameInventory $expected $actual
    }
    foreach ($principal in $Principals.backend,$Principals.plan,$Principals.deploy) {
        $expected = @($direct | Where-Object { ($_ -split '\|')[1] -eq $principal })
        $uri = "$arm$subscriptionPath/providers/Microsoft.Authorization/roleAssignments?api-version=2022-04-01&%24filter=assignedTo('$principal')"
        $actual = @(foreach ($assignment in Read-OwnerCollection $Transport $uri) { ConvertTo-LiveGrantIdentity $assignment })
        Assert-SameInventory $expected $actual
    }
}
