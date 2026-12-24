#Requires -Version 7.4
. "$PSScriptRoot/bootstrap-check.ps1"

# Fixture clones come from a directory next to them. The real check is kept for its own cases.
$realOriginCheck = ${function:Test-DenzOrigin}
function Test-DenzOrigin {
    param([string]$Url)
    $directory = Split-Path $ownerToolingRoot -Parent
    return [IO.Path]::GetFullPath($Url) -iin (Join-Path $directory 'origin'),(Join-Path $directory 'absent')
}

function Get-FixtureSnapshotExport {
    param([string]$Mode)
    $plan = Read-OwnerJson (Get-FixtureBootstrapExport 'first local')
    $changed = $Mode -cin 'drift','drift policy denial','retained drift','changes with zero exit','post drift version','post drift ETag'
    $plan.applyable = ($changed -and $Mode -cne 'retained drift') -or
        $Mode -cin 'exit two without changes','output drift','malformed output action','applied resource missing','unrecorded apply','applied tenant missing'
    $plan.complete = $Mode -cne 'incomplete plan'
    $plan.resource_changes = @(foreach ($address in (Get-BootstrapResourceTarget).Keys | Sort-Object) {
        # The recorded revision of a merged but unapplied resource does not define it.
        if ($address -clike 'data.*' -or ($Mode -ceq 'merged resource awaiting apply' -and $address -ceq 'azapi_resource.health') -or
            ($Mode -ceq 'tenant awaiting first apply' -and $address -ceq 'azapi_resource.external_tenant')) { continue }
        $type = ($address -split '\.')[0]
        $values = @{}
        $environment = if ($address -cin 'azurerm_resource_group.shared','azapi_resource.state') { 'shared' } else { 'dev' }
        switch -Wildcard ($address) {
            'azurerm_resource_group.*' { $values.name = "rg-denz-$environment-swc" }
            'azurerm_user_assigned_identity.*' {
                $purpose = if ($address -match '"(plan|deploy)"') { "$($Matches[1])-" }
                $values.name = "id-denz-${purpose}dev-swc"
            }
            { $_ -cin 'azapi_resource.state','azapi_resource.backend' } {
                $values.name = "stdenz${environment}swc"
                $values.type = 'Microsoft.Storage/storageAccounts@2025-06-01'
                $values.body = @{ properties = @{ allowSharedKeyAccess = $false; allowBlobPublicAccess = $false
                    defaultToOAuthAuthentication = $true; supportsHttpsTrafficOnly = $true; minimumTlsVersion = 'TLS1_2' } }
            }
            'azapi_update_resource.blobs*' { $values.type = 'Microsoft.Storage/storageAccounts/blobServices@2025-06-01' }
            'azapi_resource.*' { $values.type = 'Microsoft.Storage/storageAccounts/blobServices/containers@2025-06-01' }
            { $_ -cin 'azapi_resource.health','azapi_resource.userdata' } {
                $values.type = 'Microsoft.Storage/storageAccounts/tableServices/tables@2025-06-01'
            }
        }
        if ($values.name) { $values.location = 'swedencentral'; $values.tags = @{ project = 'denz'; env = $environment; 'managed-by' = 'terraform' } }
        if ($address -ceq 'azapi_resource.external_tenant') {
            $values = @{ name = 'ciamdenzdeveu'; type = 'Microsoft.AzureActiveDirectory/ciamDirectories@2023-05-17-preview'; location = 'Europe'
                tags = @{ project = 'denz'; env = 'dev'; 'managed-by' = 'terraform' } }
        }
        if ($address -ceq 'azurerm_resource_group.shared' -and $Mode -cin 'no-op policy denial','drift policy denial') {
            $values.tags.env = 'fixture-private'
        }
        $action = 'no-op'
        $before = $values
        if ($address -ceq 'azurerm_resource_group.shared' -and $changed) {
            if ($Mode -cne 'retained drift') {
                $action = 'update'
                $before = $values.Clone()
                $before.location = 'fixture-private'
            }
            $plan.resource_drift = @(@{ address = $address; mode = 'managed'; type = $type; change = @{ actions = @('update') } })
        }
        if ($address -ceq 'azurerm_resource_group.shared' -and $Mode -like 'empty list*') {
            $stored = @{ tags = $null; permissions = @(@{ actions = @('a'); not_actions = $null }) }
            $live = @{ tags = @(); permissions = @(@{ actions = @('a'); not_actions = @() }) }
            $kind = 'update'
            switch ($Mode) {
                'empty list with changed value' { $live.permissions[0].actions = @('b') }
                'empty list with added entry' { $live.permissions[0].not_actions = @('b') }
                'empty list with missing field' { $live.Remove('tags') }
                'empty list with deletion' { $kind = 'delete' }
            }
            $plan.resource_drift = @(@{ address = $address; mode = 'managed'; type = $type
                change = @{ actions = @($kind); before = $stored; after = $live } })
        }
        $after = $values
        if ($address -ceq 'azapi_resource.health') {
            if ($Mode -ceq 'applied resource missing') { $action = 'create'; $before = $null }
            if ($Mode -ceq 'unrecorded apply') { $action = 'delete'; $after = $null }
        }
        if ($address -ceq 'azapi_resource.external_tenant' -and $Mode -ceq 'applied tenant missing') { $action = 'create'; $before = $null }
        @{ address = $address; mode = 'managed'; type = $type; change = @{ actions = @($action); before = $before; after = $after; after_unknown = @{} } }
    })
    $plan.planned_values.root_module.resources = @($plan.resource_changes | Where-Object { $_.change.after } | ForEach-Object {
        @{ address = $_.address; type = $_.type; mode = $_.mode; values = $_.change.after }
    })
    $plan.prior_state.values.root_module.resources += @($plan.resource_changes | Where-Object { $_.change.before } | ForEach-Object {
        @{ address = $_.address; type = $_.type; mode = $_.mode; values = $_.change.before }
    })
    if ($Mode -ceq 'applied resource missing') {
        $plan.output_changes = @{ plan_client_id = @{ actions = @('create'); before = $null; after = 'new' } }
    }
    if ($Mode -ceq 'credential export') { $plan.planned_values.root_module.resources[0].values.sas_token = 'fixture-private' }
    if ($Mode -cin 'output drift','malformed output action','contradictory output') {
        $action = switch ($Mode) { 'output drift' { 'update' } 'contradictory output' { 'no-op' } default { 'unknown-action' } }
        $plan.output_changes = @{ reviewed = @{ actions = @($action); before = 'old'; after = 'new' } }
    }
    return ConvertTo-Json $plan -Depth 25 -Compress
}

function Invoke-FixtureGit {
    param([string]$Repository)
    $result = & git -C $Repository -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false -c core.autocrlf=false @args 2>$null
    if ($LASTEXITCODE) { throw "Synthetic git command failed: $args" }
    return $result
}

function Save-FixtureAppliedRecord {
    param([string]$Origin, [string]$Body)
    [IO.File]::WriteAllText((Join-Path $Origin 'infra/owner/bootstrap-applied.json'),$Body)
    $null = Invoke-FixtureGit $Origin add --all
    $null = Invoke-FixtureGit $Origin commit --quiet -m 'Synthetic applied record'
}

# A published repository with the tooling and applied sources, and a clone of it. No private operation files exist.
function New-FixtureCheckClone {
    param([string]$Directory, [string]$Mode, [hashtable]$SourceFiles)
    $origin = Join-Path $Directory 'origin'
    foreach ($relative in $ownerToolingFiles + 'infra/owner/bootstrap-check.ps1') {
        $target = Join-Path $origin $relative
        $null = [IO.Directory]::CreateDirectory((Split-Path $target -Parent))
        [IO.File]::Copy((Join-Path $ownerToolingRoot $relative),$target)
    }
    # Scripts run in their own process accept this local origin instead of GitHub.
    if ($Mode -cne 'foreign origin') {
        [IO.File]::AppendAllText((Join-Path $origin 'infra/owner/bootstrap-check.ps1'),"`nfunction Test-DenzOrigin { `$true }`n")
    }
    [IO.File]::WriteAllText((Join-Path $origin '.gitignore'),".terraform/`n*.tfstate*`n*.tfplan`n")
    $null = & git init --quiet -b main $origin 2>$null
    $null = Invoke-FixtureGit $origin add --all
    $null = Invoke-FixtureGit $origin commit --quiet -m 'Synthetic tooling'
    $withoutSources = Invoke-FixtureGit $origin rev-parse HEAD
    if (!$SourceFiles) {
        $SourceFiles = @{ 'backend.tf' = "terraform {`n  backend `"azurerm`" {}`n}`n"; '.terraform.lock.hcl' = "# synthetic`n" }
    }
    switch ($Mode) {
        'JSON sources' { $SourceFiles['extra.tf.json'] = '{}' }
        'automatic variables' { $SourceFiles['extra.auto.tfvars'] = "location = `"fixture-private`"`n" }
    }
    $root = Join-Path $origin 'infra/bootstrap'
    $null = [IO.Directory]::CreateDirectory($root)
    foreach ($name in $SourceFiles.Keys) { [IO.File]::WriteAllText((Join-Path $root $name),$SourceFiles[$name]) }
    $null = Invoke-FixtureGit $origin add --all
    $null = Invoke-FixtureGit $origin commit --quiet -m 'Synthetic applied sources'
    $revision = Invoke-FixtureGit $origin rev-parse HEAD
    $record = [ordered]@{ revision = $revision; lineage = $owner; minimumSerial = 1 }
    switch ($Mode) {
        'newer serial' { $record.minimumSerial = 0 }
        'newer serial drift' { $record.minimumSerial = 0 }
        'low serial' { $record.minimumSerial = 2 }
        'wrong lineage' { $record.lineage = $reviewer }
        'record absent revision' { $record.revision = 'a' * 40 }
        'record short revision' { $record.revision = $revision.Substring(0,12) }
        'record uppercase lineage' { $record.lineage = 'AAAAAAAA-1111-4111-8111-111111111111' }
        'record string serial' { $record.minimumSerial = '1' }
        'record negative serial' { $record.minimumSerial = -1 }
        'record extra field' { $record.approvedBy = 'fixture-private' }
        'record missing field' { $record.Remove('minimumSerial') }
        'revision without sources' { $record.revision = $withoutSources }
        'record unmerged revision' {
            $null = Invoke-FixtureGit $origin checkout --quiet -b side
            $null = Invoke-FixtureGit $origin commit --quiet --allow-empty -m 'Unmerged'
            $record.revision = Invoke-FixtureGit $origin rev-parse HEAD
            $null = Invoke-FixtureGit $origin checkout --quiet main
        }
    }
    $body = ConvertTo-Json $record
    if ($Mode -ceq 'record malformed') { $body = '{fixture-private' }
    if ($Mode -cnotin 'record missing','record uncommitted') { Save-FixtureAppliedRecord $origin $body }
    $clone = Join-Path $Directory 'clone'
    $null = & git clone --quiet -c core.autocrlf=false -- $origin $clone 2>$null
    if ($LASTEXITCODE) { throw 'Synthetic clone failed.' }
    if ($Mode -ceq 'record uncommitted') { [IO.File]::WriteAllText((Join-Path $clone 'infra/owner/bootstrap-applied.json'),$body) }
    return @{ Origin = $origin; Clone = $clone; Revision = $revision; Record = $record }
}

$checkStages = @{
    'checkout' = 'modified file','untracked file','hidden edit','record locally modified','record uncommitted','unmerged checkout','removed from main',
        'fetch failure','shell override','foreign origin'
    'applied record' = 'record missing','record malformed','record extra field','record missing field','record string serial','record negative serial',
        'record short revision','record uppercase lineage','record absent revision','record unmerged revision'
    'sign-in' = 'signed out','wrong tenant','wrong subscription','service principal','sign-in exception'
    'state capture' = 'missing','zero bytes','invalid UTF-8','malformed','string state version','malformed outputs','oversized','inaccessible',
        'leased on capture','credential capture','malformed history','no current version','history denied','incomplete history'
    'state identity' = 'wrong inventory','wrong grant','wrong output','wrong lineage','low serial','another user',
        'unknown resource','missing owner context','missing identity','empty state','tainted tenant'
    'source export' = 'revision without sources','JSON sources','automatic variables'
    'temporary files' = @('public temporary directory')
    'initialization' = 'wrong terraform version','initialization failure','initialization exception','non-local backend','other workspace'
    'freshness' = 'pre version','pre ETag','pre unverified','pre lost lease','post version','post ETag','post unverified','post lost lease',
        'post drift version','post drift ETag','post version historical readable','post failed plan','final version','final ETag','final unverified',
        'final lost lease','fresh retry after stale'
    'planning' = 'refresh failure','planning exception','changed snapshot','post-plan snapshot digest','changed isolated metadata','changed isolated source'
    'policy' = 'export failure','incomplete plan','no-op policy denial','drift policy denial','exit two without changes','changes with zero exit',
        'malformed output action','contradictory output','credential export'
}
$checkDrift = 'drift','retained drift','output drift','newer serial drift','empty list with changed value',
    'empty list with added entry','empty list with missing field','empty list with deletion','applied resource missing','unrecorded apply',
    'applied tenant missing'
$checkClean = 'clean','paginated history','newer serial','unresolved guarded apply','empty list refresh','merged resource awaiting apply',
    'tenant awaiting first apply'
$checkModes = $checkClean + $checkDrift + @($checkStages.Values | ForEach-Object { $_ }) +
    'removal failure after clean','removal failure after drift','removal failure after planning'

foreach ($mode in $checkModes) {
    Test-Case "bootstrap drift check $mode" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-drift-check-')
        $temporary = $env:TMP
        $trace = $env:TF_LOG
        $held = @{}
        try {
            $fixture = New-FixtureCheckClone $dir.FullName $mode
            $clone = $fixture.Clone
            switch ($mode) {
                'modified file' { [IO.File]::AppendAllText((Join-Path $clone 'infra/owner/requests.ps1'),"`n# local edit`n") }
                'untracked file' { [IO.File]::WriteAllText((Join-Path $clone 'infra/owner/local.ps1'),'fixture-private') }
                'record locally modified' { [IO.File]::AppendAllText((Join-Path $clone 'infra/owner/bootstrap-applied.json'),' ') }
                'hidden edit' {
                    $null = Invoke-FixtureGit $clone update-index --skip-worktree infra/owner/bootstrap-applied.json
                    [IO.File]::AppendAllText((Join-Path $clone 'infra/owner/bootstrap-applied.json'),' ')
                }
                'unmerged checkout' { $null = Invoke-FixtureGit $clone commit --quiet --allow-empty -m 'Local commit' }
                # The clone still has the old origin/main until the check fetches.
                'removed from main' { $null = Invoke-FixtureGit $fixture.Origin reset --quiet --hard HEAD~1 }
                'fetch failure' { $null = Invoke-FixtureGit $clone remote set-url origin (Join-Path $dir.FullName 'absent') }
                'shell override' { $env:TF_LOG = 'TRACE' }
                # A fetchable copy of the same commits, at another address.
                'foreign origin' {
                    $other = Join-Path $dir.FullName 'other'
                    $null = & git clone --quiet --bare -- $fixture.Origin $other 2>$null
                    if ($LASTEXITCODE) { throw 'Synthetic clone failed.' }
                    $null = Invoke-FixtureGit $clone remote set-url origin $other
                }
            }
            $private = (New-Item -ItemType Directory (Join-Path $dir.FullName 'temporary')).FullName
            $env:TMP = $private
            if ($mode -ceq 'public temporary directory') {
                $acl = Get-Acl -LiteralPath $private
                $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new(
                    [Security.Principal.SecurityIdentifier]::new('S-1-5-32-545'),'Read','ContainerInherit,ObjectInherit','None','Allow'))
                Set-Acl -LiteralPath $private -AclObject $acl
            }
            $ownerToolingRoot = $clone
            $journalPath = Join-Path $dir.FullName 'bootstrap-attempts'
            function Get-BootstrapApplyJournalPath { throw 'fixture-private journal read' }
            if ($mode -ceq 'unresolved guarded apply') {
                [IO.File]::WriteAllText($journalPath,"denz-bootstrap-attempts-v1`nclaim $('A' * 64) $reviewer $([DateTimeOffset]::UtcNow.Ticks) remote:$('B' * 64)`n")
                function Get-BootstrapApplyJournalPath { $journalPath }
                $journalBefore = [IO.File]::ReadAllText($journalPath)
            }

            $state = Get-BootstrapFixtureState
            switch ($mode) {
                { $_ -cin 'applied resource missing','merged resource awaiting apply' } {
                    Remove-FixtureStateAddress $state 'azapi_resource.health'
                    $state.outputs.Remove('plan_client_id')
                }
                'unknown resource' {
                    $state.resources += @{ mode = 'managed'; type = 'terraform_data'; name = 'unknown'; instances = @(@{ attributes = @{ id = '/synthetic/unknown' } }) }
                }
                { $_ -cin 'tenant awaiting first apply','applied tenant missing' } {
                    Remove-FixtureStateAddress $state 'azapi_resource.external_tenant'
                }
                'tainted tenant' { ($state.resources | Where-Object name -CEQ 'external_tenant').instances[0].status = 'tainted' }
                'missing owner context' { Remove-FixtureStateAddress $state 'data.azurerm_client_config.owner' }
                'missing identity' { Remove-FixtureStateAddress $state 'azurerm_user_assigned_identity.backend' }
                'empty state' { $state = Read-OwnerJson $stateJson }
            }
            $body = (ConvertTo-Json $state -Depth 30 -Compress) + " `r`n"
            $bytes = [Text.Encoding]::UTF8.GetBytes($body)
            switch ($mode) {
                'zero bytes' { $bytes = [byte[]]::new(0) }
                'oversized' { $bytes = [byte[]]::new(16MB + 1) }
                'invalid UTF-8' { $bytes = [byte[]]@(255,255) }
                'malformed' { $bytes = [Text.Encoding]::UTF8.GetBytes('{fixture-private') }
                'string state version' { $bytes = [Text.Encoding]::UTF8.GetBytes($body.Replace('"version":4','"version":"4"')) }
                'malformed outputs' {
                    $malformed = Read-OwnerJson $body
                    $malformed.outputs = @($malformed.outputs)
                    $bytes = [Text.Encoding]::UTF8.GetBytes((ConvertTo-Json $malformed -Depth 30 -Compress))
                }
                'wrong inventory' { $bytes = [Text.Encoding]::UTF8.GetBytes($body.Replace('/tables/health','/tables/unrelated')) }
                'wrong grant' { $bytes = [Text.Encoding]::UTF8.GetBytes($body.Replace('ba92f5b4-2d11-453d-a403-e96b0029c9fe',$reviewer)) }
                'wrong output' { $bytes = [Text.Encoding]::UTF8.GetBytes($body.Replace('plan_client_id','other_client_id')) }
                'credential capture' { $bytes = [Text.Encoding]::UTF8.GetBytes($body.Insert(1,'"client_secret":"fixture-private",')) }
            }
            $stateDigest = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes))
            $stateTarget = "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate"
            $listUrl = "$stateOrigin/tfstate-bootstrap`?restype=container&comp=list&prefix=bootstrap.tfstate&include=versions,deleted"
            $stateVersion = '2026-12-21T12:00:00.0000000Z'
            $newVersion = '2026-12-21T12:00:01.0000000Z'
            $calls = [Collections.Generic.List[string]]::new()
            $watch = @{ Heads = 0; SignIns = 0; BadRequest = 0; Transport = $null; Roots = [Collections.Generic.List[string]]::new()
                PlanExit = $null; PlanAtPostCheck = $false; StagedState = $null; DigestChecks = 0 }
            $testMode = $mode

            if ($mode -cin 'signed out','wrong tenant','wrong subscription','service principal') {
                function az {
                    $watch.SignIns++
                    $global:LASTEXITCODE = [int]($testMode -ceq 'signed out')
                    $account = @{ id = $subscription; tenantId = $tenant; state = 'Enabled'; environmentName = 'AzureCloud'; user = @{ type = 'user' } }
                    switch ($testMode) {
                        'wrong tenant' { $account.tenantId = $reviewer }
                        'wrong subscription' { $account.id = $reviewer }
                        'service principal' { $account.user.type = 'servicePrincipal' }
                        'signed out' { return }
                    }
                    ConvertTo-Json $account -Compress
                }
            }
            else {
                function Connect-Owner {
                    $watch.SignIns++
                    if ($testMode -ceq 'sign-in exception') { throw 'fixture-private sign-in' }
                    $transport = Get-FixtureOwnerTransport $(if ($testMode -ceq 'another user') { $reviewer } else { $owner })
                    $transport['https://storage.azure.com'] = 'fixture-token'
                    return $transport
                }
            }
            function Send-OwnerRequest {
                param($Transport,$Url,$Method = 'GET',[switch]$Anonymous,[switch]$StateBytes,$Headers,$Body)
                $watch.Transport = $Transport
                if (!$Transport.ReadOnly -or $Transport.InspectionKey -cne 'bootstrap' -or $Anonymous -or $Body -or $Headers -or $Method -cnotin 'GET','HEAD') {
                    $watch.BadRequest++
                    throw 'Unexpected transport action.'
                }
                if ($Url -ceq $listUrl -or $Url -ceq "$listUrl&marker=next") {
                    $calls.Add('list')
                    if ($testMode -ceq 'history denied') { return @{ Status = 403; Body = 'fixture-private' } }
                    $entry = "<Blob><Name>bootstrap.tfstate</Name><VersionId>$stateVersion</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob>"
                    if ($testMode -ceq 'malformed history') { $entry = '<Blob><Name>bootstrap.tfstate</Name></Blob>' }
                    if ($testMode -ceq 'no current version') { $entry = $entry.Replace('true','false') }
                    $marker = ''
                    if ($testMode -cin 'paginated history','incomplete history' -and $Url -ceq $listUrl) {
                        $entry = '<Blob><Name>bootstrap.tfstate</Name><VersionId>2026-12-21T11:00:00.0000000Z</VersionId><Deleted>true</Deleted></Blob>'
                        $marker = 'next'
                    }
                    if ($testMode -ceq 'incomplete history' -and $Url -cne $listUrl) { return @{ Status = 500; Body = 'fixture-private' } }
                    return @{ Status = 200; Body = "<EnumerationResults><Blobs>$entry</Blobs><NextMarker>$marker</NextMarker></EnumerationResults>" }
                }
                $reply = @{ Status = 200; Length = [long]$bytes.Length; ETag = '"stable"'; 'x-ms-version-id' = $stateVersion
                    'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available' }
                if ($Url -cne $stateTarget -or $StateBytes -ne ($Method -ceq 'GET')) {
                    $watch.BadRequest++
                    throw 'Unexpected state target.'
                }
                if ($Method -ceq 'GET') {
                    $calls.Add('get')
                    $reply.Bytes = $bytes
                    if ($testMode -ceq 'missing') { return @{ Status = 404; 'x-ms-error-code' = 'BlobNotFound' } }
                    if ($testMode -ceq 'inaccessible') { return @{ Status = 403; Body = 'fixture-private' } }
                    if ($testMode -ceq 'leased on capture') { $reply.'x-ms-lease-status' = 'locked'; $reply.'x-ms-lease-state' = 'leased' }
                    return $reply
                }
                $calls.Add('head')
                $watch.Heads++
                $boundary = switch ($watch.Heads) { 1 { 'pre' } 2 { 'post' } default { 'final' } }
                if ($boundary -ceq 'post') {
                    $plan = Join-Path $watch.Roots[-1] 'inspection.tfplan'
                    $watch.PlanAtPostCheck = (Test-Path -LiteralPath $plan) -and (Get-Item -LiteralPath $plan).Length -gt 0
                }
                switch ($testMode) {
                    "$boundary version" { $reply.'x-ms-version-id' = $newVersion }
                    "$boundary ETag" { $reply.ETag = '"other"' }
                    "$boundary unverified" { $reply.Status = 403 }
                    "$boundary lost lease" { $reply.'x-ms-lease-status' = 'locked'; $reply.'x-ms-lease-state' = 'leased' }
                    { $boundary -ceq 'post' -and $_ -cin 'post drift version','post version historical readable','post failed plan','fresh retry after stale' } {
                        $reply.'x-ms-version-id' = $newVersion
                    }
                    { $boundary -ceq 'post' -and $_ -ceq 'post drift ETag' } { $reply.ETag = '"other"' }
                }
                return $reply
            }
            $realDigest = ${function:Get-SnapshotFileDigest}
            function Get-SnapshotFileDigest {
                param([string]$Path, [int]$Limit = 16MB)
                if ($testMode -ceq 'post-plan snapshot digest' -and $null -ne $watch.PlanExit -and $Path -ceq $watch.StagedState) {
                    $watch.DigestChecks++
                    return ('F' * 64)
                }
                return & $realDigest $Path $Limit
            }
            $realPolicy = ${function:Invoke-OwnerPlanPolicy}
            function Invoke-OwnerPlanPolicy {
                param([string]$Path,[string]$Environment,[switch]$Export,[string]$Content)
                $calls.Add('policy')
                & $realPolicy $Path $Environment -Export:$Export -Content $Content
            }
            function Invoke-SnapshotTerraform {
                param($Root,[string[]]$Arguments,[switch]$CaptureOutput)
                $command = $Arguments[0]
                $calls.Add($command)
                if ($watch.Roots -cnotcontains $Root) { $watch.Roots.Add($Root) }
                $watch.StagedState = Join-Path $Root 'terraform.tfstate'
                if (!$Root.StartsWith("$private\denz-bootstrap-check-",[StringComparison]::Ordinal) -or
                    [IO.File]::ReadAllText((Join-Path $Root 'backend.tf')) -cne $bootstrapLocalOverride -or
                    [IO.File]::ReadAllText((Join-Path $Root '.terraform.lock.hcl')) -cne "# synthetic`n" -or
                    (& $realDigest $watch.StagedState) -cne $stateDigest -or
                    @(Get-ChildItem -LiteralPath $Root -Filter '*.tfstate.backup' -Force).Count) { throw 'Terraform was not given the exact isolated inputs.' }
                $backend = @{ type = 'local'; config = @{ path = $null; workspace_dir = $null } }
                $localMetadata = Join-Path $Root '.terraform/terraform.tfstate'
                $path = Join-Path $Root 'inspection.tfplan'
                $hold = {
                    $null = [IO.Directory]::CreateDirectory((Join-Path $Root '.terraform'))
                    $held.Stream = [IO.File]::Open((Join-Path $Root '.terraform/held'),[IO.FileMode]::Create,[IO.FileAccess]::Write,[IO.FileShare]::None)
                }
                switch ($command) {
                    'version' {
                        $number = if ($testMode -ceq 'wrong terraform version') { '1.14.8' } else { '1.14.9' }
                        return @{ ExitCode = 0; Output = "{`"terraform_version`":`"$number`"}" }
                    }
                    'init' {
                        if (($Arguments -join ' ') -cne 'init -input=false -lockfile=readonly' -or [IO.File]::Exists($localMetadata)) {
                            throw 'Unexpected init or inherited metadata.'
                        }
                        if ($testMode -ceq 'initialization exception') { throw 'fixture-private init' }
                        if ($testMode -ceq 'initialization failure') { return @{ ExitCode = 1 } }
                        if ($testMode -ceq 'non-local backend') { $backend.type = 'azurerm' }
                        $null = [IO.Directory]::CreateDirectory((Split-Path $localMetadata -Parent))
                        [IO.File]::WriteAllText($localMetadata,(ConvertTo-Json @{ backend = $backend; version = 3; terraform_version = '1.14.9' } -Depth 6))
                    }
                    'workspace' { return @{ ExitCode = 0; Output = $(if ($testMode -ceq 'other workspace') { 'other' } else { 'default' }) } }
                    'plan' {
                        if (($Arguments -join '|') -cne "plan|-input=false|-lock=false|-refresh=true|-detailed-exitcode|-out=$path" -or
                            $calls[$calls.Count - 2] -cne 'head') { throw 'Unexpected isolated planning arguments or sequencing.' }
                        if ($testMode -cin 'planning exception','removal failure after planning') {
                            if ($testMode -clike 'removal *') { & $hold }
                            throw 'fixture-private timeout'
                        }
                        if ($testMode -cin 'refresh failure','post failed plan') { return @{ ExitCode = 1 } }
                        if ($testMode -ceq 'changed snapshot') {
                            try { [IO.File]::AppendAllText($watch.StagedState,' ') }
                            catch { throw 'fixture-private local state write blocked' }
                            $watch.BadRequest++
                        }
                        if ($testMode -ceq 'changed isolated metadata') { [IO.File]::AppendAllText($localMetadata,' ') }
                        if ($testMode -ceq 'changed isolated source') { [IO.File]::AppendAllText((Join-Path $Root 'backend.tf'),' ') }
                        [IO.File]::Delete($path)
                        Write-FixtureSavedPlan @{ Root = $Root; PlanPath = $path } $backend default $body `
                            ([DateTimeOffset]::UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'",[Globalization.CultureInfo]::InvariantCulture)) -Isolated
                        $watch.PlanExit = if ($testMode -cin 'drift','newer serial drift','drift policy denial','exit two without changes','post drift version',
                            'post drift ETag','output drift','malformed output action','removal failure after drift','applied resource missing',
                            'unrecorded apply','applied tenant missing') { 2 } else { 0 }
                        return @{ ExitCode = $watch.PlanExit }
                    }
                    'show' {
                        if (($Arguments -join '|') -cne "show|-json|$path") { throw 'Unexpected plan export.' }
                        if ($testMode -ceq 'export failure') { return @{ ExitCode = 1; Output = 'fixture-private' } }
                        if ($testMode -clike 'removal *') { & $hold }
                        $variant = switch ($testMode) { 'newer serial drift' { 'drift' } 'removal failure after drift' { 'drift' } default { $testMode } }
                        return @{ ExitCode = 0; Output = Get-FixtureSnapshotExport $variant }
                    }
                    default { throw 'Unexpected Terraform command.' }
                }
                return @{ ExitCode = 0 }
            }

            $code = -1
            $output = @(Invoke-OwnerCheck Bootstrap @{} ([ref]$code) *>&1)

            $stage = @($checkStages.Keys | Where-Object { $mode -cin $checkStages[$_] })
            $drift = 'Bootstrap drift check: drift. Block ordinary approval; separate correction authority is required.'
            $note = 'Note: the state serial is above the recorded minimum; the applied record may be out of date.'
            $expectedCode = if ($mode -cin $checkDrift) { 2 } elseif ($mode -cin $checkClean) { 0 } else { 1 }
            $expected = switch ($mode) {
                'clean' { 'Bootstrap drift check: clean.' }
                'paginated history' { 'Bootstrap drift check: clean.' }
                'unresolved guarded apply' { 'Bootstrap drift check: clean.' }
                'empty list refresh' { 'Bootstrap drift check: clean.' }
                'merged resource awaiting apply' { 'Bootstrap drift check: clean.' }
                'tenant awaiting first apply' { 'Bootstrap drift check: clean.' }
                'applied tenant missing' { $drift; '- azapi_resource.external_tenant' }
                'applied resource missing' { $drift; '- azapi_resource.health'; '- outputs' }
                'unrecorded apply' { $drift; '- azapi_resource.health' }
                { $_ -clike 'empty list with *' } { $drift; '- azurerm_resource_group.shared' }
                'newer serial' { 'Bootstrap drift check: clean.'; $note }
                'drift' { $drift; '- azurerm_resource_group.shared' }
                'retained drift' { $drift; '- azurerm_resource_group.shared' }
                'output drift' { $drift; '- outputs' }
                'newer serial drift' { $drift; '- azurerm_resource_group.shared'; $note }
                { $_ -clike 'removal *' } { "Bootstrap drift check: incomplete (temporary files). Remove this directory: $($watch.Roots[0])" }
                { $_ -clike 'credential *' } { "Bootstrap drift check: incomplete ($stage). Unexpected credential evidence; notify the owner privately." }
                default { "Bootstrap drift check: incomplete ($stage). No sign-off." }
            }
            $captured = 'get,list'
            $planned = "$captured,version,init,workspace,head,plan,head"
            $verified = "$planned,show,policy,head"
            $expectedCalls = switch ($mode) {
                { $stage -cin 'checkout','applied record','sign-in' } { ''; break }
                { $_ -cin 'missing','zero bytes','invalid UTF-8','malformed','string state version','malformed outputs','oversized','inaccessible',
                    'leased on capture','credential capture' } { 'get'; break }
                'incomplete history' { 'get,list,list'; break }
                { $stage -cin 'state capture','state identity','source export','temporary files' } { $captured; break }
                'wrong terraform version' { "$captured,version"; break }
                { $_ -cin 'initialization failure','initialization exception','non-local backend' } { "$captured,version,init"; break }
                'other workspace' { "$captured,version,init,workspace"; break }
                { $_ -clike 'pre *' } { "$captured,version,init,workspace,head"; break }
                { $stage -cin 'planning' -or $_ -clike 'post *' -or $_ -cin 'fresh retry after stale','removal failure after planning' } { $planned; break }
                'export failure' { "$planned,show"; break }
                { $_ -cin 'changes with zero exit','contradictory output','credential export' } { "$planned,show"; break }
                { $_ -cin 'incomplete plan','no-op policy denial','drift policy denial','exit two without changes','malformed output action' } {
                    "$planned,show,policy"; break
                }
                'paginated history' { "get,list,list,version,init,workspace,head,plan,head,show,policy,head"; break }
                default { $verified }
            }
            if ($code -ne $expectedCode -or ($output -join "`n") -cne (@($expected) -join "`n") -or ($calls -join ',') -cne $expectedCalls -or
                $watch.BadRequest -or "$output" -match 'fixture-private') {
                throw "Wrong verdict or sequencing: $code; $($calls -join ','); $($output -join ' | ')"
            }
            if ($stage -cin 'checkout','applied record' -and $watch.SignIns) { throw 'Refusal came after sign-in.' }
            if ($mode -cin 'post drift version','post drift ETag' -and ($watch.PlanExit -ne 2 -or !$watch.PlanAtPostCheck)) {
                throw 'The discarded result was not a drift plan.'
            }
            if ($mode -ceq 'post-plan snapshot digest' -and ($watch.PlanExit -ne 0 -or $watch.DigestChecks -ne 1)) {
                throw 'Post-plan verification did not reject the changed digest.'
            }
            if ($mode -clike 'removal *') {
                if (!(Test-Path -LiteralPath $watch.Roots[0])) { throw 'The reported directory does not exist.' }
                $held.Stream.Dispose()
                Remove-Item -LiteralPath $watch.Roots[0] -Recurse -Force
            }
            if (@(Get-ChildItem -LiteralPath $private -Force).Count) { throw 'Temporary files remain.' }
            if ($mode -ceq 'unresolved guarded apply') {
                $journal = [IO.File]::Open($journalPath,[IO.FileMode]::Open,[IO.FileAccess]::Read)
                try { $last = Read-BootstrapApplyJournal $journal }
                finally { $journal.Dispose() }
                if ($last.Status -cne 'uncertain' -or [IO.File]::ReadAllText($journalPath) -cne $journalBefore) { throw 'The verdict resolved the attempt.' }
                $approval = (Initialize-FixtureApplyCheckout (Join-Path $dir.FullName 'apply') local).Approval
                $approval.Digest = 'F' * 64
                $calls.Clear()
                $signIns = $watch.SignIns
                $refused = @(Invoke-BootstrapSavedPlan $approval $approval.Conversation (Get-FixtureApplyClearance) (Get-FixtureApplyExclusivity $approval) *>&1)
                if ($refused.Count -ne 1 -or $refused[0] -cne 'Bootstrap saved-plan apply stopped: private attempt record.' -or $calls.Count -or
                    $watch.SignIns -ne $signIns -or [IO.File]::ReadAllText($journalPath) -cne $journalBefore) {
                    throw 'A clean verdict unblocked the guarded apply.'
                }
            }
            if ($mode -ceq 'fresh retry after stale') {
                $stale = $watch.Roots[0]
                $testMode = 'no-op'
                $watch.Heads = 0
                $watch.Roots.Clear()
                $calls.Clear()
                $fresh = @(Invoke-OwnerCheck Bootstrap @{} ([ref]$code) *>&1)
                if ($code -ne 0 -or ($fresh -join "`n") -cne 'Bootstrap drift check: clean.' -or $watch.Roots[0] -ceq $stale -or
                    ($calls -join ',') -cne $verified) { throw 'Fresh retry relied on the discarded result.' }
            }
            if ($mode -ceq 'clean') {
                $transport = $watch.Transport
                $container = "$stateOrigin/tfstate-bootstrap"
                $attempts = @(
                    @{ Url = $stateTarget; Method = 'PUT' }, @{ Url = $stateTarget; Method = 'DELETE' }, @{ Url = $stateTarget; Method = 'POST' },
                    @{ Url = $stateTarget; Method = 'PUT'; Body = 'fixture-private' }, @{ Url = $stateTarget; Headers = @{ 'x-ms-lease-action' = 'acquire' } },
                    @{ Url = "$stateTarget`?versionid=$stateVersion" }, @{ Url = $stateTarget; Anonymous = $true },
                    @{ Url = "$container/other.tfstate" }, @{ Url = "$stateOrigin/tfstate-dev/dev.tfstate" },
                    @{ Url = "$stateOrigin/tfstate-dev`?restype=container&comp=list&prefix=dev.tfstate&" }, @{ Url = "$arm$stateId" })
                foreach ($attempt in $attempts) {
                    $refusal = ''
                    try { & $ownerRequestUnderTest $transport @attempt }
                    catch { $refusal = $_.Exception.Message }
                    if ($refusal -cne 'Unverified state inspection request.') { throw "Read-only limits accepted: $($attempt.Method) $($attempt.Url)" }
                }
                # A second clone needs nothing from the first run.
                $second = Join-Path $dir.FullName 'second'
                $null = & git clone --quiet -c core.autocrlf=false -- $fixture.Origin $second 2>$null
                if ($LASTEXITCODE) { throw 'Second clone failed.' }
                $ownerToolingRoot = $second
                foreach ($run in 1,2) {
                    $watch.Heads = 0
                    $calls.Clear()
                    $again = @(Invoke-OwnerCheck Bootstrap @{} ([ref]$code) *>&1)
                    if ($code -ne 0 -or ($again -join "`n") -cne 'Bootstrap drift check: clean.' -or ($calls -join ',') -cne $verified -or
                        @(Get-ChildItem -LiteralPath $private -Force).Count) { throw 'The check was not repeatable.' }
                }
            }
        }
        finally {
            if ($held.Stream) { $held.Stream.Dispose() }
            $env:TMP = $temporary
            $env:TF_LOG = $trace
            Remove-Item -LiteralPath $dir.FullName -Recurse -Force
        }
    }
}

Test-Case 'bootstrap drift check accepts a lowered minimum after a restore' {
    $dir = [IO.Directory]::CreateTempSubdirectory('denz-drift-restore-')
    try {
        $fixture = New-FixtureCheckClone $dir.FullName 'low serial'
        $ownerToolingRoot = $fixture.Clone
        $bytes = [Text.Encoding]::UTF8.GetBytes((ConvertTo-Json (Get-BootstrapFixtureState) -Depth 30 -Compress))
        function Connect-Owner {
            $transport = Get-FixtureOwnerTransport $owner
            $transport['https://storage.azure.com'] = 'fixture-token'
            return $transport
        }
        function Send-OwnerRequest {
            param($Transport,$Url)
            if ($Url -like '*comp=list*') {
                return @{ Status = 200; Body = '<EnumerationResults><Blobs><Blob><Name>bootstrap.tfstate</Name><VersionId>2026-12-21T12:00:00.0000000Z</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob></Blobs><NextMarker /></EnumerationResults>' }
            }
            @{ Status = 200; Bytes = $bytes; Length = [long]$bytes.Length; ETag = '"restored"'; 'x-ms-version-id' = '2026-12-21T12:00:00.0000000Z'
                'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available' }
        }
        # Stops after state identity, which is all this case is about.
        function Initialize-CheckRoot { param($Revision,$Snapshot,$Root,[ref]$Stage) $Stage.Value = 'source export'; throw 'Stop.' }
        $code = -1
        $before = Invoke-OwnerCheck Bootstrap @{} ([ref]$code)
        if ($before -cne 'Bootstrap drift check: incomplete (state identity). No sign-off.') { throw "Low serial accepted: $before" }
        $fixture.Record.minimumSerial = 1
        Save-FixtureAppliedRecord $fixture.Origin (ConvertTo-Json $fixture.Record)
        $null = Invoke-FixtureGit $fixture.Clone pull --quiet
        $after = Invoke-OwnerCheck Bootstrap @{} ([ref]$code)
        if ($after -cne 'Bootstrap drift check: incomplete (source export). No sign-off.') { throw "Lowered minimum rejected: $after" }
    }
    finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
}

Test-Case 'bootstrap drift check accepts only the Denz repository as origin' {
    foreach ($url in 'https://github.com/aronrohden/Denz','https://github.com/aronrohden/Denz.git','git@github.com:aronrohden/Denz.git',
        'git@github.com:aronrohden/Denz','ssh://git@github.com/aronrohden/Denz.git') {
        if (!(& $realOriginCheck $url)) { throw "Refused: $url" }
    }
    foreach ($url in '','http://github.com/aronrohden/Denz','https://github.com.example.invalid/aronrohden/Denz',
        'https://example.invalid/github.com/aronrohden/Denz','https://user@github.com/aronrohden/Denz','https://github.com/other/Denz',
        'https://github.com/aronrohden/Denz-fork','https://github.com/aronrohden/Denz/extra','git@example.invalid:aronrohden/Denz.git',
        'file:///C:/aronrohden/Denz','C:\aronrohden\Denz') {
        if (& $realOriginCheck $url) { throw "Accepted: $url" }
    }
}

# The real script in its own process, with only the Azure CLI replaced.
foreach ($mode in 'signed out','unclean clone','missing tooling','foreign origin') {
    Test-Case "bootstrap drift check script $mode" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-drift-script-')
        $path = $env:PATH
        try {
            $fixture = New-FixtureCheckClone $dir.FullName $mode
            $bin = (New-Item -ItemType Directory (Join-Path $dir.FullName 'bin')).FullName
            [IO.File]::WriteAllText((Join-Path $bin 'az.cmd'),"@echo fixture-private 1>&2`r`n@exit /b 1`r`n")
            $env:PATH = "$bin;$path"
            if ($mode -ceq 'unclean clone') { [IO.File]::WriteAllText((Join-Path $fixture.Clone 'fixture-private.txt'),'private') }
            if ($mode -ceq 'missing tooling') { [IO.File]::Delete((Join-Path $fixture.Clone 'infra/policy/plan-check.ps1')) }
            $output = @(pwsh -NoProfile -NonInteractive -File (Join-Path $fixture.Clone 'infra/owner/verify.ps1') Bootstrap *>&1)
            $stage = if ($mode -ceq 'signed out') { 'sign-in' } else { 'checkout' }
            if ($LASTEXITCODE -ne 1 -or ($output -join "`n") -cne "Bootstrap drift check: incomplete ($stage). No sign-off.") {
                throw "Unexpected script result: $LASTEXITCODE $($output -join ' | ')"
            }
        }
        finally {
            $env:PATH = $path
            Remove-Item -LiteralPath $dir.FullName -Recurse -Force
        }
    }
}

Test-Case 'bootstrap drift check committed applied record has the required shape' {
    $path = Join-Path $PSScriptRoot 'bootstrap-applied.json'
    function git {
        $global:LASTEXITCODE = 0
        [IO.File]::ReadAllText($path)
    }
    $null = Read-BootstrapAppliedRecord 'HEAD'
}

# Real pinned Terraform with built-in resources, in place of the Azure inventory and provider identity.
foreach ($mode in 'no-op','drift','incomplete export','applied resource missing','merged resource awaiting apply','unrecorded apply') {
    Test-Case "bootstrap drift check pinned Terraform $mode" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-drift-pinned-')
        $temporary = $env:TMP
        try {
            $upstream = Join-Path $dir.FullName 'synthetic-live.tfstate'
            $main = @'
variable "location" {
  type    = string
  default = "swedencentral"
}
data "terraform_remote_state" "synthetic_live" {
  backend = "local"
  config = { path = "UPSTREAM" }
}
resource "terraform_data" "foundation" {
  input = data.terraform_remote_state.synthetic_live.outputs.observed
}
'@.Replace('UPSTREAM',$upstream.Replace('\','/'))
            $withAdded = $main + "`nresource `"terraform_data`" `"added`" {`n  input = `"added`"`n}`n"
            $fixture = New-FixtureCheckClone $dir.FullName $mode @{ 'backend.tf' = "terraform {`n  backend `"azurerm`" {}`n}`n"
                'main.tf' = $(if ($mode -ceq 'applied resource missing') { $withAdded } else { $main })
                '.terraform.lock.hcl' = "# This file is maintained automatically by `"terraform init`".`n# Manual edits may be lost in future updates.`n" }
            $ownerToolingRoot = $fixture.Clone
            # The resource is merged after the recorded revision.
            if ($mode -cin 'merged resource awaiting apply','unrecorded apply') {
                [IO.File]::WriteAllText((Join-Path $fixture.Origin 'infra/bootstrap/main.tf'),$withAdded)
                $null = Invoke-FixtureGit $fixture.Origin add --all
                $null = Invoke-FixtureGit $fixture.Origin commit --quiet -m 'Synthetic merged resource'
                $merged = Invoke-FixtureGit $fixture.Origin rev-parse HEAD
                $null = Invoke-FixtureGit $fixture.Clone pull --quiet
            }
            $observation = if ($mode -ceq 'drift') { 'fixture-private drift' } else { 'reviewed' }
            $upstreamState = Read-OwnerJson $stateJson
            $upstreamState.outputs.observed = @{ type = 'string'; value = $observation }
            [IO.File]::WriteAllText($upstream,(ConvertTo-Json $upstreamState -Depth 15 -Compress))
            $upstreamDigest = Get-SnapshotFileDigest $upstream
            $state = Read-OwnerJson $stateJson
            $state.terraform_version = '1.14.9'
            $state.resources = @(@{ mode = 'managed'; type = 'terraform_data'; name = 'foundation'; provider = 'provider["terraform.io/builtin/terraform"]'
                instances = @(@{ schema_version = 0; sensitive_attributes = @(); identity_schema_version = 0; attributes = @{ id = $owner
                    input = @{ type = 'string'; value = 'reviewed' }; output = @{ type = 'string'; value = 'reviewed' }; triggers_replace = $null } }) })
            if ($mode -ceq 'unrecorded apply') {
                # Terraform writes state sorted by address, and the check compares in that order.
                $state.resources = @(@{ mode = 'managed'; type = 'terraform_data'; name = 'added'; provider = 'provider["terraform.io/builtin/terraform"]'
                    instances = @(@{ schema_version = 0; sensitive_attributes = @(); identity_schema_version = 0; attributes = @{ id = $reviewer
                        input = @{ type = 'string'; value = 'added' }; output = @{ type = 'string'; value = 'added' }; triggers_replace = $null } }) }) + $state.resources
            }
            $bytes = [Text.Encoding]::UTF8.GetBytes((ConvertTo-Json $state -Depth 15 -Compress))
            $digest = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes))
            $fixtureOwner = $owner
            $commands = [Collections.Generic.List[string]]::new()
            $observed = @{}
            function Connect-Owner {
                $transport = Get-FixtureOwnerTransport $owner
                $transport['https://storage.azure.com'] = 'fixture-token'
                return $transport
            }
            function Assert-BootstrapStateInventory {
                param($State, [string]$Owner, [switch]$AllowMissing)
                if (!$AllowMissing -or $Owner -cne $fixtureOwner -or $State.resources.Count -ne $(if ($mode -ceq 'unrecorded apply') { 2 } else { 1 }) -or
                    $State.resources[-1].instances[0].attributes.id -cne $fixtureOwner) { throw 'Wrong native fixture state.' }
            }
            function Assert-BootstrapPlanScope {
                param($Plan, [string]$Owner)
                $managed = @($Plan.planned_values.root_module.resources | Where-Object mode -CEQ 'managed' | ForEach-Object address | Sort-Object)
                $defined = if ($mode -ceq 'applied resource missing' -or $observed.Recorded) { 'terraform_data.added,terraform_data.foundation' }
                else { 'terraform_data.foundation' }
                if ($Owner -cne $fixtureOwner -or ($managed -join ',') -cne $defined) { throw 'Wrong native fixture plan scope.' }
            }
            function Send-OwnerRequest {
                param($Transport,$Url,$Method = 'GET',[switch]$Anonymous,[switch]$StateBytes)
                if ($Url -like '*comp=list*') {
                    return @{ Status = 200; Body = '<EnumerationResults><Blobs><Blob><Name>bootstrap.tfstate</Name><VersionId>2026-12-21T12:00:00.0000000Z</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob></Blobs><NextMarker /></EnumerationResults>' }
                }
                return @{ Status = 200; Length = [long]$bytes.Length; 'x-ms-version-id' = '2026-12-21T12:00:00.0000000Z'; ETag = '"stable"'
                    'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available'; Bytes = $bytes }
            }
            $realTerraform = ${function:Invoke-SnapshotTerraform}
            function Invoke-SnapshotTerraform {
                param([string]$Root,[string[]]$Arguments,[switch]$CaptureOutput)
                $commands.Add($Arguments[0])
                $result = & $realTerraform $Root $Arguments -CaptureOutput:$CaptureOutput
                if ($Arguments[0] -ceq 'show' -and $result.ExitCode -eq 0) {
                    $observed.Plan = Read-OwnerJson $result.Output
                    $observed.StateDigest = Get-SnapshotFileDigest (Join-Path $Root 'terraform.tfstate')
                    if ($mode -ceq 'incomplete export') {
                        $observed.Plan.complete = $false
                        $result.Output = ConvertTo-Json $observed.Plan -Depth 30 -Compress
                    }
                }
                return $result
            }
            $env:TMP = (New-Item -ItemType Directory (Join-Path $dir.FullName 'temporary')).FullName
            $code = -1
            $output = @(Invoke-OwnerCheck Bootstrap @{} ([ref]$code) *>&1)
            $expectedCode = switch ($mode) { 'incomplete export' { 1 } { $_ -cin 'no-op','merged resource awaiting apply' } { 0 } default { 2 } }
            $drifted = 'Bootstrap drift check: drift. Block ordinary approval; separate correction authority is required.'
            $expected = switch ($mode) {
                { $_ -cin 'no-op','merged resource awaiting apply' } { 'Bootstrap drift check: clean.' }
                'drift' { $drifted; '- terraform_data.foundation' }
                { $_ -cin 'applied resource missing','unrecorded apply' } { $drifted; '- terraform_data.added' }
                default { 'Bootstrap drift check: incomplete (policy). No sign-off.' }
            }
            if ($code -ne $expectedCode -or ($output -join "`n") -cne (@($expected) -join "`n") -or
                ($commands -join ',') -cne 'version,init,workspace,plan,show' -or @(Get-ChildItem -LiteralPath $env:TMP -Force).Count) {
                throw "Pinned Terraform did not use the check's isolated plan and policy: $code; $($commands -join ','); $($output -join ' | ')"
            }
            $change = $observed.Plan.resource_changes | Where-Object address -CEQ 'terraform_data.foundation'
            $refreshed = $observed.Plan.prior_state.values.root_module.resources | Where-Object address -CEQ 'data.terraform_remote_state.synthetic_live'
            $action = if ($mode -ceq 'drift') { 'update' } else { 'no-op' }
            if (($change.change.actions -join ',') -cne $action -or $refreshed.values.outputs.observed -cne $observation -or
                $observed.StateDigest -cne $digest -or (Get-SnapshotFileDigest $upstream) -cne $upstreamDigest) {
                throw 'Pinned Terraform did not prove isolated refresh and byte preservation.'
            }
            $added = $observed.Plan.resource_changes | Where-Object address -CEQ 'terraform_data.added'
            $addedAction = switch ($mode) { 'applied resource missing' { 'create' } 'unrecorded apply' { 'delete' } default { '' } }
            if (($added.change.actions -join ',') -cne $addedAction) { throw 'Unexpected plan for the added resource.' }
            if ($mode -ceq 'unrecorded apply') {
                $fixture.Record.revision = $merged
                Save-FixtureAppliedRecord $fixture.Origin (ConvertTo-Json $fixture.Record)
                $null = Invoke-FixtureGit $fixture.Clone pull --quiet
                $observed.Recorded = $true
                $recorded = @(Invoke-OwnerCheck Bootstrap @{} ([ref]$code) *>&1)
                if ($code -ne 0 -or ($recorded -join "`n") -cne 'Bootstrap drift check: clean.') {
                    throw "The updated applied record did not clear the drift: $($recorded -join ' | ')"
                }
            }
        }
        finally {
            $env:TMP = $temporary
            Remove-Item -LiteralPath $dir.FullName -Recurse -Force
        }
    }
}
