#Requires -Version 7.4

foreach ($mode in 'lower serial','missing destination','empty destination','after migration','diagnosed predecessor','no approval','approval only','withdrawn',
    'other procedure','other conversation','wrong clearance','wrong tooling','wrong owner','wrong workspace','linked copy','occupied rollback',
    'wrong listing endpoint','wrong listing container','wrong listing prefix','wrong listing marker','misplaced history','misplaced properties history','duplicate source',
    'source ETag mismatch','source length mismatch','current length mismatch','missing source proof','changed source','changed destination',
    'changed backup','competing journal','interrupted','conditional race','wrong readback ETag','wrong readback serial','wrong readback digest',
    'drift','policy failure','changed during plan','superseded apply','later valid apply','new version','new ETag','new digest','new serial','different owner',
    'different target','different revision','different lineage','different inventory','missing historical source','changed rollback version',
    'withdrawn before PUT','backend config Count shadow','plan module Count shadow','successive recoveries') {
    Test-Case "bootstrap recovery $mode" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-bootstrap-recovery-')
        try {
            $apply = (Initialize-FixtureApplyCheckout $dir.FullName remote).Approval
            $historicalRevision = $apply.Revision
            $marker = Join-Path $apply.Root 'revision.tf'
            $appliedSources = '# Last successfully applied source'
            [IO.File]::WriteAllText($marker,$appliedSources)
            git -C $apply.Checkout add -- infra/bootstrap/revision.tf
            git -C $apply.Checkout -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false commit -qm applied
            if ($LASTEXITCODE) { throw 'Could not pin recovery fixture revision.' }
            $apply.Revision = git -C $apply.Checkout rev-parse HEAD
            $private = Join-Path $dir.FullName 'private'
            $journalPath = Join-Path $private 'bootstrap-attempts'
            function Get-BootstrapApplyJournalPath { $journalPath }
            $sourcePath = Join-Path $private 'historical.blob'
            $survivingPath = Join-Path $private 'surviving.blob'
            $restoredPath = Join-Path $private 'restored.blob'
            $currentPointer = Join-Path $private 'current'
            $gate = Join-Path $private 'deployment'
            [IO.File]::WriteAllText($gate,'pending')
            $state = Get-BootstrapFixtureState
            $historical = ConvertTo-Json $state -Depth 30 -Compress
            $state.serial = 4L
            $current = ConvertTo-Json $state -Depth 30 -Compress
            if ($mode -ceq 'empty destination') { $current = '' }
            [IO.File]::WriteAllText($sourcePath,$historical)
            [IO.File]::WriteAllText($survivingPath,$current)
            $sourceVersion = '2026-12-21T11:00:00.0000000Z'
            $oldVersion = $apply.StateVersion
            $restoredVersion = '2026-12-21T12:00:01.0000000Z'
            $restoredTag = 'restored'
            $expectedWrites = 1
            $fixtureVersions = @{
                $sourceVersion = @{ Path = $sourcePath; ETag = 'historical' }
                $oldVersion = @{ Path = $survivingPath; ETag = 'stable' }
            }
            $priorVersion = if ($mode -ceq 'missing destination') { '' } else { $oldVersion }
            [IO.File]::WriteAllText($currentPointer,$priorVersion)
            if ($mode -ceq 'after migration') {
                Write-FixtureBootstrapSourceProof $apply 'after resolved migration' $owner 3L (Get-SnapshotFileDigest $survivingPath)
            }
            else { Write-FixtureBootstrapSourceProof $apply $(if ($mode -ceq 'missing source proof') { $mode } else { 'remote' }) $owner 4L }
            $journal = Open-OwnerOperationJournal $apply.Root
            try {
                $original = (Read-BootstrapApplyJournal $journal).AppliedBootstrap
                $predecessor = [guid]::NewGuid().ToString()
                if ($mode -ceq 'diagnosed predecessor') {
                    $scope = Get-OwnerOperationFingerprint $apply.StateTarget.ToUpperInvariant()
                    Write-BootstrapApplyJournal $journal "claim $('C' * 64) $predecessor $([DateTimeOffset]::UtcNow.Ticks) remote:$scope"
                }
            }
            finally { $journal.Dispose() }
            $originalJournal = [IO.File]::ReadAllText($journalPath)
            $backup = Join-Path $apply.Root 'terraform.tfstate.backup'
            $retained = Join-Path $private 'retained.tfstate'
            $backupState = if ($mode -ceq 'later valid apply') { $current } else { $historical }
            [IO.File]::WriteAllText($backup,$backupState + ' ')
            [IO.File]::WriteAllText($retained,$historical + "`n")
            $copies = @{ $retained = Get-SnapshotFileDigest $retained }
            $metadataPath = Join-Path $apply.Root '.terraform/terraform.tfstate'
            $metadataDigest = Get-SnapshotFileDigest $metadataPath
            $context = Get-FixtureOperationContext $apply
            $context.TargetEvidence = if ($priorVersion) { "$($apply.StateETag) $oldVersion" } else { 'absent' }
            $context.Source = "$($context.Target)?versionid=$([uri]::EscapeDataString($sourceVersion))"
            $context.SourceEvidence = Get-SnapshotFileDigest $sourcePath
            $approval = @{ Status = 'explicit'; Source = 'owner'; Procedure = 'state recovery'; Conversation = $apply.Conversation
                Id = $apply.Id; Context = $null }
            if ($mode -ceq 'diagnosed predecessor') {
                $approval.DiagnosedAttempt = $predecessor
                $approval.ReviewedAt = [DateTimeOffset]::UtcNow.AddTicks(-1).ToString('o')
            }
            $rollback = Join-Path $private "rollback-$($approval.Id).tfstate"
            $exclusivity = @{ Status = 'verified exclusive'; Procedure = 'state recovery'; Conversation = $apply.Conversation; Context = $context.Clone() }
            $run = @{ Phase = 'preview'; Mode = $mode; Sessions = 0; Writes = 0; WriteSession = 0; RemoteReads = 0; Plans = 0; Shows = 0; Gh = 0
                 Initial = $true; SnapshotMode = 'no-op'; Snapshot = $null; SourceRechecked = $false; Withdrew = $false }
            function Connect-Owner {
                $run.Sessions++
                $transport = Get-FixtureOwnerTransport $(if ($run.Phase -ceq 'approve' -and $run.Mode -ceq 'wrong owner') { $reviewer } else { $owner })
                $transport.Session = $run.Sessions
                return $transport
            }
            function Assert-StateStorageAccount { param($Transport) if ($Transport.Owner -cne $owner) { throw 'Unexpected storage identity.' } }
            function Read-OwnerResource {
                param($Transport,$Path)
                if ($Path -cne "$stateId/blobServices/default/containers/tfstate-bootstrap") { throw 'Unexpected resource lookup.' }
                return @{ properties = @{ publicAccess = 'None' } }
            }
            function gh { $run.Gh++; throw 'Deployment is out of scope.' }
            function Read-GitHubEvidence { gh }
            function Send-OwnerRequest {
                param($Transport,$Url,$Method = 'GET',[switch]$Anonymous,[switch]$StateBytes,$Headers,$Body)
                if ($Transport.Owner -cne $owner -or $Anonymous -or $Transport.Session -lt 1) { throw 'Unexpected recovery identity.' }
                $name = 'bootstrap.tfstate'
                $list = "$stateOrigin/tfstate-bootstrap`?restype=container&comp=list&prefix=$name&include=versions%2Cdeleted%2Csnapshots%2Cuncommittedblobs"
                $currentVersion = [IO.File]::ReadAllText($currentPointer)
                if ($Method -ceq 'PUT') {
                    $run.Writes++
                    if ($run.Phase -cne 'approve' -or $run.Writes -ne $expectedWrites -or $Url -cne $context.Target -or
                        $Headers.psbase.Count -ne 2 -or $Headers['x-ms-blob-type'] -cne 'BlockBlob' -or $Body -isnot [byte[]] -or
                        [Text.Encoding]::UTF8.GetString($Body) -cne $historical) { throw 'Unexpected recovery write.' }
                    if ($priorVersion) {
                        $prior = $fixtureVersions[$priorVersion]
                        if ($Headers['If-Match'] -cne ('"' + $prior.ETag + '"') -or
                            [IO.File]::ReadAllText($rollback) -cne [IO.File]::ReadAllText($prior.Path)) {
                            throw 'Write did not preserve and condition on the surviving destination.'
                        }
                    }
                    elseif ($Headers['If-None-Match'] -cne '*' -or [IO.File]::Exists($rollback)) { throw 'Missing destination was not conditional.' }
                    try { $competing = Open-OwnerOperationJournal $context.Root }
                    catch [IO.IOException] { $competing = $null }
                    if ($competing) { $competing.Dispose(); throw 'Journal unlocked before restore.' }
                    if ($run.Mode -ceq 'conditional race') { return @{ Status = 412; Body = 'fixture-private' } }
                    $run.WriteSession = $Transport.Session
                    [IO.File]::WriteAllBytes($restoredPath,$Body)
                    $fixtureVersions[$restoredVersion] = @{ Path = $restoredPath; ETag = $restoredTag }
                    [IO.File]::WriteAllText($currentPointer,$restoredVersion)
                    if ($run.Mode -ceq 'interrupted') { throw 'fixture-private connection lost after write' }
                    if ($run.Mode -ceq 'wrong readback serial') { [IO.File]::WriteAllText($restoredPath,$historical.Replace('"serial":1','"serial":2')) }
                    if ($run.Mode -ceq 'wrong readback digest') { [IO.File]::AppendAllText($restoredPath,' ') }
                    $tag = if ($run.Mode -ceq 'wrong readback ETag') { 'wrong' } else { $restoredTag }
                    return @{ Status = 201; Body = ''; ETag = '"' + $tag + '"'; 'x-ms-version-id' = $restoredVersion }
                }
                $run.RemoteReads++
                if ($Headers -or $null -ne $Body) { throw 'Unexpected verification request body or headers.' }
                if ($currentVersion -ceq $restoredVersion -and $run.WriteSession -eq $Transport.Session) { throw 'Readback reused the write session.' }
                if ($Url -cin $list,"$stateOrigin/tfstate-bootstrap`?restype=container&comp=list&prefix=$name&include=versions,deleted") {
                    $entries = @(foreach ($version in $fixtureVersions.Keys | Sort-Object) {
                        $entry = $fixtureVersions[$version]
                        $length = [IO.FileInfo]::new($entry.Path).Length
                        $tag = $entry.ETag
                        if ($version -ceq $sourceVersion -and $run.Mode -ceq 'source ETag mismatch') { $tag = 'wrong' }
                        if (($version -ceq $sourceVersion -and $run.Mode -ceq 'source length mismatch') -or
                            ($version -ceq $currentVersion -and $run.Mode -ceq 'current length mismatch')) { $length++ }
                        $currentXml = if ($version -ceq $currentVersion) { '<IsCurrentVersion>true</IsCurrentVersion>' }
                        $nestedHistory = if ($version -ceq $currentVersion -and $run.Mode -ceq 'misplaced properties history') {
                            "<VersionId>$sourceVersion</VersionId><IsCurrentVersion>false</IsCurrentVersion>"
                        }
                        "<Blob><Name>$name</Name><VersionId>$version</VersionId>$currentXml<Properties><Etag>$tag</Etag><Content-Length>$length</Content-Length>$nestedHistory</Properties></Blob>"
                    })
                    $extra = ''
                    $endpoint = "$stateOrigin/"
                    $container = 'tfstate-bootstrap'
                    $prefix = $name
                    switch ($run.Mode) {
                        'duplicate source' { $entries += $entries[0] }
                        'wrong listing endpoint' { $endpoint = 'https://other.invalid/' }
                        'wrong listing container' { $container = 'tfstate-dev' }
                        'wrong listing prefix' { $prefix = 'dev.tfstate' }
                        'wrong listing marker' { $extra = '<Marker>other</Marker>' }
                        'misplaced history' { $extra = $entries[0] }
                    }
                    return @{ Status = 200; Body = "<EnumerationResults ServiceEndpoint=`"$endpoint`" ContainerName=`"$container`"><Prefix>$prefix</Prefix><Blobs>$entries</Blobs>$extra<NextMarker/></EnumerationResults>" }
                }
                $version = if ($Url -ceq $context.Target) { $currentVersion }
                elseif ($Url.StartsWith("$($context.Target)?versionid=",[StringComparison]::Ordinal) -and $Method -ceq 'GET') {
                    [uri]::UnescapeDataString($Url.Substring($context.Target.Length + 11))
                } else { throw 'Unexpected recovery read target.' }
                if (!$version) { return @{ Status = 404; 'x-ms-error-code' = 'BlobNotFound' } }
                $entry = $fixtureVersions[$version]
                $bytes = [IO.File]::ReadAllBytes($entry.Path)
                $response = @{ Status = 200; Length = [long]$bytes.Length; ETag = '"' + $entry.ETag + '"'; 'x-ms-version-id' = $version
                    'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available' }
                if ($Method -ceq 'GET' -and $StateBytes) { $response.Bytes = $bytes }
                elseif ($Method -cne 'HEAD') { throw 'Recovery attempted a non-byte request.' }
                if ($run.Mode -ceq 'withdrawn before PUT' -and $run.Phase -ceq 'approve' -and [IO.File]::Exists($rollback)) {
                    if ($Url -ceq $context.Source) { $run.SourceRechecked = $true }
                    if ($Method -ceq 'HEAD' -and $run.SourceRechecked -and !$run.Withdrew) {
                        $approval.Status = 'withdrawn'
                        $run.Withdrew = $true
                    }
                }
                return $response
            }
            function Invoke-SnapshotTerraform {
                param($Root,[string[]]$Arguments,[switch]$CaptureOutput)
                $statePath = Join-Path $Root 'terraform.tfstate'
                if (!$Root.StartsWith((Join-Path $private 'snapshot-'),[StringComparison]::Ordinal) -or
                    [IO.File]::ReadAllText((Join-Path $Root 'backend.tf')) -cne $bootstrapLocalOverride -or
                    [IO.File]::ReadAllText((Join-Path $Root 'revision.tf')) -cne $appliedSources -or
                    [IO.File]::ReadAllText($statePath) -cne $(if ($run.Mode -ceq 'later valid apply' -and $run.Phase -ceq 'ordinary snapshot') { $fixtureCurrent } else { $historical }) -or
                    $historicalRevision -cin $context.Revision,(Get-OwnerToolingRevision) -or $context.Revision -ceq (Get-OwnerToolingRevision)) {
                    throw 'Terraform did not receive the isolated restored state and last applied sources.'
                }
                $localBackend = @{ type = 'local'; config = @{ path = $null; workspace_dir = $null } }
                $path = Join-Path $Root 'inspection.tfplan'
                switch -CaseSensitive ($Arguments[0]) {
                    'version' { return @{ ExitCode = 0; Output = '{"terraform_version":"1.14.9"}' } }
                    'init' {
                        if (($Arguments -join ' ') -cne 'init -input=false -lockfile=readonly') { throw 'Unexpected snapshot initialization.' }
                        $data = [IO.Directory]::CreateDirectory((Join-Path $Root '.terraform'))
                        if ($run.Mode -ceq 'backend config Count shadow') { $localBackend.config['Count'] = 2 }
                        [IO.File]::WriteAllText((Join-Path $data.FullName 'terraform.tfstate'),
                            (ConvertTo-Json @{ backend = $localBackend; version = 3; terraform_version = '1.14.9' } -Depth 6))
                    }
                    'workspace' { return @{ ExitCode = 0; Output = 'default' } }
                    'plan' {
                        $run.Plans++
                        if (($Arguments -join '|') -cne "plan|-input=false|-lock=false|-refresh=true|-detailed-exitcode|-out=$path") {
                            throw 'Snapshot did not use closed input and local read-only refresh.'
                        }
                        try { $opened = Open-OwnerOperationJournal $context.Root }
                        catch [IO.IOException] { $opened = $null }
                        if ($opened) { $opened.Dispose(); throw 'Journal unlocked during recovery snapshot.' }
                        [IO.File]::Delete($path)
                        Write-FixtureSavedPlan @{ Root = $Root; PlanPath = $path } $localBackend default ([IO.File]::ReadAllText($statePath)) `
                            ([DateTimeOffset]::UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'",[Globalization.CultureInfo]::InvariantCulture)) `
                            -Isolated -AdditionalFiles revision.tf -ModuleCountShadow:($run.Mode -ceq 'plan module Count shadow')
                        if ($run.Mode -ceq 'changed during plan') { $fixtureVersions[$restoredVersion].ETag = 'changed' }
                        $run.Snapshot = $statePath
                        return @{ ExitCode = $(if ($run.SnapshotMode -ceq 'drift') { 2 } else { 0 }) }
                    }
                    'show' {
                        $run.Shows++
                        return @{ ExitCode = 0; Output = Get-FixtureSnapshotExport $run.SnapshotMode }
                    }
                    default { throw 'Unexpected Terraform operation.' }
                }
                return @{ ExitCode = 0 }
            }

            $tooling = Get-OwnerToolingRevision
            $arguments = @{ Context = $context; Clearance = @{ Status = 'independently cleared'; Procedure = 'state recovery'; ToolingRevision = $tooling }
                SnapshotClearance = @{ Status = 'independently cleared'; Procedure = 'bootstrap snapshot check'; ToolingRevision = $tooling }
                Exclusivity = $exclusivity; CurrentConversation = $apply.Conversation; AttemptId = $approval.Id
                DiagnosisDigest = 'B' * 64; ExpectedState = @{ Lineage = $owner; Serial = 1L }; RecoveryCopies = $copies }
            $review = $null
            $preview = @(Invoke-BootstrapRecovery @arguments -Evidence ([ref]$review) *>&1)
            if ([IO.File]::ReadAllText($journalPath) -cne $originalJournal -or [IO.File]::Exists($rollback) -or $run.Writes -or $run.Plans) {
                throw 'A read-only recovery review created state or claimed authority.'
            }
            $refused = 'Bootstrap recovery: incomplete verification. No restore started.'
            $snapshotRefused = 'Bootstrap snapshot check: incomplete verification. Fresh verification required; no approval or sign-off.'
            if ($mode -cin 'wrong listing endpoint','wrong listing container','wrong listing prefix','wrong listing marker','misplaced history',
                'misplaced properties history','duplicate source','source ETag mismatch','source length mismatch','current length mismatch') {
                if ($preview.Count -ne 1 -or $preview[0] -cne $refused -or $review -or !$run.RemoteReads) { throw 'Contradictory Azure evidence validated.' }
                return
            }
            if ($mode -ceq 'missing source proof') {
                if ($preview.Count -ne 1 -or $preview[0] -cne $refused -or $review -or $run.Sessions) { throw 'Unproven apply reached recovery.' }
                return
            }
            if ($preview.Count -ne 1 -or !$review -or $review.ApplyId -cne $original.Id -or $review.Revision -cne $original.Revision -or
                $review.OriginalSerial -ne $original.Serial -or $review.RestoredSerial -ne 1L -or $review.RollbackPath -cne $rollback -or
                $review.SourceETag -cne '"historical"' -or $review.SourceVersion -cne $sourceVersion) { throw "Wrong bootstrap recovery review: $($preview -join ',')" }
            $context.FileInventoryDigest = $review.ReviewDigest
            $exclusivity.Context = $approval.Context = $context.Clone()
            if ($mode -ceq 'approval only') {
                [IO.File]::WriteAllText($currentPointer,$sourceVersion)
                $ordinary = Get-FixtureSnapshotInspection $apply ([IO.File]::ReadAllBytes($sourcePath)) $copies
                $ordinary.Context.TargetEvidence = $ordinary.Exclusivity.Context.TargetEvidence = "`"historical`" $sourceVersion"
                $code = -1
                $freshProof = $null
                $verdict = @(Invoke-BootstrapSnapshotCheck @ordinary -ExitCode ([ref]$code) -Evidence ([ref]$freshProof) *>&1)
                if ($verdict.Count -ne 1 -or $verdict[0] -cne $snapshotRefused -or $null -ne $freshProof -or $code -ne 1 -or
                    $run.Plans -or $run.Writes -or [IO.File]::ReadAllText($journalPath) -cne $originalJournal) {
                    throw 'A reviewed but unused approval admitted a lower serial.'
                }
                return
            }
            $run.Phase = 'approve'
            $ownerApproval = $approval
            $held = $null
            switch ($mode) {
                'no approval' { $ownerApproval = $null }
                'withdrawn' { $approval.Status = 'withdrawn' }
                'other procedure' { $approval.Procedure = 'state cleanup' }
                'other conversation' { $approval.Conversation = 'earlier' }
                'wrong clearance' { $arguments.SnapshotClearance.Procedure = 'state recovery' }
                'wrong tooling' { $arguments.Clearance.ToolingRevision = 'C' * 64 }
                'wrong workspace' { [IO.File]::WriteAllText((Join-Path $apply.Root '.terraform/environment'),'other') }
                'linked copy' {
                    $link = Join-Path $private 'linked.tfstate'
                    $null = New-Item -ItemType HardLink -Path $link -Target $retained
                    $arguments.RecoveryCopies = @{ $link = $copies[$retained] }
                }
                'occupied rollback' { [IO.File]::WriteAllText($rollback,'keep untouched') }
                'changed source' { [IO.File]::AppendAllText($sourcePath,' ') }
                'changed destination' { $fixtureVersions[$oldVersion].ETag = 'changed' }
                'changed backup' { [IO.File]::AppendAllText($backup,' ') }
                'competing journal' { $held = Open-OwnerOperationJournal $apply.Root }
                'drift' { $run.SnapshotMode = 'drift' }
                'policy failure' { $run.SnapshotMode = 'no-op policy denial' }
            }
            $backupBefore = [IO.File]::ReadAllText($backup)
            $retainedBefore = [IO.File]::ReadAllText($retained)
            $sourceBefore = [IO.File]::ReadAllText($sourcePath)
            $proof = $snapshot = $null
            try { $output = @(Invoke-BootstrapRecovery @arguments -Approval $ownerApproval -Evidence ([ref]$proof) -PrivateDirectory ([ref]$snapshot) *>&1) }
            finally { if ($held) { $held.Dispose() } }
            if ($output.Count -ne 1 -or $run.Gh -or [IO.File]::ReadAllText($gate) -cne 'pending' -or
                ![IO.File]::ReadAllText($journalPath).StartsWith($originalJournal,[StringComparison]::Ordinal) -or
                [IO.File]::ReadAllText($backup) -cne $backupBefore -or [IO.File]::ReadAllText($retained) -cne $retainedBefore -or
                [IO.File]::ReadAllText($sourcePath) -cne $sourceBefore -or [IO.File]::ReadAllText($survivingPath) -cne $current -or
                (Get-SnapshotFileDigest $metadataPath) -cne $metadataDigest) { throw 'Recovery mutated original evidence or deployment authority.' }

            if ($mode -cin 'no approval','withdrawn','other procedure','other conversation','wrong clearance','wrong tooling','wrong owner',
                'wrong workspace','linked copy','occupied rollback','changed source','changed destination','changed backup','competing journal') {
                $verdict = if ($mode -ceq 'no approval') { $preview[0] } else { $refused }
                if ($output[0] -cne $verdict -or $run.Plans -or $run.Writes -or
                    [IO.File]::ReadAllText($journalPath) -cne $originalJournal -or [IO.File]::ReadAllText($currentPointer) -cne $priorVersion -or
                    ($mode -ceq 'occupied rollback' -and [IO.File]::ReadAllText($rollback) -cne 'keep untouched')) { throw 'Unsafe restore was not refused.' }
                return
            }

            $journal = Open-OwnerOperationJournal $apply.Root
            try { $stored = Read-BootstrapApplyJournal $journal }
            finally { $journal.Dispose() }
            if ($mode -ceq 'withdrawn before PUT') {
                if (!$run.Withdrew -or $run.Writes -or $run.Plans -or $proof -or !$stored.Pending -or $stored.Id -cne $approval.Id -or
                    $stored.BootstrapRecovery -or $stored.LatestProvenBootstrap.Id -cne $original.Id -or
                    [IO.File]::ReadAllText($currentPointer) -cne $priorVersion -or [IO.File]::ReadAllText($rollback) -cne $current -or
                    $output[0] -cne 'Bootstrap recovery: outcome unresolved. Preserve recovery evidence; no retry or sign-off.') {
                    throw 'Withdrawal during the last verification did not stop the write and preserve evidence.'
                }
                return
            }
            if ($run.Writes -ne 1 -or ($priorVersion -and [IO.File]::ReadAllText($rollback) -cne $current) -or
                (!$priorVersion -and [IO.File]::Exists($rollback)) -or $stored.LatestProvenBootstrap.Id -cne $original.Id -or
                $stored.LatestProvenBootstrap.Serial -ne $original.Serial -or $stored.Id -cne $approval.Id) {
                throw 'Restore did not preserve the rollback and original applied identity.'
            }
            if ($mode -cin 'lower serial','drift','interrupted') {
                $cleanupContext = $context.Clone()
                $cleanupContext.Remove('Source')
                $cleanupContext.Remove('SourceEvidence')
                $cleanupApproval = $approval.Clone()
                $cleanupApproval.Id = [guid]::NewGuid().ToString()
                $cleanupApproval.Procedure = 'state cleanup'
                $cleanupApproval.Context = $cleanupContext
                $cleanupClearance = $arguments.Clearance.Clone()
                $cleanupClearance.Procedure = 'state cleanup'
                $cleanupExclusivity = $exclusivity.Clone()
                $cleanupExclusivity.Procedure = 'state cleanup'
                $cleanupExclusivity.Context = $cleanupContext
                $beforeCleanup = [IO.File]::ReadAllText($journalPath)
                $beforeCleanupReads = $run.RemoteReads
                $journal = Open-OwnerOperationJournal $apply.Root
                try {
                    try {
                        Start-OwnerOperationAttempt $journal $cleanupApproval $cleanupClearance $cleanupExclusivity `
                            'state cleanup' $cleanupContext $apply.Conversation @{ Owner = $owner }
                        throw 'Cleanup was granted from restore evidence.'
                    }
                    catch {
                        $expected = if ($stored.Pending) { 'Owner diagnosis has not been attested.' } else { 'Reviewed recovery cleanup is required.' }
                        if ($_.Exception.Message -cne $expected) { throw }
                    }
                }
                finally { $journal.Dispose() }
                if ($run.RemoteReads -ne $beforeCleanupReads -or [IO.File]::ReadAllText($journalPath) -cne $beforeCleanup -or
                    [IO.File]::ReadAllText($rollback) -cne $current) { throw 'Cleanup refusal changed the journal or recovery evidence.' }
            }
            $unresolvedBeforeReadback = $mode -cin 'interrupted','conditional race','wrong readback ETag','wrong readback serial','wrong readback digest'
            $unresolvedAfterReadback = $mode -cin 'drift','policy failure','changed during plan','backend config Count shadow','plan module Count shadow'
            $ordinary = Get-FixtureSnapshotInspection $apply ([IO.File]::ReadAllBytes($sourcePath)) $copies
            $ordinary.Context.TargetEvidence = $ordinary.Exclusivity.Context.TargetEvidence = "`"restored`" $restoredVersion"
            if ($unresolvedBeforeReadback -or $unresolvedAfterReadback) {
                $drift = $mode -ceq 'drift'
                if (!$stored.Pending -or $proof -or [bool]$stored.BootstrapRecovery -ne $unresolvedAfterReadback -or
                    $run.Plans -ne [int]($unresolvedAfterReadback -and $mode -cne 'backend config Count shadow') -or
                    ($drift -and $run.Shows -ne 1) -or ($mode -clike '*Count shadow' -and $run.Shows) -or
                    ($drift -and $output[0] -cne 'Bootstrap recovery: confirmed drift. Preserve recovery evidence; no retry or sign-off.') -or
                    (!$drift -and $output[0] -cnotlike 'Bootstrap recovery: outcome unresolved.*')) { throw "Unresolved recovery was misclassified: $($output[0])" }
                $beforeRetry = [IO.File]::ReadAllText($journalPath)
                $beforeRetryReads = $run.RemoteReads
                $code = -1
                $freshProof = $null
                $verdict = @(Invoke-BootstrapSnapshotCheck @ordinary -ExitCode ([ref]$code) -Evidence ([ref]$freshProof) *>&1)
                $retry = Invoke-BootstrapRecovery @arguments -Approval $approval
                if ($verdict.Count -ne 1 -or $verdict[0] -cne $snapshotRefused -or $null -ne $freshProof -or
                    $code -ne 1 -or $retry -cne $refused -or $run.Writes -ne 1 -or $run.RemoteReads -ne $beforeRetryReads -or
                    [IO.File]::ReadAllText($journalPath) -cne $beforeRetry) { throw 'Unresolved restore enabled replay or ordinary sign-off.' }
                if ($drift) {
                    $run.SnapshotMode = 'no-op'
                    $fresh = Invoke-BootstrapRecovery @arguments -Verify
                    if ($fresh -cne 'Bootstrap recovery: verified.' -or $run.Plans -ne 2 -or $run.Writes -ne 1) {
                        throw 'Fresh clean read-only verification did not resolve confirmed drift evidence.'
                    }
                }
                if ($mode -ceq 'interrupted' -and ((Invoke-BootstrapRecovery @arguments -Verify) -cne $refused -or
                    [IO.File]::ReadAllText($restoredPath) -cne $historical -or $run.Sessions -le $run.WriteSession)) {
                    throw 'Interrupted write was not preserved and diagnosed read-only.'
                }
                return
            }
            if ($output[0] -cne 'Bootstrap recovery: verified.' -or $stored.Pending -or $run.Plans -ne 1 -or $run.Shows -ne 1 -or
                $proof.Revision -cne $apply.Revision -or $proof.Serial -ne 1L -or $proof.Lineage -cne $owner -or
                $proof.Version -cne $restoredVersion -or $proof.ETag -cne '"restored"' -or $proof.Digest -cne (Get-SnapshotFileDigest $restoredPath) -or
                !(Test-OwnerJsonEqual $proof $stored.BootstrapRecovery) -or [IO.File]::ReadAllText($run.Snapshot) -cne $historical) {
                throw "Independent readback or fresh D11 result differs: $($output[0])"
            }
            if ($mode -ceq 'successive recoveries') {
                $first = $proof
                $firstArguments = $arguments.Clone()
                $firstArguments.Context = $context.Clone()
                $firstArguments.Exclusivity = $exclusivity.Clone()
                $firstJournal = [IO.File]::ReadAllText($journalPath)
                $firstRollback = $rollback
                $firstPath = $restoredPath
                $priorVersion = $restoredVersion
                $restoredVersion = '2026-12-21T12:00:02.0000000Z'
                $restoredTag = 'successor'
                $restoredPath = Join-Path $private 'successor.blob'
                $expectedWrites = 2
                $context.TargetEvidence = "$($first.ETag) $($first.Version)"
                $context.Remove('FileInventoryDigest')
                $exclusivity.Context = $context.Clone()
                $approval.Id = $arguments.AttemptId = [guid]::NewGuid().ToString()
                $rollback = Join-Path $private "rollback-$($approval.Id).tfstate"
                $run.Phase = 'preview'
                $review = $null
                $preview = @(Invoke-BootstrapRecovery @arguments -Evidence ([ref]$review) *>&1)
                if ($preview.Count -ne 1 -or !$review -or $review.RollbackPath -cne $rollback -or $run.Writes -ne 1 -or
                    $run.Plans -ne 1 -or [IO.File]::ReadAllText($journalPath) -cne $firstJournal) { throw 'Successor preview was not independently verified.' }
                $context.FileInventoryDigest = $review.ReviewDigest
                $exclusivity.Context = $approval.Context = $context.Clone()
                $run.Phase = 'approve'
                $proof = $null
                $output = @(Invoke-BootstrapRecovery @arguments -Approval $approval -Evidence ([ref]$proof) *>&1)
                $secondJournal = [IO.File]::ReadAllText($journalPath)
                $journal = Open-OwnerOperationJournal $apply.Root
                try { $stored = Read-BootstrapApplyJournal $journal }
                finally { $journal.Dispose() }
                if ($output.Count -ne 1 -or $output[0] -cne 'Bootstrap recovery: verified.' -or $run.Writes -ne 2 -or $run.Plans -ne 2 -or
                    $stored.Pending -or $first.Id -ceq $proof.Id -or $proof.Id -cne $approval.Id -or $proof.Version -cne $restoredVersion -or
                    $proof.Digest -cne $first.Digest -or !(Test-OwnerJsonEqual $proof $stored.BootstrapRecovery) -or
                    !(Test-OwnerJsonEqual $stored.LatestProvenBootstrap $original) -or !$secondJournal.StartsWith($firstJournal,[StringComparison]::Ordinal) -or
                    [IO.File]::ReadAllText($firstRollback) -cne $current -or [IO.File]::ReadAllText($rollback) -cne $historical -or
                    [IO.File]::ReadAllText($firstPath) -cne $historical -or [IO.File]::ReadAllText($restoredPath) -cne $historical) {
                    throw 'Successor recovery did not supersede and preserve the first outcome.'
                }
                $run.Phase = 'ordinary snapshot'
                $code = -1
                $freshProof = $null
                $stale = @(Invoke-BootstrapSnapshotCheck @ordinary -ExitCode ([ref]$code) -Evidence ([ref]$freshProof) *>&1)
                $staleVerify = @(Invoke-BootstrapRecovery @firstArguments -Verify -Evidence ([ref]$freshProof) *>&1)
                if ($stale.Count -ne 1 -or $stale[0] -cne $snapshotRefused -or $code -ne 1 -or $staleVerify.Count -ne 1 -or
                    $staleVerify[0] -cne $refused -or $freshProof -or $run.Plans -ne 2) { throw 'Superseded recovery evidence still verified.' }
                $ordinary.Context.TargetEvidence = $ordinary.Exclusivity.Context.TargetEvidence = "$($proof.ETag) $($proof.Version)"
                $fresh = @(Invoke-BootstrapSnapshotCheck @ordinary -ExitCode ([ref]$code) -Evidence ([ref]$freshProof) *>&1)
                if ($fresh.Count -ne 1 -or $fresh[0] -cne 'Bootstrap snapshot check: no changes.' -or $code -ne 0 -or
                    !$freshProof.Clean -or $run.Plans -ne 3 -or $run.Writes -ne 2 -or $run.Gh -or
                    [IO.File]::ReadAllText($gate) -cne 'pending' -or [IO.File]::ReadAllText($journalPath) -cne $secondJournal) {
                    throw 'Only the superseding recovery should admit ordinary verification.'
                }
                return
            }
            switch ($mode) {
                { $_ -cin 'superseded apply','later valid apply' } {
                    $journal = Open-OwnerOperationJournal $apply.Root
                    try {
                        $id = [guid]::NewGuid().ToString()
                        $scope = Get-OwnerOperationFingerprint $context.Target.ToUpperInvariant()
                        Write-BootstrapApplyJournal $journal "claim $('D' * 64) $id $([DateTimeOffset]::UtcNow.Ticks) remote:$scope"
                        Complete-OwnerOperationAttempt $journal $id succeeded @{ Revision = $original.Revision; Lineage = $original.Lineage
                            Serial = $original.Serial; TargetScope = $original.TargetScope }
                    }
                    finally { $journal.Dispose() }
                    if ($mode -ceq 'later valid apply') {
                        $fixtureCurrent = [IO.File]::ReadAllText($survivingPath)
                        $laterVersion = '2026-12-21T12:00:03.0000000Z'
                        $fixtureVersions[$laterVersion] = @{ Path = $survivingPath; ETag = 'later' }
                        [IO.File]::WriteAllText($currentPointer,$laterVersion)
                        $ordinary.ExpectedState.Serial = 4L
                        $ordinary.Context.TargetEvidence = $ordinary.Exclusivity.Context.TargetEvidence = "`"later`" $laterVersion"
                    }
                }
                'new version' {
                    $newVersion = '2026-12-21T12:00:02.0000000Z'
                    $fixtureVersions[$newVersion] = $fixtureVersions[$restoredVersion].Clone()
                    [IO.File]::WriteAllText($currentPointer,$newVersion)
                    $ordinary.Context.TargetEvidence = $ordinary.Exclusivity.Context.TargetEvidence = "`"restored`" $newVersion"
                }
                'new ETag' {
                    $fixtureVersions[$restoredVersion].ETag = 'changed'
                    $ordinary.Context.TargetEvidence = $ordinary.Exclusivity.Context.TargetEvidence = "`"changed`" $restoredVersion"
                }
                'new digest' { [IO.File]::AppendAllText($restoredPath,' ') }
                'new serial' { [IO.File]::WriteAllText($restoredPath,$historical.Replace('"serial":1','"serial":2')); $ordinary.ExpectedState.Serial = 2L }
                'different owner' { $ordinary.Context.Owner = $ordinary.Exclusivity.Context.Owner = $reviewer }
                'different target' { $ordinary.Context.Target = $ordinary.Exclusivity.Context.Target = "$stateOrigin/tfstate-dev/dev.tfstate" }
                'different revision' { $ordinary.Context.Revision = $ordinary.Exclusivity.Context.Revision = $historicalRevision }
                'different lineage' {
                    [IO.File]::WriteAllText($restoredPath,$historical.Replace('"lineage":"' + $owner + '"','"lineage":"' + $reviewer + '"'))
                    $ordinary.ExpectedState.Lineage = $reviewer
                }
                'different inventory' { [IO.File]::WriteAllText($restoredPath,$historical.Replace('/tables/health','/tables/unrelated')) }
                'missing historical source' { $fixtureVersions.Remove($sourceVersion) }
                'changed rollback version' { $fixtureVersions[$oldVersion].ETag = 'changed' }
            }
            $ordinary.Context.SourceEvidence = $ordinary.Exclusivity.Context.SourceEvidence = Get-SnapshotFileDigest $(if ($mode -ceq 'later valid apply') { $survivingPath } else { $restoredPath })
            $journalBeforeCheck = [IO.File]::ReadAllText($journalPath)
            $remoteBeforeCheck = [IO.File]::ReadAllText($restoredPath)
            $run.Phase = 'ordinary snapshot'
            $code = -1
            $freshProof = $null
            $verdict = @(Invoke-BootstrapSnapshotCheck @ordinary -ExitCode ([ref]$code) -Evidence ([ref]$freshProof) *>&1)
            $eligible = $mode -cin 'lower serial','empty destination','missing destination','after migration','diagnosed predecessor','later valid apply'
            if ($verdict.Count -ne 1 -or $verdict[0] -cne $(if ($eligible) { 'Bootstrap snapshot check: no changes.' } else { $snapshotRefused }) -or
                (!$eligible -and $null -ne $freshProof) -or $code -ne $(if ($eligible) { 0 } else { 1 }) -or [bool]$freshProof -ne $eligible -or
                $run.Plans -ne (1 + [int]$eligible) -or $run.Writes -ne 1 -or $run.Gh -or
                [IO.File]::ReadAllText($journalPath) -cne $journalBeforeCheck -or [IO.File]::ReadAllText($restoredPath) -cne $remoteBeforeCheck) {
                throw "Ordinary snapshot did not enforce the exact lower-serial exception: $code."
            }
        }
        finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
    }
}
