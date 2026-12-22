#Requires -Version 7.4

foreach ($setting in 'false','true','var.unverified') {
    Test-Case "bootstrap migration backend snapshot $setting" {
        $directory = [IO.Directory]::CreateTempSubdirectory('denz-migration-backend-')
        try {
            $config = [IO.File]::ReadAllText((Join-Path $PSScriptRoot '../bootstrap/backend.tf'))
            $config = $config -replace '(?m)^(    use_cli\s*=\s*true)[\t ]*\r?$', "`$1`n    snapshot = $setting"
            [IO.File]::WriteAllText((Join-Path $directory.FullName 'backend.tf'),$config)
            $null = Get-BootstrapMigrationBackendDigest @{ Root = $directory.FullName; Sources = @('backend.tf') }
        }
        finally { $directory.Delete($true) }
    } $(if ($setting -cne 'false') { 'Migration backend or snapshot setting is unverified.' })
}

function Assert-FixtureGuardedBootstrapMigration {
    param($Apply, [string]$Directory, [string]$Mode, $ReconciliationContext, $Files, $RecoveryCopies = @{})
    $private = Join-Path $Directory 'private'
    $journalPath = Join-Path $private 'bootstrap-attempts'
    function Get-BootstrapApplyJournalPath { $journalPath }
    $primary = $Apply.StateTarget
    $backup = Join-Path $Apply.Root 'terraform.tfstate.backup'
    $override = Join-Path $Apply.Root 'backend_override.tf'
    $metadata = Join-Path $Apply.Root '.terraform/terraform.tfstate'
    $body = [IO.File]::ReadAllText($primary)
    $source = Read-OwnerState $body
    $context = Get-FixtureOperationContext $Apply
    $context.Source = $primary
    $context.SourceEvidence = Get-SnapshotFileDigest $primary
    $context.Target = "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate"
    $context.TargetEvidence = 'absent'
    $procedure = 'bootstrap migration'
    $clearance = @{ Status = 'independently cleared'; Procedure = $procedure; ToolingRevision = Get-OwnerToolingRevision }
    $exclusion = @{ Status = 'verified exclusive'; Procedure = $procedure; Conversation = $Apply.Conversation; Context = $context.Clone() }
    $approval = @{ Status = 'explicit'; Source = 'owner'; Procedure = $procedure; Conversation = $Apply.Conversation
        Context = $null; Id = [guid]::NewGuid().ToString()
        MigrationEffects = @{ FirstUse = $true; SourceLock = $true; ZeroByteCreation = $true; EmptyStateInitialization = $true; LeaseAcquisition = $true
            LeaseRelease = $true; LeaseMetadataWrites = $true; ConfirmedCopy = $true } }
    $recovery = Join-Path $private "migration-$($approval.Id).tfstate"
    $remoteDir = (New-Item -ItemType Directory -Path (Join-Path $Directory 'azure-fixture')).FullName
    $liveVersion = Join-Path $remoteDir 'current'
    $calls = [Collections.Generic.List[string]]::new()
    $run = @{ Launch = 0; Confirmed = 0; Policy = 0; Head = 0; Leased = $false; Mutations = 0; Reviewing = $true
        Diagnosing = $false; MissingWriteListings = 0; StalePrePlan = 0 }
    $inspectionReads = [Collections.Generic.List[string]]::new()
    $versionClock = [DateTimeOffset]'2026-12-21T12:00:00Z'
    $lockId = [guid]::NewGuid().ToString()
    $initId = [guid]::NewGuid().ToString()
    $initState = '{"version":4,"terraform_version":"1.14.9","serial":1,"lineage":"' + $reviewer + '","outputs":{},"resources":[],"check_results":null}'
    $fixtureVersion = '1.14.9'
    function Write-FixtureMigrationVersion {
        param([string]$Contents, [string]$LockOperation, [switch]$Historical)
        $run.Mutations++
        $stamp = $versionClock.AddSeconds($run.Mutations).ToString("yyyy-MM-dd'T'HH:mm:ss.fffffff'Z'",[Globalization.CultureInfo]::InvariantCulture)
        $name = $stamp.Replace(':','-')
        $record = @{ Version = $stamp; ETag = '"fixture' + $run.Mutations + '"' }
        if ($LockOperation) {
            $id = if ($LockOperation -ceq 'init') { $initId } else { $lockId }
            $record.Metadata = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes((ConvertTo-Json @{
                ID = $id; Operation = $LockOperation; Info = ''; Who = 'operator@fixture'; Version = '1.14.9'
                Created = $versionClock.UtcDateTime.ToString('o'); Path = 'tfstate-bootstrap/bootstrap.tfstate'
            } -Compress)))
        }
        [IO.File]::WriteAllText((Join-Path $remoteDir "$name.json"),(ConvertTo-Json $record -Compress))
        [IO.File]::WriteAllText((Join-Path $remoteDir "$name.state"),$Contents)
        if (!$Historical) { [IO.File]::WriteAllText($liveVersion,$stamp) }
    }
    function Connect-Owner { $run.Transport = Get-FixtureOwnerTransport $owner; return $run.Transport }
    $inspectFailure = ${function:Test-BootstrapMigrationFailureInspection}
    function Test-BootstrapMigrationFailureInspection {
        param($Context, $RecoveryPath, $Transport)
        $run.Diagnosing = $true
        try { & $inspectFailure @PSBoundParameters }
        finally { $run.Diagnosing = $false }
    }
    $digestFile = ${function:Get-SnapshotFileDigest}
    function Get-SnapshotFileDigest {
        param([string]$Path, [int]$Limit = 16MB)
        $digest = & $digestFile $Path $Limit
        if ($run.Diagnosing) {
            if ($Path -ceq $primary) { $inspectionReads.Add('primary') }
            elseif ($Path -ceq $metadata -and $Limit -eq 64KB) { $inspectionReads.Add('metadata') }
            elseif ($Path -ceq $recovery) { $inspectionReads.Add('recovery') }
            elseif ($Path -ceq (Join-Path $Apply.Root 'terraform.tfstate.backup')) { $inspectionReads.Add('backup') }
        }
        return $digest
    }
    function Send-PublishRequest {
        param($Transport,$Url)
        if ($Transport.Owner -cne $owner -or $Url -cne "$arm$stateId`?api-version=2025-06-01") { throw 'Unexpected storage policy request.' }
        @{ Status = 200; Body = (ConvertTo-Json @{ id = $stateId; properties = @{
            allowSharedKeyAccess = $false; allowBlobPublicAccess = $false; defaultToOAuthAuthentication = $true
            supportsHttpsTrafficOnly = $true; minimumTlsVersion = 'TLS1_2'; primaryEndpoints = @{ blob = "$stateOrigin/" }
        } } -Depth 5 -Compress) }
    }
    function Send-OwnerRequest {
        param($Transport,$Url,$Method = 'GET',[switch]$StateBytes,[switch]$Anonymous,$Headers,$Body)
        if ($Transport.Owner -cne $owner -or $Method -cnotin 'GET','HEAD' -or $Anonymous -or $Body) {
            throw 'Migration readback used an unapproved request.'
        }
        if ($run.Diagnosing -and (!$Transport.ReadOnly -or [object]::ReferenceEquals($Transport.Client,$run.Transport.Client) -or
            [object]::ReferenceEquals($Transport.Deadline,$run.Transport.Deadline))) {
            throw 'Diagnosis reused migration transport or deadline.'
        }
        $Transport.Deadline.Token.ThrowIfCancellationRequested()
        $service = "$stateId/blobServices/default"
        if ($Url -ceq "$arm$service`?api-version=2025-06-01") {
            $retention = @{ enabled = $true; days = 30 }
            return @{ Status = 200; Body = (ConvertTo-Json @{ id = $service; properties = @{
                isVersioningEnabled = $true; deleteRetentionPolicy = $retention; containerDeleteRetentionPolicy = $retention
            } } -Depth 5 -Compress) }
        }
        $containerResource = "$service/containers/tfstate-bootstrap"
        if ($Url -ceq "$arm$containerResource`?api-version=2025-06-01") {
            return @{ Status = 200; Body = (ConvertTo-Json @{ id = $containerResource; properties = @{ publicAccess = 'None' } } -Compress) }
        }

        $version = if ([IO.File]::Exists($liveVersion)) { [IO.File]::ReadAllText($liveVersion) }
        $list = "$stateOrigin/tfstate-bootstrap`?restype=container&comp=list&prefix=bootstrap.tfstate&include=versions%2Cdeleted%2Cdeletedwithversions%2Csnapshots%2Cuncommittedblobs"
        if ($Url -ceq $list) {
            $calls.Add('list')
            if (!$run.Reviewing -and !$run.Launch -and $Mode -ceq 'insufficient history visibility') { return @{ Status = 403 } }
            if (!$run.Reviewing -and !$run.Launch -and $Mode -ceq 'snapshot history') {
                $entries = '<Blob><Name>bootstrap.tfstate</Name><Snapshot>2026-12-20T12:00:00.0000000Z</Snapshot></Blob>'
            }
            elseif (!$run.Reviewing -and !$run.Launch -and $Mode -ceq 'other workspace') {
                $entries = '<Blob><Name>bootstrap.tfstateenv:other</Name></Blob>'
            }
            else {
                $entries = @(foreach ($file in Get-ChildItem -LiteralPath $remoteDir -Filter '*.json') {
                    $record = Read-PublishJson ([IO.File]::ReadAllText($file.FullName))
                    $etag = $record.GetProperty('ETag').GetString()
                    if ($Mode -ceq 'missing pre-copy version' -and $run.Confirmed -and $etag -ceq '"fixture1"') { continue }
                    if (($Mode -ceq 'zero-byte write missing at confirmation' -and $etag -ceq '"fixture1"') -or
                        ($Mode -ceq 'empty-state write missing at confirmation' -and $etag -ceq '"fixture3"')) {
                        $run.MissingWriteListings++
                        continue
                    }
                    $listed = $record.GetProperty('Version').GetString()
                    $currentVersion = if ($run.Diagnosing -and $Mode -ceq 'diagnosis current listing mismatch') { $run.FirstVersion } else { $version }
                    $current = if ($listed -ceq $currentVersion) { '<IsCurrentVersion>true</IsCurrentVersion>' }
                    "<Blob><Name>bootstrap.tfstate</Name><VersionId>$listed</VersionId>$current</Blob>"
                }) -join ''
            }
            return @{ Status = 200; Body = "<EnumerationResults><Blobs>$entries</Blobs><NextMarker /></EnumerationResults>" }
        }
        $history = $Url.StartsWith($context.Target + '?versionid=',[StringComparison]::Ordinal)
        if ($history) {
            $version = [uri]::UnescapeDataString(([uri]$Url).Query.Substring(11))
            $calls.Add('version')
        }
        elseif ($Url -ceq $context.Target) {
            $calls.Add($Method.ToLowerInvariant())
            if ($run.Diagnosing -and $Mode -ceq 'diagnosis remote read denied' -and $Method -ceq 'GET') { return @{ Status = 403 } }
            if (!$run.Reviewing -and !$run.Launch -and $Mode -ceq 'wrong absence error') { return @{ Status = 404; 'x-ms-error-code' = 'ContainerNotFound' } }
        }
        else { throw 'Unexpected migration target.' }
        if (!$version) { return @{ Status = 404; 'x-ms-error-code' = 'BlobNotFound' } }
        $path = Join-Path $remoteDir $version.Replace(':','-')
        $record = Read-OwnerJson ([IO.File]::ReadAllText("$path.json"))
        $reply = @{ Status = 200; ETag = $record.ETag; 'x-ms-version-id' = $version; Length = [IO.FileInfo]::new("$path.state").Length }
        if ($record.Metadata) { $reply.'x-ms-meta-terraformlockid' = $record.Metadata }
        if (!$history) {
            $leased = $run.Leased -or ($run.Confirmed -and $Mode -ceq 'outstanding lease')
            $reply.'x-ms-lease-status' = if ($leased) { 'locked' } else { 'unlocked' }
            $reply.'x-ms-lease-state' = if ($leased) { 'leased' } else { 'available' }
            if ($run.Confirmed -and $Mode -ceq 'unverifiable lease') { $reply.Remove('x-ms-lease-state') }
        }
        if ($Headers) {
            if ($Method -cne 'HEAD' -or $history -or $Headers.'If-Match' -cne $reply.ETag -or $Headers.'x-ms-lease-id' -cne $lockId) {
                throw 'Confirmation did not bind the actual migration lease and ETag.'
            }
            if ($Mode -ceq 'confirmation lease mismatch') { return @{ Status = 412 } }
        }
        if ($StateBytes -and $Method -ceq 'GET') {
            if ($history -and $run.Confirmed -and $Mode -ceq 'unreadable version' -and $record.ETag -ceq '"fixture1"') { return @{ Status = 403 } }
            $reply.Bytes = [IO.File]::ReadAllBytes("$path.state")
        }
        elseif ($Method -cne 'HEAD') { throw 'Migration obtained state without exact bytes.' }
        if (!$run.Diagnosing -and !$history -and $Method -ceq 'HEAD' -and $run.Confirmed) {
            $run.Head++
            if ($Mode -ceq 'version changes before plan' -and $run.Head -eq 2) {
                $run.StalePrePlan++
                $reply.'x-ms-version-id' = $versionClock.AddMinutes(3).ToString('o').Replace('+00:00','Z')
            }
            if ($Mode -ceq 'etag changes after plan' -and $run.Head -eq 3) { $reply.ETag = '"changed"' }
            if ($run.Policy -and $Mode -ceq 'version changes during policy') { $reply.'x-ms-version-id' = $versionClock.AddMinutes(3).ToString('o').Replace('+00:00','Z') }
            if ($run.Policy -and $Mode -ceq 'etag changes during policy') { $reply.ETag = '"changed"' }
            if ($Mode -ceq 'lease lost at final check' -and $run.Head -ge 6) { $reply.'x-ms-lease-state' = 'leased' }
        }
        return $reply
    }

    function gh { $run.GitHub++; throw 'Unexpected deployment action.' }
    function Invoke-BootstrapMigrationProcess {
        param([string]$Root,[scriptblock]$Confirm)
        $run.Launch++
        $calls.Add('launch')
        if ($Root -cne $Apply.Root -or [IO.File]::Exists($override) -or [IO.File]::ReadAllText($recovery) -cne $body) {
            throw 'Migration launched without exact override handling and recovery copy.'
        }
        try { (Open-OwnerOperationJournal $Root).Dispose(); throw 'Migration exclusion was not held.' }
        catch [IO.IOException] { }

        $run.Leased = $true
        Write-FixtureMigrationVersion ''
        $run.FirstVersion = [IO.File]::ReadAllText($liveVersion)
        if ($Mode -cin 'interrupted after zero-byte creation','diagnosis remote read denied') { throw 'fixture-private interrupted' }
        Write-FixtureMigrationVersion '' 'init'
        if ($Mode -ceq 'diagnosis current listing mismatch') { throw 'fixture-private interrupted' }
        Write-FixtureMigrationVersion $initState 'init'
        if ($Mode -cne 'metadata version variation') { Write-FixtureMigrationVersion $initState }
        if ($Mode -ceq 'interrupted after empty initialization') { throw 'fixture-private interrupted' }
        if ($Mode -ceq 'zero exit without prompt') { $run.Leased = $false; return @{ Exit = 0; Answers = 0; Prompts = 0; ErrorLength = 0 } }
        Write-FixtureMigrationVersion $initState 'migration destination state'
        if ($Mode -ceq 'unexpected prompt') { return @{ Exit = 1; Answers = 0; Prompts = 1; ErrorLength = 1 } }
        if ($Mode -ceq 'expired confirmation transport') { $run.Transport.Deadline.Cancel() }
        if ((& $Confirm) -cne $true) { throw 'Migration did not authorize the verified prompt.' }
        $run.Confirmed++
        $state = Read-OwnerState $body
        $state.terraform_version = '1.14.9'
        $state.serial++
        switch -CaseSensitive ($Mode) {
            'wrong serial' { $state.serial-- }
            'wrong lineage' { $state.lineage = $reviewer }
            'wrong resource inventory' { $state.resources = @($state.resources | Select-Object -Skip 1) }
            'wrong grant inventory' {
                $grant = ($state.resources | Where-Object type -CEQ 'azurerm_role_assignment').instances | Where-Object index_key -CEQ 'owner_state'
                $grant.attributes.principal_id = $reviewer
            }
            'wrong output inventory' { $state.outputs.Remove('plan_client_id') }
        }
        $newState = ConvertTo-Json $state -Depth 40 -Compress
        if ($Mode -ceq 'unexplained history') { Write-FixtureMigrationVersion ($initState + ' ') 'migration destination state' }
        Write-FixtureMigrationVersion $newState 'migration destination state'
        Write-FixtureMigrationVersion $newState
        if ($Mode -ceq 'historical expected version only') { Write-FixtureMigrationVersion $body }
        $run.Leased = $false
        $backend = Read-FixtureBackendConfig bootstrap
        if ($Mode -ceq 'wrong backend readback') { $backend.backend.config.key = 'another.tfstate' }
        [IO.File]::WriteAllText($metadata,(ConvertTo-Json $backend -Depth 6 -Compress))
        if ($Mode -ceq 'wrong workspace readback') { [IO.File]::WriteAllText((Join-Path $Root '.terraform/environment'),'other') }
        return @{ Exit = 0; Answers = 1; Prompts = $(if ($Mode -ceq 'repeated prompt') { 2 } else { 1 }); ErrorLength = 0 }
    }

    $realPolicy = ${function:Invoke-OwnerPlanPolicy}
    function Invoke-OwnerPlanPolicy {
        param($Path,$Environment,[switch]$Export,$Content)
        & $realPolicy @PSBoundParameters
        $run.Policy++
    }
    function Invoke-SnapshotTerraform {
        param($Root,[string[]]$Arguments,[switch]$CaptureOutput)
        if ($Arguments[0] -ceq 'version') { return @{ ExitCode = 0; Output = ('{"terraform_version":"' + $fixtureVersion + '"}') } }
        $calls.Add($Arguments[0])
        $snapshot = Join-Path $Root 'terraform.tfstate'
        $backend = @{ type = 'local'; config = @{ path = $null; workspace_dir = $null } }
        $state = [IO.File]::ReadAllText($snapshot)
        $current = [IO.File]::ReadAllText($liveVersion).Replace(':','-')
        if (!$Root.StartsWith("$private\snapshot-",[StringComparison]::Ordinal) -or
            [IO.File]::ReadAllText((Join-Path $Root 'backend.tf')) -cne $bootstrapLocalOverride -or
            $state -cne [IO.File]::ReadAllText((Join-Path $remoteDir "$current.state"))) { throw 'D11 did not use the exact isolated snapshot.' }
        switch -CaseSensitive ($Arguments[0]) {
            'init' {
                if (($Arguments -join ' ') -cne 'init -input=false -lockfile=readonly') { throw 'Unexpected snapshot init.' }
                $null = [IO.Directory]::CreateDirectory((Join-Path $Root '.terraform'))
                [IO.File]::WriteAllText((Join-Path $Root '.terraform/terraform.tfstate'),
                    (ConvertTo-Json @{ backend = $backend; version = 3; terraform_version = '1.14.9' } -Depth 6))
                return @{ ExitCode = 0 }
            }
            'workspace' { return @{ ExitCode = 0; Output = 'default' } }
            'plan' {
                $saved = Join-Path $Root 'inspection.tfplan'
                if (($Arguments -join '|') -cne "plan|-input=false|-lock=false|-refresh=true|-detailed-exitcode|-out=$saved" -or
                    $calls[$calls.Count - 2] -cne 'head') { throw 'Unexpected snapshot plan or missing precheck.' }
                [IO.File]::Delete($saved)
                Write-FixtureSavedPlan @{ Root = $Root; PlanPath = $saved } $backend default $state '2026-12-21T12:00:00Z' -Isolated
                return @{ ExitCode = $(if ($Mode -ceq 'D11 drift') { 2 } else { 0 }) }
            }
            'show' {
                $export = switch -CaseSensitive ($Mode) { 'D11 drift' { 'drift' } 'D11 denied' { 'no-op policy denial' } default { 'no-op' } }
                $json = Get-FixtureSnapshotExport $export
                if ($Mode -ceq 'D11 contradictory output') {
                    $plan = Read-OwnerJson $json
                    $plan.output_changes = @{ reviewed = @{ actions = @('no-op'); before = 'old'; after = 'new' } }
                    $json = ConvertTo-Json $plan -Depth 25 -Compress
                }
                return @{ ExitCode = 0; Output = $json }
            }
            default { throw 'Unexpected Terraform operation.' }
        }
    }

    $arguments = @{ Context = $context; Clearance = $clearance; Exclusivity = $exclusion; CurrentConversation = $Apply.Conversation
        RecoveryCopies = $RecoveryCopies; RecoveryPath = $recovery; ReconciliationContext = $ReconciliationContext; Files = $Files }
    if ($Mode -ceq 'journal capacity') { Fill-FixtureOwnerJournal $journalPath 260 }
    $before = [IO.File]::ReadAllText($journalPath)
    $review = $null
    $verified = Invoke-BootstrapMigration @arguments -Evidence ([ref]$review)
    if ($verified -cne 'Bootstrap migration: first-use evidence verified for private review; no attempt recorded.' -or
        !$review.ReviewDigest -or $review.ApplyId -cne $Apply.Id -or $review.Revision -cne $Apply.Revision -or
        $review.ExpectedSerial -ne ($source.serial + 1L) -or $run.Launch -or $run.Mutations -or [IO.File]::Exists($recovery) -or
        [IO.File]::ReadAllText($journalPath) -cne $before) { throw 'Migration review did not remain read-only or select the applied source.' }

    $context.FileInventoryDigest = $exclusion.Context.FileInventoryDigest = $review.ReviewDigest
    $run.Reviewing = $false
    $approval.Context = $context.Clone()
    $arguments.Approval = $approval
    $holder = $null
    switch -Wildcard ($Mode) {
        'omit *' { $approval.MigrationEffects.Remove($Mode.Substring(5)) }
        'wrong clearance' { $clearance.ToolingRevision = 'B' * 64 }
        'wrong conversation' { $approval.Conversation = 'different' }
        'withdrawn authority' { $approval.Status = 'withdrawn' }
        'wrong reviewed absence' { $context.TargetEvidence = $approval.Context.TargetEvidence = $exclusion.Context.TargetEvidence = 'present' }
        'local migration destination' { $context.Target = $approval.Context.Target = $exclusion.Context.Target = $primary }
        'wrong migration source' { $context.Source = $approval.Context.Source = $exclusion.Context.Source = $backup }
        'wrong review digest' { $context.FileInventoryDigest = $approval.Context.FileInventoryDigest = $exclusion.Context.FileInventoryDigest = 'C' * 64 }
        'competing holder' { $holder = Open-OwnerOperationJournal $Apply.Root }
        'wrong checkout workspace' { [IO.File]::WriteAllText((Join-Path $Apply.Root '.terraform/environment'),'other') }
        'changed backup' { [IO.File]::AppendAllText($backup,' ') }
        'malformed primary' { [IO.File]::WriteAllText($primary,'{fixture-private malformed') }
        'absent primary' { [IO.File]::Delete($primary) }
        'oversized primary' { [IO.File]::WriteAllText($primary,(' ' * (16MB + 1))) }
        'serial overflow' { [IO.File]::WriteAllText($primary,$body.Replace('"serial":1','"serial":9223372036854775807')) }
        'occupied destination' { Write-FixtureMigrationVersion $body }
        'historical destination' { Write-FixtureMigrationVersion '' -Historical }
        'protected path occupied' { [IO.File]::WriteAllText($recovery,'fixture-private existing evidence') }
        'linked recovery destination' { $null = New-Item -ItemType HardLink -Path $recovery -Target $primary }
        'previously established' {
            $scope = Get-OwnerOperationFingerprint $context.Target.ToUpperInvariant()
            [IO.File]::AppendAllText($journalPath,"operation bootstrap-migration $scope $([guid]::NewGuid()) $([DateTimeOffset]::UtcNow.Ticks)`n")
        }
        'changed journal' { [IO.File]::AppendAllText($journalPath,"native-plan $('F' * 64)`n") }
        'wrong Terraform version' { $fixtureVersion = '1.14.8' }
        'ARM snapshot override' { $env:ARM_SNAPSHOT = 'true' }
    }
    $remoteBefore = $run.Mutations
    $localBefore = @(foreach ($path in $primary,$backup,$recovery,$override,$metadata) {
        if ([IO.File]::Exists($path)) { (Get-FileHash -LiteralPath $path).Hash } else { 'absent' }
    })
    if (!$holder) { $before = [IO.File]::ReadAllText($journalPath) }
    if ($Mode -ceq 'first run') {
        $journal = Open-OwnerOperationJournal $Apply.Root
        try {
            $expected = (Read-BootstrapApplyJournal $journal).JournalDigest
            $refusal = try {
                Start-OwnerOperationAttempt $journal $approval $clearance $exclusion $procedure $context $Apply.Conversation @{ Owner = $owner }
                ''
            } catch { $_.Exception.Message }
            if ($refusal -cne 'A dedicated procedure is required.' -or (Read-BootstrapApplyJournal $journal $approval).JournalDigest -cne $expected) {
                throw 'Generic start claimed migration authority.'
            }
        }
        finally { $journal.Dispose() }
    }
    if ($Mode -ceq 'journal capacity') {
        $available = 1MB - [IO.FileInfo]::new($journalPath).Length
        $claimSize = "operation bootstrap-migration $('A' * 64) $($approval.Id) $([DateTimeOffset]::UtcNow.Ticks) reviewed:$($review.ReviewDigest)`n".Length
        $receiptSize = "result succeeded $([DateTimeOffset]::UtcNow.Ticks) migrated:$($review.ApplyId) $($review.Revision) $($review.ExpectedSerial) $('A' * 28) `"fixture7`" $('A' * 64) $('A' * 64)`n".Length
        if ($available -lt $claimSize -or $available -ge ($claimSize + $receiptSize)) { throw 'Fixture is not at the claim-only boundary.' }
    }
    try {
        $result = $directoryPath = $null
        $outcome = @(Invoke-BootstrapMigration @arguments -Evidence ([ref]$result) -PrivateDirectory ([ref]$directoryPath) *>&1)
    }
    finally {
        if ($holder) { $holder.Dispose() }
        if ($Mode -ceq 'ARM snapshot override') { Remove-Item Env:ARM_SNAPSHOT }
    }
    $after = [IO.File]::ReadAllText($journalPath)
    if ($outcome.Count -ne 1 -or !$after.StartsWith($before,[StringComparison]::Ordinal) -or $run.GitHub) {
        throw 'Migration leaked evidence, changed original history, or attempted deployment approval.'
    }
    $success = $Mode -cin 'first run','prepared restart','metadata version variation'
    $preflightRefusal = $Mode -clike 'omit *' -or $Mode -cin 'wrong clearance','wrong conversation','withdrawn authority','competing holder',
        'wrong reviewed absence','wrong review digest','local migration destination','wrong migration source','journal capacity',
        'wrong checkout workspace','changed backup','malformed primary','absent primary','oversized primary','serial overflow','occupied destination',
        'historical destination','protected path occupied','linked recovery destination','previously established','changed journal','wrong Terraform version',
        'ARM snapshot override','wrong absence error','snapshot history','other workspace','insufficient history visibility'
    $localAfter = @(foreach ($path in $primary,$backup,$recovery,$override,$metadata) {
        if ([IO.File]::Exists($path)) { (Get-FileHash -LiteralPath $path).Hash } else { 'absent' }
    })
    if ($preflightRefusal) {
        if ($outcome[0] -cne 'Bootstrap migration: incomplete verification. No migration started.' -or $run.Launch -or $result -or
            $run.Mutations -ne $remoteBefore -or $after -cne $before -or ($localBefore -join ' ') -cne ($localAfter -join ' ')) {
            throw 'Failed preflight changed the checkout, destination or journal.'
        }
        return
    }

    if ($run.Launch -ne 1 -or $localAfter[0] -cne $localBefore[0] -or $localAfter[1] -cne $localBefore[1] -or
        $localAfter[2] -cne $localBefore[0] -or $localAfter[3] -cne 'absent') { throw 'Migration changed or lost the verified copies.' }
    $journal = Open-OwnerOperationJournal $Apply.Root
    try {
        $persisted = Read-BootstrapApplyJournal $journal
        if ($success) {
            $resolved = Read-BootstrapSnapshotSourceProof $journal $context
            if ($resolved.Id -cne $Apply.Id -or $resolved.Revision -cne $Apply.Revision -or
                !(Test-OwnerJsonEqual $resolved.Migration $persisted.VerifiedMigration)) { throw 'Ordinary snapshot lost the applied revision or remote receipt.' }
        }
    }
    finally { $journal.Dispose() }
    $proof = if ($persisted.AppliedBootstrap) { $persisted.AppliedBootstrap } else { $persisted.ReconciledBootstrap }
    if ($proof.Id -cne $Apply.Id -or $proof.Serial -ne $source.serial -or $proof.Revision -cne $Apply.Revision) {
        throw 'Migration changed the original apply provenance.'
    }
    if ($success) {
        $currentVersion = [IO.File]::ReadAllText($liveVersion)
        $currentPath = Join-Path $remoteDir $currentVersion.Replace(':','-')
        $remote = Read-OwnerState ([IO.File]::ReadAllText("$currentPath.state"))
        $receipt = Read-OwnerJson ([IO.File]::ReadAllText("$currentPath.json"))
        if ($outcome[0] -cne 'Bootstrap migration: verified.' -or $run.Confirmed -ne 1 -or $run.Policy -ne 1 -or $run.Leased -or
            $run.Head -lt 6 -or $result.Version -cne $currentVersion -or $result.ETag -cne $receipt.ETag -or
            $result.Digest -cne (Get-SnapshotFileDigest "$currentPath.state") -or !(Test-OwnerJsonEqual $persisted.VerifiedMigration $result) -or
            (Get-SnapshotFileDigest (Join-Path $directoryPath 'terraform.tfstate')) -cne $result.Digest -or
            $remote.lineage -cne $source.lineage -or $remote.serial -ne ($source.serial + 1L) -or
            !(Test-OwnerJsonEqual $source.resources $remote.resources) -or !(Test-OwnerJsonEqual $source.outputs $remote.outputs)) {
            throw 'Migration did not persist and reread the exact clean outcome.'
        }
    }
    else {
        $didNotConfirm = @('interrupted after zero-byte creation','interrupted after empty initialization','zero exit without prompt',
            'unexpected prompt','confirmation lease mismatch','zero-byte write missing at confirmation','empty-state write missing at confirmation',
            'expired confirmation transport','diagnosis remote read denied','diagnosis current listing mismatch')
        $diagnosis = if ($Mode -cin 'diagnosis remote read denied','diagnosis current listing mismatch','unverifiable lease') { ' Read-only diagnosis incomplete.' }
        if ($outcome[0] -cne "Bootstrap migration: outcome unresolved.$diagnosis Preserve recovery evidence; no retry or sign-off." -or $result -or
            !$persisted.Pending -or $persisted.VerifiedMigration -or $persisted.Id -cne $approval.Id -or
            ($inspectionReads -join ',') -cne 'primary,metadata,recovery,backup' -or $calls[-3] -cne 'get' -or $calls[-2] -cne 'head' -or
            $calls[-1] -cne 'list' -or $run.Confirmed -ne [int]($Mode -cnotin $didNotConfirm)) {
            throw 'Unverified migration outcome was not inspected and left pending.'
        }
        if ($Mode -clike '* write missing at confirmation') {
            $version = [IO.File]::ReadAllText($liveVersion).Replace(':','-')
            $remoteState = Read-OwnerState ([IO.File]::ReadAllText((Join-Path $remoteDir "$version.state")))
            if ($run.MissingWriteListings -ne 2 -or $run.Mutations -ne 5 -or $remoteState.lineage -cne $reviewer -or $remoteState.serial -ne 1L) {
                throw 'Incomplete pre-confirmation history allowed a copy or changed the initialization evidence.'
            }
        }
        if ($Mode -ceq 'version changes before plan') {
            if ($run.StalePrePlan -ne 1 -or $run.Head -ne 2 -or $calls.Contains('plan') -or $run.Policy -or !$directoryPath -or
                [IO.FileInfo]::new((Join-Path $directoryPath 'inspection.tfplan')).Length -ne 0) {
                throw 'The stale mandatory pre-plan read did not stop Terraform planning.'
            }
        }
        $statePaths = @(Get-ChildItem -LiteralPath $remoteDir -File | Select-Object -ExpandProperty FullName)
        $remoteDigests = @(foreach ($path in $statePaths) { Get-SnapshotFileDigest $path })
        $approval.Id = [guid]::NewGuid().ToString()
        $arguments.RecoveryPath = Join-Path $private "migration-$($approval.Id).tfstate"
        $replay = Invoke-BootstrapMigration @arguments
        $snapshot = Get-FixtureSnapshotInspection $Apply ([Text.Encoding]::UTF8.GetBytes($body))
        $snapshot.Context.Backend = $snapshot.Exclusivity.Context.Backend = 'remote'
        $snapshot.Context.Target = $snapshot.Exclusivity.Context.Target = $context.Target
        $requestsBefore = $calls.Count
        $rollout = Invoke-BootstrapSnapshotCheck @snapshot
        if ($replay -cne 'Bootstrap migration: incomplete verification. No migration started.' -or $run.Launch -ne 1 -or
            $rollout -cne 'Bootstrap snapshot check: incomplete verification. Fresh verification required; no approval or sign-off.' -or
            $calls.Count -ne $requestsBefore -or [IO.File]::ReadAllText($journalPath) -cne $after -or
            (Get-SnapshotFileDigest $primary) -cne $context.SourceEvidence -or (Get-SnapshotFileDigest $recovery) -cne $context.SourceEvidence -or
            @(Get-ChildItem -LiteralPath $remoteDir -File).Count -ne $statePaths.Count -or
            ((@(foreach ($path in $statePaths) { Get-SnapshotFileDigest $path })) -join ' ') -cne ($remoteDigests -join ' ')) {
            throw 'Pending migration allowed retry or rollout, or evidence was lost.'
        }
    }
}

foreach ($mode in 'first run','metadata version variation','omit FirstUse','omit SourceLock','omit ZeroByteCreation','omit EmptyStateInitialization',
    'omit LeaseAcquisition','omit LeaseRelease','omit LeaseMetadataWrites','omit ConfirmedCopy','wrong clearance','wrong conversation',
    'withdrawn authority','competing holder','wrong reviewed absence','wrong review digest','local migration destination','wrong migration source','journal capacity',
    'wrong checkout workspace','changed backup','malformed primary','absent primary','oversized primary',
    'serial overflow','occupied destination','historical destination','protected path occupied','linked recovery destination',
    'previously established','changed journal','wrong Terraform version','ARM snapshot override','wrong absence error','snapshot history',
    'other workspace','insufficient history visibility','interrupted after zero-byte creation','interrupted after empty initialization',
    'zero exit without prompt','unexpected prompt','confirmation lease mismatch','zero-byte write missing at confirmation','empty-state write missing at confirmation',
    'expired confirmation transport','diagnosis remote read denied','diagnosis current listing mismatch','repeated prompt','wrong serial','wrong lineage','wrong resource inventory',
    'wrong grant inventory','wrong output inventory','wrong backend readback','wrong workspace readback','unexplained history','missing pre-copy version',
    'unreadable version','historical expected version only','outstanding lease','unverifiable lease','version changes before plan',
    'etag changes after plan','version changes during policy','etag changes during policy','lease lost at final check','D11 denied','D11 drift','D11 contradictory output') {
    Test-Case "guarded bootstrap migration $mode" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-guarded-migration-')
        try {
            $apply = (Initialize-FixtureApplyCheckout $dir.FullName local -MigrationBackend).Approval
            $journalPath = Join-Path $dir.FullName 'private/bootstrap-attempts'
            function Get-BootstrapApplyJournalPath { $journalPath }
            $body = ConvertTo-Json (Get-BootstrapFixtureState) -Depth 30 -Compress
            [IO.File]::WriteAllText($apply.StateTarget,$body)
            [IO.File]::WriteAllText((Join-Path $apply.Root 'terraform.tfstate.backup'),$body)
            $prepared = Get-BootstrapPreparedEvidence (Get-BootstrapApplyCheckout $apply.Checkout $apply.Revision) $owner
            $scope = Get-OwnerLocalApplyScope $apply.StateTarget $owner
            $journal = Open-OwnerOperationJournal $apply.Root
            try {
                Write-BootstrapApplyJournal $journal "claim $('A' * 64) $($apply.Id) $([DateTimeOffset]::UtcNow.Ticks) local:$scope"
                Complete-OwnerOperationAttempt $journal $apply.Id succeeded @{
                    Revision = $apply.Revision; TargetScope = Get-BootstrapAppliedTargetScope $owner; Lineage = $prepared.State.lineage
                    Serial = $prepared.State.serial; PreparedDigest = $prepared.Digest
                }
            }
            finally { $journal.Dispose() }
            Assert-FixtureGuardedBootstrapMigration $apply $dir.FullName $mode
        }
        finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
    }
}
