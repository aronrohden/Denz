#Requires -Version 7.4

foreach ($mode in 'migrated','restored','preview only','no preview','wrong clearance','wrong tooling','wrong conversation','other operation',
    'withdrawn','exclusive lost','wrong owner','competing journal','missing inventory','linked external copy','unknown historical copy',
    'changed export','changed external','version changed','ETag changed','contents changed','listing endpoint','listing container','listing prefix',
    'listing marker','listing sibling','listing properties','listing ETag','listing length','listing version','drift','policy failure',
    'contradictory no-op','plan replaced after policy','private export replaced after policy',
    'unverified apply','partial deletion','withdrawal after deletion','clearance after deletion','exclusivity after deletion',
    'version after deletion','new copy after deletion','history changes before protected removal','contents after deletion',
    'partial deletion omitted location','partial deletion omitted empty location','nested repository metadata','retained inspection copies','unrelated snapshot state',
    'malformed snapshot state','unbound dev snapshot state','listing direct text','case-sensitive inventory','trailing space state',
    'trailing dot plan','trailing dot state','forged dev source','source record after deletion',
    'renamed dev snapshot state','unreviewed journal-adjacent file','plan alternate stream','directory alternate stream',
    'alternate stream immediately before deletion','unreviewed file at final scan','alternate stream at final scan','installed provider package',
    'competing writer during deletion','preexisting writer during deletion','changed contents immediately before deletion','new file during final remote check') {
    Test-Case "bootstrap cleanup $mode" -AllowSkip:($mode -ceq 'case-sensitive inventory') -Check {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-cleanup-')
        $blocked = $journal = $rawPath = $null
        try {
            $apply = (Initialize-FixtureApplyCheckout $dir.FullName remote).Approval
            $private = Join-Path $dir.FullName 'private'
            $external = [IO.Directory]::CreateDirectory((Join-Path $dir.FullName 'external')).FullName
            $journalPath = Join-Path $private 'bootstrap-attempts'
            function Get-BootstrapApplyJournalPath { $journalPath }
            $metadata = Join-Path $apply.Root '.terraform/terraform.tfstate'
            $workspace = Join-Path $apply.Root '.terraform/environment'
            [IO.File]::WriteAllText($workspace,'default')
            $savedMetadata = [IO.File]::ReadAllText($metadata)
            $primary = Join-Path $apply.Root 'terraform.tfstate'
            $backup = "$primary.backup"
            $planPath = Join-Path $apply.Root 'original.tfplan'
            $externalCopy = Join-Path $external 'historical-checkpoint'
            $firstDeletion = Join-Path $external 'a-first.tfplan'
            $blockedDeletion = Join-Path $external 'b-next.tfplan'
            $crash = Join-Path $apply.Root 'crash.log'
            $rawExport = Join-Path $private "plan-$([guid]::NewGuid()).json"
            $streamName = 'extra.tfstate'
            $lateFile = Join-Path $external 'late-checkpoint.json'
            $lateState = Join-Path $external 'late.tfstate'
            $gate = Join-Path $dir.FullName 'deployment'
            [IO.File]::WriteAllText($gate,'pending')
            $state = Get-BootstrapFixtureState
            $state.terraform_version = '1.14.9'
            $originalState = ConvertTo-Json $state -Compress -Depth 30
            $state.serial = 2L
            $migratedState = ConvertTo-Json $state -Compress -Depth 30
            $state.serial = 0L
            $historicalState = ConvertTo-Json $state -Compress -Depth 30
            $devState = ConvertTo-Json -Compress @{ version = 4; serial = 1; lineage = [guid]::NewGuid().ToString(); resources = @(); outputs = @{} }
            $migrationId = [guid]::NewGuid().ToString()
            $rollbackId = [guid]::NewGuid().ToString()
            $originalId = [guid]::NewGuid().ToString()
            $reconciliationId = [guid]::NewGuid().ToString()
            $migrationCopy = Join-Path $private "migration-$migrationId.tfstate"
            $rollback = Join-Path $private "rollback-$rollbackId.tfstate"
            $restored = $mode -ceq 'restored'
            $fixtures = @{ $primary = $originalState; $backup = $historicalState; $externalCopy = $historicalState
                $migrationCopy = $originalState; $planPath = 'fixture-private saved plan'; $crash = 'fixture-private crash'
                $rawExport = 'fixture-private originally reviewed export'; $firstDeletion = 'fixture-private first plan'; $blockedDeletion = 'fixture-private next plan' }
            if ($restored) { $fixtures[$rollback] = $migratedState }
            if ($mode -cin 'retained inspection copies','unrelated snapshot state','malformed snapshot state','unbound dev snapshot state','forged dev source') {
                $retained = [IO.Directory]::CreateDirectory((Join-Path $private ('snapshot-' + [guid]::NewGuid().ToString('N')))).FullName
                $retainedPath = Join-Path $retained 'terraform.tfstate'
                $fixtures[$retainedPath] = switch ($mode) {
                    'retained inspection copies' { $historicalState }
                    'unrelated snapshot state' { $historicalState.Replace($state.lineage,[guid]::NewGuid().ToString()) }
                    'malformed snapshot state' { 'fixture-private invalid state document' }
                    'unbound dev snapshot state' { $devState }
                    'forged dev source' { $devState }
                }
                if ($mode -cin 'malformed snapshot state','forged dev source') {
                    $fixtures[(Join-Path $retained 'inspection-source.json')] = ConvertTo-Json -Compress @{
                        Path = $retainedPath; Target = "$stateOrigin/tfstate-dev/dev.tfstate"; Digest = Get-OwnerOperationFingerprint $fixtures[$retainedPath]
                    }
                }
            }
            $files = @{}
            foreach ($path in $fixtures.Keys) {
                [IO.File]::WriteAllText($path,$fixtures[$path])
                $files[$path] = @{ Digest = Get-SnapshotFileDigest $path; Provenance = 'Reviewed fixture custody for ' + [IO.Path]::GetFileName($path) }
            }
            $copies = @{ $externalCopy = $files[$externalCopy].Digest }
            $remotePath = Join-Path $dir.FullName 'current.blob'
            $earlierPath = Join-Path $dir.FullName 'historical.blob'
            $body = if ($restored) { $historicalState } else { $migratedState }
            [IO.File]::WriteAllText($remotePath,$body)
            [IO.File]::WriteAllText($earlierPath,$migratedState)
            $bytes = [IO.File]::ReadAllBytes($remotePath)
            $version = if ($restored) { '2026-12-21T12:00:01.0000000Z' } else { $apply.StateVersion }
            $tag = if ($restored) { 'restored' } else { 'stable' }
            $historicalVersion = '2026-12-21T11:00:00.0000000Z'
            $expectedListing = @(@{ Version = $historicalVersion; Current = ''; Deleted = ''; ETag = '"historical"'; Length = [IO.FileInfo]::new($earlierPath).Length },
                @{ Version = $version; Current = 'true'; Deleted = ''; ETag = '"' + $tag + '"'; Length = [long]$bytes.Length })
            $historyDigest = Get-BootstrapRecoveryHistoryDigest $expectedListing
            $ordinary = Get-FixtureSnapshotInspection $apply $bytes @{}
            $ordinary.Context.TargetEvidence = $ordinary.Exclusivity.Context.TargetEvidence = '"' + $tag + '" ' + $version
            $ordinary.ExpectedState.Serial = if ($restored) { 0L } else { 2L }
            $context = $ordinary.Context.Clone()
            $context.Remove('FileInventoryDigest')
            $stateScope = Get-OwnerOperationFingerprint $context.Target.ToUpperInvariant()
            $ownerScope = Get-BootstrapAppliedTargetScope $owner
            $tooling = Get-OwnerToolingRevision
            $journal = Open-OwnerOperationJournal $apply.Root
            if ($mode -ceq 'malformed snapshot state') {
                # A matching journal receipt must never bypass state parsing.
                Write-SnapshotSourceJournal $journal $retained $files[(Join-Path $retained 'inspection-source.json')].Digest
            }
            if ($mode -cne 'unverified apply') {
                $ticks = [DateTimeOffset]::UtcNow.Ticks
                Write-BootstrapApplyJournal $journal "claim $($files[$planPath].Digest) $originalId $ticks local:$('A' * 64)"
                Write-BootstrapApplyJournal $journal "result succeeded $ticks"
                $originalDigest = (Read-BootstrapApplyJournal $journal).JournalDigest
                Write-BootstrapApplyJournal $journal "reconcile $reconciliationId $ticks $originalId $originalDigest $('B' * 64)"
                Write-BootstrapApplyJournal $journal "result succeeded $ticks reconciled:$($apply.Revision) $ownerScope $owner 1 $('C' * 64)"
                Write-BootstrapApplyJournal $journal "operation bootstrap-migration $stateScope $migrationId $ticks reviewed:$('D' * 64)"
                $migrationDigest = Get-OwnerOperationFingerprint $migratedState
                Write-BootstrapApplyJournal $journal "result succeeded $ticks migrated:$originalId $($apply.Revision) 2 $($apply.StateVersion) $($apply.StateETag) $migrationDigest $('E' * 64)"
                if ($restored) {
                    $local = Get-BootstrapRecoveryLocalEvidence $context $copies
                    Write-BootstrapApplyJournal $journal "operation state-recovery $stateScope $rollbackId $ticks reviewed:$('F' * 64)"
                    Write-BootstrapApplyJournal $journal "restore-readback $ticks $originalId $($apply.Revision) $ownerScope $owner 1 0 $version `"$tag`" $($context.SourceEvidence) $historyDigest $local $($files[$rollback].Digest) $('A' * 64)"
                    Write-BootstrapApplyJournal $journal "result succeeded $ticks recovered"
                }
            }
            $original = Read-BootstrapApplyJournal $journal
            $journal.Dispose()
            $journal = $null
            $originalText = [IO.File]::ReadAllText($journalPath)
            $exclusivity = @{ Status = 'verified exclusive'; Procedure = 'state cleanup'; Conversation = $apply.Conversation; Context = $context.Clone() }
            $clearance = @{ Status = 'independently cleared'; Procedure = 'state cleanup'; ToolingRevision = $tooling }
            $call = @{ Context = $context; Clearance = $clearance; SnapshotClearance = $ordinary.Clearance; Exclusivity = $exclusivity
                CurrentConversation = $apply.Conversation; AttemptId = [guid]::NewGuid().ToString(); ExpectedState = $ordinary.ExpectedState
                Files = $files; RecoveryCopies = $copies; ExternalDirectories = @($external) }
            if ($mode -ceq 'partial deletion omitted empty location') {
                $call.ExternalDirectories += [IO.Directory]::CreateDirectory((Join-Path $dir.FullName 'empty-reviewed')).FullName
            }
            $runs = @{ Mode = $mode; Phase = 'preview'; Plans = 0; Shows = 0; Gh = 0; Reads = 0; Removed = [Collections.Generic.List[string]]::new() }
            $removeFile = ${function:Remove-BootstrapCleanupFile}
            $confirmStreams = ${function:Confirm-BootstrapCleanupFileStreams}
            function Confirm-BootstrapCleanupFileStreams {
                param($File,$Path)
                & $confirmStreams $File $Path
                if ($mode -ceq 'competing writer during deletion' -and $Path -ceq $firstDeletion) {
                    foreach ($target in $Path,"${Path}:$streamName") {
                        $runs.WriterAttempts++
                        try {
                            $writer = [IO.File]::Open($target,[IO.FileMode]::OpenOrCreate,[IO.FileAccess]::Write,
                                [IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete)
                            $runs.WriterSucceeded++
                            try { $writer.Write([Text.Encoding]::UTF8.GetBytes($historicalState)) }
                            finally { $writer.Dispose() }
                        }
                        catch [IO.IOException],[UnauthorizedAccessException] { $runs.WriterDenied++ }
                    }
                    try { [IO.File]::Move($Path,"$Path.renamed"); $runs.WriterSucceeded++ }
                    catch [IO.IOException],[UnauthorizedAccessException] { $runs.RenameDenied = $true }
                }
            }
            function Remove-BootstrapCleanupFile {
                param($Path,$Digest)
                try { $competitor = Open-OwnerOperationJournal $context.Root }
                catch [IO.IOException] { $competitor = $null }
                if ($competitor) { $competitor.Dispose(); throw 'Cleanup released exclusive journal before deletion.' }
                if ($mode -ceq 'alternate stream immediately before deletion' -and $Path -ceq $firstDeletion) {
                    Set-Content -LiteralPath $Path -Stream $streamName -Value $historicalState -NoNewline
                }
                if ($mode -ceq 'changed contents immediately before deletion' -and $Path -ceq $firstDeletion) {
                    [IO.File]::WriteAllText($Path,$historicalState)
                }
                $writer = $null
                if ($mode -ceq 'preexisting writer during deletion' -and $Path -ceq $firstDeletion) {
                    $writer = [IO.File]::Open($Path,[IO.FileMode]::Open,[IO.FileAccess]::ReadWrite,[IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete)
                }
                try { & $removeFile $Path $Digest }
                finally { if ($writer) { $writer.Dispose() } }
                $runs.Removed.Add($Path)
                if ($Path -ceq $migrationCopy) {
                    if ($mode -ceq 'unreviewed file at final scan') { [IO.File]::WriteAllText($lateFile,$historicalState) }
                    if ($mode -ceq 'alternate stream at final scan') {
                        Set-Content -LiteralPath $external -Stream $streamName -Value $historicalState -NoNewline
                    }
                }
            }
            function gh { $runs.Gh++; throw 'Unexpected GitHub call.' }
            function Read-GitHubEvidence { gh }
            function Connect-Owner { Get-FixtureOwnerTransport $(if ($runs.Mode -ceq 'wrong owner') { $reviewer } else { $owner }) }
            function Assert-StateStorageAccount { param($Transport) if ($Transport.Owner -cne $owner) { throw 'Wrong storage owner.' } }
            function Get-OwnerToken { 'fixture-token' }
            function Send-OwnerRequest {
                param($Transport,$Url,$Method = 'GET',[switch]$StateBytes,$Headers,$Body)
                $runs.Reads++
                if ($Transport.Owner -cne $owner -or $Method -cnotin 'GET','HEAD' -or $Headers -or $Body) { throw 'Unexpected cleanup transport.' }
                if ($runs.Phase -cne 'ordinary' -and (!$Transport.ReadOnly -or $Transport.InspectionKey -cne 'bootstrap')) { throw 'Cleanup used unscoped transport.' }
                $versionId = $version
                $etag = '"' + $tag + '"'
                $data = [IO.File]::ReadAllBytes($remotePath)
                if ($mode -ceq 'new file during final remote check' -and $runs.Phase -ceq 'approve' -and $Method -ceq 'HEAD' -and
                    $runs.Removed.Count -and $runs.Removed[-1] -ceq $migrationCopy) {
                    $runs.FinalHeads++
                    if ($runs.FinalHeads -eq 2) { [IO.File]::WriteAllText($lateState,$historicalState) }
                }
                if ($runs.Phase -ceq 'preview' -and $Method -ceq 'HEAD' -and $runs.Shows -and !$runs.Swapped -and
                    $runs.Mode -cin 'plan replaced after policy','private export replaced after policy') {
                    $artifacts = if ($runs.Mode -ceq 'plan replaced after policy') { @(Get-ChildItem -LiteralPath $runs.Work -Filter 'inspection.tfplan') }
                    else { @(Get-ChildItem -LiteralPath $runs.Work -Filter 'plan-*.json') }
                    if ($artifacts.Count -ne 1) { throw 'Expected one inspection file to replace.' }
                    if ($runs.Mode -ceq 'plan replaced after policy') { [IO.File]::AppendAllText($artifacts[0].FullName,'different') }
                    else { [IO.File]::WriteAllText($artifacts[0].FullName,'{"applyable":true}') }
                    $runs.Swapped = $true
                }
                if ($runs.Phase -ceq 'approve') {
                    if ($runs.Mode -ceq 'version changed' -or ($runs.Mode -ceq 'version after deletion' -and $runs.Removed.Count)) {
                        $versionId = '2026-12-21T12:00:02.0000000Z'
                    }
                    if ($runs.Mode -ceq 'ETag changed') { $etag = '"different"' }
                    if ($runs.Mode -ceq 'contents changed' -or ($runs.Mode -ceq 'contents after deletion' -and $runs.Removed.Count)) {
                        $candidate = [Text.Encoding]::UTF8.GetString($data).Replace('1.14.9','1.14.8')
                        $data = [Text.Encoding]::UTF8.GetBytes($candidate)
                        $runs.ContentMutated = $data.Length -eq $bytes.Length -and (Read-OwnerState $candidate).terraform_version -ceq '1.14.8'
                    }
                    if ($Method -ceq 'HEAD' -and $runs.Removed.Count -eq 1) {
                        switch ($runs.Mode) {
                            'withdrawal after deletion' { $approval.Status = 'withdrawn' }
                            'clearance after deletion' { $clearance.ToolingRevision = 'b' * 64 }
                            'exclusivity after deletion' { $exclusivity.Status = 'unverified' }
                            'new copy after deletion' { [IO.File]::WriteAllText((Join-Path $external 'new.tfstate'),$historicalState) }
                            'source record after deletion' {
                                if (!$runs.SourceChanged) {
                                    [IO.File]::AppendAllText($devSourcePath,' ')
                                    $runs.SourceChanged = $true
                                }
                            }
                        }
                    }
                }
                $listPrefix = "$stateOrigin/tfstate-bootstrap`?restype=container&comp=list&prefix=bootstrap.tfstate&include="
                if ($Url -cin ($listPrefix + 'versions%2Cdeleted%2Csnapshots%2Cuncommittedblobs'),($listPrefix + 'versions,deleted')) {
                    $name = 'bootstrap.tfstate'
                    $endpoint = "$stateOrigin/"
                    $container = 'tfstate-bootstrap'
                    $prefix = $name
                    $extra = $nested = $directText = ''
                    $length = $data.Length
                    $listedVersion = $versionId
                    $listedTag = $etag
                    $historicalTag = if ($runs.Phase -ceq 'approve' -and $runs.Mode -ceq 'history changes before protected removal' -and
                        ![IO.File]::Exists($primary)) { 'changedhistory' } else { 'historical' }
                    switch ($runs.Mode) {
                        'listing endpoint' { $endpoint = 'https://other.invalid/' }
                        'listing container' { $container = 'tfstate-dev' }
                        'listing prefix' { $prefix = 'dev.tfstate' }
                        'listing marker' { $extra = '<Marker>other</Marker>' }
                        'listing sibling' { $extra = '<Blob><Name>bootstrap.tfstate</Name></Blob>' }
                        'listing properties' { $nested = "<Untrusted><VersionId>$historicalVersion</VersionId></Untrusted>" }
                        'listing direct text' { $directText = '<![CDATA[fixture-private unexpected blob text]]>' }
                        'listing ETag' { $listedTag = '"other"' }
                        'listing length' { $length++ }
                        'listing version' { $listedVersion = '2026-12-21T12:00:03.0000000Z' }
                    }
                    $xml = "<EnumerationResults ServiceEndpoint=`"$endpoint`" ContainerName=`"$container`"><Prefix>$prefix</Prefix><Blobs>" +
                        "<Blob><Name>$name</Name><VersionId>$historicalVersion</VersionId><Properties><Etag>$historicalTag</Etag><Content-Length>$($expectedListing[0].Length)</Content-Length></Properties></Blob>" +
                        "<Blob>$directText<Name>$name</Name><VersionId>$listedVersion</VersionId><IsCurrentVersion>true</IsCurrentVersion><Properties><Etag>$listedTag</Etag><Content-Length>$length</Content-Length>$nested</Properties></Blob>" +
                        "</Blobs>$extra<NextMarker/></EnumerationResults>"
                    return @{ Status = 200; Body = $xml }
                }
                if ($Url -cne $context.Target -or ($Method -ceq 'GET' -and !$StateBytes)) { throw 'Unexpected state read target.' }
                return @{ Status = 200; Length = [long]$data.Length; ETag = $etag; Bytes = $data; 'x-ms-version-id' = $versionId
                    'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available' }
            }
            function Invoke-SnapshotTerraform {
                param($Root,[string[]]$Arguments,[switch]$CaptureOutput)
                $statePath = Join-Path $Root 'terraform.tfstate'
                $plan = Join-Path $Root 'inspection.tfplan'
                if (!$Root.StartsWith((Join-Path $private 'snapshot-'),[StringComparison]::Ordinal) -or
                    [IO.File]::ReadAllText((Join-Path $Root 'backend.tf')) -cne $bootstrapLocalOverride -or
                    [IO.File]::ReadAllText($statePath) -cne $(if ($Root -ceq $runs.RetainedDev) { $devState } else { $body })) {
                    throw 'Cleanup used the wrong inspection root or state.'
                }
                $backend = @{ type = 'local'; config = @{ path = $null; workspace_dir = $null } }
                switch -CaseSensitive ($Arguments[0]) {
                    'version' { return @{ ExitCode = 0; Output = '{"terraform_version":"1.14.9"}' } }
                    'init' {
                        if (($Arguments -join ' ') -cne 'init -input=false -lockfile=readonly') { throw 'Unexpected snapshot initialization.' }
                        $null = [IO.Directory]::CreateDirectory((Join-Path $Root '.terraform'))
                        [IO.File]::WriteAllText((Join-Path $Root '.terraform/terraform.tfstate'),(ConvertTo-Json @{ backend = $backend; version = 3; terraform_version = '1.14.9' } -Depth 6))
                        if ($mode -ceq 'installed provider package') {
                            $package = [IO.Directory]::CreateDirectory((Join-Path $Root '.terraform/providers/registry.terraform.io/azure/azapi/2.14.0/windows_amd64'))
                            $runs.ProviderPath = Join-Path $package.FullName 'terraform-provider-azapi_v2.14.0.exe'
                            [IO.File]::WriteAllText($runs.ProviderPath,'fixture-private installed provider package')
                        }
                    }
                    'workspace' { return @{ ExitCode = 0; Output = 'default' } }
                    'plan' {
                        if (($Arguments -join '|') -cne "plan|-input=false|-lock=false|-refresh=true|-detailed-exitcode|-out=$plan") { throw 'Cleanup used a write-capable or interactive plan.' }
                        $runs.Plans++
                        $runs.Work = $Root
                        [IO.File]::Delete($plan)
                        Write-FixtureSavedPlan @{ Root = $Root; PlanPath = $plan } $backend default $body `
                            ([DateTimeOffset]::UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'",[Globalization.CultureInfo]::InvariantCulture)) -Isolated
                        return @{ ExitCode = $(if ($runs.Mode -ceq 'drift') { 2 } else { 0 }) }
                    }
                    'show' {
                        $runs.Shows++
                        $exportMode = if ($runs.Mode -ceq 'policy failure') { 'no-op policy denial' } elseif ($runs.Mode -ceq 'drift') { 'drift' } else { 'no-op' }
                        if ($runs.Mode -ceq 'contradictory no-op') {
                            $export = Read-OwnerJson (Get-FixtureSnapshotExport $exportMode)
                            $export.output_changes = @{ reviewed = @{ actions = @('no-op'); before = 'old'; after = 'new' } }
                            return @{ ExitCode = 0; Output = ConvertTo-Json $export -Compress -Depth 25 }
                        }
                        return @{ ExitCode = 0; Output = Get-FixtureSnapshotExport $exportMode }
                    }
                    default { throw 'Unexpected cleanup Terraform command.' }
                }
                return @{ ExitCode = 0 }
            }

            $refused = 'Bootstrap cleanup: incomplete verification. No removal started.'
            $unresolved = 'Bootstrap cleanup: unresolved. Stop and diagnose before a fresh review and approval.'
            $reviewVerdict = 'Bootstrap cleanup: verified review. Separate approval required.'
            $review = $snapshotDirectory = $null
            if ($mode -cin 'plan alternate stream','directory alternate stream') {
                $streamPath = if ($mode -ceq 'plan alternate stream') { $planPath } else { $external }
                Set-Content -LiteralPath $streamPath -Stream $streamName -Value $historicalState -NoNewline
            }
            if ($mode -ceq 'unreviewed journal-adjacent file') {
                $adjacent = [IO.Directory]::CreateDirectory((Join-Path $private 'other-private-work')).FullName
                $hidden = Join-Path $adjacent 'historical-checkpoint.json'
                [IO.File]::WriteAllText($hidden,$historicalState)
                $fixtures[$hidden] = $historicalState
            }
            if ($mode -cin 'retained inspection copies','source record after deletion','renamed dev snapshot state') {
                $journal = Open-OwnerOperationJournal $apply.Root
                $runs.RetainedDev = New-SnapshotWorkDirectory $journal @($apply.Checkout)
                $devSource = [IO.Directory]::CreateDirectory((Join-Path $dir.FullName 'dev-source')).FullName
                $null = [IO.Directory]::CreateDirectory((Join-Path $devSource 'env'))
                [IO.File]::Copy((Join-Path $apply.Root 'backend.tf'),(Join-Path $devSource 'backend.tf'))
                [IO.File]::Copy((Join-Path $apply.Root '.terraform.lock.hcl'),(Join-Path $devSource '.terraform.lock.hcl'))
                [IO.File]::WriteAllText((Join-Path $devSource 'env/dev.tfvars'),'location = "swedencentral"')
                $devDigest = Get-OwnerOperationFingerprint $devState
                $null = Initialize-IsolatedStatePlan $devSource @('backend.tf') $runs.RetainedDev @{ Target = "$stateOrigin/tfstate-dev/dev.tfstate"
                    Bytes = [Text.Encoding]::UTF8.GetBytes($devState); Digest = $devDigest } $journal -Dev
                $journal.Dispose()
                $journal = $null
                $devPath = Join-Path $runs.RetainedDev 'terraform.tfstate'
                if ($mode -ceq 'renamed dev snapshot state') {
                    $renamed = Join-Path $runs.RetainedDev 'historical-checkpoint.json'
                    [IO.File]::Move($devPath,$renamed)
                    $fixtures[$renamed] = $devState
                }
                else {
                    $files[$devPath] = @{ Digest = $devDigest; Provenance = 'Retained dev inspection capture' }
                    $fixtures[$devPath] = $devState
                }
                foreach ($name in 'backend.tf','.terraform.lock.hcl','dev.tfvars') {
                    $inputPath = Join-Path $runs.RetainedDev $name
                    $fixtures[$inputPath] = [IO.File]::ReadAllText($inputPath)
                    $files[$inputPath] = @{ Digest = Get-SnapshotFileDigest $inputPath; Provenance = 'Copied dev inspection input' }
                }
                $devSourcePath = Join-Path $runs.RetainedDev 'inspection-source.json'
                $fixtures[$devSourcePath] = [IO.File]::ReadAllText($devSourcePath)
                $devSourceDigest = Get-SnapshotFileDigest $devSourcePath
                $files[$devSourcePath] = @{ Digest = $devSourceDigest; Provenance = 'Retained dev inspection capture receipt' }
                $source = Read-OwnerJson $fixtures[$devSourcePath]
                if ($source.Path -cne $devPath -or $source.Digest -cne $devDigest -or $source.Target -cne "$stateOrigin/tfstate-dev/dev.tfstate") {
                    throw 'Dev inspection did not retain its exact capture binding.'
                }
            }
            if ($mode -ceq 'case-sensitive inventory') {
                $caseRoot = [IO.Directory]::CreateDirectory((Join-Path $external 'case-sensitive')).FullName
                $fsutil = Get-Command fsutil.exe -CommandType Application -ErrorAction SilentlyContinue
                if (!$fsutil) { return @{ SkipReason = 'fsutil.exe is unavailable' } }
                $attempt = @(& $fsutil.Source file setCaseSensitiveInfo $caseRoot enable *>&1)
                if ($LASTEXITCODE) {
                    return @{ SkipReason = "fsutil could not enable per-directory case sensitivity: $($attempt -join ' ')" }
                }
                foreach ($name in 'Retained','retained') {
                    $caseBranch = [IO.Directory]::CreateDirectory((Join-Path $caseRoot $name)).FullName
                    [IO.File]::WriteAllText((Join-Path $caseBranch 'historical.tfstate'),$historicalState)
                }
                $branches = @(Get-ChildItem -LiteralPath $caseRoot -Directory)
                if ($branches.Count -ne 2 -or $branches.Name -cnotcontains 'Retained' -or $branches.Name -cnotcontains 'retained') {
                    throw 'Fixture did not create two distinct case-sensitive directories.'
                }
                $retainedPath = Join-Path $branches[0].FullName 'historical.tfstate'
                $files[$retainedPath] = @{ Digest = Get-SnapshotFileDigest $retainedPath; Provenance = 'First tree only' }
                foreach ($branch in $branches) { $fixtures[(Join-Path $branch.FullName 'historical.tfstate')] = $historicalState }
            }
            if ($mode -clike 'trailing *') {
                $name = switch ($mode) {
                    'trailing space state' { 'historical.tfstate ' }
                    'trailing dot state' { 'historical.tfstate.' }
                    'trailing dot plan' { 'inspection.tfplan.' }
                }
                $folder = [IO.Directory]::CreateDirectory((Join-Path $apply.Root 'odd-names')).FullName
                $rawPath = '\\?\' + (Join-Path $folder $name)
                [IO.File]::WriteAllText($rawPath,$historicalState)
                if ((Get-ChildItem -LiteralPath $folder -Force).Name -cne $name) { throw 'Fixture path did not retain its exact name.' }
                if ($mode -ceq 'trailing dot state') {
                    $scan = @(try { Get-BootstrapCleanupPaths $apply.Root $private @($external) } catch { $_.Exception.Message })
                    if ($scan[-1] -cne 'Ambiguous entry in cleanup storage.') { throw 'Trailing-dot state name reached artifact classification.' }
                }
            }
            if ($mode -ceq 'nested repository metadata') {
                $gitDirectory = [IO.Directory]::CreateDirectory((Join-Path $external 'nested/.git')).FullName
                $hidden = Join-Path $gitDirectory 'historical.tfstate'
                [IO.File]::WriteAllText($hidden,$historicalState)
                $fixtures[$hidden] = $historicalState
            }
            if ($mode -ceq 'missing inventory') { $files.Remove($externalCopy) }
            if ($mode -ceq 'unknown historical copy') { [IO.File]::WriteAllText((Join-Path $external 'unreviewed.tfstate.old'),$historicalState) }
            if ($mode -ceq 'linked external copy') {
                $link = Join-Path $external 'linked.tfstate'
                $null = New-Item -ItemType HardLink -Path $link -Target $externalCopy
                $files[$link] = @{ Digest = $files[$externalCopy].Digest; Provenance = 'Fixture hard-link substitution' }
            }
            $approval = @{ Status = 'explicit'; Source = 'owner'; Procedure = 'state cleanup'; Conversation = $apply.Conversation
                Context = $context.Clone(); Id = $call.AttemptId }
            if ($mode -ceq 'no preview') {
                $context.FileInventoryDigest = 'A' * 64
                $approval.Context = $exclusivity.Context = $context.Clone()
                $output = @(Invoke-BootstrapCleanup @call -Approval $approval -Evidence ([ref]$review) *>&1)
            }
            else { $output = @(Invoke-BootstrapCleanup @call -Evidence ([ref]$review) -PrivateDirectory ([ref]$snapshotDirectory) *>&1) }
            if ($output.Count -ne 1 -or [IO.File]::ReadAllText($journalPath) -cne $originalText -or $runs.Removed.Count) { throw 'Read-only review removed evidence or claimed authority.' }
            $planRefusals = @('drift','policy failure','contradictory no-op','plan replaced after policy','private export replaced after policy')
            if ($mode -cin 'missing inventory','linked external copy','unknown historical copy','wrong owner','no preview','unverified apply',
                'nested repository metadata','unrelated snapshot state','malformed snapshot state','unbound dev snapshot state','forged dev source',
                'case-sensitive inventory','renamed dev snapshot state','unreviewed journal-adjacent file','plan alternate stream','directory alternate stream' -or
                $mode -clike 'trailing *' -or $mode -cin $planRefusals -or $mode -clike 'listing *') {
                if ($output[0] -cne $refused -or $review -or (($mode -cin $planRefusals) -and ($runs.Plans -ne 1 -or $runs.Shows -ne 1)) -or
                    ($mode -clike '* replaced after policy' -and !$runs.Swapped) -or
                    ($rawPath -and [IO.File]::ReadAllText($rawPath) -cne $historicalState) -or
                    ($streamPath -and (Get-Content -LiteralPath $streamPath -Stream $streamName -Raw) -cne $historicalState) -or
                    @($fixtures.Keys | Where-Object { [IO.File]::ReadAllText($_) -cne $fixtures[$_] }).Count -or
                    ($mode -clike 'listing *' -and (!$runs.Reads -or $runs.Plans))) { throw 'Unsafe review returned evidence or crossed its inspection boundary.' }
                return
            }
            $sourceNames = (Get-BootstrapApplyCheckout $apply.Checkout $apply.Revision).Sources + '.terraform.lock.hcl'
            $providerCount = if ($mode -ceq 'installed provider package') { 1 } else { 0 }
            if ($output[0] -cne $reviewVerdict -or !$review -or $runs.Plans -ne 1 -or $runs.Shows -ne 1 -or
                $review.Files.Count -ne ($fixtures.Count + 4 + $sourceNames.Count + $providerCount) -or
                ($providerCount -and $review.Files.Path -cnotcontains $runs.ProviderPath)) { throw "Cleanup review did not bind the complete clean snapshot: $output" }
            foreach ($file in $review.Files) { $files[$file.Path] = @{ Digest = $file.Digest; Provenance = $file.Provenance } }
            if ($mode -ceq 'preview only') { return }
            $context.FileInventoryDigest = $review.ReviewDigest
            $approval.Context = $exclusivity.Context = $context.Clone()
            switch ($mode) {
                'wrong clearance' { $clearance.Procedure = 'state recovery' }
                'wrong tooling' { $clearance.ToolingRevision = 'b' * 64 }
                'wrong conversation' { $approval.Conversation = 'another-conversation' }
                'other operation' { $approval.Procedure = 'state recovery' }
                'withdrawn' { $approval.Status = 'withdrawn' }
                'exclusive lost' { $exclusivity.Status = 'unverified' }
                'competing journal' { $journal = Open-OwnerOperationJournal $apply.Root }
                'changed export' { [IO.File]::AppendAllText(($review.Files | Where-Object { $_.Path -like "$snapshotDirectory\plan-*.json" }).Path,' ') }
                'changed external' { [IO.File]::AppendAllText($externalCopy,' ') }
            }
            $diagnosing = $mode -clike 'partial deletion*'
            if ($diagnosing) { $blocked = [IO.File]::Open($blockedDeletion,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read) }
            $runs.Phase = 'approve'
            $resultEvidence = 'placeholder'
            $output = @(Invoke-BootstrapCleanup @call -Approval $approval -Evidence ([ref]$resultEvidence) *>&1)
            if ($journal) { $journal.Dispose(); $journal = $null }
            if ($blocked) { $blocked.Dispose(); $blocked = $null }
            $after = [IO.File]::ReadAllText($journalPath)
            if ($output.Count -ne 1 -or $resultEvidence -or $runs.Plans -ne 1 -or $runs.Gh -or [IO.File]::ReadAllText($gate) -cne 'pending' -or
                [IO.File]::ReadAllText($remotePath) -cne $body -or [IO.File]::ReadAllText($earlierPath) -cne $migratedState -or
                [IO.File]::ReadAllText($metadata) -cne $savedMetadata -or [IO.File]::ReadAllText($workspace) -cne 'default') { throw 'Cleanup leaked evidence or changed preserved state.' }
            if ($mode -ceq 'alternate stream immediately before deletion') {
                if ($output[0] -cne $unresolved -or $runs.Removed.Count -or [IO.File]::ReadAllText($migrationCopy) -cne $originalState -or
                    [IO.File]::ReadAllText($firstDeletion) -cne $fixtures[$firstDeletion] -or
                    (Get-Content -LiteralPath $firstDeletion -Stream $streamName -Raw) -cne $historicalState -or
                    $after.Substring($originalText.Length) -cnotmatch '\Aoperation state-cleanup [^\n]+\n\z') {
                    throw 'A late alternate stream did not stop path deletion.'
                }
                return
            }
            if ($mode -cin 'preexisting writer during deletion','changed contents immediately before deletion') {
                $survivor = if ($mode -ceq 'preexisting writer during deletion') { $fixtures[$firstDeletion] } else { $historicalState }
                if ($output[0] -cne $unresolved -or $runs.Removed.Count -or [IO.File]::ReadAllText($firstDeletion) -cne $survivor -or
                    [IO.File]::ReadAllText($migrationCopy) -cne $originalState -or
                    $after.Substring($originalText.Length) -cnotmatch '\Aoperation state-cleanup [^\n]+\n\z') { throw 'Refused deletion did not preserve the held file.' }
                return
            }
            if ($mode -ceq 'new file during final remote check') {
                if ($output[0] -cne $unresolved -or $runs.FinalHeads -ne 2 -or [IO.File]::ReadAllText($lateState) -cne $historicalState -or
                    $runs.Removed.Count -ne $files.Count -or $after.Substring($originalText.Length) -cnotmatch '\Aoperation state-cleanup [^\n]+\n\z') {
                    throw 'A state file created during the final remote check escaped final hygiene.'
                }
                return
            }
            if ($mode -cin 'unreviewed file at final scan','alternate stream at final scan') {
                $lateContents = if ($mode -ceq 'unreviewed file at final scan') { [IO.File]::ReadAllText($lateFile) }
                else { Get-Content -LiteralPath $external -Stream $streamName -Raw }
                if ($output[0] -cne $unresolved -or $lateContents -cne $historicalState -or $runs.Removed.Count -ne $files.Count -or
                    $after.Substring($originalText.Length) -cnotmatch '\Aoperation state-cleanup [^\n]+\n\z') { throw 'Final scan accepted unreviewed content.' }
                return
            }
            if ($mode -ceq 'history changes before protected removal') {
                if ($output[0] -cne $unresolved -or $runs.Removed.Count -ne ($files.Count - 1) -or [IO.File]::Exists($primary) -or
                    [IO.File]::ReadAllText($migrationCopy) -cne $originalState -or
                    $after.Substring($originalText.Length) -cnotmatch '\Aoperation state-cleanup [^\n]+\n\z') {
                    throw 'Changed history was detected too late to preserve the protected copy.'
                }
                return
            }
            if ($mode -clike '* after deletion' -or $diagnosing) {
                if ($output[0] -cne $unresolved -or $runs.Removed.Count -ne 1 -or [IO.File]::Exists($firstDeletion) -or
                    [IO.File]::ReadAllText($blockedDeletion) -cne $fixtures[$blockedDeletion] -or
                    [IO.File]::ReadAllText($migrationCopy) -cne $originalState -or !$after.StartsWith($originalText,[StringComparison]::Ordinal) -or
                    $after.Substring($originalText.Length) -cnotmatch '\Aoperation state-cleanup [^\n]+\n\z' -or
                    ($mode -ceq 'source record after deletion' -and (!$runs.SourceChanged -or [IO.File]::ReadAllText($devPath) -cne $devState)) -or
                    ($mode -ceq 'contents after deletion' -and !$runs.ContentMutated)) {
                    throw 'Partial cleanup did not preserve the protected copy and unresolved claim.'
                }
                $runs.Mode = ''
                $approval.Status = 'explicit'
                $clearance.ToolingRevision = $tooling
                $exclusivity.Status = 'verified exclusive'
                $output = @(Invoke-BootstrapCleanup @call -Approval $approval -Evidence ([ref]$resultEvidence) *>&1)
                if ($output.Count -ne 1 -or $output[0] -cne $refused -or $resultEvidence -or [IO.File]::ReadAllText($journalPath) -cne $after -or
                    $runs.Removed.Count -ne 1) { throw 'A partial attempt reused deletion authority.' }
                if (!$diagnosing) { return }
                $runs.Phase = 'ordinary'
                $exitCode = 0
                $output = @(Invoke-BootstrapSnapshotCheck @ordinary -Evidence ([ref]$resultEvidence) -ExitCode ([ref]$exitCode) *>&1)
                if ($output.Count -ne 1 -or $output[0] -cne 'Bootstrap snapshot check: incomplete verification. Fresh verification required; no approval or sign-off.' -or
                    $exitCode -ne 1 -or $resultEvidence -or $runs.Plans -ne 1) { throw 'Pending cleanup permitted ordinary sign-off.' }
                $runs.Phase = 'preview'
                $files.Remove($firstDeletion)
                $context.Remove('FileInventoryDigest')
                $exclusivity.Context = $context.Clone()
                $call.AttemptId = [guid]::NewGuid().ToString()
                $call.DiagnosisDigest = 'F' * 64
                $call.PriorReview = $review.Record
                if ($mode -clike 'partial deletion omitted *') {
                    if ($mode -ceq 'partial deletion omitted location') {
                        $files.Remove($externalCopy)
                        $files.Remove($blockedDeletion)
                        $call.RecoveryCopies = @{}
                        $call.ExternalDirectories = @()
                    }
                    else { $call.ExternalDirectories = @($external) }
                    $output = @(Invoke-BootstrapCleanup @call -Evidence ([ref]$review) *>&1)
                    if ($output.Count -ne 1 -or $output[0] -cne $refused -or $review -or $runs.Plans -ne 1 -or $runs.Removed.Count -ne 1 -or
                        [IO.File]::ReadAllText($journalPath) -cne $after -or [IO.File]::ReadAllText($externalCopy) -cne $historicalState -or
                        [IO.File]::ReadAllText($blockedDeletion) -cne $fixtures[$blockedDeletion] -or
                        [IO.File]::ReadAllText($migrationCopy) -cne $originalState) { throw 'A fresh preview hid surviving prior files.' }
                    return
                }
                $output = @(Invoke-BootstrapCleanup @call -Evidence ([ref]$review) *>&1)
                if ($output.Count -ne 1 -or $output[0] -cne $reviewVerdict -or !$review -or $runs.Plans -ne 2) { throw 'A diagnosed partial attempt could not verify the new inventory.' }
                foreach ($file in $review.Files) { $files[$file.Path] = @{ Digest = $file.Digest; Provenance = $file.Provenance } }
                $context.FileInventoryDigest = $review.ReviewDigest
                $approval.DiagnosedAttempt = $approval.Id
                $approval.Id = $call.AttemptId
                $approval.ReviewedAt = [DateTimeOffset]::UtcNow.ToString('o')
                $approval.Context = $exclusivity.Context = $context.Clone()
                $runs.Phase = 'approve'
                $output = @(Invoke-BootstrapCleanup @call -Approval $approval -Evidence ([ref]$resultEvidence) *>&1)
            }
            elseif ($mode -cnotin 'migrated','restored','retained inspection copies','installed provider package','competing writer during deletion') {
                if ($output[0] -cne $refused -or $after -cne $originalText -or $runs.Removed.Count -or
                    ($mode -ceq 'contents changed' -and !$runs.ContentMutated) -or
                    @($files.Keys | Where-Object { ![IO.File]::Exists($_) }).Count) { throw 'Refused cleanup removed files or altered authority.' }
                return
            }
            $protected = if ($restored) { $rollback } else { $migrationCopy }
            if ($output.Count -ne 1 -or $output[0] -cne 'Bootstrap cleanup: verified.' -or $resultEvidence -or
                $runs.Removed[-1] -cne $protected -or $runs.Removed[-2] -cne $primary -or @($files.Keys | Where-Object { [IO.File]::Exists($_) }).Count -or
                ![IO.File]::Exists((Join-Path $snapshotDirectory '.terraform/terraform.tfstate'))) { throw "Cleanup did not preserve ordering and final hygiene: $output" }
            if ($mode -ceq 'competing writer during deletion' -and ($runs.WriterAttempts -ne 2 -or $runs.WriterDenied -ne 2 -or
                $runs.WriterSucceeded -or !$runs.RenameDenied -or [IO.File]::Exists("$firstDeletion.renamed"))) {
                throw 'Another writer could modify or rename the held cleanup file.'
            }
            if ([IO.File]::ReadAllText($remotePath) -cne $body -or [IO.File]::ReadAllText($earlierPath) -cne $migratedState -or
                [IO.File]::ReadAllText($metadata) -cne $savedMetadata -or [IO.File]::ReadAllText($workspace) -cne 'default') {
                throw 'Completed cleanup changed preserved state or backend metadata.'
            }
            $after = [IO.File]::ReadAllText($journalPath)
            $journal = Open-OwnerOperationJournal $context.Root
            $cleaned = Read-BootstrapApplyJournal $journal
            $journal.Dispose()
            $journal = $null
            if (!$after.StartsWith($originalText,[StringComparison]::Ordinal) -or $cleaned.VerifiedCleanup.Id -cne $approval.Id -or
                !(Test-OwnerJsonEqual $cleaned.ReconciledBootstrap $original.ReconciledBootstrap) -or
                !(Test-OwnerJsonEqual $cleaned.VerifiedMigration $original.VerifiedMigration) -or
                !(Test-OwnerJsonEqual $cleaned.BootstrapRecovery $original.BootstrapRecovery)) { throw 'Cleanup lost applied provenance.' }
            $output = @(Invoke-BootstrapCleanup @call -Approval $approval -Evidence ([ref]$resultEvidence) *>&1)
            if ($output.Count -ne 1 -or $output[0] -cne $refused -or $resultEvidence -or [IO.File]::ReadAllText($journalPath) -cne $after) {
                throw 'Completed cleanup approval was replayed.'
            }
            $runs.Phase = 'ordinary'
            $exitCode = 1
            $output = @(Invoke-BootstrapSnapshotCheck @ordinary -Evidence ([ref]$resultEvidence) -ExitCode ([ref]$exitCode) *>&1)
            if ($output.Count -ne 1 -or $output[0] -cne 'Bootstrap snapshot check: no changes.' -or $exitCode -or
                !$resultEvidence.Clean -or $resultEvidence.Revision -cne $apply.Revision -or $resultEvidence.Serial -ne $ordinary.ExpectedState.Serial -or
                [IO.File]::ReadAllText($journalPath) -cne $after -or $runs.Gh -or [IO.File]::ReadAllText($gate) -cne 'pending') {
                throw 'Fresh inspection could not establish the same applied revision from preserved records.'
            }
        }
        finally {
            if ($blocked) { $blocked.Dispose() }
            if ($journal) { $journal.Dispose() }
            if ($rawPath) { [IO.File]::Delete($rawPath) }
            Remove-Item -LiteralPath $dir.FullName -Recurse -Force
        }
    }
}
