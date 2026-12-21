#Requires -Version 7.4

$plan = '22222222-2222-4222-8222-222222222222'
$deploy = '33333333-3333-4333-8333-333333333333'
$backend = '44444444-4444-4444-8444-444444444444'
$principals = @{ owner = $owner; plan = $plan; deploy = $deploy; backend = $backend; planClient = $plan; deployClient = $deploy }
$fixtureRoleIds = @{ read = '60000000-0000-4000-8000-000000000001'; inventory = '60000000-0000-4000-8000-000000000002'
    compute = '60000000-0000-4000-8000-000000000003'; attach = '60000000-0000-4000-8000-000000000004'; state = '60000000-0000-4000-8000-000000000005' }
$parentRole = '60000000-0000-4000-8000-000000000006'
$reviewGroup = '77777777-7777-4777-8777-777777777777'

foreach ($mode in 'matches','unrelated principal','unlisted child grant','changed role','group inheritance','missing page','insufficient visibility','hidden members',
    'filter changed','count changed','count truncated','collection changed','duplicate page identity','package broad','package write','package plan',
    'package deploy','package another container','owner extra table data authority','inherited broadened','inherited data','owner state narrowed','state bootstrap CI',
    'state plan write','state deploy delete','supplied direct baseline','wrong custom role scope','wrong built-in type') {
    Test-Case "RBAC $mode" {
        $inventory = @{ definitions = @{}; groups = @{ $reviewGroup = @($owner) }; inherited = @(@{
            scope = $subscriptionPath; principalId = $reviewGroup; principalType = 'Group'; roleDefinitionId = $parentRole
        }) }
        $packageScope = "$storageId/blobServices/default/containers/deploymentpackage"
        $reader = '2a2b9908-6ea1-4ae2-8e65-a410df84e7d1'
        $devState = "$stateId/blobServices/default/containers/tfstate-dev"
        $blobWrite = 'Microsoft.Storage/storageAccounts/blobServices/containers/blobs/write'
        $entries = @(foreach ($assignment in @(
            @($stateId,$owner,'ba92f5b4-2d11-453d-a403-e96b0029c9fe'), @($packageScope,$owner,$reader),
            @($devGroup,$plan,$fixtureRoleIds.read), @($devState,$plan,$reader),
            @($devGroup,$deploy,$fixtureRoleIds.read), @($devGroup,$deploy,$fixtureRoleIds.inventory), @($devGroup,$deploy,$fixtureRoleIds.compute),
            @($identityId,$deploy,$fixtureRoleIds.attach), @($devState,$deploy,$fixtureRoleIds.state),
            @($storageId,$backend,'b7e6dc6d-f1e8-4753-8033-0f276bb0955b'), @($storageId,$backend,'0a9a7e1f-b9d0-4cc4-a60d-0319b160aaa3')
        )) {
            @{ properties = @{ scope = $assignment[0]; principalId = $assignment[1]; roleDefinitionId = $assignment[2]
                principalType = $(if ($assignment[1] -eq $owner) { 'User' } else { 'ServicePrincipal' }) } }
        }) + @(@{ properties = $inventory.inherited[0] })
        $roleFixtures = Get-DenzRoleExpectation
        $inventory.definitions[$parentRole] = Get-RoleExpectation 'Reviewed ancestor role' $subscriptionPath @('read')
        if ($mode -eq 'inherited data') { $inventory.definitions[$parentRole].permissions.dataActions = @($blobWrite) }
        $packageGrant = @($entries | Where-Object { $_.properties.scope -eq $packageScope })
        if ($packageGrant.Count -ne 1 -or $packageGrant[0].properties.principalId -ne $owner -or
            $packageGrant[0].properties.roleDefinitionId -ne $reader) { throw 'Unexpected package reader grant.' }
        switch ($mode) {
            'supplied direct baseline' { $inventory.customRoles = $fixtureRoleIds }
            'unrelated principal' { $entries += @{ properties = @{ scope = $devGroup; principalId = $reviewer; principalType = 'User'; roleDefinitionId = $reader } } }
            'unlisted child grant' { $entries += @{ properties = @{ scope = "$storageId/blobServices/default/containers/unexpected"; principalId = $reviewer; principalType = 'User'; roleDefinitionId = $reader } } }
            'package broad' { $packageGrant[0].properties.scope = $storageId }
            { $_ -in 'package plan','package deploy' } {
                $subject = if ($_ -ceq 'package plan') { $plan } else { $deploy }
                $entries += @{ properties = @{ scope = $packageScope; principalId = $subject; principalType = 'ServicePrincipal'; roleDefinitionId = $reader } }
            }
            'package another container' { $packageGrant[0].properties.scope = "$storageId/blobServices/default/containers/other" }
            'owner extra table data authority' { $entries += @{ properties = @{ scope = "$storageId/tableServices/default/tables/health"
                principalId = $owner; principalType = 'User'; roleDefinitionId = '0a9a7e1f-b9d0-4cc4-a60d-0319b160aaa3' } } }
            'owner state narrowed' { ($entries | Where-Object { $_.properties.principalId -eq $owner -and $_.properties.scope -eq $stateId }).properties.scope = "$stateId/blobServices/default/containers/tfstate-dev" }
            'state bootstrap CI' { $entries += @{ properties = @{ scope = "$stateId/blobServices/default/containers/tfstate-bootstrap"; principalId = $deploy; principalType = 'ServicePrincipal'; roleDefinitionId = $reader } } }
            'state plan write' { ($entries | Where-Object { $_.properties.principalId -eq $plan -and $_.properties.roleDefinitionId -eq $reader }).properties.roleDefinitionId = $fixtureRoleIds.state }
        }
        for ($index = 0; $index -lt $entries.Count; $index++) {
            $entry = $entries[$index]
            $entry.name = '88888888-8888-4888-8888-{0:D12}' -f ($index + 1)
            $entry.id = "$($entry.properties.scope)/providers/Microsoft.Authorization/roleAssignments/$($entry.name)"
            $entry.type = 'Microsoft.Authorization/roleAssignments'
        }
        function Send-OwnerRequest {
            param($Transport, $Url)
            if ($Transport.Owner -ne $owner) { throw 'Wrong fixture identity.' }
            if ($Url -match '(/resourceGroups/[^/]+)/providers/Microsoft.Authorization/roleDefinitions\?') {
                $targetScope = "$subscriptionPath$($Matches[1])"
                $roleValues = @(foreach ($purpose in $fixtureRoleIds.Keys) {
                    $properties = $roleFixtures[$purpose].Clone()
                    if ($properties.assignableScopes[0] -ne $targetScope) { continue }
                    if ($mode -eq 'wrong custom role scope' -and $purpose -eq 'attach') { $properties.assignableScopes = @($subscriptionPath) }
                    $properties.permissions = $properties.permissions.Clone()
                    if ($mode -eq 'changed role' -and $purpose -eq 'compute') { $properties.permissions.actions += '*' }
                    if ($mode -eq 'state deploy delete' -and $purpose -eq 'state') { $properties.permissions.dataActions += 'blobs/delete' }
                    $properties.permissions = @($properties.permissions)
                    $id = $fixtureRoleIds[$purpose]
                    @{ id = "$targetScope/providers/Microsoft.Authorization/roleDefinitions/$id"; name = $id
                        type = 'Microsoft.Authorization/roleDefinitions'; properties = $properties }
                })
                return @{ Status = 200; Body = (ConvertTo-Json @{ value = $roleValues } -Depth 10 -Compress) }
            }
            if ($Url -match '/roleDefinitions/([a-f0-9-]+)\?') {
                $roleKey = $Matches[1]
                $roleFixture = if ($roleKey -eq $parentRole) { $inventory.definitions[$roleKey] } else { $roleFixtures[$roleKey] }
                $permission = $roleFixture.permissions.Clone()
                if ($mode -eq 'package write' -and $roleKey -eq $reader) { $permission.dataActions += $blobWrite }
                if ($mode -eq 'inherited broadened' -and $roleKey -eq $parentRole) { $permission.actions += '*' }
                $property = $roleFixture.Clone()
                if ($mode -eq 'wrong built-in type' -and $roleKey -eq $reader) { $property.type = 'CustomRole' }
                $property.permissions = @($permission)
                return @{ Status = 200; Body = (ConvertTo-Json @{ id = "$subscriptionPath/providers/Microsoft.Authorization/roleDefinitions/$roleKey";
                    name = $roleKey; type = 'Microsoft.Authorization/roleDefinitions'; properties = $property } -Depth 10 -Compress) }
            }
            if ($Url -like "$graph/v1.0/groups/*/transitiveMembers?*") {
                $member = if ($mode -eq 'group inheritance') { $plan } else { $owner }
                return @{ Status = 200; Body = (ConvertTo-Json @{ value = @(@{ id = $member; '@odata.type' = '#microsoft.graph.user'; displayName = 'synthetic' }) } -Depth 10) }
            }
            if ($Url -like "$graph/v1.0/groups/*") {
                $visibility = if ($mode -eq 'hidden members') { 'HiddenMembership' } else { 'Private' }
                return @{ Status = 200; Body = (ConvertTo-Json @{ id = $reviewGroup; visibility = $visibility }) }
            }
            if ($Url -match '^https://management.azure.com(.+)/providers/Microsoft.Authorization/roleAssignments\?.*atScope') {
                $targetScope = $Matches[1]
                $matching = @($entries | Where-Object { $targetScope -eq $_.properties.scope -or $targetScope.StartsWith($_.properties.scope + '/') })
            }
            elseif ($Url -match "assignedTo\('([0-9a-f-]+)'\)") { $matching = @($entries | Where-Object { $_.properties.principalId -eq $Matches[1] }) }
            elseif ($Url -match '^https://management.azure.com(.+)/providers/Microsoft.Authorization/roleAssignments\?') {
                $targetScope = $Matches[1]
                $matching = @($entries | Where-Object { $_.properties.scope -eq $targetScope -or $_.properties.scope.StartsWith("$targetScope/") })
            }
            else { throw 'Unexpected grants request.' }
            $matching = @(foreach ($entry in $matching) {
                $copy = $entry.Clone()
                $copy.properties = $entry.properties.Clone()
                $copy.properties.roleDefinitionId = "$subscriptionPath/providers/Microsoft.Authorization/roleDefinitions/$($entry.properties.roleDefinitionId)"
                $copy
            })
            if ($mode -eq 'insufficient visibility' -or ($Url -like '*skiptoken=*' -and $mode -eq 'missing page')) { return @{ Status = 403 } }
            $page = @{ value = $matching; totalCount = $matching.Count }
            if ($Url -notlike '*skiptoken=*') {
                $page.nextLink = "$Url&%24skiptoken=two"
                if ($mode -eq 'filter changed') { $page.nextLink = $page.nextLink.Replace('atScope()','assignedTo(unknown)') }
                if ($mode -eq 'collection changed') { $page.nextLink = $page.nextLink.Replace('/roleAssignments?', '/roleDefinitions?') }
                $page.value = @()
                if ($mode -eq 'duplicate page identity') { $page.value = @($matching[0]) }
            }
            elseif ($mode -eq 'count changed') { $page.totalCount++ }
            elseif ($mode -eq 'count truncated') { $page.value = @() }
            return @{ Status = 200; Body = (ConvertTo-Json $page -Depth 10 -Compress) }
        }
        Assert-DenzGrantInventory $transport $inventory $principals
    } $(switch ($mode) {
        'matches' { '' }
        'group inheritance' { 'Managed identity has inherited group access.' }
        'hidden members' { 'Group member visibility unverified.' }
        { $_ -in 'missing page','insufficient visibility' } { 'Insufficient visibility.' }
        'filter changed' { 'Continuation changed collection query.' }
        'count changed' { 'Collection count changed or is invalid.' }
        'count truncated' { 'Incomplete collection count.' }
        'collection changed' { 'Untrusted continuation.' }
        'duplicate page identity' { 'Invalid or duplicate collection entry.' }
        'wrong built-in type' { 'Unverified role definition.' }
        'inherited data' { 'Inherited data access is outside the reviewed foundation.' }
        default { 'Inventory drift.' }
    })
}

foreach ($mode in 'complete','shared key missing','shared key enabled','anonymous unrelated','anonymous list readable','anonymous list content',
    'http serves','legacy local error','incomplete inventory') {
    Test-Case "shared storage $mode" {
        $checks = [Collections.Generic.List[string]]::new()
        $anonymousChecks = [Collections.Generic.List[string]]::new()
        function Send-PublishRequest {
            param($Transport,$Url)
            if ($Transport.Owner -ne $owner) { throw 'Wrong fixture identity.' }
            if ($Url.StartsWith("$arm$stateId`?")) {
                $properties = @{ allowSharedKeyAccess = $false; allowBlobPublicAccess = $false; defaultToOAuthAuthentication = $true
                    supportsHttpsTrafficOnly = $true; minimumTlsVersion = 'TLS1_2'; primaryEndpoints = @{ blob = "$stateOrigin/" } }
                if ($mode -eq 'shared key missing') { $properties.Remove('allowSharedKeyAccess') }
                if ($mode -eq 'shared key enabled') { $properties.allowSharedKeyAccess = $true }
                $body = @{ id = $stateId; properties = $properties }
            }
            elseif ($Url.StartsWith("$arm$sharedGroup/resources?")) {
                $entries = @(@{ id = $stateId; type = 'Microsoft.Storage/storageAccounts' })
                if ($mode -ne 'incomplete inventory') {
                    foreach ($purpose in 'plan','deploy') {
                        $entries += @{ id = "$sharedGroup/providers/Microsoft.ManagedIdentity/userAssignedIdentities/id-denz-$purpose-dev-swc"
                            type = 'Microsoft.ManagedIdentity/userAssignedIdentities' }
                    }
                }
                $body = @{ value = $entries }
            }
            elseif ($Url -match '/diagnosticSettings\?') { $body = @{ value = @() } }
            else { throw 'Unexpected inventory operation.' }
            @{ Status = 200; Body = (ConvertTo-Json $body -Depth 10 -Compress); Locations = @() }
        }
        function Send-OwnerRequest {
            param($Transport,$Url,$Method,[switch]$Anonymous,$Headers)
            if ($Transport.Owner -ne $owner) { throw 'Wrong fixture identity.' }
            if ($Url.StartsWith($stateOrigin)) {
                if ($Anonymous -and !$Method -and ($Headers.Range -ceq 'bytes=0-0' -or $Url.EndsWith('?restype=container&comp=list&maxresults=1'))) {
                    $anonymousChecks.Add($Url)
                    if ($mode -eq 'anonymous unrelated') { return @{ Status = 403; 'x-ms-error-code' = 'AuthorizationFailure' } }
                    if ($Url.EndsWith('maxresults=1') -and $mode -eq 'anonymous list readable') { return @{ Status = 200; Body = 'fixture-private' } }
                    if ($Url.EndsWith('maxresults=1') -and $mode -eq 'anonymous list content') {
                        return @{ Status = 401; 'x-ms-error-code' = 'NoAuthenticationInformation'; Body = '<EnumerationResults>fixture-private</EnumerationResults>' }
                    }
                    return @{ Status = 401; 'x-ms-error-code' = 'NoAuthenticationInformation'; Body = '<Error><Code>NoAuthenticationInformation</Code><Message>denied</Message></Error>' }
                }
                if (!$Anonymous -and !$Method) { return @{ Status = 200; Body = $stateJson; 'x-ms-version-id' = 'historical' } }
                throw 'Unexpected state request.'
            }
            $id = ([uri]$Url).AbsolutePath
            $retention = @{ enabled = $true; days = 30 }
            $properties = @{ isVersioningEnabled = $true; deleteRetentionPolicy = $retention; containerDeleteRetentionPolicy = $retention; publicAccess = 'None' }
            @{ Status = 200; Body = (ConvertTo-Json @{ id = $id; properties = $properties } -Depth 10) }
        }
        function Assert-TransportPosture {
            param($Url,[switch]$Storage)
            if (!$Storage -or $Url -cnotmatch '^https://stdenzsharedswc\.blob\.core\.windows\.net/tfstate-(bootstrap|dev)\?restype=container$') { throw 'Wrong transport target.' }
            $checks.Add($Url)
            if ($mode -eq 'http serves') { throw 'HTTP refusal unverified.' }
            if ($mode -eq 'legacy local error') { throw 'Legacy TLS client capability unverified.' }
        }
        Assert-StateStorage $transport
        if ($checks.Count -ne 2 -or @($anonymousChecks -like '*comp=list*').Count -ne 2 -or
            @($anonymousChecks -like '*.tfstate').Count -ne 2) { throw 'Both state containers must be probed independently.' }
    } $(switch ($mode) {
        'complete' { '' }
        { $_ -like 'shared key*' } { 'Storage policy not verified.' }
        { $_ -in 'anonymous unrelated','anonymous list readable' } { 'Specific anonymous denial not verified.' }
        'anonymous list content' { 'Response is not a storage error.' }
        'http serves' { 'HTTP refusal unverified.' }
        'legacy local error' { 'Legacy TLS client capability unverified.' }
        'incomplete inventory' { 'Missing resources in inventory.' }
    })
}

foreach ($mode in 'exact','legacy subject','wrong context','extra credential','backend credential') {
    Test-Case "federation $mode" {
        function Send-OwnerRequest {
            param($Transport,$Url)
            if ($Transport.Owner -ne $owner) { throw 'Wrong fixture identity.' }
            $path = ([uri]$Url).AbsolutePath
            $credentials = @()
            if ($path -match '/id-denz-(plan|deploy)-dev-swc/') {
                $purpose = $Matches[1]
                $context = if ($purpose -eq 'plan') { 'pull_request' } else { 'environment:dev' }
                if ($mode -eq 'wrong context' -and $purpose -eq 'deploy') { $context = 'pull_request' }
                $subject = "repo:aronrohden@16116105/Denz@1496371755:$context"
                if ($mode -eq 'legacy subject') { $subject = "repo:aronrohden/Denz:$context" }
                $credentials = @(@{ id = "$path/github-$purpose"; properties = @{ subject = $subject
                    audiences = @('api://AzureADTokenExchange'); issuer = 'https://token.actions.githubusercontent.com' } })
                if ($mode -eq 'extra credential') { $credentials += @{ id = "$path/extra" } }
            }
            elseif ($mode -eq 'backend credential') { $credentials = @(@{ id = "$path/extra" }) }
            @{ Status = 200; Body = (ConvertTo-Json @{ value = $credentials } -Depth 10) }
        }
        Assert-DenzFederation $transport
    } $(switch ($mode) { 'exact' { '' } 'backend credential' { 'Unexpected backend federation.' } default { 'Federated identity mismatch.' } })
}
