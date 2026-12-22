#Requires -Version 7.4

foreach ($mode in 'prepared restart','override present','missing record','malformed record','malformed digest','oversized record','unexecuted plan',
    'conflicting revision','wrong owner','wrong target','changed primary','changed backup','changed external copy','changed metadata',
    'wrong workspace','context changed during verification','missing clearance','withdrawn','other approval','unverified exclusivity',
    'competing holder','interrupted record','torn record','changed history','later apply','linked evidence file','redirected evidence parent','journal capacity') {
    Test-Case "bootstrap reconciliation $mode" {
        $directory = [IO.Directory]::CreateTempSubdirectory('denz-reconciliation-')
        $holder = $null
        $junction = $null
        try {
            $fixture = Initialize-FixtureApplyCheckout $directory.FullName local -MigrationBackend
            $apply = $fixture.Approval
            $root = $apply.Root
            $clock = [DateTimeOffset]::UtcNow.AddMinutes(-5)
            $stampFormat = "yyyy-MM-dd'T'HH:mm:ss'Z'"
            $culture = [Globalization.CultureInfo]::InvariantCulture
            $stamp = $clock.ToString($stampFormat,$culture)
            $empty = '{"version":4,"serial":0,"lineage":"","resources":[],"outputs":{}}'
            Write-FixtureSavedPlan $apply $fixture.Metadata.backend default $empty $stamp
            $earlier = $apply.Clone()
            $earlier.PlanPath = Join-Path $root 'refused.tfplan'
            Write-FixtureSavedPlan $earlier $fixture.Metadata.backend default $empty $clock.AddSeconds(-1).ToString($stampFormat,$culture)
            if ($earlier.Digest -ceq $apply.Digest) { throw 'Fixture plans did not differ in bytes.' }
            $plan = [IO.File]::OpenRead($apply.PlanPath)
            $refused = [IO.File]::OpenRead($earlier.PlanPath)
            try {
                $local = Get-BootstrapApplyBackend (Get-BootstrapApplyCheckout $apply.Checkout $apply.Revision) local -MetadataOnly
                $saved = Read-BootstrapPlanSnapshot $plan $root $local
                $other = Read-BootstrapPlanSnapshot $refused $root $local
                if (!(Test-OwnerJsonEqual $saved.Prior $other.Prior) -or !(Test-OwnerJsonEqual $saved.Previous $other.Previous)) {
                    throw 'Fixture prior states differ.'
                }
            }
            finally { $refused.Dispose(); $plan.Dispose() }

            $private = Join-Path $directory.FullName private
            $journalPath = Join-Path $private 'bootstrap-attempts'
            function Get-BootstrapApplyJournalPath { $journalPath }
            $observed = @{ Sessions = 0; Terraform = 0; GitHub = 0 }
            function Connect-Owner {
                $observed.Sessions++
                if ($mode -ceq 'context changed during verification') { [IO.File]::AppendAllText($files.Review,"`n") }
                Get-FixtureOwnerTransport $owner
            }
            function terraform { $observed.Terraform++; throw 'fixture-private unexpected Terraform invocation' }
            function gh { $observed.GitHub++; throw 'fixture-private unexpected GitHub invocation' }
            $claim = $clock.AddSeconds(2)
            $result = $clock.AddSeconds(5)
            $scope = Get-OwnerLocalApplyScope $apply.StateTarget $owner
            [IO.File]::AppendAllText($journalPath,"claim $($apply.Digest) $($apply.Id) $($claim.Ticks) local:$scope`nresult succeeded $($result.Ticks)`n")
            if ($mode -ceq 'journal capacity') { Fill-FixtureOwnerJournal $journalPath 260 }
            $history = [IO.File]::ReadAllBytes($journalPath)

            $state = ConvertTo-Json (Get-BootstrapFixtureState) -Depth 40 -Compress
            $primary = $apply.StateTarget
            $backup = Join-Path $root 'terraform.tfstate.backup'
            $metadata = Join-Path $root '.terraform/terraform.tfstate'
            $workspace = Join-Path $root '.terraform/environment'
            $override = Join-Path $root 'backend_override.tf'
            $external = Join-Path $private 'retained.tfstate'
            foreach ($path in $primary,$backup,$external) { [IO.File]::WriteAllText($path,$state) }
            if ($mode -cne 'override present') { [IO.File]::Delete($override) }
            $checkout = Get-BootstrapApplyCheckout $apply.Checkout $apply.Revision
            $prepared = Get-BootstrapPreparedEvidence $checkout $owner -PreparedMigration

            $original = @{}
            foreach ($name in 'Checkout','Root','Revision','Environment','Workspace','Backend','Owner','Cloud','Tenant','Subscription') {
                $original[$name] = $apply[$name]
            }
            $original.Source = $apply.PlanPath
            $original.SourceEvidence = $apply.Digest
            $original.Target = $primary
            $original.TargetEvidence = 'absent'
            $files = @{}
            foreach ($name in 'Review','Execution','Preparation','Export') { $files[$name] = Join-Path $private "$name.json" }
            $export = Get-FixtureBootstrapExport 'first local'
            [IO.File]::WriteAllText($files.Export,$export)
            $review = @{ Attempt = $apply.Id; Context = $original.Clone(); ExportDigest = Get-OwnerOperationFingerprint $export
                ReviewedAt = $clock.AddSeconds(1).ToString('o') }
            $execution = @{ Attempt = $apply.Id; Context = $original.Clone(); StartedAt = $clock.AddSeconds(3).ToString('o')
                ExitedAt = $clock.AddSeconds(4).ToString('o'); ExitCode = 0; ReadbackDigest = $prepared.PrimaryDigest
                Lineage = $prepared.State.lineage; Serial = $prepared.State.serial }
            $preparation = @{ Attempt = $apply.Id; Context = $original.Clone(); PreparedAt = $clock.AddSeconds(6).ToString('o')
                ExternalCopies = @{ $external = Get-SnapshotFileDigest $external } }
            foreach ($name in 'PrimaryDigest','MetadataDigest','WorkspaceDigest','Override','BackupDigest') { $preparation[$name] = $prepared[$name] }
            switch ($mode) {
                'malformed digest' { $execution.ReadbackDigest = $execution.ReadbackDigest.Insert(1,[string][char]0x00AD) }
                'conflicting revision' { $execution.Context.Revision = 'f' * 40 }
                'wrong owner' { $review.Context.Owner = $reviewer }
                'wrong target' { $preparation.Context.Target = Join-Path $root 'other.tfstate' }
            }
            [IO.File]::WriteAllText($files.Review,(ConvertTo-Json $review -Depth 8 -Compress))
            [IO.File]::WriteAllText($files.Execution,(ConvertTo-Json $execution -Depth 8 -Compress))
            [IO.File]::WriteAllText($files.Preparation,(ConvertTo-Json $preparation -Depth 8 -Compress))
            $context = $original.Clone()
            $context.Target = $journalPath
            $context.TargetEvidence = Get-OwnerOperationFingerprint ([Text.Encoding]::UTF8.GetString($history))
            $context.FileInventoryDigest = (Read-BootstrapReconciliationRecords $files).Digest
            $procedure = 'bootstrap provenance reconciliation'
            $clearance = @{ Status = 'independently cleared'; Procedure = $procedure; ToolingRevision = Get-OwnerToolingRevision }
            $exclusivity = @{ Status = 'verified exclusive'; Procedure = $procedure; Conversation = $apply.Conversation; Context = $context }
            $approval = @{ Status = 'explicit'; Source = 'owner'; Procedure = $procedure; Conversation = $apply.Conversation; Context = $context
                Id = [guid]::NewGuid().ToString() }

            $migration = $original.Clone()
            $migration.Source = $primary
            $migration.SourceEvidence = $prepared.PrimaryDigest
            $migration.Target = "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate"
            $migration.TargetEvidence = 'absent'
            switch ($mode) {
                'linked evidence file' {
                    $linked = Join-Path $private 'linked-review.json'
                    $null = New-Item -ItemType HardLink -Path $linked -Target $files.Review
                    $files.Review = $linked
                }
                'redirected evidence parent' {
                    $junction = Join-Path $directory.FullName 'redirected'
                    $null = New-Item -ItemType Junction -Path $junction -Target $private
                    $files.Review = Join-Path $junction 'Review.json'
                }
                'missing record' { [IO.File]::Delete($files.Review) }
                'malformed record' { [IO.File]::WriteAllText($files.Execution,'fixture-private malformed') }
                'oversized record' { [IO.File]::WriteAllText($files.Preparation,(' ' * (64KB + 1))) }
                'unexecuted plan' { $context.Source = $earlier.PlanPath; $context.SourceEvidence = $earlier.Digest }
                'changed primary' { [IO.File]::AppendAllText($primary,"`n") }
                'changed backup' { [IO.File]::AppendAllText($backup,"`n") }
                'changed external copy' { [IO.File]::AppendAllText($external,"`n") }
                'changed metadata' { [IO.File]::AppendAllText($metadata,"`n") }
                'wrong workspace' { [IO.File]::WriteAllText($workspace,'other') }
                'missing clearance' { $clearance = $null }
                'withdrawn' { $approval.Status = 'withdrawn' }
                'other approval' { $approval.Procedure = 'bootstrap migration' }
                'unverified exclusivity' { $exclusivity.Status = 'unknown' }
                'competing holder' { $holder = Open-OwnerOperationJournal $root }
                'interrupted record' {
                    [IO.File]::AppendAllText($journalPath,"reconcile $([guid]::NewGuid()) $($clock.AddSeconds(7).Ticks) $($apply.Id) $($context.TargetEvidence) $($context.FileInventoryDigest)`n")
                }
                'torn record' { [IO.File]::AppendAllText($journalPath,'reconcile incomplete') }
                'changed history' { [IO.File]::AppendAllText($journalPath,"native-plan $('A' * 64)`n") }
                'later apply' { [IO.File]::AppendAllText($journalPath,"claim $('A' * 64) $([guid]::NewGuid()) $($clock.AddSeconds(7).Ticks) local:$scope`n") }
            }
            if ($mode -cin 'linked evidence file','redirected evidence parent') {
                $indirect = $files.Review
                $realRead = ${function:Read-OwnerOperationFile}
                function Get-Acl {
                    param([string]$LiteralPath)
                    if ($LiteralPath -ceq $indirect) { $observed.IndirectAcl++ }
                    Microsoft.PowerShell.Security\Get-Acl -LiteralPath $LiteralPath
                }
                function Read-OwnerOperationFile {
                    param([string]$Path,[int]$Limit = 16MB)
                    if ($Path -ceq $indirect) { $observed.IndirectRead++ }
                    & $realRead $Path $Limit
                }
            }
            if ($mode -ceq 'journal capacity') {
                $available = 1MB - [IO.FileInfo]::new($journalPath).Length
                $claimSize = "reconcile $($approval.Id) $([DateTimeOffset]::UtcNow.Ticks) $($apply.Id) $($context.TargetEvidence) $($context.FileInventoryDigest)`n".Length
                $receiptSize = "result succeeded $([DateTimeOffset]::UtcNow.Ticks) reconciled:$($apply.Revision) $('A' * 64) $owner $($prepared.State.serial) $($prepared.Digest)`n".Length
                if ($available -lt $claimSize -or $available -ge ($claimSize + $receiptSize)) { throw 'Fixture is not at the reconciliation claim-only boundary.' }
            }
            $journalBefore = if (!$holder) { Get-SnapshotFileDigest $journalPath }
            $inventory = @($primary,$backup,$external,$override,$metadata,$workspace,$apply.PlanPath,$earlier.PlanPath)
            $before = @(foreach ($path in $inventory) { if (Test-Path -LiteralPath $path) { Get-SnapshotFileDigest $path } else { 'absent' } })
            $ready = $mode -cin 'prepared restart','override present'
            $proof = $null
            if ($ready) {
                $preview = Invoke-BootstrapProvenanceReconciliation $context $files $clearance $exclusivity $apply.Conversation -Evidence ([ref]$proof)
                if ($preview -cne 'Bootstrap provenance reconciliation: evidence verified for private review; no binding recorded.' -or
                    $proof.Id -cne $apply.Id -or $proof.ReconciliationId -or (Get-SnapshotFileDigest $journalPath) -cne $journalBefore) {
                    throw 'Private review recorded authority or selected another attempt.'
                }
                $journal = Open-OwnerOperationJournal $root
                try { $unapproved = try { Read-BootstrapMigrationSourceProof $journal $migration $context $files } catch { $null } }
                finally { $journal.Dispose() }
                if ($unapproved) { throw 'Private review established migration source authority.' }
            }
            $outcome = Invoke-BootstrapProvenanceReconciliation $context $files $clearance $exclusivity $apply.Conversation $approval ([ref]$proof)
            if ($mode -cin 'linked evidence file','redirected evidence parent' -and ($observed.IndirectAcl -or $observed.IndirectRead -or $observed.Sessions)) {
                throw 'Reconciliation reached ACL, file-content or account access for indirect evidence.'
            }
            if ($mode -ceq 'journal capacity' -and $observed.Sessions -ne 1) { throw 'Reconciliation did not reach its capacity check.' }
            if ($holder) { $holder.Dispose(); $holder = $null }
            if ($ready) {
                if ($outcome -cne 'Bootstrap provenance reconciliation: verified binding.' -or $proof.Id -cne $apply.Id -or
                    $proof.Revision -cne $apply.Revision -or $proof.ReconciliationId -cne $approval.Id) { throw 'Executed plan was not reconciled.' }
                $updated = [IO.File]::ReadAllBytes($journalPath)
                if ([Convert]::ToHexString($updated,0,$history.Length) -cne [Convert]::ToHexString($history)) { throw 'Original history bytes changed.' }
                $afterAppend = Get-SnapshotFileDigest $journalPath
                $restart = $null
                $read = Invoke-BootstrapProvenanceReconciliation $context $files $clearance $exclusivity $apply.Conversation -Evidence ([ref]$restart)
                $replay = Invoke-BootstrapProvenanceReconciliation $context $files $clearance $exclusivity $apply.Conversation $approval
                if ($read -cne $outcome -or !(Test-OwnerJsonEqual $restart $proof) -or
                    $replay -cne 'Bootstrap provenance reconciliation: incomplete verification.' -or (Get-SnapshotFileDigest $journalPath) -cne $afterAppend) {
                    throw 'Restart or replay changed the durable binding.'
                }
                $journal = Open-OwnerOperationJournal $root
                try { $source = Read-BootstrapMigrationSourceProof $journal $migration $context $files }
                finally { $journal.Dispose() }
                if (!(Test-OwnerJsonEqual $source $proof)) { throw 'Migration source did not revalidate reconciliation.' }
                foreach ($path in $metadata,$primary,$files.Execution,$workspace) {
                    $savedBytes = if (Test-Path -LiteralPath $path) { ,([IO.File]::ReadAllBytes($path)) }
                    [IO.File]::AppendAllText($path,"`n")
                    $journal = Open-OwnerOperationJournal $root
                    try { $changed = try { Read-BootstrapMigrationSourceProof $journal $migration $context $files } catch { $null } }
                    finally { $journal.Dispose() }
                    if ($changed) { throw 'Changed prepared evidence remained usable for migration.' }
                    if ($null -ne $savedBytes) { [IO.File]::WriteAllBytes($path,$savedBytes) }
                    else { [IO.File]::Delete($path) }
                }
            }
            elseif ($outcome -cne 'Bootstrap provenance reconciliation: incomplete verification.' -or $proof -or
                ($journalBefore -and (Get-SnapshotFileDigest $journalPath) -cne $journalBefore) -or
                (!$journalBefore -and [Convert]::ToHexString([IO.File]::ReadAllBytes($journalPath)) -cne [Convert]::ToHexString($history))) {
                throw 'Reconciliation did not preserve refusal evidence.'
            }
            $after = @(foreach ($path in $inventory) { if (Test-Path -LiteralPath $path) { Get-SnapshotFileDigest $path } else { 'absent' } })
            if (($after -join ' ') -cne ($before -join ' ') -or $observed.Terraform -or $observed.GitHub) {
                throw 'Reconciliation changed local files, ran Terraform or contacted GitHub.'
            }
            if ($mode -ceq 'prepared restart') {
                Assert-FixtureGuardedBootstrapMigration $apply $directory.FullName $mode $context $files $preparation.ExternalCopies
            }
        }
        finally {
            if ($holder) { $holder.Dispose() }
            if ($junction -and [IO.Directory]::Exists($junction)) { [IO.Directory]::Delete($junction) }
            Remove-Item -LiteralPath $directory.FullName -Recurse -Force
        }
    }
}
