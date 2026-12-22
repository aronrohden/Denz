#Requires -Version 7.4

function Get-FixtureSnapshotExport {
    param([string]$Mode)
    $plan = Read-OwnerJson (Get-FixtureBootstrapExport 'first local')
    $changed = $Mode -cin 'drift','drift policy denial','retained drift','changes with zero exit','post drift version','post drift ETag'
    $plan.applyable = ($changed -and $Mode -cne 'retained drift') -or $Mode -cin 'exit two without changes','output drift','malformed output action'
    $plan.complete = $Mode -cne 'incomplete plan'
    $plan.resource_changes = @(foreach ($address in (Get-BootstrapResourceTarget).Keys | Sort-Object) {
        if ($address -clike 'data.*') { continue }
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
            'azapi_resource.health' { $values.type = 'Microsoft.Storage/storageAccounts/tableServices/tables@2025-06-01' }
            'azapi_resource.*' { $values.type = 'Microsoft.Storage/storageAccounts/blobServices/containers@2025-06-01' }
        }
        if ($values.name) { $values.location = 'swedencentral'; $values.tags = @{ project = 'denz'; env = $environment; 'managed-by' = 'terraform' } }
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
        @{ address = $address; mode = 'managed'; type = $type; change = @{ actions = @($action); before = $before; after = $values; after_unknown = @{} } }
    })
    $plan.planned_values.root_module.resources = @($plan.resource_changes | ForEach-Object {
        @{ address = $_.address; type = $_.type; mode = $_.mode; values = $_.change.after }
    })
    $plan.prior_state.values.root_module.resources += @($plan.resource_changes | ForEach-Object {
        @{ address = $_.address; type = $_.type; mode = $_.mode; values = $_.change.before }
    })
    if ($Mode -ceq 'credential export') { $plan.planned_values.root_module.resources[0].values.sas_token = 'fixture-private' }
    if ($Mode -cin 'output drift','malformed output action','contradictory output') {
        $action = switch ($Mode) { 'output drift' { 'update' } 'contradictory output' { 'no-op' } default { 'unknown-action' } }
        $plan.output_changes = @{ reviewed = @{ actions = @($action); before = 'old'; after = 'new' } }
    }
    return ConvertTo-Json $plan -Depth 25 -Compress
}

function Get-FixtureSnapshotInspection {
    param($Approval, [byte[]]$Bytes, $Copies = @{})
    $context = Get-FixtureOperationContext $Approval
    $context.SourceEvidence = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($Bytes))
    $records = @(foreach ($path in $Copies.Keys | Sort-Object -CaseSensitive) { "$path`n$($Copies[$path])" })
    $context.FileInventoryDigest = Get-OwnerOperationFingerprint (ConvertTo-Json -InputObject $records -Compress)
    $procedure = 'bootstrap snapshot check'
    return @{ Context = $context; Clearance = @{ Status = 'independently cleared'; Procedure = $procedure; ToolingRevision = Get-OwnerToolingRevision }
        Exclusivity = @{ Status = 'verified exclusive'; Procedure = $procedure; Conversation = $Approval.Conversation; Context = $context.Clone() }
        CurrentConversation = $Approval.Conversation; ExpectedState = @{ Lineage = $owner; Serial = 1L }; RecoveryCopies = $Copies }
}

function Write-FixtureBootstrapSourceProof {
    param($Approval, [string]$Mode, [string]$Lineage = $owner, [long]$Serial = 1, [string]$MigratedDigest)
    if ($Mode -ceq 'missing source proof') { return }
    $journal = Open-OwnerOperationJournal $Approval.Root
    try {
        $id = [guid]::NewGuid().ToString()
        $remoteScope = Get-OwnerOperationFingerprint $Approval.StateTarget.ToUpperInvariant()
        $migrated = $Mode -cin 'after resolved migration','later remote apply','old local serial with receipt' -or $Mode -clike 'migration receipt *'
        $local = $migrated -or $Mode -cin 'local apply without migration','legacy success without source proof','plain historical migration'
        $scope = if ($local) { "local:$('B' * 64)" } else { "remote:$remoteScope" }
        Write-BootstrapApplyJournal $journal "claim $('A' * 64) $id $([DateTimeOffset]::UtcNow.Ticks) $scope"
        $proof = if ($Mode -cne 'legacy success without source proof') {
            @{ Revision = $Approval.Revision; TargetScope = Get-BootstrapAppliedTargetScope $Approval.Owner
                Lineage = $Lineage; Serial = $Serial }
        }
        if ($local -and $proof) { $proof.PreparedDigest = 'E' * 64 }
        Complete-OwnerOperationAttempt $journal $id succeeded $proof
        if ($migrated) {
            $migration = [guid]::NewGuid().ToString()
            Write-BootstrapApplyJournal $journal "operation bootstrap-migration $remoteScope $migration $([DateTimeOffset]::UtcNow.Ticks) reviewed:$('C' * 64)"
            $link = if ($Mode -ceq 'migration receipt wrong apply') { [guid]::NewGuid().ToString() } else { $id }
            $revision = if ($Mode -ceq 'migration receipt wrong revision') { 'a' * 40 } else { $Approval.Revision }
            $remoteSerial = if ($Mode -ceq 'migration receipt wrong serial') { $Serial } else { $Serial + 1L }
            $version = if ($Mode -ceq 'migration receipt wrong version') { '2026-12-21T12:00:01.0000000Z' } else { $Approval.StateVersion }
            $etag = if ($Mode -cin 'migration receipt wrong ETag','later remote apply') { '"prior"' } else { $Approval.StateETag }
            if ($Mode -ceq 'migration receipt wrong digest') { $MigratedDigest = 'F' * 64 }
            Write-BootstrapApplyJournal $journal "result succeeded $([DateTimeOffset]::UtcNow.Ticks) migrated:$link $revision $remoteSerial $version $etag $MigratedDigest $('D' * 64)"
            if ($Mode -cnotin 'migration receipt wrong apply','migration receipt wrong revision','migration receipt wrong serial') {
                $stored = Read-BootstrapApplyJournal $journal
                if ($stored.AppliedBootstrap.Id -cne $id -or $stored.AppliedBootstrap.Serial -ne $Serial -or
                    $stored.AppliedBootstrap.Revision -cne $Approval.Revision -or $stored.VerifiedMigration.Id -cne $migration -or
                    $stored.VerifiedMigration.ApplyId -cne $id -or $stored.VerifiedMigration.Revision -cne $Approval.Revision -or
                    $stored.VerifiedMigration.Serial -ne $remoteSerial -or $stored.VerifiedMigration.Digest -cne $MigratedDigest -or
                    $stored.VerifiedMigration.Version -cne $version -or $stored.VerifiedMigration.ETag -cne $etag) { throw 'Stored fixture provenance differs.' }
            }
            if ($Mode -ceq 'later remote apply') {
                $later = [guid]::NewGuid().ToString()
                Write-BootstrapApplyJournal $journal "claim $('D' * 64) $later $([DateTimeOffset]::UtcNow.Ticks) remote:$remoteScope"
                Complete-OwnerOperationAttempt $journal $later succeeded @{
                    Revision = $Approval.Revision; TargetScope = Get-BootstrapAppliedTargetScope $Approval.Owner; Lineage = $Lineage; Serial = 1L
                }
                $stored = Read-BootstrapApplyJournal $journal
                if ($stored.AppliedBootstrap.Id -cne $later -or $stored.AppliedBootstrap.RemoteScope -cne $remoteScope -or
                    $stored.VerifiedMigration.ApplyId -cne $id) { throw 'Later remote source was not established independently.' }
            }
        }
        elseif ($Mode -cin 'failed operation','uncertain operation','pending operation','plain historical migration') {
            $migration = [guid]::NewGuid().ToString()
            Write-BootstrapApplyJournal $journal "operation bootstrap-migration $('C' * 64) $migration $([DateTimeOffset]::UtcNow.Ticks)"
            if ($Mode -cne 'pending operation') {
                $outcome = switch ($Mode) { 'failed operation' { 'failed' } 'uncertain operation' { 'uncertain' } default { 'succeeded' } }
                Write-BootstrapApplyJournal $journal "result $outcome $([DateTimeOffset]::UtcNow.Ticks)"
            }
        }
        if ($Mode -cin 'local apply without migration','plain historical migration') {
            $stored = Read-BootstrapApplyJournal $journal
            if (!$stored.AppliedBootstrap.LocalScope -or $stored.AppliedBootstrap.Serial -ne $Serial -or
                $stored.AppliedBootstrap.Revision -cne $Approval.Revision -or $stored.VerifiedMigration) { throw 'Fixture requires local apply provenance alone.' }
        }
    }
    finally { $journal.Dispose() }
}

foreach ($mode in 'no-op','drift','retained drift','output drift','missing','zero bytes','invalid UTF-8','malformed','string state version','malformed outputs',
    'oversized','inaccessible','wrong target','missing source proof','legacy success without source proof','different clean source revision',
    'wrong source lineage','source proof changes during capture','after resolved migration','later remote apply','local apply without migration',
    'plain historical migration','old local serial with receipt','migration receipt wrong apply','migration receipt wrong revision','migration receipt wrong serial',
    'migration receipt wrong version','migration receipt wrong ETag','migration receipt wrong digest','failed operation','uncertain operation','pending operation',
    'wrong inventory','wrong grant','wrong output','wrong lineage','wrong serial','reviewed bytes mismatch','reviewed version mismatch',
    'malformed history','no current version','history denied','paginated history','leased on capture','competing journal holder','linked recovery',
    'pre version','pre ETag','pre unverified','pre lost lease','post version','post ETag','post unverified','post lost lease',
    'post drift version','post drift ETag','post version historical readable','version changes during policy','changed snapshot','post-plan snapshot digest',
    'changed recovery','changed external recovery',
    'changed remote metadata','changed isolated metadata','lost exclusivity','refresh failure','planning exception','incomplete plan',
    'no-op policy denial','drift policy denial','exit two without changes','changes with zero exit','malformed output action','contradictory output',
    'credential capture','credential export','fresh retry after stale') {
    Test-Case "bootstrap snapshot $mode" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-bootstrap-snapshot-')
        $contender = $null
        try {
            $approval = (Initialize-FixtureApplyCheckout $dir.FullName remote).Approval
            $journalPath = Join-Path $dir.FullName 'private/bootstrap-attempts'
            function Get-BootstrapApplyJournalPath { $journalPath }
            $sourceLineage = if ($mode -ceq 'wrong source lineage') { $reviewer } else { $owner }
            $sourceSerial = if ($mode -cin 'after resolved migration','later remote apply' -or $mode -clike 'migration receipt *') { 0L } else { 1L }
            $metadata = Join-Path $approval.Root '.terraform/terraform.tfstate'
            $metadataBefore = Get-SnapshotFileDigest $metadata
            $primary = Join-Path $approval.Root 'terraform.tfstate'
            $external = Join-Path $dir.FullName 'private/retained.tfstate'
            $state = Get-BootstrapFixtureState
            $body = (ConvertTo-Json $state -Depth 30 -Compress) + " `r`n"
            Write-FixtureBootstrapSourceProof $approval $mode $sourceLineage $sourceSerial (Get-OwnerOperationFingerprint $body)
            $journalBefore = Get-SnapshotFileDigest $journalPath
            [IO.File]::WriteAllText($primary,$body)
            [IO.File]::WriteAllText($external,$body)
            $before = Get-SnapshotFileDigest $primary
            $externalBefore = Get-SnapshotFileDigest $external
            $copies = @{ $external = $externalBefore }
            $bytes = [Text.Encoding]::UTF8.GetBytes($body)
            switch ($mode) {
                'zero bytes' { $bytes = [byte[]]::new(0) }
                'oversized' { $bytes = [byte[]]::new(16MB + 1) }
                'invalid UTF-8' { $bytes = [byte[]]@(255,255) }
                'malformed' { $bytes = [Text.Encoding]::UTF8.GetBytes('{fixture-private') }
                'string state version' { $bytes = [Text.Encoding]::UTF8.GetBytes($body.Replace('"version":4','"version":"4"')) }
                'malformed outputs' {
                    $malformedState = Read-OwnerJson $body
                    $malformedState.outputs = @($malformedState.outputs)
                    $bytes = [Text.Encoding]::UTF8.GetBytes((ConvertTo-Json $malformedState -Depth 30 -Compress))
                }
                'wrong inventory' { $bytes = [Text.Encoding]::UTF8.GetBytes($body.Replace('/tables/health','/tables/unrelated')) }
                'wrong grant' { $bytes = [Text.Encoding]::UTF8.GetBytes($body.Replace('ba92f5b4-2d11-453d-a403-e96b0029c9fe',$reviewer)) }
                'wrong output' { $bytes = [Text.Encoding]::UTF8.GetBytes($body.Replace('plan_client_id','other_client_id')) }
                'credential capture' { $bytes = [Text.Encoding]::UTF8.GetBytes($body.Insert(1,'"client_secret":"fixture-private",')) }
                'linked recovery' { $null = New-Item -ItemType HardLink -Path (Join-Path $approval.Root 'terraform.tfstate.backup') -Target $primary }
                'competing journal holder' { $contender = Open-OwnerOperationJournal $approval.Root }
            }
            $inspection = Get-FixtureSnapshotInspection $approval $bytes $copies
            switch ($mode) {
                'different clean source revision' {
                    # Same Terraform tree, same state, and a different clean Git revision.
                    git -C $approval.Checkout -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false commit --allow-empty -qm 'Unapplied revision'
                    if ($LASTEXITCODE) { throw 'Could not create the unapplied source revision.' }
                    $inspection.Context.Revision = $inspection.Exclusivity.Context.Revision = git -C $approval.Checkout rev-parse HEAD
                }
                'wrong target' { $inspection.Context.Target = $inspection.Exclusivity.Context.Target = "$stateOrigin/tfstate-dev/dev.tfstate" }
                'wrong lineage' { $inspection.ExpectedState.Lineage = $reviewer }
                'wrong serial' { $inspection.ExpectedState.Serial = 2L }
                'reviewed bytes mismatch' { $inspection.Context.SourceEvidence = $inspection.Exclusivity.Context.SourceEvidence = 'F' * 64 }
                'reviewed version mismatch' { $inspection.Context.TargetEvidence = $inspection.Exclusivity.Context.TargetEvidence = '"other" 2026-12-21T12:00:00.0000000Z' }
            }
            $calls = [Collections.Generic.List[string]]::new()
            $fixtureVersion = $approval.StateVersion
            $newVersion = '2026-12-21T12:00:01.0000000Z'
            $listUrl = "$stateOrigin/tfstate-bootstrap`?restype=container&comp=list&prefix=bootstrap.tfstate&include=versions,deleted"
            $seen = @{ Heads = 0; SignIns = 0; Historical = 0; BadRequest = 0; Approvable = $false; SimulatedResource = 'reviewed'
                PlanExit = $null; PostPlanDigestChecks = 0; StagedState = $null }
            if ($mode -cin 'drift','retained drift','post drift version','post drift ETag') { $seen.SimulatedResource = 'fixture-private changed' }
            $resourceBefore = $seen.SimulatedResource
            $testMode = $mode
            function Connect-Owner { $seen.SignIns++; Get-FixtureOwnerTransport $owner }
            if ($mode -ceq 'source proof changes during capture') {
                $actualSourceProof = ${function:Read-BootstrapSnapshotSourceProof}
                function Read-BootstrapSnapshotSourceProof {
                    param([IO.FileStream]$Journal,$Context)
                    $observedProof = & $actualSourceProof $Journal $Context
                    if ($calls.Contains('list')) { $observedProof.Id = [guid]::NewGuid().ToString() }
                    return $observedProof
                }
            }
            $realDigest = ${function:Get-SnapshotFileDigest}
            function Get-SnapshotFileDigest {
                param([string]$Path, [int]$Limit = 16MB)
                $digest = & $realDigest $Path $Limit
                if ($testMode -ceq 'post-plan snapshot digest' -and $seen.PlanExit -eq 0 -and $Path -ceq $seen.StagedState) {
                    $seen.PostPlanDigestChecks++
                    return ('F' * 64)
                }
                return $digest
            }
            function gh { $seen.Approvable = $true; throw 'Unexpected deployment action.' }
            function Send-OwnerRequest {
                param($Transport,$Url,$Method = 'GET',[switch]$Anonymous,[switch]$StateBytes,$Headers,$Body)
                if ($Transport.Owner -cne $owner -or $Anonymous -or $Body -or $Headers -or $Method -cnotin 'GET','HEAD') {
                    $seen.BadRequest++
                    throw 'Unexpected snapshot transport action.'
                }
                if ($Url -ceq $listUrl -or $Url -ceq "$listUrl&marker=next") {
                    $calls.Add('list')
                    if ($testMode -ceq 'history denied') { return @{ Status = 403; Body = 'fixture-private' } }
                    $entry = "<Blob><Name>bootstrap.tfstate</Name><VersionId>$fixtureVersion</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob>"
                    if ($testMode -ceq 'malformed history') { $entry = '<Blob><Name>bootstrap.tfstate</Name></Blob>' }
                    if ($testMode -ceq 'no current version') { $entry = $entry.Replace('true','false') }
                    $marker = ''
                    if ($testMode -ceq 'paginated history' -and $Url -ceq $listUrl) {
                        $entry = "<Blob><Name>bootstrap.tfstate</Name><VersionId>2026-12-21T11:00:00.0000000Z</VersionId><Deleted>true</Deleted></Blob>"
                        $marker = 'next'
                    }
                    return @{ Status = 200; Body = "<EnumerationResults><Blobs>$entry</Blobs><NextMarker>$marker</NextMarker></EnumerationResults>" }
                }
                $reply = @{ Status = 200; Length = [long]$bytes.Length; ETag = '"stable"'; 'x-ms-version-id' = $fixtureVersion
                    'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available' }
                if ($Url -ceq "$($approval.StateTarget)?versionid=$([uri]::EscapeDataString($fixtureVersion))" -and $testMode -ceq 'post version historical readable') {
                    $seen.Historical++
                    $reply.Bytes = $bytes
                    return $reply
                }
                if ($Url -cne $approval.StateTarget -or $StateBytes -ne ($Method -ceq 'GET')) {
                    $seen.BadRequest++
                    throw 'Unexpected snapshot target.'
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
                $seen.Heads++
                $boundary = if ($seen.Heads -eq 1) { 'pre' } elseif ($seen.Heads -eq 2) { 'post' } else { 'final' }
                switch ($testMode) {
                    "$boundary version" { $reply.'x-ms-version-id' = $newVersion }
                    "$boundary ETag" { $reply.ETag = '"other"' }
                    { $boundary -ceq 'post' -and $_ -ceq 'post drift version' } { $reply.'x-ms-version-id' = $newVersion }
                    { $boundary -ceq 'post' -and $_ -ceq 'post drift ETag' } { $reply.ETag = '"other"' }
                    "$boundary unverified" { $reply.Status = 403 }
                    "$boundary lost lease" { $reply.'x-ms-lease-status' = 'locked'; $reply.'x-ms-lease-state' = 'leased' }
                    { $boundary -ceq 'post' -and $_ -cin 'post version historical readable','fresh retry after stale' } { $reply.'x-ms-version-id' = $newVersion }
                    { $boundary -ceq 'final' -and $_ -ceq 'version changes during policy' } { $reply.'x-ms-version-id' = $newVersion }
                }
                return $reply
            }
            function Invoke-SnapshotTerraform {
                param($Root,[string[]]$Arguments,[switch]$CaptureOutput)
                $command = $Arguments[0]
                $calls.Add($command)
                if (!$Root.StartsWith("$(Split-Path $journalPath -Parent)\snapshot-",[StringComparison]::Ordinal) -or
                    [IO.File]::ReadAllText((Join-Path $Root 'backend.tf')) -cne $bootstrapLocalOverride -or
                    (Get-SnapshotFileDigest (Join-Path $Root 'terraform.tfstate')) -cne $inspection.Context.SourceEvidence) {
                    throw 'Terraform was not given the exact isolated local state.'
                }
                $backend = @{ type = 'local'; config = @{ path = $null; workspace_dir = $null } }
                $localMetadata = Join-Path $Root '.terraform/terraform.tfstate'
                $path = Join-Path $Root 'inspection.tfplan'
                switch ($command) {
                    'version' { return @{ ExitCode = 0; Output = '{"terraform_version":"1.14.9"}' } }
                    'init' {
                        if (($Arguments -join ' ') -cne 'init -input=false -lockfile=readonly' -or [IO.File]::Exists($localMetadata)) {
                            throw 'Unexpected init or inherited metadata.'
                        }
                        $null = [IO.Directory]::CreateDirectory((Split-Path $localMetadata -Parent))
                        [IO.File]::WriteAllText($localMetadata,(ConvertTo-Json @{ backend = $backend; version = 3; terraform_version = '1.14.9' } -Depth 6))
                    }
                    'workspace' { return @{ ExitCode = 0; Output = 'default' } }
                    'plan' {
                        if (($Arguments -join '|') -cne "plan|-input=false|-lock=false|-refresh=true|-detailed-exitcode|-out=$path" -or
                            $calls[$calls.Count - 2] -cne 'head') { throw 'Unexpected isolated planning arguments or sequencing.' }
                        if ($testMode -ceq 'planning exception') { throw 'fixture-private timeout' }
                        if ($testMode -ceq 'refresh failure') { return @{ ExitCode = 1 } }
                        if ($testMode -ceq 'changed snapshot') {
                            try { [IO.File]::AppendAllText((Join-Path $Root 'terraform.tfstate'),' ') }
                            catch { throw 'fixture-private local state write blocked' }
                            throw 'Snapshot was writable during Terraform.'
                        }
                        if ($testMode -ceq 'changed recovery') { [IO.File]::AppendAllText($primary,' ') }
                        if ($testMode -ceq 'changed external recovery') { [IO.File]::AppendAllText($external,' ') }
                        if ($testMode -ceq 'changed remote metadata') { [IO.File]::AppendAllText($metadata,' ') }
                        if ($testMode -ceq 'changed isolated metadata') { [IO.File]::AppendAllText($localMetadata,' ') }
                        if ($testMode -ceq 'lost exclusivity') { $inspection.Exclusivity.Status = 'lost' }
                        [IO.File]::Delete($path)
                        Write-FixtureSavedPlan @{ Root = $Root; PlanPath = $path } $backend default $body `
                            ([DateTimeOffset]::UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'",[Globalization.CultureInfo]::InvariantCulture)) -Isolated
                        $seen.StagedState = Join-Path $Root 'terraform.tfstate'
                        $seen.PlanExit = if ($testMode -cin 'drift','drift policy denial','exit two without changes','post drift version','post drift ETag',
                            'output drift','malformed output action') { 2 } else { 0 }
                        return @{ ExitCode = $seen.PlanExit }
                    }
                    'show' {
                        if (($Arguments -join '|') -cne "show|-json|$path") { throw 'Unexpected plan export.' }
                        return @{ ExitCode = 0; Output = Get-FixtureSnapshotExport $testMode }
                    }
                    default { throw 'Unexpected Terraform mutation.' }
                }
                return @{ ExitCode = 0 }
            }
            $code = -1
            $proof = 'stale'
            $private = $null
            $output = @(Invoke-BootstrapSnapshotCheck @inspection -Evidence ([ref]$proof) -ExitCode ([ref]$code) -PrivateDirectory ([ref]$private) *>&1)
            $passed = $mode -cin 'no-op','drift','retained drift','output drift','paginated history','after resolved migration','later remote apply'
            $expectedCode = if ($mode -cin 'drift','retained drift','output drift') { 2 } elseif ($passed) { 0 } else { 1 }
            $expected = switch ($expectedCode) {
                0 { 'Bootstrap snapshot check: no changes.' }
                2 { 'Bootstrap snapshot check: confirmed drift. Block ordinary approval; separate correction authority is required.' }
                default {
                    if ($mode -clike 'credential *') { 'Bootstrap snapshot check: incomplete verification. Unexpected credential evidence; notify the owner privately.' }
                    else { 'Bootstrap snapshot check: incomplete verification. Fresh verification required; no approval or sign-off.' }
                }
            }
            $expectedCalls = switch ($mode) {
                { $_ -cin 'competing journal holder','missing source proof','legacy success without source proof','different clean source revision',
                    'failed operation','uncertain operation','pending operation','local apply without migration','plain historical migration',
                    'migration receipt wrong apply','migration receipt wrong revision','migration receipt wrong serial' } {
                    if ($seen.SignIns) { throw 'Unverified source proof or operation reached sign-in.' }
                    ''
                }
                'wrong target' { '' }
                'linked recovery' { '' }
                { $_ -cin 'missing','zero bytes','invalid UTF-8','malformed','string state version','malformed outputs','oversized','inaccessible',
                    'leased on capture','credential capture' } { 'get' }
                { $_ -cin 'wrong inventory','wrong grant','wrong output','wrong lineage','wrong serial','reviewed bytes mismatch','reviewed version mismatch',
                     'malformed history','no current version','history denied','wrong source lineage','source proof changes during capture',
                     'old local serial with receipt','migration receipt wrong version','migration receipt wrong ETag','migration receipt wrong digest' } { 'get,list' }
                { $_ -clike 'pre *' } { 'get,list,version,init,workspace,head' }
                { $_ -clike 'post *' -or $_ -cin 'changed snapshot','post-plan snapshot digest','changed recovery','changed external recovery','changed isolated metadata','changed remote metadata',
                    'lost exclusivity','refresh failure','planning exception','fresh retry after stale' } { 'get,list,version,init,workspace,head,plan,head' }
                { $_ -cin 'incomplete plan','no-op policy denial','drift policy denial','credential export','exit two without changes','changes with zero exit','malformed output action','contradictory output' } {
                    'get,list,version,init,workspace,head,plan,head,show'
                }
                'paginated history' { 'get,list,list,version,init,workspace,head,plan,head,show,head' }
                default { 'get,list,version,init,workspace,head,plan,head,show,head' }
            }
            if ($code -ne $expectedCode -or $output.Count -ne 1 -or $output[0] -cne $expected -or ($calls -join ',') -cne $expectedCalls -or
                $seen.Historical -or $seen.BadRequest -or $seen.Approvable -or $seen.SimulatedResource -cne $resourceBefore) {
                throw "Wrong snapshot verdict, sequencing or authority boundary: $code; $($calls -join ','); $($output[0])"
            }
            if ($passed) {
                if ($proof.Target -cne $approval.StateTarget -or $proof.Digest -cne $inspection.Context.SourceEvidence -or
                    $proof.Version -cne $fixtureVersion -or $proof.ETag -cne '"stable"' -or $proof.Revision -cne $approval.Revision -or
                    $proof.Lineage -cne $owner -or $proof.Serial -ne 1 -or $proof.Clean -ne ($code -eq 0)) { throw 'Snapshot evidence was not bound to the exact current version.' }
            }
            elseif ($proof) { throw 'Incomplete verification issued reusable evidence.' }
            if ($mode -cin 'post drift version','post drift ETag' -and ($seen.PlanExit -ne 2 -or
                !(Test-Path -LiteralPath (Join-Path $private 'inspection.tfplan')))) { throw 'The stale result was not a retained drift plan.' }
            if ($mode -ceq 'post-plan snapshot digest' -and ($seen.PlanExit -ne 0 -or $seen.PostPlanDigestChecks -ne 1 -or
                !(Test-Path -LiteralPath (Join-Path $private 'inspection.tfplan')))) { throw 'Post-plan verification did not reject the changed digest.' }
            if (!$contender -and (Get-SnapshotFileDigest $journalPath) -cne $journalBefore) { throw 'Inspection recorded native or mutating authority.' }
            if ($mode -ceq 'linked recovery' -and ([IO.File]::ReadAllText($primary) -cne $body -or
                [IO.File]::ReadAllText((Join-Path $approval.Root 'terraform.tfstate.backup')) -cne $body)) { throw 'Linked recovery material changed.' }
            if ($mode -cne 'linked recovery' -and $mode -cne 'changed recovery' -and (Get-SnapshotFileDigest $primary) -cne $before) { throw 'Recovery bytes changed.' }
            if ($mode -ceq 'changed recovery' -and [IO.File]::ReadAllText($primary) -cne "$body ") { throw 'Changed recovery material was overwritten or removed.' }
            if ($mode -cne 'changed external recovery' -and (Get-SnapshotFileDigest $external) -cne $externalBefore) { throw 'External recovery bytes changed.' }
            if ($mode -ceq 'changed external recovery' -and [IO.File]::ReadAllText($external) -cne "$body ") { throw 'Changed external recovery material was overwritten or removed.' }
            if ($mode -cne 'changed remote metadata' -and (Get-SnapshotFileDigest $metadata) -cne $metadataBefore) { throw 'Remote backend metadata changed.' }
            if ($private) {
                if ((& $realDigest (Join-Path $private 'terraform.tfstate')) -cne $inspection.Context.SourceEvidence -or
                    @(Get-ChildItem -LiteralPath $private -Filter '*.tfstate.backup' -Force).Count) { throw 'Isolated state did not retain the exact captured bytes.' }
            }
            if ($expectedCalls -notmatch 'version' -and @(Get-ChildItem -LiteralPath (Split-Path $journalPath -Parent) -Directory).Count) {
                throw 'Invalid capture created a replacement snapshot.'
            }
            if ($mode -ceq 'fresh retry after stale') {
                $stale = $private
                $testMode = 'no-op'
                $seen.Heads = 0
                $calls.Clear()
                $fresh = Invoke-BootstrapSnapshotCheck @inspection -Evidence ([ref]$proof) -ExitCode ([ref]$code) -PrivateDirectory ([ref]$private)
                if ($code -ne 0 -or !$proof.Clean -or $fresh -cne 'Bootstrap snapshot check: no changes.' -or $stale -ceq $private -or
                    !(Test-Path -LiteralPath (Join-Path $stale 'inspection.tfplan')) -or ($calls -join ',') -cne 'get,list,version,init,workspace,head,plan,head,show,head') {
                    throw 'Fresh retry relied on the discarded result or failed to retain it privately.'
                }
            }
        }
        finally {
            if ($contender) { $contender.Dispose() }
            Remove-Item -LiteralPath $dir.FullName -Recurse -Force
        }
    }
}

foreach ($mode in 'no-op','drift','incomplete export') {
    Test-Case "bootstrap snapshot pinned Terraform $mode" {
        $directory = [IO.Directory]::CreateTempSubdirectory('denz-real-snapshot-')
        try {
            $approval = (Initialize-FixtureApplyCheckout $directory.FullName remote).Approval
            $source = $approval.Root
            $journalPath = Join-Path $directory.FullName 'private/bootstrap-attempts'
            function Get-BootstrapApplyJournalPath { $journalPath }
            $upstream = Join-Path (Split-Path $journalPath -Parent) 'synthetic-live.tfstate'
            [IO.File]::WriteAllText((Join-Path $source '.terraform.lock.hcl'),
                "# This file is maintained automatically by `"terraform init`".`n# Manual edits may be lost in future updates.`n")
            [IO.File]::WriteAllText((Join-Path $source 'main.tf'),@'
variable "location" {
  type    = string
  default = "swedencentral"
}
data "terraform_remote_state" "synthetic_live" {
  backend = "local"
  config = { path = "../synthetic-live.tfstate" }
}
resource "terraform_data" "foundation" {
  input = data.terraform_remote_state.synthetic_live.outputs.observed
}
'@)
            git -C $approval.Checkout -c core.autocrlf=false add -- infra/bootstrap *> $null
            if ($LASTEXITCODE) { throw 'Native fixture could not stage its reviewed sources.' }
            git -C $approval.Checkout -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false commit -qm 'Reviewed synthetic foundation'
            if ($LASTEXITCODE) { throw 'Native fixture could not commit its reviewed sources.' }
            $approval.Revision = git -C $approval.Checkout rev-parse HEAD
            Write-FixtureBootstrapSourceProof $approval $mode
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
            $bytes = [Text.Encoding]::UTF8.GetBytes((ConvertTo-Json $state -Depth 15 -Compress))
            $digest = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes))
            $inspection = Get-FixtureSnapshotInspection $approval $bytes
            $requests = [Collections.Generic.List[string]]::new()
            $commands = [Collections.Generic.List[string]]::new()
            $policies = [Collections.Generic.List[string]]::new()
            $fixtureOwner = $owner
            function Connect-Owner { Get-FixtureOwnerTransport $owner }
            # The built-in resources replace only the Azure-specific inventory and provider identity checks.
            # The public bootstrap entry, saved archive, JSON export, D11 policy and verdict are production code.
            function Assert-BootstrapStateInventory {
                param($State, [string]$Owner)
                if ($Owner -cne $fixtureOwner -or $State.resources.Count -ne 1 -or
                    $State.resources[0].type -cne 'terraform_data' -or $State.resources[0].name -cne 'foundation' -or
                    $State.resources[0].instances[0].attributes.id -cne $fixtureOwner) { throw 'Wrong native fixture state.' }
            }
            function Assert-BootstrapPlanScope {
                param($Plan, [string]$Owner, [switch]$CompleteInventory)
                $managed = @($Plan.planned_values.root_module.resources | Where-Object mode -CEQ 'managed')
                if (!$CompleteInventory -or $Owner -cne $fixtureOwner -or $managed.Count -ne 1 -or
                    $managed[0].address -cne 'terraform_data.foundation') { throw 'Wrong native fixture plan scope.' }
            }
            function Send-OwnerRequest {
                param($Transport,$Url,$Method = 'GET',[switch]$Anonymous,[switch]$StateBytes)
                if ($Transport.Owner -cne $owner -or $Anonymous -or $Method -cnotin 'GET','HEAD') {
                    throw 'Native fixture used an unexpected Azure operation.'
                }
                if ($Url -ceq "$stateOrigin/tfstate-bootstrap`?restype=container&comp=list&prefix=bootstrap.tfstate&include=versions,deleted" -and
                    $Method -ceq 'GET' -and !$StateBytes) {
                    $requests.Add('list')
                    return @{ Status = 200; Body = "<EnumerationResults><Blobs><Blob><Name>bootstrap.tfstate</Name><VersionId>$($approval.StateVersion)</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob></Blobs><NextMarker /></EnumerationResults>" }
                }
                if ($Url -cne $approval.StateTarget -or $StateBytes -ne ($Method -ceq 'GET')) { throw 'Wrong fixture target.' }
                $requests.Add($Method)
                return @{ Status = 200; Length = [long]$bytes.Length; 'x-ms-version-id' = $approval.StateVersion; ETag = $approval.StateETag
                    'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available'; Bytes = $bytes }
            }
            $realTerraform = ${function:Invoke-SnapshotTerraform}
            function Invoke-SnapshotTerraform {
                param([string]$Root,[string[]]$Arguments,[switch]$CaptureOutput)
                $commands.Add($Arguments[0])
                if (!$Root.StartsWith("$(Split-Path $journalPath -Parent)\snapshot-",[StringComparison]::Ordinal) -or
                    $Arguments[0] -cnotin 'version','init','workspace','plan','show' -or @($Arguments -clike '-var-file=*').Count -or
                    [IO.File]::ReadAllText((Join-Path $Root 'backend.tf')) -cne $bootstrapLocalOverride) { throw 'Native fixture was not isolated.' }
                $result = & $realTerraform $Root $Arguments -CaptureOutput:$CaptureOutput
                if ($mode -ceq 'incomplete export' -and $Arguments[0] -ceq 'show' -and $result.ExitCode -eq 0) {
                    $incomplete = Read-OwnerJson $result.Output
                    $incomplete.complete = $false
                    $result.Output = ConvertTo-Json $incomplete -Depth 30 -Compress
                }
                return $result
            }
            $realPolicy = ${function:Invoke-OwnerPlanPolicy}
            function Invoke-OwnerPlanPolicy {
                param([string]$Path,[string]$Environment,[switch]$Export,[string]$Content)
                $policies.Add($Environment)
                & $realPolicy $Path $Environment -Export:$Export -Content $Content
            }
            $code = -1
            $root = $proof = $null
            $output = @(Invoke-BootstrapSnapshotCheck @inspection -Evidence ([ref]$proof) -PrivateDirectory ([ref]$root) -ExitCode ([ref]$code) *>&1)
            $expectedCode = switch ($mode) { 'no-op' { 0 } 'drift' { 2 } default { 1 } }
            $ending = if ($expectedCode -eq 1) { '' } else { ',HEAD' }
            if ($code -ne $expectedCode -or !$root -or $output.Count -ne 1 -or "$output" -match 'fixture-private' -or
                ($expectedCode -eq 1 -and ($proof -or $output[0] -cnotlike 'Bootstrap snapshot check: incomplete verification.*')) -or
                ($expectedCode -ne 1 -and (!$proof -or $proof.Clean -ne ($code -eq 0))) -or ($policies -join ',') -cne 'bootstrap' -or
                ($commands -join ',') -cne 'version,init,workspace,plan,show' -or ($requests -join ',') -cne "GET,list,HEAD,HEAD$ending") {
                throw 'Pinned Terraform did not use the active bootstrap entry and policy.'
            }
            $exports = @(Get-ChildItem -LiteralPath $root -Filter 'plan-*.json')
            if ($exports.Count -ne 1) { throw 'Missing private native plan export.' }
            $plan = Read-OwnerJson ([IO.File]::ReadAllText($exports[0].FullName))
            $change = $plan.resource_changes | Where-Object address -CEQ 'terraform_data.foundation'
            $refreshed = $plan.prior_state.values.root_module.resources | Where-Object address -CEQ 'data.terraform_remote_state.synthetic_live'
            $action = if ($mode -ceq 'drift') { 'update' } else { 'no-op' }
            if (($change.change.actions -join ',') -cne $action -or $refreshed.values.outputs.observed -cne $observation -or
                $plan.complete -ne ($expectedCode -ne 1) -or (Get-SnapshotFileDigest (Join-Path $root 'terraform.tfstate')) -cne $digest -or
                (Get-SnapshotFileDigest $upstream) -cne $upstreamDigest) { throw 'Pinned Terraform did not prove isolated refresh and byte preservation.' }
        }
        finally { Remove-Item -LiteralPath $directory.FullName -Recurse -Force }
    }
}
