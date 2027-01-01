#Requires -Version 7.4
param([string]$CaseFilter = '*')

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/verify.ps1" StateStorage

$ownerRequestUnderTest = ${function:Send-OwnerRequest}
function Send-OwnerRequest { throw 'External request in fixture.' }
function Send-PublishRequest { throw 'External publishing request in fixture.' }
function Read-GitHubEvidence { throw 'GitHub invoked without a fixture.' }
function Assert-TransportPosture { throw 'Transport invoked without a fixture.' }
function terraform { throw 'Unexpected process invocation in fixture.' }

function Get-FixtureStandInPath {
    param([string]$Directory, [string]$Name)
    Join-Path $Directory $(if ($IsWindows) { "$Name.cmd" } else { $Name })
}

function Assert-FixtureStandIn {
    param([string]$Directory, [string]$Name)
    $file = Get-FixtureStandInPath $Directory $Name
    $resolved = pwsh -NoProfile -NonInteractive -Command "(Get-Command -Name $Name -ErrorAction Ignore | Select-Object -First 1).Source"
    $found = if ($IsWindows) { $resolved -ieq $file } else { $resolved -ceq $file }
    if (!$found -or (!$IsWindows -and !([IO.File]::GetUnixFileMode($file) -band [IO.UnixFileMode]::UserExecute))) {
        throw "Stand-in not in use: $Name."
    }
}

function Set-FixtureStandIn {
    param([string]$Directory, [string]$Name, [string]$Record, [string]$Diagnostic, [string]$Output, [int]$ExitCode)
    $lines = if ($IsWindows) {
        '@echo off'
        if ($Record) { "echo $Name>>`"$Record`"" }
        if ($Diagnostic) { "echo $Diagnostic 1>&2" }
        if ($Output) { "echo $Output" }
        "exit /b $ExitCode"
    }
    else {
        '#!/bin/sh'
        if ($Record) { "echo $Name >> '$Record'" }
        if ($Diagnostic) { "echo '$Diagnostic' >&2" }
        if ($Output) { "echo '$Output'" }
        "exit $ExitCode"
    }
    $file = Get-FixtureStandInPath $Directory $Name
    $newline = if ($IsWindows) { "`r`n" } else { "`n" }
    [IO.File]::WriteAllText($file, ($lines -join $newline) + $newline)
    if (!$IsWindows) { [IO.File]::SetUnixFileMode($file, 'UserRead, UserWrite, UserExecute') }
    $env:PATH = $Directory + [IO.Path]::PathSeparator + $env:PATH
    Assert-FixtureStandIn $Directory $Name
}

# A case without its own stand-in must never reach the real az or gh and the owner's sign-in.
$refusalFolder = [IO.Directory]::CreateTempSubdirectory('denz-refusal-')
$refusedCallLog = Join-Path $refusalFolder.FullName 'called'
$suitePath = $env:PATH
# A Git credential helper can call gh by its full path, so Git may only reach local repositories.
$suiteProtocol = $env:GIT_ALLOW_PROTOCOL
$env:GIT_ALLOW_PROTOCOL = 'file'
function Remove-SuiteRefusal {
    $env:PATH = $suitePath
    [Environment]::SetEnvironmentVariable('GIT_ALLOW_PROTOCOL',($suiteProtocol ?? [NullString]::Value))
    Remove-Item -LiteralPath $refusalFolder.FullName -Recurse -Force
}
trap { Remove-SuiteRefusal; break }
function az { Add-Content -LiteralPath $refusedCallLog 'az'; throw 'Refused: az has no stand-in.' }
function gh { Add-Content -LiteralPath $refusedCallLog 'gh'; throw 'Refused: gh has no stand-in.' }
foreach ($name in 'az','gh') {
    Set-FixtureStandIn $refusalFolder.FullName $name -Record $refusedCallLog -Diagnostic "Refused: $name has no stand-in." -ExitCode 1
}

$temporaryVariable = if ($IsWindows) { 'TMP' } else { 'TMPDIR' }
# Proves that new temporary folders land there, so a check cannot leave files where the case does not look.
function Set-FixtureTemporaryFolder {
    param([string]$Path)
    [Environment]::SetEnvironmentVariable($temporaryVariable,$Path)
    $probe = [IO.Directory]::CreateTempSubdirectory('denz-probe-')
    $probe.Delete()
    if ($probe.Parent.FullName -cne $Path) { throw 'Temporary folders do not land in the case folder.' }
}

function New-FixtureLink {
    param([string]$Path, [string]$Target)
    $null = New-Item -ItemType $(if ($IsWindows) { 'Junction' } else { 'SymbolicLink' }) -Path $Path -Target $Target
}

# The system variables are read-only and shared by every scope, so the replaced values are put back.
function Invoke-OnUnsupportedSystem {
    param([scriptblock]$Action)
    $systems = $IsWindows,$IsLinux
    try {
        Set-Variable IsWindows $false -Force
        Set-Variable IsLinux $false -Force
        & $Action
    }
    finally {
        Set-Variable IsWindows $systems[0] -Force
        Set-Variable IsLinux $systems[1] -Force
    }
}

function Open-FixtureAccess {
    param([string]$Path)
    if ($IsWindows) {
        $acl = Get-Acl -LiteralPath $Path
        $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new(
            [Security.Principal.SecurityIdentifier]::new('S-1-1-0'),'Read','Allow'))
        Set-Acl -LiteralPath $Path -AclObject $acl
        return
    }
    $mode = [IO.UnixFileMode]'UserRead, UserWrite, GroupRead, OtherRead'
    if (Test-Path -LiteralPath $Path -PathType Container) { $mode = $mode -bor [IO.UnixFileMode]'UserExecute, GroupExecute, OtherExecute' }
    [IO.File]::SetUnixFileMode($Path,$mode)
}

# Makes the removal of the folder above $Path fail until the returned script block runs.
function Stop-FixtureRemoval {
    param([string]$Path)
    if ($IsWindows) {
        $stream = [IO.File]::Open($Path,[IO.FileMode]::Create,[IO.FileAccess]::Write,[IO.FileShare]::None)
        return { $stream.Dispose() }.GetNewClosure()
    }
    $folder = [IO.Directory]::CreateDirectory($Path).FullName
    [IO.File]::WriteAllText((Join-Path $folder 'file'),'')
    [IO.File]::SetUnixFileMode($folder,'UserRead, UserExecute')
    return { [IO.File]::SetUnixFileMode($folder,'UserRead, UserWrite, UserExecute') }.GetNewClosure()
}

function Test-Case {
    param([string]$Case, [scriptblock]$Check, [string]$Failure, [switch]$AllowSkip)
    if ($Case -notlike $CaseFilter) { return }
    $message = ''
    $result = @()
    try { $result = @(& $Check) }
    catch { $message = $_.Exception.Message }
    if (Test-Path -LiteralPath $refusedCallLog) {
        throw "Refused command called ($Case): $(@(Get-Content -LiteralPath $refusedCallLog) -join ',')"
    }
    if ("$message $result" -match 'fixture-private') { throw "Unredacted diagnostics ($Case)." }
    if ($AllowSkip -and !$message -and $result.Count -eq 1 -and $result[0] -is [hashtable] -and $result[0].SkipReason) {
        return "Skipped: $Case ($($result[0].SkipReason))"
    }
    if ($message -cne $Failure) {
        throw "Unexpected verdict ($Case): $message"
    }
    "Passed: $Case"
}

foreach ($name in 'az','gh') {
    foreach ($process in 'suite','new') {
        Test-Case "stand-in refusal: $name called in the $process process fails the suite" {
            $suiteFailure = ''
            try {
                Test-Case $Case {
                    if ($process -ceq 'suite') {
                        try { & $name }
                        catch { if ($_.Exception.Message -cne "Refused: $name has no stand-in.") { throw } }
                    }
                    else {
                        $output = @(pwsh -NoProfile -NonInteractive -Command $name 2>&1) -join "`n"
                        if ($LASTEXITCODE -ne 1 -or $output -cnotlike "*Refused: $name has no stand-in.*") { throw 'Not refused.' }
                    }
                }
            }
            catch { $suiteFailure = $_.Exception.Message }
            finally { Remove-Item -LiteralPath $refusedCallLog -ErrorAction Ignore }
            if ($suiteFailure -cne "Refused command called ($Case): $name") { throw "The suite did not fail: $suiteFailure" }
        }
    }
}

foreach ($protocol in 'https','ssh') {
    Test-Case "stand-in refusal: Git refuses the $protocol protocol" {
        $output = @(git ls-remote "${protocol}://unreachable.invalid/repository.git" 2>&1) -join "`n"
        if ($LASTEXITCODE -ne 128 -or $output -cne "fatal: transport '$protocol' not allowed") { throw "Not refused: $output" }
    }
}

foreach ($mode in 'working','not executable','hidden') {
    Test-Case "stand-in that is $mode" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-stand-in-')
        $path = $env:PATH
        try {
            $bin = (New-Item -ItemType Directory (Join-Path $dir.FullName 'bin')).FullName
            Set-FixtureStandIn $bin az -Output 'stand-in ran'
            switch ($mode) {
                'not executable' {
                    $file = Get-FixtureStandInPath $bin az
                    if ($IsWindows) { [IO.File]::Move($file, [IO.Path]::ChangeExtension($file, $null)) }
                    else { [IO.File]::SetUnixFileMode($file, 'UserRead, UserWrite') }
                }
                'hidden' { Set-FixtureStandIn (New-Item -ItemType Directory (Join-Path $dir.FullName 'other')).FullName az }
            }
            Assert-FixtureStandIn $bin az
            $output = @(pwsh -NoProfile -NonInteractive -Command az) -join "`n"
            if ($LASTEXITCODE -or $output -cne 'stand-in ran') { throw "The stand-in did not run: $output" }
        }
        finally {
            $env:PATH = $path
            $dir.Delete($true)
        }
    } $(if ($mode -cne 'working') { 'Stand-in not in use: az.' })
}

Test-Case 'state inspection rejects a header named Count' {
    function Get-OwnerToken { throw 'Unexpected token request.' }
    $transport = @{ ReadOnly = $true; InspectionKey = 'dev'; 'https://storage.azure.com' = 'fixture-token' }
    & $ownerRequestUnderTest $transport "$stateOrigin/tfstate-dev/dev.tfstate" -Headers @{ Count = 0 }
} 'Unverified state inspection request.'

$leaseUrl = "$stateOrigin/tfstate-dev/owner-proof-11111111111141118111111111111111.tfstate?comp=lease"
foreach ($target in 'bootstrap','dev') {
    $stateUrl = "$stateOrigin/tfstate-$target/$target.tfstate"
    foreach ($write in 'conditional byte body','create byte body','text body','DELETE','POST','established lease','encoded name','explicit port','other host case') {
        Test-Case "state request refuses $write on $target state" {
            function Get-OwnerToken { throw 'Unexpected token request.' }
            $request = @{ Url = $stateUrl; Method = 'PUT'; Headers = @{ 'x-ms-blob-type' = 'BlockBlob'; 'If-Match' = '"expected"' }
                Body = [byte[]]@(1) }
            switch ($write) {
                'create byte body' { $request.Headers = @{ 'x-ms-blob-type' = 'BlockBlob'; 'If-None-Match' = '*' } }
                'text body' { $request.Body = 'fixture-private' }
                'DELETE' { $request = @{ Url = $stateUrl; Method = 'DELETE' } }
                'POST' { $request = @{ Url = $stateUrl; Method = 'POST'; Body = '' } }
                'established lease' { $request = @{ Url = "$stateUrl`?comp=lease"; Method = 'PUT'; Headers = @{ 'x-ms-lease-action' = 'acquire' }; Body = '' } }
                'encoded name' { $request.Url = $stateUrl.Replace('/tfstate-','/tfstate%2D') }
                'explicit port' { $request.Url = $stateUrl.Replace('.net/','.net:443/') }
                'other host case' { $request.Url = $stateUrl.Replace('stdenzsharedswc','STDENZSHAREDSWC') }
            }
            & $ownerRequestUnderTest @{} @request
        } 'State writes are refused.'
    }
}

foreach ($write in 'bootstrap container','other blob','no lease query','extra query','break','body','byte body','DELETE') {
    Test-Case "state request refuses a proof blob write: $write" {
        function Get-OwnerToken { throw 'Unexpected token request.' }
        $request = @{ Url = $leaseUrl; Method = 'PUT'; Headers = @{ 'x-ms-lease-action' = 'acquire' }; Body = '' }
        switch ($write) {
            'bootstrap container' { $request.Url = $leaseUrl.Replace('tfstate-dev','tfstate-bootstrap') }
            'other blob' { $request.Url = "$stateOrigin/tfstate-dev/dev.tfstate?comp=lease" }
            'no lease query' { $request.Url = $leaseUrl.Replace('?comp=lease','') }
            'extra query' { $request.Url = "$leaseUrl&fixture=1" }
            'break' { $request.Headers = @{ 'x-ms-lease-action' = 'break' } }
            'body' { $request.Body = 'fixture-private' }
            'byte body' { $request.Body = [byte[]]@(1) }
            'DELETE' { $request.Method = 'DELETE' }
        }
        & $ownerRequestUnderTest @{} @request
    } 'State writes are refused.'
}

foreach ($write in @{ Method = 'PUT'; Path = '' }, @{ Method = 'DELETE'; Path = '' }, @{ Method = 'PATCH'; Path = '/blobServices/default' },
    @{ Method = 'DELETE'; Path = '/blobServices/default/containers/tfstate-dev' }, @{ Method = 'POST'; Path = '/listKeys' }) {
    Test-Case "state request refuses management $($write.Method) on state account$($write.Path)" {
        function Get-OwnerToken { throw 'Unexpected token request.' }
        foreach ($url in "$arm$stateId$($write.Path)?api-version=2025-06-01","$arm$($stateId.ToUpperInvariant())$($write.Path)",
            "$arm/$stateId$($write.Path)") {
            $refusal = ''
            try { & $ownerRequestUnderTest @{} $url $write.Method }
            catch { $refusal = $_.Exception.Message }
            if ($refusal -cne 'State writes are refused.') { throw "Accepted: $url $refusal" }
        }
    }
}

Test-Case 'disposable lock passes the request limits' {
    $sent = [Collections.Generic.List[string]]::new()
    $client = [pscustomobject]@{}
    $client | Add-Member ScriptMethod SendAsync {
        param($request,$token)
        $action = if ($request.Headers.Contains('x-ms-lease-action')) { $request.Headers.GetValues('x-ms-lease-action') -join '' }
        $sent.Add("$($request.Method) $action")
        $reply = [Net.Http.HttpResponseMessage]::new(200)
        $reply.Content = [Net.Http.StringContent]::new('x')
        if ($request.Method.Method -ceq 'HEAD') {
            $null = $reply.Headers.TryAddWithoutValidation('ETag','"v1"')
            $reply.Content.Headers.LastModified = [DateTimeOffset]'2026-12-21T12:00:00Z'
        }
        elseif ($action -ceq 'acquire' -and @($sent | Where-Object { $_ -ceq 'PUT acquire' }).Count -eq 2) {
            $reply.StatusCode = 409
            $null = $reply.Headers.TryAddWithoutValidation('x-ms-error-code','LeaseAlreadyPresent')
        }
        else {
            if ($action -ceq 'acquire') { $reply.StatusCode = 201 }
            $null = $reply.Headers.TryAddWithoutValidation('x-ms-lease-id','11111111-1111-4111-8111-111111111111')
        }
        [Threading.Tasks.Task]::FromResult($reply)
    }
    ${function:Send-OwnerRequest} = $ownerRequestUnderTest
    Assert-StateLock @{ Client = $client; Deadline = [Threading.CancellationTokenSource]::new()
        'https://storage.azure.com' = 'fixture-token' } 'owner-proof-11111111111141118111111111111111.tfstate'
    if (($sent -join ',') -cne 'HEAD ,PUT acquire,PUT acquire,HEAD ,PUT release') { throw "Unexpected lock requests: $($sent -join ',')" }
}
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

function Get-BootstrapFixtureState {
    $inventory = @{
        'data.azurerm_client_config.owner' = @(); 'azurerm_resource_group.shared' = @(); 'azurerm_resource_group.dev' = @()
        'azapi_resource.state' = @(); 'azapi_resource.backend' = @(); 'azapi_update_resource.blobs' = @('state','backend')
        'azapi_resource.state_container' = @('tfstate-bootstrap','tfstate-dev'); 'azapi_resource.deployment' = @(); 'azapi_resource.health' = @(); 'azapi_resource.userdata' = @()
        'azapi_resource.accountdeletion' = @()
        'azapi_resource.external_tenant' = @()
        'azurerm_user_assigned_identity.backend' = @(); 'azurerm_user_assigned_identity.ci' = @('plan','deploy')
        'azurerm_federated_identity_credential.ci' = @('plan','deploy'); 'azurerm_role_definition.ci' = @('read','inventory','compute','attach','state')
        'azurerm_role_assignment.bootstrap' = @('owner_state','owner_package','owner_tables','plan_dev','plan_state','deploy_dev','deploy_inventory',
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
        owner_tables = @($storageId,$owner,'0a9a7e1f-b9d0-4cc4-a60d-0319b160aaa3')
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
        'azapi_resource.userdata' = "$storageId/tableServices/default/tables/userdata"
        'azapi_resource.accountdeletion' = "$storageId/tableServices/default/tables/accountdeletion"
        'azurerm_user_assigned_identity.backend' = $identityId
        'azapi_resource.external_tenant' = "$sharedGroup/providers/Microsoft.AzureActiveDirectory/ciamDirectories/ciamdenzdeveu"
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

function Remove-FixtureStateAddress {
    param($State, [string[]]$Address)
    $State.resources = @(foreach ($resource in $State.resources) {
        $base = "$($resource.type).$($resource.name)"
        if ($resource.mode -ceq 'data') { $base = "data.$base" }
        $resource.instances = @($resource.instances | Where-Object {
            $(if ($_.Contains('index_key')) { "$base[`"$($_.index_key)`"]" } else { $base }) -cnotin $Address
        })
        if ($resource.instances.Count) { $resource }
    })
}

foreach ($mode in 'verify','wrong target','missing output','wrong definition ARM ID','wrong definition scope',
    'broader role permissions','wrong assignment ARM ID','wrong assignment role','wrong assignment principal','wrong assignment scope',
    'verify Terraform and AzureRM state shape','null required data actions','empty required data actions','missing permission field',
    'null actions','malformed permission collection','malformed optional permission','malformed data action entry',
    'sensitive output','null sensitive flag','malformed sensitive flag','wrong output type','wrong output identity','malformed identity client ID',
    'missing resource','missing role','missing grant','only required','unknown address','unknown output','grant without its role',
    'missing owner context','missing plan identity','missing deploy identity','missing backend identity',
    'empty state','applied tenant','missing tenant','tainted tenant','other tenant','wrong deletion table target',
    'wrong owner table scope','wrong owner table principal','missing owner table grant') {
    Test-Case "bootstrap state inventory $mode" {
        $state = Get-BootstrapFixtureState
        $role = ($state.resources | Where-Object type -CEQ 'azurerm_role_definition').instances | Where-Object index_key -CEQ 'state'
        $assignment = ($state.resources | Where-Object type -CEQ 'azurerm_role_assignment').instances | Where-Object index_key -CEQ 'owner_package'
        $tableAssignment = ($state.resources | Where-Object type -CEQ 'azurerm_role_assignment').instances | Where-Object index_key -CEQ 'owner_tables'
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
            'wrong owner table scope' { $tableAssignment.attributes.scope = $devGroup }
            'wrong owner table principal' { $tableAssignment.attributes.principal_id = $reviewer }
            'missing owner table grant' { Remove-FixtureStateAddress $state 'azurerm_role_assignment.bootstrap["owner_tables"]' }
            'missing resource' { Remove-FixtureStateAddress $state 'azapi_resource.health' }
            'missing role' {
                Remove-FixtureStateAddress $state 'azurerm_role_definition.ci["attach"]','azurerm_role_assignment.bootstrap["deploy_attach"]'
            }
            'missing grant' { Remove-FixtureStateAddress $state 'azurerm_role_assignment.bootstrap["owner_package"]' }
            'missing output' { $state.outputs.Remove('plan_client_id') }
            'only required' {
                $kept = 'data.azurerm_client_config','azurerm_user_assigned_identity'
                $state.resources = @($state.resources | Where-Object { "$(if ($_.mode -ceq 'data') { 'data.' })$($_.type)" -cin $kept })
                $state.outputs = @{}
            }
            'unknown address' {
                $state.resources += @{ mode = 'managed'; type = 'terraform_data'; name = 'unknown'; instances = @(@{ attributes = @{ id = '/synthetic/unknown' } }) }
            }
            'unknown output' { $state.outputs.other_client_id = $state.outputs.plan_client_id }
            'grant without its role' { Remove-FixtureStateAddress $state 'azurerm_role_definition.ci["attach"]' }
            'missing owner context' { Remove-FixtureStateAddress $state 'data.azurerm_client_config.owner' }
            'missing plan identity' { Remove-FixtureStateAddress $state 'azurerm_user_assigned_identity.ci["plan"]' }
            'missing deploy identity' { Remove-FixtureStateAddress $state 'azurerm_user_assigned_identity.ci["deploy"]' }
            'missing backend identity' { Remove-FixtureStateAddress $state 'azurerm_user_assigned_identity.backend' }
            'empty state' { $state = Read-OwnerJson $stateJson }
            'missing tenant' { Remove-FixtureStateAddress $state 'azapi_resource.external_tenant' }
            'tainted tenant' { ($state.resources | Where-Object name -CEQ 'external_tenant').instances[0].status = 'tainted' }
        }
        $body = ConvertTo-Json $state -Depth 20 -Compress
        switch ($mode) {
            'wrong target' { $body = $body.Replace('/tables/health','/tables/other') }
            'wrong deletion table target' { $body = $body.Replace('/tables/accountdeletion','/tables/other') }
            'other tenant' { $body = $body.Replace('/ciamDirectories/ciamdenzdeveu','/ciamDirectories/ciamdenzprodeu') }
        }
        Assert-BootstrapStateInventory (Read-OwnerState $body) $owner
    } $(switch ($mode) {
        { $_ -in 'broader role permissions','empty required data actions','empty state' } { 'Inventory drift.' }
        { $_ -in 'missing owner context','missing plan identity','missing deploy identity','missing backend identity' } { 'Inventory drift.' }
        'grant without its role' { 'Bootstrap role assignment not verified.' }
        'other tenant' { 'Bootstrap resource target differs.' }
        'tainted tenant' { 'Unverified bootstrap resource instance.' }
        { $_ -in 'null required data actions','missing permission field','null actions','malformed optional permission','malformed data action entry' } { 'Incomplete role definition.' }
        'malformed permission collection' { 'Unverified role definition.' }
        { $_ -in 'sensitive output','null sensitive flag','malformed sensitive flag','wrong output type','wrong output identity' } { 'Unverified bootstrap output.' }
        'malformed identity client ID' { 'Invalid identifier.' }
        { $_ -like 'wrong definition*' } { 'Bootstrap role definition identity not verified.' }
        { $_ -like 'wrong assignment*' -or $_ -in 'wrong owner table scope','wrong owner table principal' } { 'Bootstrap role assignment not verified.' }
        { $_ -in 'wrong target','wrong deletion table target' } { 'Bootstrap resource target differs.' }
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
. "$PSScriptRoot/fixtures-bootstrap-check.ps1"
. "$PSScriptRoot/fixtures-protected-check.ps1"
. "$PSScriptRoot/fixtures-grant-check.ps1"

Test-Case 'guarded shell refuses an unsupported system' {
    Invoke-OnUnsupportedSystem { Assert-OwnerShell }
} 'Unsupported operating system.'

foreach ($ownerCheck in 'Bootstrap','Preflight','StateStorage','Recovery','NoStateRole','Grants','GitHub','Protected','Package') {
    Test-Case "guarded shell refuses an unsupported system before sign-in: $ownerCheck" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-system-')
        try {
            $clone = New-FixtureGrantClone $dir.FullName 'valid'
            $ownerToolingRoot = $clone.Clone
            $calls = [Collections.Generic.List[string]]::new()
            function Connect-Owner { $calls.Add('sign-in'); throw 'Synthetic sign-in stop.' }
            function Assert-DeploymentRevision { @{} }
            $options = @{ Revision = Invoke-FixtureGit $clone.Clone rev-parse HEAD; RunId = '1'; RolelessConfig = $dir.FullName }
            $code = -1
            $null = Invoke-OwnerCheck $ownerCheck $options ([ref]$code) *>&1
            if (($calls -join ',') -cne 'sign-in') { throw 'A supported system did not reach sign-in.' }
            $calls.Clear()

            $output = @(Invoke-OnUnsupportedSystem { Invoke-OwnerCheck $ownerCheck $options ([ref]$code) *>&1 })

            $expected = switch ($ownerCheck) {
                'Bootstrap' { 'Bootstrap drift check: incomplete (checkout). No sign-off.' }
                'Protected' { 'Protected verification: incomplete (checkout). No sign-off.' }
                { $_ -cin 'Grants','Package' } { "Incomplete verification: $ownerCheck. No approval or sign-off."; $grantLimitation }
                default { "Incomplete verification: $ownerCheck. No approval or sign-off." }
            }
            if ($code -ne 1 -or ($output -join "`n") -cne (@($expected) -join "`n") -or $calls.Count) {
                throw "Not refused before sign-in: $code; $($output -join ' | ')"
            }
        }
        finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
    }
}

$realConnectOwner = ${function:Connect-Owner}
. "$PSScriptRoot/fixtures-apply-dev.ps1"
Remove-SuiteRefusal
