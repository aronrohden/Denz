#Requires -Version 7.4

foreach ($toolingCase in 'clean','mismatched','dirty','stale entry revision','stale dependency revision','replaced loaded dependency','hidden edit') {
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
param($Checkout, $Mode, $OldRevision, $JournalPath)
$ErrorActionPreference = 'Stop'
$entry = Join-Path $Checkout 'infra/owner/local-apply.ps1'
. $entry
$head = git -C $Checkout rev-parse --verify HEAD
if ($Mode -ceq 'hidden edit') {
    # Loaded after the edit, so digests and Git status match and only the index flag can reveal it.
    $refused = $false
    try { $null = Get-OwnerToolingRevision }
    catch {
        if ($_.Exception.Message -cne 'Unverified tooling revision.') { throw }
        $refused = $true
    }
    if (!$refused) { throw 'A hidden tooling edit was trusted.' }
    function Get-BootstrapApplyJournalPath { $JournalPath }
}
elseif ((Get-OwnerToolingRevision) -cne $head) { throw 'Production loader did not bind the clean checkout.' }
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
            if ($toolingCase -ceq 'hidden edit') {
                & git -C $checkout update-index --skip-worktree infra/owner/requests.ps1 *> $null
                if ($LASTEXITCODE) { throw 'Synthetic hidden edit failed.' }
                [IO.File]::AppendAllText((Join-Path $checkout 'infra/owner/requests.ps1'),"`r`n# synthetic tooling change`r`n")
                if (& git -C $checkout status --porcelain --untracked-files=no -- infra/owner 2>$null) { throw 'Synthetic edit is not hidden.' }
            }
            $journalPath = Join-Path $dir.FullName 'private/bootstrap-attempts'
            $journalBefore = [IO.File]::ReadAllText($journalPath)
            $result = @(pwsh -NoProfile -NonInteractive -File $worker $checkout $toolingCase $fixture.Approval.Revision $journalPath *>&1)
            if ([IO.File]::ReadAllText($journalPath) -cne $journalBefore) { throw 'A refused tooling checkout changed the attempt record.' }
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
        foreach ($stub in 'check-common','bootstrap-state','storage-verification','grants','protected-settings','github-configuration','package-verification') {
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
        # The last five are removed procedures. The script rejects them as parameters and the dispatcher refuses them.
        foreach ($procedure in 'PrepareLocal','Lock','PrepareMigration','VerifyMigration','CleanMigration','VerifyDevState','InitializeDevState') {
            $removed = $procedure -cnotin 'PrepareLocal','Lock'
            foreach ($argument in $procedure,$procedure.ToLowerInvariant(),$procedure.ToUpperInvariant()) {
                foreach ($fixtureEntry in $entry,$caller) {
                    $result = @(pwsh -NoProfile -NonInteractive -File $fixtureEntry $argument *>&1)
                    $accepted = if ($removed -and $fixtureEntry -ceq $entry) { "$result" -notlike '*does not belong to the set*' }
                    else { $result.Count -ne 1 -or $result[0] -cne 'Incomplete verification: operation-specific procedure required. No approval or sign-off.' }
                    if ($LASTEXITCODE -ne 1 -or $accepted -or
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

foreach ($name in '','TERRAFORM_CONFIG','GIT_SSL_NO_VERIFY','GIT_SSH','GIT_SSH_COMMAND','extra.tfrc','extra.tfrc.json') {
    Test-Case "operation guarded shell $(if ($name) { "refuses $name" } else { 'accepts no overrides' })" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-shell-')
        $variable = if ($name -cmatch '\A[A-Z_]+\z') { $name } else { 'APPDATA' }
        $previous = [Environment]::GetEnvironmentVariable($variable)
        try {
            if ($variable -ceq 'APPDATA') {
                $null = [IO.Directory]::CreateDirectory((Join-Path $dir.FullName 'terraform.d/plugins'))
                if ($name) { [IO.File]::WriteAllText((Join-Path $dir.FullName "terraform.d/$name"),'fixture-private') }
                $env:APPDATA = $dir.FullName
            }
            else { [Environment]::SetEnvironmentVariable($variable,'fixture-private') }
            Assert-BootstrapApplyShell
        }
        finally {
            [Environment]::SetEnvironmentVariable($variable,$previous ?? [NullString]::Value)
            $dir.Delete($true)
        }
    } $(if ($name -clike '*.tfrc*') { 'Unverified Terraform CLI configuration.' } elseif ($name) { 'Unverified shell overrides.' })
}

function Get-FixtureOperationContext {
    param($Apply)
    @{ Checkout = $Apply.Checkout; Root = $Apply.Root; Revision = $Apply.Revision; Environment = $Apply.Environment
        Workspace = $Apply.Workspace; Backend = $Apply.Backend; Owner = $Apply.Owner; Cloud = $Apply.Cloud
        Tenant = $Apply.Tenant; Subscription = $Apply.Subscription; Target = $Apply.StateTarget }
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

# Each body could otherwise hide or forge a history entry.
$version = '2026-12-21T12:00:00.0000000Z'
$entry = "<Blob><Name>dev.tfstate</Name><VersionId>$version</VersionId></Blob>"
$badListings = [ordered]@{
    'wrong prefix echo' = "<Prefix>other</Prefix><Blobs/>"
    'entry outside blobs' = "<Blobs/>$entry"
    'stray text' = "<Blobs>fixture-private</Blobs>"
    'unknown blobs child' = "<Blobs><BlobPrefix/></Blobs>"
    'unexpected name' = "<Blobs><Blob><Name>other.tfstate</Name></Blob></Blobs>"
    'duplicate current field' = "<Blobs><Blob><Name>dev.tfstate</Name><VersionId>$version</VersionId><IsCurrentVersion>true</IsCurrentVersion><IsCurrentVersion>false</IsCurrentVersion></Blob></Blobs>"
    'duplicate deleted field' = "<Blobs><Blob><Name>dev.tfstate</Name><VersionId>$version</VersionId><Deleted>true</Deleted><Deleted>false</Deleted></Blob></Blobs>"
    'nested version field' = "<Blobs><Blob><Name>dev.tfstate</Name><VersionId><Value>$version</Value></VersionId></Blob></Blobs>"
    'invalid deleted value' = "<Blobs><Blob><Name>dev.tfstate</Name><VersionId>$version</VersionId><Deleted>yes</Deleted></Blob></Blobs>"
    'undated version' = "<Blobs><Blob><Name>dev.tfstate</Name><VersionId>1</VersionId></Blob></Blobs>"
    'deleted current version' = "<Blobs><Blob><Name>dev.tfstate</Name><VersionId>$version</VersionId><IsCurrentVersion>true</IsCurrentVersion><Deleted>true</Deleted></Blob></Blobs>"
    'repeated version' = "<Blobs>$entry$entry</Blobs>"
}
foreach ($scenario in @($badListings.Keys)) {
    Test-Case "operation state history rejects $scenario" {
        function Send-OwnerRequest { @{ Status = 200; Body = "<EnumerationResults>$($badListings[[string]$scenario])<NextMarker /></EnumerationResults>" } }
        $null = Read-BlobListing $transport "$stateOrigin/tfstate-dev" 'dev.tfstate' -Versions -StrictHistory
    } $(switch ($scenario) {
        'wrong prefix echo' { 'Blob listing does not match the request.' }
        'unexpected name' { 'Unexpected blob listing.' }
        { $_ -cin 'nested version field','duplicate deleted field','invalid deleted value','undated version','deleted current version','repeated version' } { 'Invalid blob version history.' }
        default { 'Invalid blob listing.' }
    })
}

$nativeStateLosses = foreach ($loss in 'missing','zero-byte','re-created') {
    foreach ($point in 'before init','before plan','during plan','after policy') { "$loss $point" }
}
$nativePlanCases = [ordered]@{
    'changes' = 'changes','changes with initialized root','missing resource appears in the plan','diagnosed failed attempt',
        'diagnosed interrupted attempt','applies once through the guarded apply','readback after apply lacks a resource'
    'no changes' = @('no changes')
    'inspection authority' = 'missing clearance','clearance for another procedure','clearance for another revision',
        'unconfirmed exclusive access','supplied state evidence'
    'inspection context' = 'unmerged revision','no origin main','modified checkout','untracked file','override file','variables file',
        'local state file','workspace data','other backend','other workspace','initialized root without metadata','occupied destination',
        'other plan destination','invalid plan name','other signed-in owner','undiagnosed failed attempt','undiagnosed interrupted attempt',
        'diagnosis of another attempt','diagnosed local attempt','diagnosed attempt on another state'
    'backend or state' = 'missing state','zero-byte state','malformed state','oversized state','inaccessible state','leased state',
        'state not current','malformed history','unknown resource','unknown output','empty state of another lineage',
        'missing foundation resource','foreign foundation resource'
    'established state changed' = @($nativeStateLosses) + 'changed version during plan','changed ETag during plan','leased during plan',
        'unreadable during plan','missing with failed init',
        'zero-byte with failed plan','re-created with interrupted plan','missing with policy refusal','plan of another lineage',
        'state identity differs from capture','tenant import plan'
    'initialization' = 'wrong Terraform version','failed init','interrupted init','other backend after init'
    'planning' = 'failed plan','interrupted plan','unreadable plan'
    'policy' = 'failed export','policy refusal','exit code disagrees'
    'inspection context changed' = @('checkout changed during planning')
}
foreach ($scenario in @($nativePlanCases.Values | ForEach-Object { $_ })) {
    Test-Case "native remote plan $scenario" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-native-plan-')
        try {
            $outcome = @($nativePlanCases.Keys | Where-Object { $scenario -cin $nativePlanCases[$_] })[0]
            $fixture = Initialize-FixtureApplyCheckout $dir.FullName remote
            $context = Get-FixtureOperationContext $fixture.Approval
            $root = $context.Root
            $checkoutRoot = $context.Checkout
            $path = $fixture.Approval.PlanPath
            $context.Source = $path
            $planName = $fixture.Approval.PlanName
            $metadata = Join-Path $root '.terraform/terraform.tfstate'
            $journalPath = Join-Path $dir.FullName 'private/bootstrap-attempts'
            function Get-BootstrapApplyJournalPath { $journalPath }
            if ($scenario -cne 'no origin main') {
                & git -C $checkoutRoot update-ref refs/remotes/origin/main HEAD
                if ($LASTEXITCODE) { throw 'Synthetic main ref failed.' }
            }
            # A fresh checkout has no .terraform; init creates it.
            if ($scenario -cnotin 'changes with initialized root','other backend','other workspace','initialized root without metadata') {
                Remove-Item -LiteralPath (Join-Path $root '.terraform') -Recurse -Force
            }
            $procedure = 'bootstrap native remote plan'
            $clearance = @{ Status = 'independently cleared'; Procedure = $procedure; ToolingRevision = Get-OwnerToolingRevision }
            $exclusive = @{ Status = 'verified exclusive'; Procedure = $procedure; Conversation = 'fixture-current'; Context = $context }

            $foundation = Get-BootstrapFixtureState
            $missingResource = $scenario -cin 'missing resource appears in the plan','diagnosed failed attempt','diagnosed interrupted attempt'
            if ($missingResource) {
                Remove-FixtureStateAddress $foundation 'azapi_resource.health'
                $foundation.outputs.Remove('plan_client_id')
            }
            switch ($scenario) {
                'unknown resource' {
                    $foundation.resources += @{ mode = 'managed'; type = 'terraform_data'; name = 'unknown'; instances = @(@{ attributes = @{ id = '/synthetic/unknown' } }) }
                }
                'unknown output' { $foundation.outputs.other_client_id = $foundation.outputs.plan_client_id }
                'missing foundation resource' { Remove-FixtureStateAddress $foundation 'azapi_resource.state_container["tfstate-bootstrap"]' }
            }
            $body = ConvertTo-Json $foundation -Depth 30 -Compress
            $emptyState = "{`"version`":4,`"serial`":1,`"lineage`":`"$reviewer`",`"resources`":[],`"outputs`":{}}"
            $blob = @{ Body = $body; ETag = '"stable"'; Version = '2026-12-21T12:00:00.0000000Z' }
            switch ($scenario) {
                'missing state' { $blob.Body = $null }
                'zero-byte state' { $blob.Body = '' }
                'malformed state' { $blob.Body = '{fixture-private' }
                'oversized state' { $blob.Body = 'x' * (16MB + 1) }
                'empty state of another lineage' { $blob.Body = $emptyState }
                'foreign foundation resource' { $blob.Body = $body.Replace('/containers/tfstate-bootstrap','/containers/wrong-bootstrap') }
                'tenant import plan' {
                    $withoutTenant = Read-OwnerJson $body
                    Remove-FixtureStateAddress $withoutTenant 'azapi_resource.external_tenant'
                    $blob.Body = ConvertTo-Json $withoutTenant -Depth 30 -Compress
                }
            }

            function Set-FixtureStateLoss {
                param($Blob, [string]$Loss)
                $Blob.Version = '2026-12-21T12:00:00.5000000Z'
                switch -Wildcard ($Loss) {
                    'missing*' { $Blob.Body = $null }
                    'zero-byte*' { $Blob.Body = ''; $Blob.ETag = '"truncated"' }
                    're-created*' { $Blob.Body = $emptyState; $Blob.ETag = '"recreated"' }
                }
            }

            $calls = [Collections.Generic.List[string]]::new()
            $watch = @{ Heads = 0; BadRequest = 0; Apply = $false }
            $fixtureMode = 'native hand-over'
            $noChanges = $scenario -ceq 'no changes'
            function Connect-Owner {
                $calls.Add('sign-in')
                Get-FixtureOwnerTransport $(if ($scenario -ceq 'other signed-in owner') { $reviewer } else { $owner })
            }
            function Send-OwnerRequest {
                param($Transport, $Url, $Method = 'GET', [switch]$Anonymous, $Headers, $Body, [switch]$StateBytes)
                if ($Method -cnotin 'GET','HEAD' -or $Anonymous -or $Headers -or $null -ne $Body -or $Transport.Owner -cne $owner) {
                    $watch.BadRequest++
                    throw 'fixture-private unexpected request'
                }
                if ($Url -ceq "$stateOrigin/tfstate-bootstrap`?restype=container&comp=list&prefix=bootstrap.tfstate&include=versions,deleted") {
                    $calls.Add('list')
                    $current = if ($scenario -ceq 'state not current') { '2026-12-21T12:00:02.0000000Z' } else { $blob.Version }
                    $entry = "<Blob><Name>bootstrap.tfstate</Name><VersionId>$current</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob>"
                    if ($scenario -ceq 'malformed history') { $entry = '<Blob><Name>bootstrap.tfstate</Name></Blob>' }
                    return @{ Status = 200; Body = "<EnumerationResults><Blobs>$entry</Blobs><NextMarker /></EnumerationResults>" }
                }
                if ($Url -cne $context.Target) { $watch.BadRequest++; throw 'fixture-private unexpected target' }
                $calls.Add($(if ($Method -ceq 'HEAD') { 'head' } elseif ($StateBytes) { 'get' } else { 'compare' }))
                if ($scenario -ceq 'inaccessible state' -or $blob.Unreadable) { return @{ Status = 403; Body = 'fixture-private' } }
                if ($null -eq $blob.Body) { return @{ Status = 404; 'x-ms-error-code' = 'BlobNotFound' } }
                $bytes = [Text.Encoding]::UTF8.GetBytes($blob.Body)
                $reply = @{ Status = 200; Length = [long]$bytes.Length; ETag = $blob.ETag; 'x-ms-version-id' = $blob.Version
                    'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available' }
                if ($scenario -ceq 'leased state' -or $blob.Leased) { $reply.'x-ms-lease-status' = 'locked'; $reply.'x-ms-lease-state' = 'leased' }
                if ($Method -ceq 'GET') {
                    if ($StateBytes) { $reply.Bytes = $bytes }
                    else {
                        $reply.Body = $blob.Body
                        if ($scenario -ceq 'state identity differs from capture') { $reply.ETag = '"other"' }
                    }
                }
                elseif (++$watch.Heads -eq 1 -and $scenario -clike '* before plan') { Set-FixtureStateLoss $blob $scenario }
                return $reply
            }
            function Invoke-SnapshotTerraform {
                param($Root, [string[]]$Arguments, [switch]$CaptureOutput)
                $calls.Add($Arguments -join ' ')
                if ($Root -cne $context.Root) { throw 'fixture-private unexpected root' }
                $recreate = {
                    # Terraform 1.14.9 writes an empty state over a missing or zero-byte blob and reports success.
                    if (!$blob.Body) { Set-FixtureStateLoss $blob 're-created' }
                }
                switch -CaseSensitive ($Arguments[0]) {
                    'version' {
                        if ($scenario -clike '* before init') { Set-FixtureStateLoss $blob $scenario }
                        $number = if ($scenario -ceq 'wrong Terraform version') { '1.14.8' } else { '1.14.9' }
                        return @{ ExitCode = 0; Output = "{`"terraform_version`":`"$number`"}" }
                    }
                    'init' {
                        & $recreate
                        if ($scenario -ceq 'missing with failed init') { Set-FixtureStateLoss $blob missing; return @{ ExitCode = 1 } }
                        if ($scenario -ceq 'failed init') { return @{ ExitCode = 1 } }
                        if ($scenario -ceq 'interrupted init') { throw 'fixture-private init timeout' }
                        $saved = Read-OwnerJson (ConvertTo-Json $fixture.Metadata -Depth 6 -Compress)
                        if ($scenario -ceq 'other backend after init') { $saved.backend.config.key = 'dev.tfstate' }
                        $null = [IO.Directory]::CreateDirectory((Split-Path $metadata -Parent))
                        [IO.File]::WriteAllText($metadata,(ConvertTo-Json $saved -Depth 6 -Compress))
                    }
                    'plan' {
                        & $recreate
                        if ($scenario -ceq 'zero-byte with failed plan') { Set-FixtureStateLoss $blob zero-byte; return @{ ExitCode = 1 } }
                        if ($scenario -ceq 're-created with interrupted plan') { Set-FixtureStateLoss $blob re-created; throw 'fixture-private plan timeout' }
                        if ($scenario -ceq 'failed plan') { return @{ ExitCode = 1 } }
                        if ($scenario -ceq 'interrupted plan') { throw 'fixture-private plan timeout' }
                        [IO.File]::Delete($path)
                        if ($scenario -ceq 'unreadable plan') { [IO.File]::WriteAllText($path,'fixture-private') }
                        else {
                            $prior = if ($scenario -ceq 'plan of another lineage') { $emptyState } else { $blob.Body }
                            # Terraform 1.14.9 puts an imported resource in the plan's previous state as well as its prior state.
                            if ($scenario -ceq 'tenant import plan') { $prior = $body }
                            Write-FixtureSavedPlan @{ Root = $root; PlanPath = $path; Backend = 'remote' } $fixture.Metadata.backend default $prior `
                                ([DateTimeOffset]::UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'",[Globalization.CultureInfo]::InvariantCulture))
                        }
                        if ($scenario -clike '* during plan') {
                            switch ($scenario) {
                                'changed version during plan' { $blob.Version = '2026-12-21T12:00:00.5000000Z' }
                                'changed ETag during plan' { $blob.ETag = '"other"' }
                                'leased during plan' { $blob.Leased = $true }
                                'unreadable during plan' { $blob.Unreadable = $true }
                                default { Set-FixtureStateLoss $blob $scenario }
                            }
                        }
                        return @{ ExitCode = $(if ($noChanges -or $scenario -ceq 'exit code disagrees') { 0 } else { 2 }) }
                    }
                    'show' {
                        if ($scenario -ceq 'failed export') { return @{ ExitCode = 1; Output = 'fixture-private' } }
                        if ($scenario -ceq 'checkout changed during planning') {
                            [IO.File]::WriteAllText((Join-Path $checkoutRoot 'untracked.txt'),'private')
                        }
                        if ($scenario -ceq 'missing with policy refusal') { Set-FixtureStateLoss $blob missing }
                        $export = Get-FixtureBootstrapExport $(if ($scenario -cin 'policy refusal','missing with policy refusal') { 'policy' } else { 'first local' })
                        if ($missingResource) {
                            $plan = Read-OwnerJson $export
                            $table = @{ type = 'Microsoft.Storage/storageAccounts/tableServices/tables@2025-06-01' }
                            $plan.resource_changes += @{ address = 'azapi_resource.health'; type = 'azapi_resource'; mode = 'managed'
                                change = @{ actions = @('create'); before = $null; after = $table; after_unknown = @{} } }
                            $plan.planned_values.root_module.resources += @{ address = 'azapi_resource.health'; type = 'azapi_resource'
                                mode = 'managed'; values = $table }
                            $plan.output_changes = @{ plan_client_id = @{ actions = @('create'); before = $null; after = 'new' } }
                            $export = ConvertTo-Json $plan -Depth 12 -Compress
                        }
                        if ($noChanges) {
                            $plan = Read-OwnerJson $export
                            $plan.applyable = $false
                            $plan.resource_changes[0].change.actions = @('no-op')
                            $plan.resource_changes[0].change.before = $plan.resource_changes[0].change.after
                            $plan.prior_state.values.root_module.resources += $plan.planned_values.root_module.resources
                            $export = ConvertTo-Json $plan -Depth 12 -Compress
                        }
                        return @{ ExitCode = 0; Output = $export }
                    }
                    default { throw 'fixture-private unexpected Terraform command' }
                }
                return @{ ExitCode = 0 }
            }
            $realPolicy = ${function:Invoke-OwnerPlanPolicy}
            function Invoke-OwnerPlanPolicy {
                param([string]$Path, [string]$Environment, [switch]$Export, [string]$Content)
                if (!$watch.Apply) { $calls.Add('policy') }
                & $realPolicy $Path $Environment -Export:$Export -Content $Content
                if ($scenario -clike '* after policy') { Set-FixtureStateLoss $blob $scenario }
            }
            $successor = $body.Replace('"serial":1','"serial":2')
            if ($scenario -ceq 'readback after apply lacks a resource') {
                $incomplete = Read-OwnerJson $successor
                Remove-FixtureStateAddress $incomplete 'azapi_resource.health'
                $successor = ConvertTo-Json $incomplete -Depth 30 -Compress
            }
            # Only the guarded apply calls Terraform directly.
            function terraform {
                $global:LASTEXITCODE = 0
                if (!$watch.Apply) { $calls.Add('unexpected Terraform'); throw 'fixture-private unexpected Terraform' }
                switch -CaseSensitive ($args -join '|') {
                    "-chdir=$root|workspace|show" { 'default' }
                    "-chdir=$root|show|-json|$path" { Get-FixtureBootstrapExport 'first local' }
                    "-chdir=$root|apply|-input=false|$path" {
                        $calls.Add('apply')
                        $blob.Body = $successor; $blob.ETag = '"successor"'; $blob.Version = '2026-12-21T12:00:01.0000000Z'
                    }
                    default { throw 'fixture-private unexpected Terraform' }
                }
            }

            $diagnosed = $null
            $ticks = [DateTimeOffset]::UtcNow.AddMinutes(-5).Ticks
            $remoteScope = "remote:$(Get-OwnerOperationFingerprint $context.Target.ToUpperInvariant())"
            if ($scenario -clike '* attempt*') {
                $attempt = [guid]::NewGuid().ToString()
                $scope = switch ($scenario) {
                    'diagnosed local attempt' { "local:$(Get-OwnerLocalApplyScope (Join-Path $root 'terraform.tfstate') $owner)" }
                    'diagnosed attempt on another state' { "remote:$('B' * 64)" }
                    default { $remoteScope }
                }
                $entries = "claim $('D' * 64) $attempt $ticks $scope`n"
                if ($scenario -cnotlike '*interrupted*') { $entries += "result failed $ticks`n" }
                [IO.File]::AppendAllText($journalPath,$entries)
                if ($scenario -cnotlike 'undiagnosed*') {
                    $diagnosed = if ($scenario -ceq 'diagnosis of another attempt') { [guid]::NewGuid().ToString() } else { $attempt }
                }
            }
            $occupied = 'fixture-private previous plan'
            switch ($scenario) {
                'missing clearance' { $clearance = $null }
                'clearance for another procedure' { $clearance.Procedure = 'bootstrap apply' }
                'clearance for another revision' { $clearance.ToolingRevision = 'b' * 64 }
                'unconfirmed exclusive access' { $exclusive.Status = 'unverified' }
                'supplied state evidence' { $context.TargetEvidence = "$($blob.ETag) $($blob.Version)" }
                'unmerged revision' {
                    & git -C $checkoutRoot -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false commit --quiet --allow-empty -m 'Unmerged'
                    if ($LASTEXITCODE) { throw 'Synthetic commit failed.' }
                    $context.Revision = & git -C $checkoutRoot rev-parse HEAD
                }
                'modified checkout' { [IO.File]::AppendAllText((Join-Path $root 'backend.tf'),'# private edit') }
                'untracked file' { [IO.File]::WriteAllText((Join-Path $root 'extra.txt'),'private') }
                'override file' { [IO.File]::WriteAllText((Join-Path $root 'backend_override.tf'),$bootstrapLocalOverride) }
                'variables file' {
                    [IO.File]::AppendAllText((Join-Path $checkoutRoot '.git/info/exclude'),"*.tfvars`n")
                    [IO.File]::WriteAllText((Join-Path $root 'extra.auto.tfvars'),'location = "private"')
                }
                'local state file' { [IO.File]::WriteAllText((Join-Path $root 'terraform.tfstate'),$stateJson) }
                'workspace data' { $null = [IO.Directory]::CreateDirectory((Join-Path $root 'terraform.tfstate.d')) }
                'other backend' {
                    $fixture.Metadata.backend.config.key = 'dev.tfstate'
                    [IO.File]::WriteAllText($metadata,(ConvertTo-Json $fixture.Metadata -Depth 6 -Compress))
                }
                'other workspace' { [IO.File]::WriteAllText((Join-Path $root '.terraform/environment'),'other') }
                'initialized root without metadata' { [IO.File]::Delete($metadata) }
                'occupied destination' { [IO.File]::WriteAllText($path,$occupied) }
                'other plan destination' { $context.Source = Join-Path $dir.FullName $planName }
                'invalid plan name' { $planName = 'NUL.tfplan'; $context.Source = Join-Path $root $planName }
            }

            function Invoke-FixtureNativePlan {
                Invoke-OwnerStateInspection $procedure $context $clearance $exclusive 'fixture-current' $planName -DiagnosedAttempt $diagnosed `
                    -PrivateExportPath ([ref]$exportPath) -PrivateStateIdentity ([ref]$identity)
            }
            $journalBefore = [IO.File]::ReadAllText($journalPath)
            $original = $blob.Clone()
            $exportPath = $identity = 'fixture-unset'
            $result = @(Invoke-FixtureNativePlan *>&1)

            $expected = switch ($outcome) {
                'changes' { 'Bootstrap native remote plan: changes; private review required.' }
                'no changes' { 'Bootstrap native remote plan: no changes; private review required.' }
                default { "Owner state inspection stopped: $outcome." }
            }
            $version = 'version -json'
            $init = 'init -input=false -lockfile=readonly'
            $planCall = "plan -input=false -lock=false -detailed-exitcode -out=$path"
            $show = "show -json $path"
            $captured = 'sign-in','get','list'
            $initialized = $captured + $version + $init + 'head'
            $planned = $initialized + $planCall + 'head'
            $compared = $planned + 'compare'
            $reviewed = $compared + $show + 'policy' + 'head'
            $expectedCalls = @(switch ($scenario) {
                { $outcome -ceq 'inspection authority' -or ($outcome -ceq 'inspection context' -and $_ -cne 'other signed-in owner') } { break }
                'other signed-in owner' { 'sign-in'; break }
                { $_ -cin 'missing state','zero-byte state','malformed state','oversized state','inaccessible state','leased state' } { 'sign-in','get'; break }
                { $outcome -ceq 'backend or state' } { $captured; break }
                'wrong Terraform version' { $captured + $version; break }
                { $_ -clike '* before init' -or $_ -cin 'failed init','interrupted init','other backend after init','missing with failed init' } { $initialized; break }
                { $_ -clike '* before plan' -or $_ -clike '* during plan' -or $_ -cin 'failed plan','interrupted plan','unreadable plan',
                    'zero-byte with failed plan','re-created with interrupted plan' } { $planned; break }
                { $_ -cin 'plan of another lineage','state identity differs from capture','tenant import plan' } { $compared; break }
                { $_ -cin 'failed export','exit code disagrees' } { $compared + $show + 'head'; break }
                default { $reviewed }
            })
            if ($result.Count -ne 1 -or $result[0] -cne $expected -or ($calls -join "`n") -cne ($expectedCalls -join "`n") -or $watch.BadRequest) {
                throw "Wrong verdict or sequencing: $($result -join ' | '); $($calls -join ',')"
            }
            if (($outcome -cin 'changes','no changes','policy','inspection context changed') -and
                (!(Test-OwnerJsonEqual $original $blob))) { throw 'Planning changed the state.' }
            if ($scenario -ceq 'tenant import plan' -and !(Test-OwnerJsonEqual $original $blob)) { throw 'The refused import changed the state.' }

            $recorded = $outcome -ceq 'changes'
            $journal = [IO.File]::ReadAllText($journalPath)
            $plans = @(Get-ChildItem -LiteralPath $root -Filter '*.tfplan' -Force)
            if ($recorded) {
                $proof = $context.Clone()
                $proof.SourceEvidence = (Get-FileHash -LiteralPath $path).Hash
                $proof.TargetEvidence = "$($original.ETag) $($original.Version)"
                if ($journal -cne "$($journalBefore)native-plan $(Get-BootstrapNativePlanProof $proof)`n" -or $identity -cne $proof.TargetEvidence -or
                    $plans.Count -ne 1) { throw 'The plan was not recorded as made from the captured state.' }
            }
            else {
                if ($journal -cne $journalBefore -or $null -ne $identity) { throw 'A run without a usable plan recorded or returned evidence.' }
                if ($scenario -ceq 'occupied destination') {
                    if ([IO.File]::ReadAllText($path) -cne $occupied) { throw 'An existing plan was not preserved.' }
                }
                elseif ($plans.Count) { throw 'A plan without a recorded fingerprint was left behind.' }
            }
            $exported = $expectedCalls -ccontains $show -and $scenario -cne 'failed export'
            if ($exported) {
                if (!$exportPath -or (Split-Path $exportPath -Parent) -cne (Split-Path $journalPath -Parent) -or
                    !(Test-Path -LiteralPath $exportPath)) { throw 'The private export was not retained.' }
            }
            elseif ($null -ne $exportPath) { throw 'An export was reported without one.' }
            if ($missingResource) {
                $reviewExport = Read-OwnerJson ([IO.File]::ReadAllText($exportPath))
                $created = @($reviewExport.resource_changes | Where-Object { $_.address -ceq 'azapi_resource.health' })
                if ($created.Count -ne 1 -or ($created[0].change.actions -join ',') -cne 'create' -or
                    ($reviewExport.output_changes.plan_client_id.actions -join ',') -cne 'create') {
                    throw 'The missing resource or output is not in the new plan.'
                }
            }

            if ($scenario -cin 'applies once through the guarded apply','readback after apply lacks a resource') {
                $approval = $fixture.Approval
                $approval.Digest = (Get-FileHash -LiteralPath $path).Hash
                $approval.StateETag,$approval.StateVersion = $identity -split ' '
                $applyClearance = Get-FixtureApplyClearance
                $applyExclusivity = Get-FixtureApplyExclusivity $approval
                $watch.Apply = $true
                $calls.Clear()
                $refused = @(Invoke-BootstrapSavedPlan $null 'fixture-current' $applyClearance $applyExclusivity *>&1)
                $otherState = $approval.Clone()
                $otherState.StateVersion = '2026-12-21T11:00:00.0000000Z'
                $mismatched = @(Invoke-BootstrapSavedPlan $otherState 'fixture-current' $applyClearance (Get-FixtureApplyExclusivity $otherState) *>&1)
                if ($refused.Count -ne 1 -or $refused[0] -cne 'Bootstrap saved-plan apply stopped: owner authority.' -or
                    $mismatched.Count -ne 1 -or $mismatched[0] -cne 'Bootstrap saved-plan apply stopped: native plan provenance.' -or
                    $calls.Count -or [IO.File]::ReadAllText($journalPath) -cne $journal) { throw 'A native plan was applied without its approval.' }

                $applied = @(Invoke-BootstrapSavedPlan $approval 'fixture-current' $applyClearance $applyExclusivity *>&1)
                $after = [IO.File]::ReadAllText($journalPath)
                $claim = "\Aclaim $($approval.Digest) $($approval.Id) [0-9]{18} $remoteScope`n"
                $verified = $scenario -ceq 'applies once through the guarded apply'
                $verdict = if ($verified) { 'succeeded' } else { 'uncertain' }
                $proofSuffix = if ($verified) { " applied:$($approval.Revision) $(Get-BootstrapAppliedTargetScope $owner) $owner 2" }
                if ($applied.Count -ne 1 -or $applied[0] -cne "Bootstrap saved-plan apply: $verdict." -or
                    @($calls -ceq 'apply').Count -ne 1 -or
                    $after.Substring($journal.Length) -cnotmatch "${claim}result $verdict [0-9]{18}$proofSuffix`n\z") {
                    throw "The natively made plan did not apply once: $($applied -join ' | ')"
                }
                $approval.Id = [guid]::NewGuid().ToString()
                $calls.Clear()
                $repeat = @(Invoke-BootstrapSavedPlan $approval 'fixture-current' $applyClearance $applyExclusivity *>&1)
                if ($repeat.Count -ne 1 -or $repeat[0] -cne 'Bootstrap saved-plan apply stopped: private attempt record.' -or $calls.Count) {
                    throw 'The same plan could be applied again.'
                }
                if (!$verified) {
                    $watch.Apply = $false
                    [IO.File]::Delete($path)
                    $blocked = @(Invoke-FixtureNativePlan *>&1)
                    if ($blocked.Count -ne 1 -or $blocked[0] -cne 'Owner state inspection stopped: inspection context.' -or $calls.Count) {
                        throw 'An uncertain apply did not block planning.'
                    }
                    $diagnosed = ([regex]::Match($after.Substring($journal.Length),'\Aclaim \S+ (\S+)')).Groups[1].Value
                    $replanned = @(Invoke-FixtureNativePlan *>&1)
                    if ($replanned.Count -ne 1 -or $replanned[0] -cne 'Bootstrap native remote plan: changes; private review required.') {
                        throw "The diagnosed attempt did not allow a new plan: $($replanned -join ' | ')"
                    }
                }
            }
        }
        finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
    }
}

foreach ($scenario in 'local plan with legacy success','local no changes','no-change policy denial','policy denial','missing metadata','changed state','existing output','device output',
    'remote verification','remote mismatched supplied evidence','missing remote','empty remote','leased remote','changed remote','oversized remote','remote wrong inventory','remote wrong workspace',
    'remote recognized copies','remote linked copy','remote unknown copy','remote changed copy','remote mismatched copy',
    'remote other lineage copy','remote newer copy','remote unresolved record','local unresolved record','local plan with removed entry') {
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
            if ($scenario -ceq 'local plan with legacy success') {
                [IO.File]::AppendAllText($journalPath,(Get-FixtureLegacySuccess (Join-Path $root 'terraform.tfstate')))
            }
            if ($scenario -clike '* unresolved record') {
                $scope = Get-OwnerLocalApplyScope (Join-Path $root 'terraform.tfstate') $owner
                [IO.File]::AppendAllText($journalPath,"claim $('D' * 64) $([guid]::NewGuid()) $([DateTimeOffset]::UtcNow.Ticks) local:$scope`n")
            }
            if ($scenario -ceq 'local plan with removed entry') {
                [IO.File]::AppendAllText($journalPath,(Get-FixtureLegacySuccess (Join-Path $root 'terraform.tfstate')) +
                    "$($removedEntries['removed operation entry'].Replace('{0}',"$([DateTimeOffset]::UtcNow.Ticks)"))`n")
            }
            $journalBefore = [IO.File]::ReadAllText($journalPath)
            function Get-BootstrapApplyJournalPath { $journalPath }
            function Connect-Owner {
                if ($scenario -ceq 'local plan with removed entry') { $calls.Add('sign-in') }
                Get-FixtureOwnerTransport $owner
            }
            $clearance = @{ Status = 'independently cleared'; Procedure = $procedure; ToolingRevision = Get-OwnerToolingRevision }
            $exclusive = @{ Status = 'verified exclusive'; Procedure = $procedure; Conversation = 'fixture-current'; Context = $context }
            $calls = [Collections.Generic.List[string]]::new()
            $foundation = ConvertTo-Json (Get-BootstrapFixtureState) -Depth 30 -Compress
            $primary = Join-Path $root 'terraform.tfstate'
            $backup = Join-Path $root 'terraform.tfstate.backup'
            $copyBody = $null
            if ($scenario -cin 'remote recognized copies','remote linked copy','remote changed copy','remote mismatched copy',
                'remote other lineage copy','remote newer copy','remote unresolved record','local unresolved record') {
                $copyBody = switch ($scenario) {
                    'remote mismatched copy' { $foundation.Replace('/tables/health','/tables/other') }
                    'remote other lineage copy' { $foundation.Replace('"lineage":"' + $owner,'"lineage":"' + $reviewer) }
                    'remote newer copy' { $foundation.Replace('"serial":1','"serial":2') }
                    default { $foundation }
                }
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
                        if ($scenario -cne 'local plan with legacy success') { throw 'Unexpected Terraform apply.' }
                        [IO.File]::WriteAllText($primary,$foundation)
                    }
                    default { throw 'Unexpected Terraform invocation.' }
                }
            }
            $exportPath = $null
            $result = @(Invoke-OwnerStateInspection $procedure $context $clearance $exclusive 'fixture-current' $name -PrivateExportPath ([ref]$exportPath) *>&1)
            $expected,$operations = switch ($scenario) {
                'local plan with legacy success' { 'Bootstrap local plan: changes; private review required.', 'workspace,plan,show,workspace' }
                'local no changes' { 'Bootstrap local plan: no changes; private review required.', 'workspace,plan,show,workspace' }
                { $_ -cin 'policy denial','no-change policy denial' } { 'Owner state inspection stopped: private plan or policy.', 'workspace,plan,show' }
                { $_ -cin 'existing output','device output' } { 'Owner state inspection stopped: private plan or policy.', 'workspace' }
                { $_ -cin 'missing metadata','remote unresolved record','local unresolved record','local plan with removed entry' } { 'Owner state inspection stopped: inspection context.', '' }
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
            if ($scenario -ceq 'local plan with legacy success') {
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
            if ($scenario -cin 'local plan with legacy success','local no changes' -and (Get-FileHash -LiteralPath $context.Source).Hash -cne $fixture.Approval.Digest) {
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
            if ($scenario -ceq 'local plan with legacy success') {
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
                if ($withApproval.Count -ne 1 -or $withApproval[0] -cne 'Bootstrap saved-plan apply: succeeded.' -or
                    ($calls -join ',') -cne 'workspace,show,workspace,apply,workspace' -or
                    [IO.File]::ReadAllText($primary) -cne $foundation -or !$appliedJournal.StartsWith($expectedJournal,[StringComparison]::Ordinal) -or
                     $appliedJournal.Substring($expectedJournal.Length) -cnotmatch "\Aclaim $($approval.Digest) $($approval.Id) [0-9]{18} local:[A-F0-9]{64}`nresult succeeded [0-9]{18} applied:$($approval.Revision) $(Get-BootstrapAppliedTargetScope $owner) $owner 1`n\z") {
                    throw 'Separate apply approval did not consume the production planning record exactly once.'
                }
                $approval.Id = [guid]::NewGuid().ToString()
                $calls.Clear()
                $repeat = @(Invoke-BootstrapSavedPlan $approval $approval.Conversation $applyClearance $applyExclusivity *>&1)
                if ($repeat.Count -ne 1 -or $repeat[0] -cne 'Bootstrap saved-plan apply stopped: private attempt record.' -or $calls.Count -or
                    [IO.File]::ReadAllText($journalPath) -cne $appliedJournal) { throw 'The first bootstrap could apply twice.' }
            }
        }
        finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
    }
}

foreach ($procedure in 'bootstrap provenance reconciliation','bootstrap migration','dev initialization','state recovery','state cleanup',
    'bootstrap snapshot check') {
    Test-Case "removed procedure $procedure is not accepted" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-removed-procedure-')
        try {
            $fixture = Initialize-FixtureApplyCheckout $dir.FullName remote
            $context = Get-FixtureOperationContext $fixture.Approval
            $journalPath = Join-Path $dir.FullName 'private/bootstrap-attempts'
            function Get-BootstrapApplyJournalPath { $journalPath }
            # Everything matches the removed name, so only the procedure itself can be refused.
            $clearance = @{ Status = 'independently cleared'; Procedure = $procedure; ToolingRevision = Get-OwnerToolingRevision }
            $exclusive = @{ Status = 'verified exclusive'; Procedure = $procedure; Conversation = 'fixture-current'; Context = $context }
            $calls = [Collections.Generic.List[string]]::new()
            function Connect-Owner { $calls.Add('sign-in'); throw 'fixture-private unexpected sign-in' }
            function Send-OwnerRequest { $calls.Add('state'); throw 'fixture-private unexpected state request' }
            function Invoke-SnapshotTerraform { $calls.Add('Terraform'); throw 'fixture-private unexpected Terraform' }
            function terraform { $calls.Add('Terraform'); throw 'fixture-private unexpected Terraform' }
            $result = @(Invoke-OwnerStateInspection $procedure $context $clearance $exclusive 'fixture-current' *>&1)
            if ($result.Count -ne 1 -or $result[0] -cne 'Owner state inspection stopped: inspection authority.' -or $calls.Count) {
                throw "A removed procedure was accepted: $($result -join ' | '); $($calls -join ',')"
            }
        }
        finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
    }
}
