#Requires -Version 7.4

foreach ($toolingCase in 'clean','mismatched','dirty','stale entry revision','stale dependency revision','replaced loaded dependency') {
    Test-Case "operation tooling checkout $toolingCase" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-tooling-')
        try {
            $fixture = Initialize-FixtureApplyCheckout $dir.FullName local
            $checkout = $fixture.Approval.Checkout
            foreach ($relative in $ownerToolingFiles) {
                $target = Join-Path $checkout $relative
                $null = [IO.Directory]::CreateDirectory((Split-Path $target -Parent))
                [IO.File]::Copy((Join-Path $ownerToolingRoot $relative),$target)
            }
            & git -C $checkout add -- infra/owner infra/policy backend/scripts/publish-dev.ps1 *> $null
            if ($LASTEXITCODE) { throw 'Synthetic tooling staging failed.' }
            & git -C $checkout -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false commit --quiet -m 'Synthetic tooling revision' *> $null
            if ($LASTEXITCODE) { throw 'Synthetic tooling commit failed.' }
            $worker = Join-Path $dir.FullName 'tooling-worker.ps1'
            [IO.File]::WriteAllText($worker,@'
param($Checkout, $Mode, $OldRevision)
$ErrorActionPreference = 'Stop'
$entry = Join-Path $Checkout 'infra/owner/local-apply.ps1'
. $entry
$head = git -C $Checkout rev-parse --verify HEAD
if ((Get-OwnerToolingRevision) -cne $head) { throw 'Production loader did not bind the clean checkout.' }
$approval = @{ Status = 'explicit'; Source = 'owner'; SecurityCleared = $true; Id = [guid]::NewGuid().ToString()
    Intent = 'bootstrap apply'; Conversation = 'fixture-current'; Environment = 'shared/dev'; Cloud = 'AzureCloud'; Workspace = 'default'
    Backend = 'local'; Tenant = $tenant; Subscription = $subscription; Owner = '11111111-1111-4111-8111-111111111111'; Checkout = $Checkout
    Root = (Join-Path $Checkout 'infra/bootstrap'); Revision = $OldRevision; Digest = ('A' * 64); PlanName = 'fixture.tfplan'; StateDigest = 'absent' }
$approval.StateTarget = Join-Path $approval.Root 'terraform.tfstate'
$approval.PlanPath = Join-Path $approval.Root $approval.PlanName
$context = @{ Checkout = $Checkout; Root = $approval.Root; Revision = $OldRevision; Environment = 'shared/dev'; Cloud = 'AzureCloud'
    Workspace = 'default'; Backend = 'local'; Tenant = $tenant; Subscription = $subscription; Owner = $approval.Owner
    Target = $approval.StateTarget; TargetEvidence = 'absent'; Source = $approval.PlanPath }
$changed = if ($Mode -ceq 'stale entry revision') { $entry } else { Join-Path $Checkout 'infra/owner/requests.ps1' }
if ($Mode -ceq 'dirty' -or $Mode -clike 'stale *') { [IO.File]::AppendAllText($changed,"`r`n# synthetic tooling change`r`n") }
if ($Mode -clike 'stale *') {
    git -C $Checkout add -- $changed
    if ($LASTEXITCODE) { throw 'Could not stage the isolated tooling revision.' }
    git -C $Checkout -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false commit -qm 'Synthetic new tooling revision'
    if ($LASTEXITCODE) { throw 'Could not advance the isolated tooling revision.' }
    $head = git -C $Checkout rev-parse --verify HEAD
}
$revision = if ($Mode -ceq 'mismatched') { $OldRevision } else { $head }
$clearance = @{ Status = 'independently cleared'; Procedure = 'bootstrap apply'; ToolingRevision = $revision }
if ($Mode -ceq 'clean') { Assert-OwnerOperationClearance $clearance 'bootstrap apply'; 'verified'; exit }
$calls = [Collections.Generic.List[string]]::new()
function Connect-Owner { $calls.Add('transport'); throw 'Unexpected transport.' }
function terraform { $calls.Add('terraform'); throw 'Unexpected Terraform invocation.' }
if ($Mode -ceq 'replaced loaded dependency') {
    $refused = $false
    try { $null = Get-OwnerToolingRevision }
    catch {
        if ($_.Exception.Message -cne 'Unverified loaded tooling.') { throw }
        $refused = $true
    }
    if (!$refused) { throw 'Unexpected dependency function was trusted.' }
}
$apply = @(Invoke-BootstrapSavedPlan $approval 'fixture-current' $clearance *>&1)
$clearance.Procedure = 'bootstrap local plan'
$inspect = @(Invoke-OwnerStateInspection 'bootstrap local plan' $context $clearance $null 'fixture-current' 'fixture.tfplan' *>&1)
if ($calls.Count -or $apply.Count -ne 1 -or $apply[0] -cne 'Bootstrap saved-plan apply stopped: operation clearance.' -or
    $inspect.Count -ne 1 -or $inspect[0] -cne 'Owner state inspection stopped: inspection authority.') { throw 'Loaded tooling was not rejected.' }
if ($Mode -clike 'stale *') {
    . $entry
    Assert-OwnerOperationClearance $clearance 'bootstrap local plan'
}
'verified'
'@)
            $result = @(pwsh -NoProfile -NonInteractive -File $worker $checkout $toolingCase $fixture.Approval.Revision *>&1)
            if ($LASTEXITCODE -or $result.Count -ne 1 -or $result[0] -cne 'verified') { throw "Production tooling fixture failed: $($result -join ' ')" }
        }
        finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
    }
}

Test-Case 'owner verification script and dispatcher refuse before transport or Terraform' {
    $dir = [IO.Directory]::CreateTempSubdirectory('denz-verifier-')
    try {
        $entry = Join-Path $dir.FullName 'verify.ps1'
        [IO.File]::Copy("$PSScriptRoot/verify.ps1",$entry)
        foreach ($stub in 'bootstrap-state','storage-verification','grants','protected-settings','github-configuration','package-verification') {
            [IO.File]::WriteAllText((Join-Path $dir.FullName "$stub.ps1"),'')
        }
        [IO.File]::WriteAllText((Join-Path $dir.FullName 'requests.ps1'), @'
$infra = $PSScriptRoot
$script:unexpectedNetwork = Join-Path $PSScriptRoot 'transport-opened'
function Connect-Owner {
    [IO.File]::WriteAllText($script:unexpectedNetwork,'fixture-private')
    throw 'Unexpected transport.'
}
function terraform {
    [IO.File]::WriteAllText((Join-Path $infra 'terraform-started'),'fixture-private')
    throw 'Unexpected Terraform invocation.'
}
'@)
        $caller = Join-Path $dir.FullName 'invoke-dispatcher.ps1'
        [IO.File]::WriteAllText($caller, @'
param([string]$RetiredCheck)
. "$PSScriptRoot/verify.ps1" -Check Preflight
$code = -1
Invoke-OwnerCheck -Check $RetiredCheck -Options @{} -ExitCode ([ref]$code)
exit $code
'@)
        foreach ($procedure in 'PrepareLocal','PrepareMigration','VerifyMigration','CleanMigration','VerifyDevState','InitializeDevState','Lock','Protected') {
            foreach ($argument in $procedure,$procedure.ToLowerInvariant(),$procedure.ToUpperInvariant()) {
                foreach ($fixtureEntry in $entry,$caller) {
                    $result = @(pwsh -NoProfile -NonInteractive -File $fixtureEntry $argument *>&1)
                    if ($LASTEXITCODE -ne 1 -or $result.Count -ne 1 -or
                        $result[0] -cne 'Incomplete verification: operation-specific procedure required. No approval or sign-off.' -or
                        [IO.File]::Exists((Join-Path $dir.FullName 'transport-opened')) -or
                        [IO.File]::Exists((Join-Path $dir.FullName 'terraform-started'))) {
                        throw "Unsafe verification via $(Split-Path $fixtureEntry -Leaf) for $argument."
                    }
                }
            }
        }
    }
    finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
}

function Get-FixtureOperationContext {
    param($Apply)
    @{ Checkout = $Apply.Checkout; Root = $Apply.Root; Revision = $Apply.Revision; Environment = $Apply.Environment
        Workspace = $Apply.Workspace; Backend = $Apply.Backend; Owner = $Apply.Owner; Cloud = $Apply.Cloud
        Tenant = $Apply.Tenant; Subscription = $Apply.Subscription; Target = $Apply.StateTarget }
}

foreach ($scenario in 'one attempt','missing approval','withdrawn','approval from a file','ambiguous approval','other conversation','wrong procedure','wrong source','wrong target',
    'changed source','changed destination','wrong operation root','wrong effective backend','wrong effective workspace',
    'malformed matching state','invalid reviewed time','missing clearance','wrong clearance procedure','wrong tooling','competing writers','wrong owner','legacy ID',
    'malformed approval','oversized approval','oversized local evidence','malformed journal','oversized journal','linked source','redirected parent','indirect destination','same recovery endpoints',
    'competing process','interruption','wrong diagnosis target','fresh diagnosed recovery','cross-operation replay','unreconciled history',
    'remote absent','remote matching','remote appeared','remote changed ETag','remote changed version','remote changed during preflight',
    'remote history','remote malformed history','remote history text','remote leased','remote source changed during preflight',
    'dev initialization target','dev wrong target','dev wrong backend config','dev wrong workspace') {
    Test-Case "operation guard $scenario" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-operation-')
        $journal = $null
        try {
            $remoteExpected = $scenario -cin 'remote matching','remote changed ETag','remote changed version','remote changed during preflight',
                'remote leased','remote source changed during preflight'
            $dev = $scenario -clike 'dev *'
            $remoteBootstrap = $scenario -clike 'remote *'
            $local = !$remoteBootstrap -and !$dev
            $fixture = Initialize-FixtureApplyCheckout $dir.FullName $(if ($remoteBootstrap -or $scenario -ceq 'wrong effective backend') { 'remote' } else { 'local' })
            $context = Get-FixtureOperationContext $fixture.Approval
            $primary = Join-Path $context.Root 'terraform.tfstate'
            $source = Join-Path $dir.FullName 'private/source.tfstate'
            $foundation = ConvertTo-Json (Get-BootstrapFixtureState) -Depth 30 -Compress
            $sourceBody = $foundation
            [IO.File]::WriteAllText($source,$sourceBody)
            $context.Target = if ($local) { $primary } else { "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" }
            $context.Backend = if ($remoteBootstrap) { 'remote' } else { 'local' }
            $context.Source = $source
            $context.SourceEvidence = Get-OwnerOperationFingerprint $sourceBody
            $context.TargetEvidence = 'absent'
            $context.FileInventoryDigest = Get-OwnerOperationFingerprint 'fixture reviewed inventory'
            $remoteRequests = [Collections.Generic.List[string]]::new()
            if ($dev) {
                $context.Root = Join-Path $context.Checkout 'infra'
                $context.Environment = 'dev'
                $context.Backend = 'remote'
                $context.Target = "$stateOrigin/tfstate-dev/dev.tfstate"
                $context.Remove('Source')
                $context.Remove('SourceEvidence')
                $configuration = Join-Path $context.Root 'env/dev.backend.hcl'
                $null = [IO.Directory]::CreateDirectory((Split-Path $configuration -Parent))
                $key = if ($scenario -ceq 'dev wrong backend config') { 'other.tfstate' } else { 'dev.tfstate' }
                [IO.File]::WriteAllText($configuration,"storage_account_name = `"stdenzsharedswc`"`ncontainer_name = `"tfstate-dev`"`nkey = `"$key`"`n")
                & git -C $context.Checkout add -- infra/env/dev.backend.hcl *> $null
                & git -C $context.Checkout -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false commit -qm 'Synthetic dev backend' *> $null
                if ($LASTEXITCODE) { throw 'Could not commit synthetic dev backend.' }
                $context.Revision = & git -C $context.Checkout rev-parse HEAD
                if ($scenario -ceq 'dev wrong target') { $context.Target = "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" }
                if ($scenario -ceq 'dev wrong workspace') {
                    $null = [IO.Directory]::CreateDirectory((Join-Path $context.Root '.terraform'))
                    [IO.File]::WriteAllText((Join-Path $context.Root '.terraform/environment'),'other')
                }
            }
            if (!$local) {
                $fixtureVersion = '2026-12-21T12:00:00.0000000Z'
                $stateKey = if ($dev) { 'dev' } else { 'bootstrap' }
                if ($remoteExpected) {
                    $history = @("$fixtureVersion true ")
                    $context.TargetEvidence = Get-OwnerOperationFingerprint (ConvertTo-Json @('"stable"',$fixtureVersion,$context.SourceEvidence,$history) -Depth 5 -Compress)
                }
                $remotePresent = $remoteExpected -or $scenario -ceq 'remote appeared'
                function Send-OwnerRequest {
                    param($Transport,$Url,$Method = 'GET')
                    if ($Transport.Owner -ne $owner -or $Method -cne 'GET') { throw 'Unexpected remote fixture operation.' }
                    $actualVersion = if ($scenario -ceq 'remote changed version') { '2026-12-21T12:00:01.0000000Z' } else { $fixtureVersion }
                    if ($Url -ceq "$stateOrigin/tfstate-$stateKey`?restype=container&comp=list&prefix=$stateKey.tfstate&include=versions,deleted") {
                        $remoteRequests.Add('list')
                        $entry = if ($remotePresent) { "<Blob><Name>bootstrap.tfstate</Name><VersionId>$actualVersion</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob>" }
                        elseif ($scenario -ceq 'remote history') { "<Blob><Name>bootstrap.tfstate</Name><VersionId>$actualVersion</VersionId><Deleted>true</Deleted></Blob>" }
                        elseif ($scenario -ceq 'remote malformed history') { '<Blob><Name>bootstrap.tfstate</Name></Blob>' }
                        elseif ($scenario -ceq 'remote history text') { 'fixture-private unexpected history' }
                        return @{ Status = 200; Body = "<EnumerationResults><Blobs>$entry</Blobs><NextMarker /></EnumerationResults>" }
                    }
                    if ($Url -cne $context.Target) { throw 'Unexpected remote fixture target.' }
                    $remoteRequests.Add('get')
                    if (!$remotePresent) { return @{ Status = 404; 'x-ms-error-code' = 'BlobNotFound' } }
                    $reply = @{ Status = 200; Body = $foundation; ETag = '"stable"'; 'x-ms-version-id' = $actualVersion
                        'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available' }
                    if ($scenario -ceq 'remote changed ETag') { $reply.ETag = '"changed"' }
                    if ($scenario -ceq 'remote changed during preflight' -and $remoteRequests.Count -gt 1) { $reply.ETag = '"changed"' }
                    if ($scenario -ceq 'remote leased') { $reply.'x-ms-lease-status' = 'locked'; $reply.'x-ms-lease-state' = 'leased' }
                    if ($scenario -ceq 'remote source changed during preflight' -and $remoteRequests.Count -eq 3) {
                        [IO.File]::AppendAllText($source,' ')
                    }
                    return $reply
                }
            }
            $journalPath = Join-Path $dir.FullName 'private/bootstrap-attempts'
            function Get-BootstrapApplyJournalPath { $journalPath }
            $procedure = if ($remoteExpected) { 'state cleanup' } elseif ($dev) { 'dev initialization' } else { 'state recovery' }
            $conversation = 'fixture-current'
             $approval = @{ Status = 'explicit'; Source = 'owner'; Procedure = $procedure; Conversation = $conversation
                 Id = [guid]::NewGuid().ToString(); Context = $context.Clone() }
            $clearance = @{ Status = 'independently cleared'; Procedure = $procedure; ToolingRevision = Get-OwnerToolingRevision }
            $exclusive = @{ Status = 'verified exclusive'; Procedure = $procedure; Conversation = $conversation; Context = $context }
            $account = @{ Owner = $owner }
            $oldId = [guid]::NewGuid().ToString()
            $ticks = [DateTimeOffset]::UtcNow.AddMinutes(-2).Ticks
            $legacy = "claim $('A' * 64) $oldId $ticks`nresult succeeded $ticks`n"
            [IO.File]::AppendAllText($journalPath,$legacy)
            switch ($scenario) {
                'missing approval' { $approval = $null }
                'withdrawn' { $approval.Status = 'withdrawn' }
                'approval from a file' { $approval.Source = 'file' }
                'ambiguous approval' { $approval.Status = @('explicit','withdrawn') }
                'other conversation' { $approval.Conversation = 'fixture-other' }
                'wrong procedure' { $approval.Procedure = 'dev initialization' }
                'wrong target' { $approval.Context.Target = 'fixture-private' }
                'wrong source' { $approval.Context.Source = 'fixture-private' }
                'changed source' { $sourceBody += ' '; [IO.File]::WriteAllText($source,$sourceBody) }
                'changed destination' { [IO.File]::WriteAllText($context.Target,$stateJson) }
                'same recovery endpoints' { $context.Source = $approval.Context.Source = $context.Target }
                'wrong operation root' { $context.Root = $approval.Context.Root = (Split-Path $context.Root -Parent) }
                'wrong effective backend' { [IO.File]::WriteAllText((Join-Path $context.Root 'backend_override.tf'),$bootstrapLocalOverride) }
                'wrong effective workspace' { [IO.File]::WriteAllText((Join-Path $context.Root '.terraform/environment'),'other') }
                'malformed matching state' {
                    $sourceBody = '{"private":"fixture-private"}'
                    [IO.File]::WriteAllText($source,$sourceBody)
                    $context.SourceEvidence = $approval.Context.SourceEvidence = Get-OwnerOperationFingerprint $sourceBody
                }
                'invalid reviewed time' { $approval.ReviewedAt = 'fixture-private injected time' }
                'wrong owner' { $account.Owner = $reviewer }
                'missing clearance' { $clearance = $null }
                'wrong clearance procedure' { $clearance.Procedure = 'state cleanup' }
                'wrong tooling' { $clearance.ToolingRevision = 'b' * 64 }
                'competing writers' { $exclusive.Status = 'unverified' }
                'legacy ID' { $approval.Id = $oldId }
                'malformed approval' { $approval.Context.Root = @('fixture-private') }
                'oversized approval' { $approval.Context.Source = 'fixture-private' * 100 }
                'oversized local evidence' { $sourceBody = 'x' * (16MB + 1); [IO.File]::WriteAllText($source,$sourceBody) }
                'malformed journal' { [IO.File]::AppendAllText($journalPath,"fixture-private`n") }
                'oversized journal' { [IO.File]::AppendAllText($journalPath,('x' * 1MB)) }
                'unreconciled history' {
                    $scope = Get-OwnerOperationFingerprint $context.Target.ToUpperInvariant()
                    [IO.File]::AppendAllText($journalPath,"operation bootstrap-migration $scope $([guid]::NewGuid()) $ticks`noperation bootstrap-migration $scope $([guid]::NewGuid()) $ticks`nresult succeeded $ticks`n")
                }
                'linked source' {
                    $context.Source = Join-Path $dir.FullName 'private/linked.tfstate'
                    $null = New-Item -ItemType HardLink -Path $context.Source -Target $source
                    $approval.Context.Source = $context.Source
                }
                'redirected parent' {
                    $link = Join-Path $dir.FullName 'redirected'
                    $null = New-Item -ItemType Junction -Path $link -Target (Split-Path $source -Parent)
                    $context.Source = Join-Path $link 'source.tfstate'
                    $approval.Context.Source = $context.Source
                }
                'indirect destination' {
                    $context.Target += '.'
                    $approval.Context.Target = $context.Target
                }
                { $_ -cin 'interruption','wrong diagnosis target','fresh diagnosed recovery' } {
                    $scope = if ($scenario -ceq 'wrong diagnosis target') { 'F' * 64 } else {
                        Get-OwnerOperationFingerprint $context.Target.ToUpperInvariant()
                    }
                    $prior = [guid]::NewGuid().ToString()
                    [IO.File]::AppendAllText($journalPath,"operation state-recovery $scope $prior $ticks`n")
                    if ($scenario -cne 'interruption') {
                        $approval.DiagnosedAttempt = $prior
                        $approval.ReviewedAt = [DateTimeOffset]::UtcNow.ToString('o')
                    }
                }
            }
            $before = [IO.File]::ReadAllText($journalPath)
            if ($scenario -ceq 'competing process') {
                $journal = Open-OwnerOperationJournal $context.Root
                $worker = Join-Path $dir.FullName 'worker.ps1'
                [IO.File]::WriteAllText($worker,@'
param($Helper, $Root, $JournalPath)
$ErrorActionPreference = 'Stop'
. $Helper
function Get-BootstrapApplyJournalPath { $JournalPath }
try { (Open-OwnerOperationJournal $Root).Dispose() }
catch {
    $cause = $_.Exception.GetBaseException()
    if ($cause -isnot [IO.IOException] -or $cause.HResult -ne -2147024864) { exit 2 }
    'refused'
    exit 0
}
exit 1
'@)
                $other = Join-Path $dir.FullName 'second checkout'
                $null = [IO.Directory]::CreateDirectory($other)
                $result = @(pwsh -NoProfile -File $worker "$PSScriptRoot/local-apply.ps1" $other $journalPath *>&1)
                if ($LASTEXITCODE -or $result.Count -ne 1 -or $result[0] -cne 'refused') { throw 'Competing process opened the journal.' }
                $journal.Dispose()
                $journal = $null
            }
            else {
                $journal = Open-OwnerOperationJournal $context.Root
                $accepted = $false
                $refusal = switch ($scenario) {
                    { $_ -cin 'missing approval','missing clearance' } { 'Unverified operation evidence.' }
                    { $_ -cin 'withdrawn','approval from a file','other conversation','wrong procedure' } { 'No matching owner authority.' }
                    { $_ -cin 'wrong source','wrong target' } { 'Approved operation context differs.' }
                    { $_ -cin 'changed source','changed destination','remote source changed during preflight' } { 'Local state evidence changed.' }
                    'wrong operation root' { 'Operation root differs from pinned checkout.' }
                    'wrong effective backend' { 'Unexpected local backend.' }
                    'wrong effective workspace' { 'Default Terraform workspace not verified.' }
                    'malformed matching state' { 'Unverified local state evidence.' }
                    'invalid reviewed time' { 'Unverified private review.' }
                     { $_ -clike 'dev *' } { 'A dedicated procedure is required.' }
                     { $remoteBootstrap -and $procedure -ceq 'state recovery' } { 'A dedicated procedure is required.' }
                    { $_ -cin 'wrong clearance procedure','wrong tooling' } { 'Operation clearance does not match.' }
                    'competing writers' { 'Exclusive access has not been verified.' }
                    'wrong owner' { 'Unverified execution context.' }
                    'legacy ID' { 'The plan or approval was already claimed.' }
                    { $_ -cin 'malformed approval','oversized approval','ambiguous approval' } { 'Unverified operation evidence.' }
                    'oversized local evidence' { 'Private evidence exceeds its bound.' }
                    'malformed journal' { 'Malformed private journal entry.' }
                    'oversized journal' { 'Private journal exceeds its bound.' }
                    { $_ -cin 'linked source','redirected parent' } { 'Linked local path.' }
                    { $_ -cin 'indirect destination','same recovery endpoints' } { 'Unverified operation target.' }
                    'interruption' { 'Owner diagnosis has not been attested.' }
                    'wrong diagnosis target' { 'Diagnosed target differs.' }
                    'unreconciled history' { 'Unresolved state operation.' }
                     { $_ -cin 'remote changed ETag','remote changed version' } { 'Remote state evidence differs from review.' }
                    'remote changed during preflight' { 'Remote state evidence changed or is incomplete.' }
                    'remote leased' { 'Established state or exclusive access unverified.' }
                }
                try {
                    Start-OwnerOperationAttempt $journal $approval $clearance $exclusive $procedure $context $conversation $account
                    $accepted = $true
                    $pending = Read-BootstrapApplyJournal $journal
                    if (!$pending.Pending -or $pending.Id -cne $approval.Id -or $pending.Operation -cne $procedure) {
                        throw 'Durable claim is missing before the operation.'
                    }
                    Complete-OwnerOperationAttempt $journal $approval.Id succeeded
                }
                catch {
                    if ($accepted -or !$refusal -or $_.Exception.Message -cne $refusal) { throw }
                }
                 if ($accepted -eq [bool]$refusal) { throw 'Incorrect authority decision.' }
                $journal.Dispose()
                $journal = $null
                if ($accepted) {
                    $after = [IO.File]::ReadAllText($journalPath)
                    $diagnosis = if ($scenario -ceq 'fresh diagnosed recovery') { " diagnosed:$($approval.DiagnosedAttempt)" }
                    if (!$after.StartsWith($before,[StringComparison]::Ordinal) -or
                        $after.Substring($before.Length) -cnotmatch "\Aoperation [a-z-]+ [A-F0-9]{64} $($approval.Id) [0-9]{18}$diagnosis`nresult succeeded [0-9]{18}`n\z") {
                        throw 'Legacy claims were lost or more than one operation was claimed.'
                    }
                    $journal = Open-OwnerOperationJournal $context.Root
                     if ($scenario -ceq 'cross-operation replay') {
                         $procedure = $approval.Procedure = $clearance.Procedure = $exclusive.Procedure = 'state cleanup'
                    }
                    $replay = $true
                    try { Start-OwnerOperationAttempt $journal $approval $clearance $exclusive $procedure $context $conversation $account }
                    catch {
                        if ($_.Exception.Message -cne 'The plan or approval was already claimed.') { throw }
                        $replay = $false
                    }
                    $journal.Dispose()
                    $journal = $null
                    if ($replay -or [IO.File]::ReadAllText($journalPath) -cne $after) { throw 'Consumed authority was reused.' }
                    $before = $after
                }
            }
            if ($scenario -clike 'remote *') {
                 $expectedReads = if ($procedure -ceq 'state recovery') { '' } elseif ($scenario -ceq 'remote leased') { 'get' } else { 'get,list,get' }
                if (($remoteRequests -join ',') -cne $expectedReads) { throw 'Remote preflight did not perform the exact authenticated reads.' }
            }
            if ($dev) {
                if ($remoteRequests.Count) { throw 'Generic operation guard accessed a dev initialization endpoint.' }
            }
            if ($scenario -ceq 'remote source changed during preflight') { $sourceBody += ' ' }
            if ([IO.File]::ReadAllText($journalPath) -cne $before -or [IO.File]::ReadAllText($source) -cne $sourceBody -or
                ([IO.File]::Exists($context.Target) -ne ($scenario -ceq 'changed destination')) -or
                ($scenario -ceq 'changed destination' -and [IO.File]::ReadAllText($context.Target) -cne $stateJson)) {
                throw 'Operation evidence or state changed unexpectedly.'
            }
        }
        finally {
            if ($journal) { $journal.Dispose() }
            if ($scenario -ceq 'redirected parent') {
                $junction = Join-Path $dir.FullName 'redirected'
                if ([IO.Directory]::Exists($junction)) { [IO.Directory]::Delete($junction) }
            }
            Remove-Item -LiteralPath $dir.FullName -Recurse -Force
        }
    }
}

function Fill-FixtureOwnerJournal {
    param([string]$Path, [int]$MinimumAvailable)
    $lineSize = 77
    $count = [int][Math]::Floor((1MB - [IO.FileInfo]::new($Path).Length - $MinimumAvailable) / $lineSize)
    $lines = for ($index = 0; $index -lt $count; $index++) { 'native-plan {0:X64}' -f $index }
    [IO.File]::AppendAllText($Path,($lines -join "`n") + "`n")
}

foreach ($mode in 'historical','guarded') {
    Test-Case "operation guard generic migration completion $mode" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-generic-migration-')
        try {
            $apply = (Initialize-FixtureApplyCheckout $dir.FullName local).Approval
            $journalPath = Join-Path $dir.FullName 'private/bootstrap-attempts'
            function Get-BootstrapApplyJournalPath { $journalPath }
            $journal = Open-OwnerOperationJournal $apply.Root
            try {
                $localScope = Get-OwnerLocalApplyScope $apply.StateTarget $owner
                $remoteScope = Get-OwnerOperationFingerprint ("$stateOrigin/tfstate-bootstrap/bootstrap.tfstate".ToUpperInvariant())
                Write-BootstrapApplyJournal $journal "claim $('A' * 64) $($apply.Id) $([DateTimeOffset]::UtcNow.Ticks) local:$localScope"
                Complete-OwnerOperationAttempt $journal $apply.Id succeeded @{
                    Revision = $apply.Revision; TargetScope = Get-BootstrapAppliedTargetScope $owner; Lineage = $owner
                    Serial = 1L; PreparedDigest = 'B' * 64
                }
                $id = [guid]::NewGuid().ToString()
                $review = if ($mode -ceq 'guarded') { " reviewed:$('C' * 64)" }
                Write-BootstrapApplyJournal $journal "operation bootstrap-migration $remoteScope $id $([DateTimeOffset]::UtcNow.Ticks)$review"
                $before = (Read-BootstrapApplyJournal $journal).JournalDigest
                foreach ($outcome in 'succeeded','failed','uncertain') {
                    $refusal = try { Complete-OwnerOperationAttempt $journal $id $outcome; '' } catch { $_.Exception.Message }
                    $stored = Read-BootstrapApplyJournal $journal
                    if ($refusal -cne 'A dedicated procedure is required.' -or $stored.JournalDigest -cne $before -or
                        !$stored.Pending -or $stored.Id -cne $id -or $stored.VerifiedMigration) { throw 'Generic completion changed migration evidence.' }
                }
            }
            finally { $journal.Dispose() }
        }
        finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
    }
}

foreach ($scenario in 'complete empty history','duplicate version field','missing continuation','oversized continuation','oversized history','redirected continuation') {
    Test-Case "operation state history $scenario" {
        function Send-OwnerRequest {
            param($Transport, $Url)
            if ($Url -cne "$stateOrigin/tfstate-dev`?restype=container&comp=list&prefix=dev.tfstate&include=versions,deleted") {
                throw 'Unexpected state history request.'
            }
            $blobs = ''
            $marker = '<NextMarker />'
            switch ($scenario) {
                'duplicate version field' { $blobs = '<Blob><Name>dev.tfstate</Name><VersionId>1</VersionId><VersionId>2</VersionId></Blob>' }
                'missing continuation' { $marker = '' }
                'oversized continuation' { $marker = '<NextMarker>' + ('m' * 4097) + '</NextMarker>' }
                'oversized history' { return @{ Status = 200; Body = 'x' * (16MB + 1) } }
                'redirected continuation' { $marker = '<NextMarker><Unexpected>fixture-private</Unexpected></NextMarker>' }
            }
            return @{ Status = 200; Body = "<EnumerationResults><Blobs>$blobs</Blobs>$marker</EnumerationResults>" }
        }
        if (@(Read-BlobListing $transport "$stateOrigin/tfstate-dev" 'dev.tfstate' -Versions -StrictHistory).Count) { throw 'Unexpected history.' }
    } $(switch ($scenario) {
        'complete empty history' { '' }
        'oversized continuation' { 'Invalid blob continuation.' }
        'oversized history' { 'Cannot list blobs.' }
        default { 'Invalid blob listing.' }
    })
}

foreach ($scenario in 'matching page','wrong continuation marker','wrong endpoint','wrong maximum','unexpected delimiter') {
    Test-Case "operation state history echo $scenario" {
        $container = "$stateOrigin/tfstate-dev"
        $firstUrl = "$container`?restype=container&comp=list&prefix=dev.tfstate&include=versions,deleted"
        function Send-OwnerRequest {
            param($Transport, $Url)
            if ($Url -ceq $firstUrl) {
                return @{ Status = 200; Body = '<EnumerationResults><Blobs/><NextMarker>a+b</NextMarker></EnumerationResults>' }
            }
            if ($Url -cne "$firstUrl&marker=a%2Bb") { throw 'Unexpected state history request.' }
            $endpoint = if ($scenario -ceq 'wrong endpoint') { 'https://other.example.invalid/' } else { "$stateOrigin/" }
            $marker = if ($scenario -ceq 'wrong continuation marker') { 'a b' } else { 'a+b' }
            $maximum = if ($scenario -ceq 'wrong maximum') { '1' } else { '5000' }
            $delimiter = if ($scenario -ceq 'unexpected delimiter') { '<Delimiter>/</Delimiter>' } else { '' }
            @{ Status = 200; Body = "<EnumerationResults ServiceEndpoint=`"$endpoint`" ContainerName=`"tfstate-dev`"><Prefix>dev.tfstate</Prefix><Marker>$marker</Marker><MaxResults>$maximum</MaxResults>$delimiter<Blobs/><NextMarker/></EnumerationResults>" }
        }
        if (@(Read-BlobListing $transport $container 'dev.tfstate' -Versions -StrictHistory).Count) { throw 'Unexpected history.' }
    } $(if ($scenario -cne 'matching page') { 'Blob listing does not match the request.' } else { '' })
}

foreach ($scenario in 'missing lease approval','lease excluded','inspection consent','migration consent','used approval',
    'mismatched planning clearance','missing prevention clearance','mismatched prevention tooling','matching lease stays disabled',
    'disappears after preflight','truncated after preflight') {
    Test-Case "native remote plan $scenario" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-native-plan-')
        try {
            $fixture = Initialize-FixtureApplyCheckout $dir.FullName remote
            $context = Get-FixtureOperationContext $fixture.Approval
            $procedure = 'bootstrap native remote plan'
            $conversation = 'fixture-current'
            $version = '2026-12-21T12:00:00.0000000Z'
            $body = ConvertTo-Json (Get-BootstrapFixtureState) -Depth 30 -Compress
            $history = @("$version true ")
            $context.TargetEvidence = Get-OwnerOperationFingerprint (ConvertTo-Json @('"stable"',$version,(Get-OwnerOperationFingerprint $body),$history) -Depth 5 -Compress)
            $approval = @{ Status = 'explicit'; Source = 'owner'; Procedure = $procedure; Conversation = $conversation; Lease = $true
                Id = [guid]::NewGuid().ToString(); Context = $context.Clone() }
            $clearance = @{ Status = 'independently cleared'; Procedure = $procedure; ToolingRevision = Get-OwnerToolingRevision }
            $prevention = $clearance.Clone()
            $prevention.Procedure = 'bootstrap native remote plan initialization prevention'
            $exclusive = @{ Status = 'verified exclusive'; Procedure = $procedure; Conversation = $conversation; Context = $context }
            $journalPath = Join-Path $dir.FullName 'private/bootstrap-attempts'
            function Get-BootstrapApplyJournalPath { $journalPath }
            $calls = [Collections.Generic.List[string]]::new()
            $state = @{ Exists = $true; Body = $body; Reads = 0; Writes = 0 }
            function Connect-Owner { $calls.Add('sign-in'); Get-FixtureOwnerTransport $owner }
            function Send-OwnerRequest {
                param($Transport, $Url, $Method = 'GET', [switch]$Anonymous)
                if ($Method -cne 'GET') { $state.Writes++; throw 'fixture-private unexpected write or lease' }
                if ($Anonymous -or $Transport.Owner -cne $owner) { throw 'fixture-private unexpected transport' }
                if ($Url -ceq "$stateOrigin/tfstate-bootstrap`?restype=container&comp=list&prefix=bootstrap.tfstate&include=versions,deleted") {
                    $calls.Add('list')
                    return @{ Status = 200; Body = "<EnumerationResults><Blobs><Blob><Name>bootstrap.tfstate</Name><VersionId>$version</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob></Blobs><NextMarker /></EnumerationResults>" }
                }
                if ($Url -cne $context.Target -or !$state.Exists) { throw 'fixture-private unexpected target' }
                $calls.Add('get')
                $reply = @{ Status = 200; Body = $state.Body; ETag = '"stable"'; 'x-ms-version-id' = $version
                    'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available' }
                if (++$state.Reads -eq 2) {
                    if ($scenario -ceq 'disappears after preflight') { $state.Exists = $false; $state.Body = $null }
                    if ($scenario -ceq 'truncated after preflight') { $state.Body = '' }
                }
                return $reply
            }
            function terraform {
                $calls.Add('terraform')
                if (!$state.Exists -or !$state.Body) { $state.Writes++ }
                throw 'fixture-private unsafe backend access'
            }
            switch ($scenario) {
                'missing lease approval' { $approval = $null }
                'lease excluded' { $approval.Lease = $false }
                'inspection consent' { $approval.Procedure = 'bootstrap remote verification' }
                'migration consent' { $approval.Procedure = 'bootstrap migration' }
                'used approval' {
                    $ticks = [DateTimeOffset]::UtcNow.AddMinutes(-1).Ticks
                    [IO.File]::AppendAllText($journalPath,"claim $('A' * 64) $($approval.Id) $ticks`nresult succeeded $ticks`n")
                }
                'mismatched planning clearance' { $clearance.Procedure = 'bootstrap remote verification' }
                'missing prevention clearance' { $prevention = $null }
                'mismatched prevention tooling' { $prevention.ToolingRevision = 'b' * 64 }
            }
            $before = [IO.File]::ReadAllText($journalPath)
            # Exercise only the authority decision a future independently cleared preservation procedure would consume.
            if ($scenario -ceq 'matching lease stays disabled') {
                Assert-OwnerOperationAuthority $approval $clearance $exclusive $procedure $context $conversation
                if ($calls.Count -or [IO.File]::ReadAllText($journalPath) -cne $before) { throw 'Lease authority check had an execution effect.' }
            }
            if ($scenario -ceq 'lease excluded') {
                $denied = $false
                try { Assert-OwnerOperationAuthority $approval $clearance $exclusive $procedure $context $conversation }
                catch {
                    if ($_.Exception.Message -cne 'No matching lease authority.') { throw }
                    $denied = $true
                }
                if (!$denied -or $calls.Count -or [IO.File]::ReadAllText($journalPath) -cne $before) { throw 'Lease was not separately authorized.' }
            }
            $result = @(Invoke-OwnerStateInspection -Procedure $procedure -Context $context -Clearance $clearance -Exclusivity $exclusive `
                -CurrentConversation $conversation -Approval $approval -InitializationPreventionClearance $prevention *>&1)
            $stage,$operations = switch ($scenario) {
                { $_ -cin 'missing lease approval','lease excluded','inspection consent','migration consent','mismatched planning clearance' } { 'inspection authority','' }
                'used approval' { 'inspection context','' }
                { $_ -cin 'missing prevention clearance','mismatched prevention tooling' } { 'initialization prevention clearance','sign-in,get,list,get' }
                default { 'initialization prevention unavailable','sign-in,get,list,get' }
            }
            $expectedBody = switch ($scenario) { 'disappears after preflight' { $null } 'truncated after preflight' { '' } default { $body } }
            if ($result.Count -ne 1 -or $result[0] -cne "Owner state inspection stopped: $stage." -or
                ($calls -join ',') -cne $operations -or $state.Writes -or $state.Body -cne $expectedBody -or
                $state.Exists -ne ($scenario -cne 'disappears after preflight') -or
                [IO.File]::ReadAllText($journalPath) -cne $before -or @(Get-ChildItem -LiteralPath $context.Root -Filter '*.tfplan' -Force).Count) {
                throw 'Native planning reached an unsafe effect, used authority, or returned the wrong redacted verdict.'
            }
        }
        finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
    }
}

foreach ($scenario in 'local plan','local no changes','no-change policy denial','policy denial','missing metadata','changed state','existing output','device output',
    'remote verification','remote mismatched supplied evidence','missing remote','empty remote','leased remote','changed remote','oversized remote','remote wrong inventory','remote wrong workspace',
    'remote recognized copies','remote linked copy','remote unknown copy','remote changed copy','remote mismatched copy') {
    Test-Case "owner inspection $scenario" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-inspection-')
        try {
            $remote = $scenario -clike '*remote*'
            $fixture = Initialize-FixtureApplyCheckout $dir.FullName $(if ($remote) { 'remote' } else { 'local' })
            $context = Get-FixtureOperationContext $fixture.Approval
            $root = $context.Root
            $procedure = if ($remote) { 'bootstrap remote verification' } else { 'bootstrap local plan' }
            $metadata = Join-Path $root '.terraform/terraform.tfstate'
            $journalPath = Join-Path $dir.FullName 'private/bootstrap-attempts'
            $journalBefore = [IO.File]::ReadAllText($journalPath)
            function Get-BootstrapApplyJournalPath { $journalPath }
            function Connect-Owner { Get-FixtureOwnerTransport $owner }
            $clearance = @{ Status = 'independently cleared'; Procedure = $procedure; ToolingRevision = Get-OwnerToolingRevision }
            $exclusive = @{ Status = 'verified exclusive'; Procedure = $procedure; Conversation = 'fixture-current'; Context = $context }
            $calls = [Collections.Generic.List[string]]::new()
            $foundation = ConvertTo-Json (Get-BootstrapFixtureState) -Depth 30 -Compress
            $primary = Join-Path $root 'terraform.tfstate'
            $backup = Join-Path $root 'terraform.tfstate.backup'
            $copyBody = $null
            if ($scenario -cin 'remote recognized copies','remote linked copy','remote changed copy','remote mismatched copy') {
                $copyBody = if ($scenario -ceq 'remote mismatched copy') { $foundation.Replace('/tables/health','/tables/other') } else { $foundation }
                [IO.File]::WriteAllText($primary,$copyBody)
                if ($scenario -ceq 'remote linked copy') { $null = New-Item -ItemType HardLink -Path $backup -Target $primary }
                else { [IO.File]::WriteAllText($backup,$foundation.Replace('"serial":1','"serial":0')) }
                $backupBefore = [IO.File]::ReadAllText($backup)
            }
            if ($scenario -ceq 'remote unknown copy') { [IO.File]::WriteAllText("$primary.unreviewed",'fixture-private unknown copy') }
            $noChanges = $scenario -cin 'local no changes','no-change policy denial'
            if ($noChanges) { [IO.File]::WriteAllText($primary,$stateJson) }
            $name = $null
            if (!$remote) {
                $name = if ($scenario -ceq 'device output') { 'NUL.tfplan' } else { $fixture.Approval.PlanName }
                $context.Source = Join-Path $root $name
                $context.TargetEvidence = if ($noChanges) { Get-OwnerOperationFingerprint $stateJson } else { 'absent' }
                if ($scenario -ceq 'existing output') { [IO.File]::WriteAllText($context.Source,'fixture-private previous plan') }
            }
            if ($scenario -ceq 'remote wrong workspace') { [IO.File]::WriteAllText((Join-Path $root '.terraform/environment'),'fixture-private') }
            if ($scenario -ceq 'remote mismatched supplied evidence') { $context.TargetEvidence = '"different" 2026-12-21T12:00:01.0000000Z' }
            if ($scenario -ceq 'missing metadata') { [IO.File]::Delete($metadata) }
            $metadataBefore = if ([IO.File]::Exists($metadata)) { [IO.File]::ReadAllText($metadata) }
            $regeneratedPlan = $null
            function Send-OwnerRequest {
                param($Transport, $Url, $Method = 'GET')
                $calls.Add('state')
                if (!$remote -or $Url -cne $context.Target -or $Method -cne 'GET') { throw 'Unexpected state operation.' }
                $reply = @{ Status = 200; Body = $foundation; ETag = '"original"'; 'x-ms-version-id' = '2026-12-21T12:00:00.0000000Z'
                    'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available' }
                switch ($scenario) {
                    'missing remote' { $reply.Status = 404 }
                    'empty remote' { $reply.Body = '' }
                    'leased remote' { $reply.'x-ms-lease-status' = 'locked'; $reply.'x-ms-lease-state' = 'leased' }
                    'changed remote' { if ($calls.Count -gt 1) { $reply.ETag = '"changed"' } }
                    'oversized remote' { $reply.Body = 'x' * (16MB + 1) }
                    'remote wrong inventory' { $reply.Body = $foundation.Replace('/tables/health','/tables/other') }
                    'remote changed copy' { if ($calls.Count -gt 1) { [IO.File]::AppendAllText($primary,' ') } }
                }
                return $reply
            }
            function terraform {
                $global:LASTEXITCODE = 0
                $calls.Add($args[1])
                Write-Warning 'fixture-private process output'
                switch -CaseSensitive ($args -join '|') {
                    "-chdir=$root|workspace|show" { 'default' }
                    "-chdir=$root|plan|-input=false|-lock=false|-detailed-exitcode|-out=$($context.Source)" {
                        if ($regeneratedPlan) {
                            [IO.File]::WriteAllBytes($context.Source,$regeneratedPlan)
                            $global:LASTEXITCODE = 2
                            return
                        }
                        [IO.File]::Delete($context.Source)
                        $empty = '{"version":4,"serial":0,"lineage":"","resources":[],"outputs":{}}'
                        $stamp = [DateTimeOffset]::UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'",[Globalization.CultureInfo]::InvariantCulture)
                        $fixtureState = if ($noChanges) { $stateJson } else { $empty }
                        Write-FixtureSavedPlan $fixture.Approval $fixture.Metadata.backend default $fixtureState $stamp
                        $global:LASTEXITCODE = if ($noChanges) { 0 } else { 2 }
                    }
                    "-chdir=$root|show|-json|$($context.Source)" {
                        if ($scenario -ceq 'changed state') { [IO.File]::WriteAllText($context.Target,$stateJson) }
                        if ($noChanges) {
                            $export = Read-OwnerJson (Get-FixtureBootstrapExport $(if ($scenario -ceq 'no-change policy denial') { 'policy' } else { 'first local' }))
                            $export.applyable = $false
                            $export.resource_changes[0].change.actions = @('no-op')
                            $export.resource_changes[0].change.before = $export.resource_changes[0].change.after
                            $export.prior_state.values.root_module.resources += $export.planned_values.root_module.resources
                            return ConvertTo-Json $export -Depth 12 -Compress
                        }
                        Get-FixtureBootstrapExport $(if ($scenario -ceq 'policy denial') { 'policy' } else { 'first local' })
                    }
                    "-chdir=$root|apply|-input=false|$($context.Source)" {
                        if ($scenario -cne 'local plan') { throw 'Unexpected Terraform apply.' }
                        [IO.File]::WriteAllText($primary,$foundation)
                    }
                    default { throw 'Unexpected Terraform invocation.' }
                }
            }
            $exportPath = $null
            $result = @(Invoke-OwnerStateInspection $procedure $context $clearance $exclusive 'fixture-current' $name -PrivateExportPath ([ref]$exportPath) *>&1)
            $expected,$operations = switch ($scenario) {
                'local plan' { 'Bootstrap local plan: changes; private review required.', 'workspace,plan,show,workspace' }
                'local no changes' { 'Bootstrap local plan: no changes; private review required.', 'workspace,plan,show,workspace' }
                { $_ -cin 'policy denial','no-change policy denial' } { 'Owner state inspection stopped: private plan or policy.', 'workspace,plan,show' }
                { $_ -cin 'existing output','device output' } { 'Owner state inspection stopped: private plan or policy.', 'workspace' }
                'missing metadata' { 'Owner state inspection stopped: inspection context.', '' }
                'remote mismatched supplied evidence' { 'Owner state inspection stopped: inspection authority.', '' }
                'changed state' { 'Owner state inspection stopped: inspection context changed.', 'workspace,plan,show,workspace' }
                { $_ -cin 'remote verification','remote recognized copies' } { 'Bootstrap remote state verification: stable.', 'state,state' }
                { $_ -cin 'changed remote','remote changed copy' } { 'Owner state inspection stopped: backend or state.', 'state,state' }
                default { 'Owner state inspection stopped: backend or state.', 'state' }
            }
            if ($result.Count -ne 1 -or $result[0] -cne $expected -or ($calls -join ',') -cne $operations) {
                throw "Incorrect inspection result or invocation ($($calls -join ','))."
            }
            if ($operations -match '(^|,)show(,|$)') {
                if (!$exportPath -or (Split-Path $exportPath -Parent) -cne (Split-Path $journalPath -Parent) -or
                    !(Get-BootstrapApplyItem $exportPath) -or !(Get-BootstrapApplyItem $context.Source)) { throw 'Private inspection evidence was not retained.' }
                $exported = Read-OwnerJson ([IO.File]::ReadAllText($exportPath))
                $expectedEnvironment = if ($scenario -cin 'policy denial','no-change policy denial') { 'fixture-private' } else { 'shared' }
                if ($exported.planned_values.root_module.resources[0].values.tags.env -cne $expectedEnvironment) {
                    throw 'Retained export differs from the policy input.'
                }
            }
            elseif ($exportPath) { throw 'Inspection reported an export it did not produce.' }
            $expectedJournal = $journalBefore
            if ($scenario -ceq 'local plan') {
                $signed = Get-FixtureApplyExclusivity $fixture.Approval
                $expectedJournal += "native-plan $(Get-BootstrapNativePlanProof $signed.Context)`n"
            }
            if ([IO.File]::ReadAllText($journalPath) -cne $expectedJournal -or
                ($metadataBefore -and [IO.File]::ReadAllText($metadata) -cne $metadataBefore) -or
                (!$metadataBefore -and [IO.File]::Exists($metadata)) -or
                ([IO.File]::Exists($primary) -ne ($copyBody -or $noChanges -or $scenario -ceq 'changed state'))) {
                throw 'Inspection changed persisted state or the journal.'
            }
            if ($copyBody) {
                $expectedCopy = if ($scenario -ceq 'remote changed copy') { "$copyBody " } else { $copyBody }
                if ([IO.File]::ReadAllText($primary) -cne $expectedCopy -or [IO.File]::ReadAllText($backup) -cne $backupBefore -or
                    ($scenario -ceq 'remote linked copy' -and (Get-Item -LiteralPath $backup).LinkType -cne 'HardLink')) {
                    throw 'Inspection did not preserve recovery evidence.'
                }
            }
            if ($scenario -ceq 'remote unknown copy' -and [IO.File]::ReadAllText("$primary.unreviewed") -cne 'fixture-private unknown copy') {
                throw 'Unknown copy was not preserved.'
            }
            if ($noChanges -and [IO.File]::ReadAllText($primary) -cne $stateJson) { throw 'No-change plan altered state.' }
            if ($scenario -cin 'local plan','local no changes' -and (Get-FileHash -LiteralPath $context.Source).Hash -cne $fixture.Approval.Digest) {
                throw 'Private plan differs from the exact plan checked by policy.'
            }
            if ($scenario -ceq 'existing output' -and [IO.File]::ReadAllText($context.Source) -cne 'fixture-private previous plan') {
                throw 'Existing private plan was overwritten.'
            }
            if ($scenario -ceq 'policy denial') {
                $approval = $fixture.Approval
                $calls.Clear()
                $deniedApply = @(Invoke-BootstrapSavedPlan $approval $approval.Conversation (Get-FixtureApplyClearance) (Get-FixtureApplyExclusivity $approval) *>&1)
                if ($deniedApply.Count -ne 1 -or $deniedApply[0] -cne 'Bootstrap saved-plan apply stopped: native plan provenance.' -or
                    $calls.Count -or [IO.File]::Exists($primary) -or [IO.File]::ReadAllText($journalPath) -cne $journalBefore) {
                    throw 'A policy-denied inspection plan reached apply despite missing native provenance.'
                }
            }
            if ($scenario -ceq 'local plan') {
                $approval = $fixture.Approval
                $regeneratedPlan = [IO.File]::ReadAllBytes($context.Source)
                [IO.File]::Delete($context.Source)
                $calls.Clear()
                $regenerated = @(Invoke-OwnerStateInspection $procedure $context $clearance $exclusive 'fixture-current' $name *>&1)
                if ($regenerated.Count -ne 1 -or $regenerated[0] -cne $expected -or ($calls -join ',') -cne $operations -or
                    [IO.File]::ReadAllText($journalPath) -cne $expectedJournal -or [IO.File]::Exists($primary) -or
                    (Get-FileHash -LiteralPath $context.Source).Hash -cne $approval.Digest) {
                    throw 'Regenerating the same plan changed the receipt or state.'
                }
                $applyClearance = Get-FixtureApplyClearance
                $applyExclusivity = Get-FixtureApplyExclusivity $approval
                $calls.Clear()
                $withoutApproval = @(Invoke-BootstrapSavedPlan $null $approval.Conversation $applyClearance $applyExclusivity *>&1)
                if ($withoutApproval.Count -ne 1 -or $withoutApproval[0] -cne 'Bootstrap saved-plan apply stopped: owner authority.' -or
                    $calls.Count -or [IO.File]::Exists($primary) -or [IO.File]::ReadAllText($journalPath) -cne $expectedJournal) {
                    throw 'The verified local plan granted apply authority.'
                }
                $withApproval = @(Invoke-BootstrapSavedPlan $approval $approval.Conversation $applyClearance $applyExclusivity *>&1)
                $appliedJournal = [IO.File]::ReadAllText($journalPath)
                $preparedDigest = (Get-BootstrapPreparedEvidence (Get-BootstrapApplyCheckout $approval.Checkout $approval.Revision) $owner).Digest
                if ($withApproval.Count -ne 1 -or $withApproval[0] -cne 'Bootstrap saved-plan apply: succeeded.' -or
                    ($calls -join ',') -cne 'workspace,show,workspace,apply,workspace' -or
                    [IO.File]::ReadAllText($primary) -cne $foundation -or !$appliedJournal.StartsWith($expectedJournal,[StringComparison]::Ordinal) -or
                     $appliedJournal.Substring($expectedJournal.Length) -cnotmatch "\Aclaim $($approval.Digest) $($approval.Id) [0-9]{18} local:[A-F0-9]{64}`nresult succeeded [0-9]{18} applied:$($approval.Revision) $(Get-BootstrapAppliedTargetScope $owner) $owner 1 $preparedDigest`n\z") {
                    throw 'Separate apply approval did not consume the production planning record exactly once.'
                }
            }
        }
        finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
    }
}
