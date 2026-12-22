#Requires -Version 7.4

$devFixtureInitOutput = @'
Initializing the backend...

Successfully configured the backend "azurerm"! Terraform will automatically
use this backend unless the backend configuration changes.
Initializing provider plugins...

Terraform has been successfully initialized!

You may now begin working with Terraform. Try running "terraform plan" to see
any changes that are required for your infrastructure. All Terraform commands
should now work.

If you ever set or change modules or backend configuration for Terraform,
rerun this command to reinitialize your working directory. If you forget, other
commands will detect it and remind you to do so if necessary.
'@
$devFixtureRunner = ${function:Invoke-SnapshotTerraform}

function Invoke-FixtureDevRunner {
    param($Root, [string[]]$Arguments, [switch]$AllowStderr)
    $node = Microsoft.PowerShell.Core\Get-Command node.exe -CommandType Application | Select-Object -First 1
    function Get-Command {
        param($Name,$CommandType)
        if ($Name -cne 'terraform' -or $CommandType -cne 'Application') { throw 'Unexpected CLI lookup.' }
        return $node
    }
    & $devFixtureRunner $Root $Arguments -CaptureOutput -RequireEmptyError:(!$AllowStderr)
}

function Assert-FixtureDevDeploymentPending {
    if ($phase.GitHub -or [IO.File]::Exists($githubAttempts) -or [IO.File]::ReadAllText($deploymentGate) -cne 'pending') {
        throw 'Dev initialization attempted GitHub activity or changed the deployment gate.'
    }
}

function Assert-FixtureDevHandoffRejectsChangedReadback {
    foreach ($field in 'Version','ETag','Digest','HistoryDigest','Incomplete history') {
        $devVersions = $originalVersions.Clone()
        $devETags = $originalETags.Clone()
        $state = $initial
        $omitHistoricalVersion = $false
        switch ($field) {
            'Version' { $devVersions[-1] = $stamp.AddSeconds(9).UtcDateTime.ToString($stampFormat,$invariant) }
            'ETag' { $devETags[-1] = '"differentCurrent"' }
            'Digest' { $state = "$initial`n" }
            'HistoryDigest' { $devETags[0] = '"differentHistorical"' }
            'Incomplete history' { $omitHistoricalVersion = $true }
        }
        foreach ($path in $devPath,"$devPath.3","$devPath.4") { [IO.File]::WriteAllText($path,$state) }
        $transport = Get-FixtureOwnerTransport $owner
        try {
            if ($omitHistoricalVersion) {
                $reply = Send-OwnerRequest $transport $context.Target -StateBytes
                Assert-CurrentStateProperties $reply
                $observed = Read-StateFirstUseBlob $reply dev
                Assert-InitialDevState $observed.State
                $historyCount = @(Read-StateFirstUseHistory $transport dev).Count
                if ($historyCount -ne 3 -or $observed.Version -cne $receipt.Version -or $observed.ETag -cne $receipt.ETag -or
                    $observed.Digest -cne $receipt.Digest) { throw 'Handoff fixture changed more than one missing historical version.' }
            }
            else {
                $observed = Read-VerifiedDevInitialization $transport
                $changed = @('Version','ETag','Digest','HistoryDigest' | Where-Object { $observed[$_] -cne $receipt[$_] })
                $expectedChanges = if ($field -eq 'HistoryDigest') { $field } else { "$field|HistoryDigest" }
                if (($changed -join '|') -cne $expectedChanges) { throw "Handoff fixture changed the wrong receipt fields: $field." }
            }
        }
        finally { $transport.Deadline.Dispose(); $transport.Client.Dispose() }

        $readsBefore = $phase.VersionGets
        $expectedReads = if ($field -eq 'HistoryDigest') { 4 } else { 0 }
        $verdict = Invoke-DevStateInitialization @parameters -VerifyForCi
        $journal = Open-OwnerOperationJournal $context.Root
        try { $durable = Read-BootstrapApplyJournal $journal } finally { $journal.Dispose() }
        $statesAfter = @($devPath,"$devPath.3","$devPath.4" | ForEach-Object { [IO.File]::ReadAllText($_) })
        if ($verdict -cne $incomplete -or $phase.VersionGets -ne ($readsBefore + $expectedReads) -or $phase.Calls.Count -ne 3 -or
            $review -or $work -or $durable.Pending -or !(Test-OwnerJsonEqual $receipt $durable.VerifiedDevInitialization) -or
            [IO.File]::ReadAllText($journalPath) -cne $after -or @($statesAfter | Where-Object { $_ -cne $state }).Count -or
            [IO.File]::ReadAllText("$devPath.1") -cne '' -or [IO.File]::ReadAllText("$devPath.2") -cne '') {
            throw "Changed $field cleared CI or altered the durable initialization evidence."
        }
        Assert-FixtureDevDeploymentPending
    }
    foreach ($path in $devPath,"$devPath.3","$devPath.4") { [IO.File]::WriteAllText($path,$initial) }
}

foreach ($mode in 'first','missing approval','withdrawn','other procedure','other conversation','different revision','wrong clearance','wrong tooling',
    'wrong owner','unconfirmed exclusion','missing effect','unreviewed digest','wrong target','wrong pinned backend','wrong workspace','linked config',
    'existing empty','existing populated','zero bytes','established missing','unknown rollout','prior history','snapshot history','other workspace history',
    'denied absence','wrong absence error','incomplete page','misplaced deleted history','appeared after claim','stale migration','missing migration','historical migration',
    'wrong listing prefix','wrong listing container','wrong listing marker',
    'generic dev history','pending dev history','competing journal','wrong effective key','unexpected prompt','malformed prompt','repeated prompt',
    'failed init','nonempty readback','nonempty output readback','malformed resources readback',
    'missing postwrite version','outstanding lease','stale dev ETag','stale dev version','incomplete failure diagnosis',
    'diagnosis missing listed current','diagnosis version mismatch','diagnosis ETag mismatch','diagnosis length mismatch') {
    Test-Case "dev initialization $mode" {
        $directory = [IO.Directory]::CreateTempSubdirectory('denz-dev-init-')
        $heldJournal = $null
        $originalPath = $env:PATH
        try {
            $githubAttempts = Join-Path $directory.FullName 'github-attempts'
            [IO.File]::WriteAllText((Join-Path $directory.FullName 'gh.cmd'),"@echo off`r`n>>`"%~dp0github-attempts`" echo unexpected`r`nexit /b 91`r`n")
            $gitBin = Split-Path (Get-Command git.exe -CommandType Application | Select-Object -First 1).Source
            $nodeBin = Split-Path (Get-Command node.exe -CommandType Application | Select-Object -First 1).Source
            $env:PATH = @($directory.FullName,$gitBin,$nodeBin,$PSHOME,"$env:SystemRoot\System32") -join [IO.Path]::PathSeparator
            if (@(Get-Command gh,gh.exe,gh.cmd -CommandType Application -All -ErrorAction SilentlyContinue |
                Where-Object Source -CNE (Join-Path $directory.FullName 'gh.cmd')).Count) { throw 'Real GH CLI is in the dev fixture path.' }
            $fixture = (Initialize-FixtureApplyCheckout $directory.FullName remote).Approval
            $context = Get-FixtureOperationContext $fixture
            $context.Remove('Source')
            $context.Remove('SourceEvidence')
            $context.Root = Join-Path $context.Checkout 'infra'
            $context.Environment = 'dev'
            $context.Target = "$stateOrigin/tfstate-dev/dev.tfstate"
            $context.TargetEvidence = 'absent'
            $configPath = Join-Path $context.Root 'env/dev.backend.hcl'
            $null = [IO.Directory]::CreateDirectory((Split-Path $configPath -Parent))
            $config = [IO.File]::ReadAllText((Join-Path $PSScriptRoot '../env/dev.backend.hcl'))
            [IO.File]::WriteAllText($configPath,$config)
            # The pinned dev checkout has compute code; it must never be inherited by the temporary root.
            [IO.File]::WriteAllText((Join-Path $context.Root 'compute.tf'),'resource "terraform_data" "fixture" {}')
            & git -C $context.Checkout add -- infra/env/dev.backend.hcl infra/compute.tf *> $null
            & git -C $context.Checkout -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false commit -qm 'Synthetic dev root' *> $null
            if ($LASTEXITCODE) { throw 'Could not pin the synthetic dev checkout.' }
            $context.Revision = & git -C $context.Checkout rev-parse HEAD
            $journalPath = Join-Path $directory.FullName 'private/bootstrap-attempts'
            function Get-BootstrapApplyJournalPath { $journalPath }
            $foundation = Get-BootstrapFixtureState
            $foundation.serial = 2L
            $bootstrapPath = Join-Path $directory.FullName 'bootstrap.state'
            [IO.File]::WriteAllText($bootstrapPath,(ConvertTo-Json $foundation -Compress -Depth 40))
            $sourceProofMode = switch ($mode) {
                'missing migration' { 'local apply without migration' }
                'historical migration' { 'plain historical migration' }
                default { 'after resolved migration' }
            }
            Write-FixtureBootstrapSourceProof $fixture $sourceProofMode -MigratedDigest (Get-SnapshotFileDigest $bootstrapPath)
            $procedure = 'dev initialization'
            $conversation = 'fixture-current'
            $attempt = [guid]::NewGuid().ToString()
            $clearance = @{ Status = 'independently cleared'; Procedure = $procedure; ToolingRevision = Get-OwnerToolingRevision }
            $exclusion = @{ Status = 'verified exclusive'; Procedure = $procedure; Conversation = $conversation; Context = $context.Clone() }
            $approval = @{ Status = 'explicit'; Source = 'owner'; Procedure = $procedure; Conversation = $conversation
                Id = $attempt; Context = $null; InitializationEffects = @{ FirstUse = $true; ZeroByteCreation = $true; EmptyStateInitialization = $true
                    LeaseAcquisition = $true; LeaseRelease = $true; LeaseMetadataWrites = $true; PrivateWorkingRoot = $true } }
            $review = $work = $null
            $parameters = @{ Context = $context; Clearance = $clearance; Exclusivity = $exclusion; CurrentConversation = $conversation
                AttemptId = $attempt; RolloutHistory = 'verified first use'; Evidence = [ref]$review; PrivateDirectory = [ref]$work }
            $expectedWork = Join-Path (Split-Path $journalPath -Parent) "dev-init-$attempt"
            $devPath = Join-Path $directory.FullName 'current-dev.state'
            $initial = '{"version":4,"terraform_version":"1.14.9","serial":1,"lineage":"' + $reviewer + '","outputs":{},"resources":[],"check_results":null}'
            $persisted = switch ($mode) {
                'nonempty readback' { $initial.Replace('"resources":[]','"resources":[{}]') }
                'nonempty output readback' { $initial.Replace('"outputs":{}','"outputs":{"Count":0}') }
                'malformed resources readback' { $initial.Replace('"resources":[]','"resources":{"Count":0}') }
                default { $initial }
            }
            $contradictoryDiagnosis = $mode -cin 'diagnosis missing listed current','diagnosis version mismatch','diagnosis ETag mismatch','diagnosis length mismatch'
            $failedInit = $contradictoryDiagnosis -or $mode -cin 'failed init','incomplete failure diagnosis'
            $incompleteDiagnosis = $failedInit -and $mode -cne 'failed init'
            $phase = @{ Active = $false; DevHeads = 0; VersionGets = 0; Diagnosis = 0; Calls = [Collections.Generic.List[string]]::new(); GitHub = 0 }
            $deploymentGate = Join-Path $directory.FullName 'synthetic-deployment-gate'
            [IO.File]::WriteAllText($deploymentGate,'pending')
            $stamp = [DateTimeOffset]'2026-12-21T12:00:00Z'
            $stampFormat = "yyyy-MM-dd'T'HH:mm:ss.fffffff'Z'"
            $invariant = [Globalization.CultureInfo]::InvariantCulture
            $devVersions = @(1..4 | ForEach-Object { $stamp.AddSeconds($_).UtcDateTime.ToString($stampFormat,$invariant) })
            $devETags = @('"dev1"','"dev2"','"dev3"','"dev4"')
            $omitHistoricalVersion = $false
            $lock = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes((ConvertTo-Json @{
                ID = [guid]::NewGuid().ToString(); Operation = 'init'; Info = ''; Who = 'operator@fixture'; Version = '1.14.9'
                Created = $stamp.UtcDateTime.ToString('o'); Path = 'tfstate-dev/dev.tfstate'
            } -Compress)))

            function Connect-Owner {
                $mockOwner = if ($phase.Active -and $mode -ceq 'wrong owner') { $reviewer } else { $owner }
                Get-FixtureOwnerTransport $mockOwner
            }
            function Assert-StateStorageAccount { param($Transport) if ($Transport.Owner -cne $owner) { throw 'Unexpected storage owner.' } }
            function Read-OwnerResource {
                param($Transport,$Id)
                if ($Transport.Owner -cne $owner -or $Id -cne "$stateId/blobServices/default/containers/tfstate-dev") { throw 'Unexpected ARM fixture request.' }
                @{ properties = @{ publicAccess = 'None' } }
            }
            function gh { $phase.GitHub++; throw 'Unexpected GitHub CLI activity.' }
            function Read-GitHubEvidence { $phase.GitHub++; throw 'Unexpected GitHub evidence request.' }
            function Get-OwnerToken { throw 'Unexpected token request.' }
            function Send-OwnerRequest {
                param($Transport,$Url,$Method = 'GET',[switch]$StateBytes,[switch]$Anonymous,$Headers,$Body)
                if ($Transport.Owner -cne $owner -or $Method -cnotin 'GET','HEAD' -or $Anonymous -or $Headers -or $Body) { throw 'Unexpected owner request.' }
                if ($Transport.ReadOnly) {
                    if ($Transport.InspectionKey -cne 'dev' -or $Method -cne 'GET' -or $Url -cnotlike "$stateOrigin/tfstate-dev*") {
                        throw 'Unexpected diagnosis scope.'
                    }
                    $phase.Diagnosis++
                    if ($mode -ceq 'incomplete failure diagnosis') { return @{ Status = 403 } }
                }
                $bootstrapUrl = "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate"
                if ($Url -ceq $bootstrapUrl) {
                    $bytes = [IO.File]::ReadAllBytes($bootstrapPath)
                    return @{ Status = 200; Length = $bytes.LongLength; Bytes = $bytes; 'x-ms-version-id' = $fixture.StateVersion
                        ETag = $(if ($phase.Active -and $mode -ceq 'stale migration') { '"stale"' } else { $fixture.StateETag })
                        'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available' }
                }
                if ($Url -ceq "$stateOrigin/tfstate-bootstrap`?restype=container&comp=list&prefix=bootstrap.tfstate&include=versions,deleted" -and $Method -ceq 'GET') {
                    return @{ Status = 200; Body = "<EnumerationResults><Blobs><Blob><Name>bootstrap.tfstate</Name><VersionId>$($fixture.StateVersion)</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob></Blobs><NextMarker /></EnumerationResults>" }
                }
                $list = "$stateOrigin/tfstate-dev`?restype=container&comp=list&prefix=dev.tfstate&include=versions%2Cdeleted%2Cdeletedwithversions%2Csnapshots%2Cuncommittedblobs"
                if ($Url -ceq $list -and $Method -ceq 'GET') {
                    $entries = $marker = $misplaced = ''
                    $prefix = 'dev.tfstate'
                    $containerName = 'tfstate-dev'
                    $startingMarker = ''
                    if ([IO.File]::Exists("$devPath.4")) {
                        $entries = @(for ($index = 0; $index -lt 4; $index++) {
                            if ($index -eq 1 -and ($omitHistoricalVersion -or $mode -ceq 'missing postwrite version')) { continue }
                            $isCurrent = ($index -eq 3).ToString().ToLowerInvariant()
                            $size = [IO.FileInfo]::new("$devPath.$($index + 1)").Length
                            $listedETag = $devETags[$index].Trim('"')
                            "<Blob><Name>dev.tfstate</Name><VersionId>$($devVersions[$index])</VersionId><IsCurrentVersion>$isCurrent</IsCurrentVersion><Properties><Etag>$listedETag</Etag><Content-Length>$size</Content-Length></Properties></Blob>"
                        }) -join ''
                    }
                    elseif ([IO.File]::Exists($devPath)) {
                        $listedVersion = if ($Transport.ReadOnly -and $mode -ceq 'diagnosis version mismatch') { $devVersions[0] } else { $devVersions[-1] }
                        $listedETag = if ($Transport.ReadOnly -and $mode -ceq 'diagnosis ETag mismatch') { 'changed' } else { $devETags[-1].Trim('"') }
                        $size = [IO.FileInfo]::new($devPath).Length
                        if ($Transport.ReadOnly -and $mode -ceq 'diagnosis length mismatch') { $size++ }
                        $entries = "<Blob><Name>dev.tfstate</Name><VersionId>$listedVersion</VersionId><IsCurrentVersion>true</IsCurrentVersion><Properties><Etag>$listedETag</Etag><Content-Length>$size</Content-Length></Properties></Blob>"
                    }
                    elseif ($phase.Active) {
                        switch ($mode) {
                            'prior history' { $entries = "<Blob><Name>dev.tfstate</Name><VersionId>$($devVersions[0])</VersionId><Deleted>true</Deleted></Blob>" }
                            'misplaced deleted history' { $misplaced = "<Blob><Name>dev.tfstate</Name><VersionId>$($devVersions[0])</VersionId><Deleted>true</Deleted></Blob>" }
                            'snapshot history' { $entries = "<Blob><Name>dev.tfstate</Name><Snapshot>$($devVersions[0])</Snapshot></Blob>" }
                            'other workspace history' { $entries = '<Blob><Name>dev.tfstateenv:other</Name></Blob>' }
                            'incomplete page' { $marker = 'fixture-next' }
                            'wrong listing prefix' { $prefix = 'dev.other.tfstate' }
                            'wrong listing container' { $containerName = 'tfstate-bootstrap' }
                            'wrong listing marker' { $startingMarker = '<Marker>unexpected</Marker>' }
                        }
                    }
                    return @{ Status = 200; Body = "<EnumerationResults ServiceEndpoint=`"$stateOrigin/`" ContainerName=`"$containerName`"><Prefix>$prefix</Prefix>$startingMarker<Blobs>$entries</Blobs>$misplaced<NextMarker>$marker</NextMarker></EnumerationResults>" }
                }
                if ($Url -ceq "$list&marker=fixture-next" -and $mode -ceq 'incomplete page') { return @{ Status = 403 } }
                $etag = $devETags[-1]
                $actualVersion = $devVersions[-1]
                if ($Url -ceq $context.Target) {
                    if ($Method -ceq 'HEAD') { $phase.DevHeads++ }
                    if ($phase.Active -and $phase.DevHeads -eq 5 -and $mode -ceq 'appeared after claim') { [IO.File]::WriteAllText($devPath,$initial) }
                    if ($Transport.ReadOnly -and $mode -ceq 'diagnosis missing listed current') { return @{ Status = 404; 'x-ms-error-code' = 'BlobNotFound' } }
                    if (![IO.File]::Exists($devPath)) {
                        if ($phase.Active -and $mode -ceq 'denied absence') { return @{ Status = 403 } }
                        if ($phase.Active -and $mode -ceq 'wrong absence error') { return @{ Status = 404; 'x-ms-error-code' = 'ContainerNotFound' } }
                        return @{ Status = 404; 'x-ms-error-code' = 'BlobNotFound' }
                    }
                    $bytes = [IO.File]::ReadAllBytes($devPath)
                    if ($Method -ceq 'HEAD' -and $phase.VersionGets -ge 4) {
                        if ($mode -ceq 'stale dev ETag') { $etag = '"changed"' }
                        if ($mode -ceq 'stale dev version') { $actualVersion = $stamp.AddSeconds(9).UtcDateTime.ToString($stampFormat,$invariant) }
                    }
                    $reply = @{ Status = 200; Length = $bytes.LongLength; 'x-ms-version-id' = $actualVersion; ETag = $etag
                        'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available' }
                    if ($mode -ceq 'outstanding lease') { $reply.'x-ms-lease-status' = 'locked'; $reply.'x-ms-lease-state' = 'leased' }
                    if ($StateBytes) { $reply.Bytes = $bytes }
                    return $reply
                }
                if ($Method -cne 'GET' -or !$StateBytes -or !$Url.StartsWith($context.Target + '?versionid=',[StringComparison]::Ordinal)) {
                    throw 'Unexpected dev fixture request.'
                }
                $phase.VersionGets++
                $requested = [uri]::UnescapeDataString(([uri]$Url).Query.Substring(11))
                $index = [array]::IndexOf($devVersions,$requested) + 1
                $bytes = [IO.File]::ReadAllBytes("$devPath.$index")
                $reply = @{ Status = 200; Length = $bytes.LongLength; Bytes = $bytes; 'x-ms-version-id' = $requested; ETag = $devETags[$index-1] }
                if ($index -in 2,3) { $reply.'x-ms-meta-terraformlockid' = $lock }
                return $reply
            }

            function Invoke-SnapshotTerraform {
                param($Root,$Arguments,[switch]$CaptureOutput,[switch]$RequireEmptyError)
                $command = $Arguments -join ' '
                $phase.Calls.Add($command)
                if (!$CaptureOutput -or !$RequireEmptyError) { throw 'Expected private bounded Terraform result.' }
                if ($command -ceq 'version -json' -and $Root -ceq $context.Root) { return @{ ExitCode = 0; Output = '{"terraform_version":"1.14.9"}' } }
                if ($Root -cne $expectedWork -or [IO.File]::Exists((Join-Path $Root 'compute.tf')) -or
                    [IO.File]::ReadAllText((Join-Path $Root 'backend.tf')) -cnotmatch 'use_azuread_auth\s*=\s*true') { throw 'Unexpected native work root.' }
                $unlocked = $null
                try { $unlocked = Open-OwnerOperationJournal $context.Root }
                catch [IO.IOException] {
                    if ($_.Exception.GetBaseException().HResult -ne -2147024864) { throw }
                }
                if ($unlocked) { $unlocked.Dispose(); throw 'Operation exclusion was released during Terraform.' }
                switch -CaseSensitive ($command) {
                    'init -input=false -lock=true -no-color -lockfile=readonly -get=false -plugin-dir=.' {
                        if ($failedInit) {
                            [IO.File]::WriteAllText($devPath,'')
                            throw 'fixture-private interrupted native command'
                        }
                        $data = Join-Path $Root '.terraform'
                        $null = [IO.Directory]::CreateDirectory($data)
                        $backend = Read-FixtureBackendConfig dev
                        $backend.version = 3; $backend.terraform_version = '1.14.9'
                        $c = $backend.backend.config
                        $c.use_cli = $true; $c.snapshot = $false; $c.tenant_id = $tenant; $c.subscription_id = $subscription; $c.environment = 'public'
                        if ($mode -ceq 'wrong effective key') { $c.key = 'other.tfstate' }
                        [IO.File]::WriteAllText((Join-Path $data 'terraform.tfstate'),(ConvertTo-Json $backend -Depth 10 -Compress))
                        foreach ($index in 1..4) { [IO.File]::WriteAllText("$devPath.$index",$(if ($index -gt 2) { $persisted } else { '' })) }
                        [IO.File]::WriteAllText($devPath,$persisted)
                        if ($mode -ceq 'repeated prompt') {
                            $worker = Join-Path $directory.FullName 'prompt.cjs'
                            $transcript = Join-Path $directory.FullName 'transcript.txt'
                            [IO.File]::WriteAllText($transcript,"$devFixtureInitOutput`nfixture-private continue?`r`nfixture-private continue? ")
                            [IO.File]::WriteAllText($worker,@'
const fs = require('node:fs');
if (fs.readFileSync(0).length !== 0) process.exit(90);
process.stdout.write(fs.readFileSync(process.argv[2]));
'@)
                            $nativeResult = Invoke-FixtureDevRunner $Root @($worker,$transcript)
                            if ($nativeResult.ExitCode -ne 0 -or $nativeResult.Output -cne [IO.File]::ReadAllText($transcript)) {
                                throw 'Fixture child did not return success with the repeated prompt after observing closed stdin.'
                            }
                            $phase.NativePromptObserved = $true
                            return $nativeResult
                        }
                        $output = switch -CaseSensitive ($mode) {
                            'unexpected prompt' { "$devFixtureInitOutput`n  Enter a value: fixture-private" }
                            'malformed prompt' { $devFixtureInitOutput.Replace('Initializing provider plugins...',"Confirm fixture-private [y/N]?`t`nInitializing provider plugins...") }
                            default { $devFixtureInitOutput }
                        }
                        return @{ ExitCode = 0; Output = $output }
                    }
                    'workspace show' { return @{ ExitCode = 0; Output = 'default' } }
                    default { throw 'Unexpected Terraform command.' }
                }
            }

            $incomplete = 'Dev initialization: incomplete verification. No initialization or CI handoff.'
            $established = 'Dev initialization: earlier state or attempt evidence. Preserve existing state; missing established state requires recovery.'
            $unresolved = 'Dev initialization: outcome unresolved. Preserve evidence; no retry or CI handoff.'
            $before = [IO.File]::ReadAllText($journalPath)
            $preview = Invoke-DevStateInitialization @parameters
            Assert-FixtureDevDeploymentPending
            if ($mode -cin 'missing migration','historical migration') {
                if ($preview -cne $incomplete -or $review -or $work -or $phase.Calls.Count -or [IO.File]::ReadAllText($journalPath) -cne $before) {
                    throw 'Initialization accepted an absent or generic migration receipt.'
                }
                return
            }
            if ($preview -cne 'Dev initialization: first-use evidence verified for private review; no attempt recorded.' -or
                $review.WorkingRoot -cne $expectedWork -or $work -or (Test-Path -LiteralPath $expectedWork) -or
                $phase.Calls.Count -or [IO.File]::ReadAllText($journalPath) -cne $before) { throw "Initialization review was not read-only: $preview" }
            $context.FileInventoryDigest = $review.ReviewDigest
            $exclusion.Context = $context.Clone()
            $approval.Context = $context.Clone()
            $phase.Active = $true
            $phase.DevHeads = 0
            switch -CaseSensitive ($mode) {
                'missing approval' { $approval = $null }
                'withdrawn' { $approval.Status = 'withdrawn' }
                'other procedure' { $approval.Procedure = 'bootstrap migration' }
                'other conversation' { $approval.Conversation = 'fixture-other' }
                'different revision' { $approval.Context.Revision = 'a' * 40 }
                'wrong clearance' { $clearance.Procedure = 'bootstrap snapshot check' }
                'wrong tooling' { $clearance.ToolingRevision = 'b' * 64 }
                'unconfirmed exclusion' { $exclusion.Status = 'unverified' }
                'missing effect' { $approval.InitializationEffects.Remove('LeaseMetadataWrites') }
                'unreviewed digest' { $context.FileInventoryDigest = $exclusion.Context.FileInventoryDigest = $approval.Context.FileInventoryDigest = 'E' * 64 }
                'wrong target' { $context.Target = $exclusion.Context.Target = $approval.Context.Target = $fixture.StateTarget }
                'wrong pinned backend' { [IO.File]::WriteAllText($configPath,$config.Replace('dev.tfstate','other.tfstate')) }
                'wrong workspace' {
                    $data = Join-Path $context.Root '.terraform'
                    $null = [IO.Directory]::CreateDirectory($data)
                    [IO.File]::WriteAllText((Join-Path $data 'environment'),'other')
                }
                'linked config' {
                    $indirect = Join-Path $directory.FullName 'indirect.hcl'
                    [IO.File]::Move($configPath,$indirect)
                    $null = New-Item -ItemType HardLink -Path $configPath -Target $indirect
                }
                'existing empty' { [IO.File]::WriteAllText($devPath,$initial) }
                'existing populated' { [IO.File]::WriteAllText($devPath,$initial.Replace('"resources":[]','"resources":[{}]')) }
                'zero bytes' { [IO.File]::WriteAllText($devPath,'') }
                'established missing' { $parameters.RolloutHistory = 'established' }
                'unknown rollout' { $parameters.RolloutHistory = 'unverified' }
                { $_ -cin 'generic dev history','pending dev history' } {
                    $scope = Get-OwnerOperationFingerprint $context.Target.ToUpperInvariant()
                    $historical = [guid]::NewGuid().ToString()
                    $lines = "operation dev-initialization $scope $historical $([DateTimeOffset]::UtcNow.Ticks)`n"
                    if ($mode -ceq 'generic dev history') { $lines += "result succeeded $([DateTimeOffset]::UtcNow.Ticks)`n" }
                    [IO.File]::AppendAllText($journalPath,$lines)
                }
            }
            $before = [IO.File]::ReadAllText($journalPath)
            $beforeState = if ([IO.File]::Exists($devPath)) { [IO.File]::ReadAllText($devPath) }
            if ($mode -ceq 'competing journal') { $heldJournal = Open-OwnerOperationJournal $context.Root }
            $verdict = Invoke-DevStateInitialization @parameters -Approval $approval
            if ($heldJournal) { $heldJournal.Dispose(); $heldJournal = $null }
            $after = [IO.File]::ReadAllText($journalPath)
            Assert-FixtureDevDeploymentPending
            $expectedCalls = @('version -json','init -input=false -lock=true -no-color -lockfile=readonly -get=false -plugin-dir=.','workspace show')
            if ($mode -ceq 'first') {
                $receipt = $review
                $capturedWork = $work
                $journal = Open-OwnerOperationJournal $context.Root
                try { $recorded = Read-BootstrapApplyJournal $journal } finally { $journal.Dispose() }
                $stored = Read-OwnerState ([IO.File]::ReadAllText($devPath))
                if ($verdict -cne 'Dev initialization: verified.' -or $capturedWork -cne $expectedWork -or $stored.resources.Count -or $stored.outputs.psbase.Count -or
                    $stored.lineage -cne $reviewer -or $stored.serial -ne 1L -or $receipt.Digest -cne (Get-SnapshotFileDigest $devPath) -or
                    $receipt.Version -cne $devVersions[-1] -or $receipt.ETag -cne '"dev4"' -or $receipt.MigrationId -cne $recorded.VerifiedMigration.Id -or
                    !(Test-OwnerJsonEqual $receipt $recorded.VerifiedDevInitialization) -or $recorded.Pending -or $phase.VersionGets -ne 4 -or
                    ($phase.Calls -join '|') -cne ($expectedCalls -join '|')) { throw "Initialization or durable empty readback failed: $verdict ($($phase.Calls -join '|'))" }
                if ((Invoke-DevStateInitialization @parameters -Approval $approval) -cne $incomplete -or
                    (Invoke-DevStateInitialization @parameters -VerifyForCi) -cne 'Dev initialization: verified empty state for CI handoff.' -or
                    $phase.VersionGets -ne 8 -or $phase.Calls.Count -ne 3 -or [IO.File]::ReadAllText($journalPath) -cne $after -or
                    [IO.File]::ReadAllText($devPath) -cne $initial) {
                    throw 'Restart reused authority or CI handoff lacked fresh independent reads.'
                }
                Assert-FixtureDevDeploymentPending
                $originalVersions = $devVersions
                $originalETags = $devETags
                Assert-FixtureDevHandoffRejectsChangedReadback
                $versionGetsBeforeWrongContext = $phase.VersionGets
                [IO.File]::Move($devPath,"$devPath.saved")
                if ((Invoke-DevStateInitialization @parameters -VerifyForCi) -cne $incomplete) { throw 'A stale receipt cleared the missing target for CI.' }
                $parameters.AttemptId = [guid]::NewGuid().ToString()
                if ((Invoke-DevStateInitialization @parameters) -cne $established -or [IO.File]::Exists($devPath) -or
                    [IO.File]::ReadAllText("$devPath.saved") -cne $initial -or $phase.Calls.Count -ne 3 -or
                    [IO.File]::ReadAllText($journalPath) -cne $after) { throw 'Missing established dev state was recreated.' }
                [IO.File]::Move("$devPath.saved",$devPath)
                & git -C $context.Checkout -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false `
                    commit --allow-empty -qm 'Different synthetic dev revision' *> $null
                if ($LASTEXITCODE) { throw 'Could not advance the synthetic dev revision.' }
                $context.Revision = & git -C $context.Checkout rev-parse HEAD
                $exclusion.Context = $context.Clone()
                $parameters.AttemptId = $attempt
                if ((Invoke-DevStateInitialization @parameters -VerifyForCi) -cne $incomplete -or $phase.VersionGets -ne $versionGetsBeforeWrongContext -or
                    $phase.Calls.Count -ne 3 -or [IO.File]::ReadAllText($journalPath) -cne $after -or
                    [IO.File]::ReadAllText($devPath) -cne $initial) { throw 'A copied review digest cleared CI for a different pinned revision.' }
                Assert-FixtureDevDeploymentPending
                return
            }
            if ($failedInit -or $mode -cin 'appeared after claim','wrong effective key','unexpected prompt','malformed prompt','repeated prompt',
                'nonempty readback','nonempty output readback','malformed resources readback','missing postwrite version','outstanding lease','stale dev ETag','stale dev version') {
                $callCount = switch ($mode) {
                    'appeared after claim' { 1 }
                    { $failedInit -or $_ -cin 'wrong effective key','unexpected prompt','malformed prompt','repeated prompt' } { 2 }
                    default { 3 }
                }
                $journal = Open-OwnerOperationJournal $context.Root
                try {
                    $pending = Read-BootstrapApplyJournal $journal
                    $genericRejected = $false
                    try { Complete-OwnerOperationAttempt $journal $attempt succeeded }
                    catch { $genericRejected = $_.Exception.Message -ceq 'A dedicated procedure is required.' }
                }
                finally { $journal.Dispose() }
                if ($incompleteDiagnosis -or $mode -ceq 'malformed resources readback') {
                    $unresolved = $unresolved.Replace('Preserve evidence','Read-only diagnosis incomplete. Preserve evidence')
                }
                if ($verdict -cne $unresolved -or !$phase.Diagnosis -or $review -or $work -cne $expectedWork -or !$pending.Pending -or $pending.VerifiedDevInitialization -or
                    !$genericRejected -or $phase.Calls.Count -ne $callCount -or !$after.StartsWith($before,[StringComparison]::Ordinal) -or
                    [IO.File]::ReadAllText($journalPath) -cne $after) { throw "Unexpected uncertain outcome: $verdict ($($phase.Calls -join '|'))" }
                if ($contradictoryDiagnosis -and $phase.Diagnosis -ne 2) {
                    throw 'Diagnosis did not observe both the current read and history.'
                }
                if ($mode -cin 'unexpected prompt','malformed prompt','repeated prompt') {
                    if ($mode -ceq 'repeated prompt' -and !$phase.NativePromptObserved) { throw 'Native repeat-prompt fixture did not reach the transcript check.' }
                    $null = Assert-DevInitializationRoot $expectedWork (Get-DevInitializationBackend $context) $context -Initialized
                    $transport = Get-FixtureOwnerTransport $owner
                    try { $null = Read-VerifiedDevInitialization $transport }
                    finally { $transport.Deadline.Dispose(); $transport.Client.Dispose() }
                }
                $expectedState = if ($failedInit) { '' } else { $persisted }
                if (([IO.File]::Exists($devPath) -ne ($null -ne $expectedState)) -or
                    ($null -ne $expectedState -and [IO.File]::ReadAllText($devPath) -cne $expectedState) -or
                    (Invoke-DevStateInitialization @parameters -Approval $approval) -cne $incomplete -or
                    (Invoke-DevStateInitialization @parameters -VerifyForCi) -cne $incomplete -or $phase.Calls.Count -ne $callCount -or
                    [IO.File]::ReadAllText($journalPath) -cne $after -or $review -or $work) {
                    throw 'Uncertain attempt lost state bytes, accepted a retry or permitted handoff.'
                }
                if ($mode -cin 'nonempty readback','nonempty output readback','malformed resources readback') {
                    if ($phase.VersionGets -ne 0 -or [IO.File]::ReadAllText("$devPath.3") -cne $persisted -or
                        [IO.File]::ReadAllText("$devPath.4") -cne $persisted) { throw 'Invalid state readback changed historical evidence or advanced verification.' }
                }
                Assert-FixtureDevDeploymentPending
                return
            }
            $expectedVerdict = switch ($mode) {
                'missing approval' { 'Dev initialization: first-use evidence verified for private review; no attempt recorded.' }
                { $_ -cin 'established missing','generic dev history' } { $established }
                default { $incomplete }
            }
            $afterState = if ([IO.File]::Exists($devPath)) { [IO.File]::ReadAllText($devPath) }
            if ($verdict -cne $expectedVerdict -or $before -cne $after -or $work -or
                (Test-Path -LiteralPath $expectedWork) -or $phase.Calls.Count -or $afterState -cne $beforeState -or
                (Invoke-DevStateInitialization @parameters -VerifyForCi) -cne $incomplete) {
                throw "Dev initialization refusal changed the journal or state: $verdict"
            }
            Assert-FixtureDevDeploymentPending
        }
        finally {
            $env:PATH = $originalPath
            if ($heldJournal) { $heldJournal.Dispose() }
            Remove-Item -LiteralPath $directory.FullName -Recurse -Force
        }
    }
}

Test-Case 'dev initialization native runner drains substantial stderr with closed stdin' {
    $directory = [IO.Directory]::CreateTempSubdirectory('denz-dev-stderr-')
    try {
        $worker = Join-Path $directory.FullName 'stderr.cjs'
        $marker = Join-Path $directory.FullName 'stderr-written'
        [IO.File]::WriteAllText($worker,@'
const fs = require('node:fs');
const [mode, marker] = process.argv.slice(2);
setTimeout(() => process.exit(92), 12000);
if (fs.readFileSync(0).length !== 0) process.exit(90);
const count = mode === 'overflow' ? 160000 : 32000;
process.stderr.write('fixture-private\n'.repeat(count), () => {
  fs.writeFileSync(marker, 'closed stdin and drained stderr');
  process.stdout.write('output after stderr', () => {
    if (mode !== 'overflow') process.exit(0);
  });
});
'@)
        $allowed = Invoke-FixtureDevRunner $directory.FullName @($worker,'ordinary',$marker) -AllowStderr
        if ($allowed.ExitCode -ne 0 -or $allowed.Output -cne 'output after stderr') { throw 'Existing non-strict runner behavior changed.' }
        foreach ($volume in 'ordinary','overflow') {
            [IO.File]::Delete($marker)
            $clock = [Diagnostics.Stopwatch]::StartNew()
            $failure = ''
            try { $null = Invoke-FixtureDevRunner $directory.FullName @($worker,$volume,$marker) }
            catch { $failure = $_.Exception.Message }
            if ($failure -cne 'Unexpected private Terraform diagnostic.' -or $clock.Elapsed.TotalSeconds -ge 9) {
                throw 'Native diagnostics did not stop promptly and privately.'
            }
            if ($volume -eq 'ordinary' -and [IO.File]::ReadAllText($marker) -cne 'closed stdin and drained stderr') {
                throw 'Native child did not observe EOF and finish writing its diagnostics.'
            }
        }
    }
    finally { $directory.Delete($true) }
}

Test-Case 'dev initialization pinned CLI workspace and first backend open' {
    $directory = [IO.Directory]::CreateTempSubdirectory('denz-dev-cli-')
    $server = $null
    try {
        $root = (New-Item -ItemType Directory -Path (Join-Path $directory.FullName 'terraform')).FullName
        $log = Join-Path $directory.FullName 'requests.log'
        $state = Join-Path $directory.FullName 'fixture.tfstate'
        $worker = Join-Path $directory.FullName 'state-server.cjs'
        # HTTP is a loopback-only transport stand-in for the native CLI call sequence.
        # The pinned Azure StateMgr source and the Azure-shaped lifecycle fixtures cover its distinct writes.
        [IO.File]::WriteAllText($worker,@'
const http = require('node:http');
const fs = require('node:fs');
const [log, file] = process.argv.slice(2);
const server = http.createServer((request, response) => {
  fs.appendFileSync(log, `${request.method} ${request.url}\n`);
  if (request.method !== 'GET' || request.url !== '/fixture') {
    response.writeHead(405).end();
  } else if (!fs.existsSync(file)) {
    response.writeHead(404).end();
  } else {
    response.writeHead(200, {'Content-Type': 'application/json'}).end(fs.readFileSync(file));
  }
});
server.listen(0, '127.0.0.1', () => console.log(server.address().port));
'@)
        $info = [Diagnostics.ProcessStartInfo]::new((Get-Command node -CommandType Application | Select-Object -First 1).Source)
        $info.UseShellExecute = $false
        $info.RedirectStandardOutput = $true
        foreach ($argument in $worker,$log,$state) { $info.ArgumentList.Add($argument) }
        $server = [Diagnostics.Process]::Start($info)
        $port = $server.StandardOutput.ReadLineAsync().WaitAsync([TimeSpan]::FromSeconds(10)).GetAwaiter().GetResult()
        if ($port -cnotmatch '\A[0-9]+\z') { throw 'Pinned dev fixture loopback unavailable.' }
        [IO.File]::WriteAllText((Join-Path $root 'backend.tf'),"terraform {`n  backend `"http`" { address = `"http://127.0.0.1:$port/fixture`" }`n}`n")
        $version = Invoke-SnapshotTerraform $root @('version','-json') -CaptureOutput -RequireEmptyError
        if ($version.ExitCode -ne 0 -or (Read-OwnerJson $version.Output).terraform_version -cne '1.14.9') { throw 'Pinned Terraform required.' }
        $init = Invoke-SnapshotTerraform $root @('init','-input=false','-lock=true','-no-color','-lockfile=readonly','-get=false','-plugin-dir=.') `
            -CaptureOutput -RequireEmptyError
        $reads = [IO.File]::ReadAllLines($log) -join '|'
        if ($init.ExitCode -ne 0 -or $reads -cne 'GET /fixture|GET /fixture' -or [IO.File]::Exists($state)) {
            throw 'Pinned CLI init did not open the missing loopback state manager without input.'
        }
        # Only the backend name differs from the pinned provider-free Azure transcript.
        Assert-DevInitializationTranscript @{ ExitCode = $init.ExitCode; Output = $init.Output.Replace('backend "http"!','backend "azurerm"!') }
        $workspace = Invoke-SnapshotTerraform $root @('workspace','show') -CaptureOutput -RequireEmptyError
        if ($workspace.ExitCode -ne 0 -or $workspace.Output -cne 'default' -or ([IO.File]::ReadAllLines($log) -join '|') -cne $reads) {
            throw 'Workspace verification did not stay local.'
        }
    }
    finally {
        if ($server) {
            if (!$server.HasExited) { $server.Kill($true); $server.WaitForExit() }
            $server.Dispose()
        }
        $directory.Delete($true)
    }
}
