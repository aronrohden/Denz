#Requires -Version 7.4
. "$PSScriptRoot/local-apply.ps1"

$nativeApplyProcess = (Get-Command Invoke-BootstrapApplyProcess).ScriptBlock
function Get-OwnerToolingRevision { 'a' * 64 }

Test-Case 'local apply native process uses the exact saved-plan arguments' {
    $dir = [IO.Directory]::CreateTempSubdirectory('denz-apply-command-')
    try {
        $plan = Join-Path $dir.FullName 'reviewed plan.tfplan'
        $info = Get-BootstrapApplyProcessInfo $dir.FullName $plan
        $expected = @("-chdir=$($dir.FullName)",'apply','-input=false',$plan)
        if (($info.ArgumentList -join "`n") -cne ($expected -join "`n") -or
            $info.FileName -cne (Get-Command terraform -CommandType Application | Select-Object -First 1).Source) {
            throw 'Native process would not use the exact reviewed plan.'
        }
    }
    finally { $dir.Delete($true) }
}

function Invoke-BootstrapApplyProcess {
    param([string]$Root, [string]$Plan)
    if ($fixtureMode -ceq 'timeout') {
        $calls.Terraform.Add("-chdir=$Root|apply|-input=false|$Plan")
        return & $nativeApplyProcess $Root $Plan
    }
    & terraform "-chdir=$Root" apply '-input=false' $Plan *> $null
    switch ($LASTEXITCODE) { 0 { 'succeeded' } 1 { 'failed' } default { 'uncertain' } }
}

Test-Case 'local apply time limit exceeds the tenant create timeout' {
    $source = [IO.File]::ReadAllText((Join-Path $PSScriptRoot '../bootstrap/tenant.tf'))
    if ($source -cnotmatch 'create = "([0-9]+)m"') { throw 'Tenant create timeout unavailable.' }
    if ((Get-BootstrapApplyTimeoutMilliseconds) -le [int]$Matches[1] * 60000) { throw 'The apply limit can end a tenant creation.' }
}

# The shape of the only success in the real record: a local claim and a result without an applied revision.
function Get-FixtureLegacySuccess {
    param([string]$Target)
    $ticks = [DateTimeOffset]::UtcNow.AddMinutes(-10).Ticks
    "claim $('C' * 64) 76dfad62-09cc-471b-a9cb-187566d6235b $ticks local:$(Get-OwnerLocalApplyScope $Target $owner)`nresult succeeded $ticks`n"
}

function Add-FixtureOwnerJournalLines {
    param([string]$Path, [int]$MinimumAvailable)
    $lineSize = 77
    $count = [int][Math]::Floor((1MB - [IO.FileInfo]::new($Path).Length - $MinimumAvailable) / $lineSize)
    $lines = for ($index = 0; $index -lt $count; $index++) { 'native-plan {0:X64}' -f $index }
    [IO.File]::AppendAllText($Path,($lines -join "`n") + "`n")
}

function Get-FixtureApplyClearance {
    @{ Status = 'independently cleared'; Procedure = 'bootstrap apply'; ToolingRevision = Get-OwnerToolingRevision }
}

function Get-FixtureApplyExclusivity {
    param($Approval)
    $context = @{}
    foreach ($key in 'Checkout','Root','Revision','Environment','Workspace','Backend','Owner','Cloud','Tenant','Subscription') {
        $context[$key] = $Approval[$key]
    }
    $context.Target = $Approval.StateTarget
    $context.Source = $Approval.PlanPath
    $context.SourceEvidence = $Approval.Digest
    $context.TargetEvidence = if ($Approval.Backend -ceq 'remote') { "$($Approval.StateETag) $($Approval.StateVersion)" } else { $Approval.StateDigest }
    @{ Status = 'verified exclusive'; Procedure = 'bootstrap apply'; Conversation = $Approval.Conversation; Context = $context }
}

function Add-FixturePlanField {
    param([IO.BinaryWriter]$Writer, [int]$Field, [byte[]]$Bytes)
    $Writer.Write7BitEncodedInt(($Field -shl 3) + 2)
    $Writer.Write7BitEncodedInt($Bytes.Length)
    $Writer.Write($Bytes)
}

function New-FixturePlanWire {
    param([scriptblock]$Write)
    $memory = [IO.MemoryStream]::new()
    $writer = [IO.BinaryWriter]::new($memory)
    try { & $Write $writer; return ,$memory.ToArray() }
    finally { $writer.Dispose() }
}

function Write-FixtureMsgpackString {
    param([IO.BinaryWriter]$Writer, [string]$Text)
    $bytes = [Text.Encoding]::UTF8.GetBytes($Text)
    if ($bytes.Length -lt 32) { $Writer.Write([byte](160 + $bytes.Length)) }
    else { $Writer.Write([byte]217); $Writer.Write([byte]$bytes.Length) }
    $Writer.Write($bytes)
}

function Write-FixtureSavedPlan {
    param($Options, $EncodedBackend, [string]$Workspace, [string]$Prior, [string]$Timestamp, [switch]$OtherSource,
        [string[]]$AdditionalFiles, [switch]$Isolated, [switch]$ModuleCountShadow)
    $utf8 = [Text.Encoding]::UTF8
    $config = New-FixturePlanWire {
        param($writer)
        $count = $EncodedBackend.config.Count
        if ($count -lt 16) { $writer.Write([byte](128 + $count)) }
        else { $writer.Write([byte[]]@(222,0,$count)) }
        foreach ($key in $EncodedBackend.config.psbase.Keys) {
            Write-FixtureMsgpackString $writer $key
            $value = $EncodedBackend.config[$key]
            if ($null -eq $value) { $writer.Write([byte]192) }
            elseif ($value -is [bool]) { $writer.Write([byte](194 + [int]$value)) }
            else { Write-FixtureMsgpackString $writer $value }
        }
    }
    $value = New-FixturePlanWire { param($writer) Add-FixturePlanField $writer 1 $config }
    $backend = New-FixturePlanWire {
        param($writer)
        Add-FixturePlanField $writer 1 ($utf8.GetBytes($EncodedBackend.type))
        Add-FixturePlanField $writer 2 $value
        Add-FixturePlanField $writer 3 ($utf8.GetBytes($Workspace))
    }
    $message = New-FixturePlanWire {
        param($writer)
        $writer.Write([byte[]]@(8,3))
        Add-FixturePlanField $writer 13 $backend
        Add-FixturePlanField $writer 14 ($utf8.GetBytes('1.14.9'))
        Add-FixturePlanField $writer 21 ($utf8.GetBytes($Timestamp))
    }
    $source = [IO.File]::ReadAllBytes((Join-Path $Options.Root 'backend.tf'))
    if ($OtherSource) { $source = $utf8.GetBytes('fixture-private unrelated configuration') }
    $previous = Read-OwnerJson $Prior
    $previous.serial = 0
    $previous.lineage = ''
    $entries = @{
        tfplan = $message; tfstate = $utf8.GetBytes($Prior); 'tfstate-prev' = $utf8.GetBytes((ConvertTo-Json $previous -Depth 20 -Compress))
        'tfconfig/modules.json' = $utf8.GetBytes($(if ($ModuleCountShadow) { '[{"Key":"","Dir":".","Count":2}]' } else { '[{"Key":"","Dir":"."}]' }))
        'tfconfig/m-/backend.tf' = $source
        '.terraform.lock.hcl' = [IO.File]::ReadAllBytes((Join-Path $Options.Root '.terraform.lock.hcl'))
    }
    if ($Options.Backend -ceq 'local' -and !$Isolated) {
        $entries['tfconfig/m-/backend_override.tf'] = [IO.File]::ReadAllBytes((Join-Path $Options.Root 'backend_override.tf'))
    }
    foreach ($name in $AdditionalFiles) { $entries["tfconfig/m-/$name"] = [IO.File]::ReadAllBytes((Join-Path $Options.Root $name)) }
    $archive = [IO.Compression.ZipFile]::Open($Options.PlanPath,[IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($name in $entries.Keys) {
            $entry = $archive.CreateEntry($name).Open()
            try { $entry.Write($entries[$name]) } finally { $entry.Dispose() }
        }
    }
    finally { $archive.Dispose() }
    $Options.Digest = (Get-FileHash -LiteralPath $Options.PlanPath -Algorithm SHA256).Hash
}

function Initialize-FixtureApplyCheckout {
    param([string]$Directory, [string]$Mode)
    $checkout = Join-Path $Directory 'reviewed checkout'
    $root = Join-Path $checkout 'infra/bootstrap'
    $null = [IO.Directory]::CreateDirectory((Join-Path $root '.terraform'))
    $null = [IO.Directory]::CreateDirectory((Join-Path $Directory 'private'))
    [IO.File]::WriteAllText((Join-Path $Directory 'private/bootstrap-attempts'), "denz-bootstrap-attempts-v1`n")
    [IO.File]::WriteAllText((Join-Path $checkout '.gitignore'), ".terraform/`n*.tfstate*`n*.tfplan`nbackend_override.tf`ncrash.log`n")
    [IO.File]::WriteAllText((Join-Path $root '.terraform.lock.hcl'), "# synthetic`n")
    [IO.File]::WriteAllText((Join-Path $root 'backend.tf'), "terraform {`n  backend `"azurerm`" {}`n}`n")
    & git -C $checkout init --quiet *> $null
    if ($LASTEXITCODE) { throw 'Synthetic checkout initialization failed.' }
    & git -C $checkout add . *> $null
    if ($LASTEXITCODE) { throw 'Synthetic checkout staging failed.' }
    & git -C $checkout -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false commit --quiet -m 'Synthetic reviewed checkout' *> $null
    if ($LASTEXITCODE) { throw 'Synthetic checkout commit failed.' }
    $revision = & git -C $checkout rev-parse HEAD 2>$null
    if ($LASTEXITCODE) { throw 'Synthetic revision unavailable.' }
    $metadata = if ($Mode -ceq 'remote') { Read-FixtureBackendConfig bootstrap } else {
        Set-BootstrapOverride (Join-Path $Directory 'reviewed checkout/infra/bootstrap')
        Read-OwnerJson '{"backend":{"type":"local","config":{"path":null,"workspace_dir":null}}}'
    }
    $metadata.version = 3
    $metadata.terraform_version = '1.14.9'
    [IO.File]::WriteAllText((Join-Path $root '.terraform/terraform.tfstate'), (ConvertTo-Json $metadata -Depth 6 -Compress))
    $approval = @{ Status = 'explicit'; Source = 'owner'; SecurityCleared = $true; Conversation = 'fixture-current'; Intent = 'bootstrap apply'
        Checkout = $checkout; Root = $root; Revision = $revision; Environment = 'shared/dev'; Workspace = 'default'
        Backend = $Mode; PlanName = 'foundation.tfplan'; PlanPath = (Join-Path $root 'foundation.tfplan'); Tenant = $tenant
        Subscription = $subscription; Cloud = 'AzureCloud'; Owner = $owner; Id = [guid]::NewGuid().ToString() }
    $approval.StateTarget = if ($Mode -ceq 'local') { Join-Path $root 'terraform.tfstate' } else { "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" }
    if ($Mode -ceq 'local') { $approval.StateDigest = 'absent' }
    else { $approval.StateVersion = '2026-12-21T12:00:00.0000000Z'; $approval.StateETag = '"stable"' }
    return @{ Approval = $approval; Metadata = $metadata }
}

function Get-FixtureBootstrapExport {
    param([string]$Mode)
    $group = @{ name = 'rg-denz-shared-swc'; location = 'swedencentral'; tags = @{ project = 'denz'; env = 'shared'; 'managed-by' = 'terraform' } }
    if ($Mode -ceq 'policy') { $group.tags.env = 'fixture-private' }
    if ($Mode -ceq 'credential export') { $group.sas_token = 'fixture-private' }
    $context = @{ object_id = $owner; tenant_id = $tenant; subscription_id = $subscription }
    if ($Mode -ceq 'saved provider target') { $context.subscription_id = $reviewer }
    if ($Mode -ceq 'saved provider tenant') { $context.tenant_id = $reviewer }
    if ($Mode -ceq 'saved provider wrong owner') { $context.object_id = $reviewer }
    $address = if ($Mode -ceq 'compute plan') { 'azapi_resource.compute' } else { 'azurerm_resource_group.shared' }
    $type = ($address -split '\.')[0]
    $ownerConfig = @{ address = 'data.azurerm_client_config.owner'; type = 'azurerm_client_config'; mode = 'data'; values = $context }
    if ($Mode -ceq 'saved provider wrong mode') { $ownerConfig.mode = 'managed' }
    if ($Mode -ceq 'saved provider wrong type') { $ownerConfig.type = 'azurerm_resource_group' }
    if ($Mode -ceq 'saved provider array values') { $ownerConfig.values = @($context) }
    $plan = @{
        format_version = '1.2'; complete = $true; applyable = $true; errored = $false
        variables = @{ location = @{ value = 'swedencentral' } }
        planned_values = @{ root_module = @{ resources = @(@{ mode = 'managed'; address = $address; type = $type; values = $group }) } }
        prior_state = @{ values = @{ root_module = @{ resources = @($ownerConfig) } } }
        resource_changes = @(@{ address = $address; type = $type; mode = 'managed'; change = @{ actions = @('create'); before = $null
            after = $group; after_unknown = @{} } })
    }
    switch ($Mode) {
        'saved provider missing owner' { $plan.prior_state.values.root_module.resources = @() }
        'saved provider duplicate owner' { $plan.prior_state.values.root_module.resources += $ownerConfig }
        'saved provider planned only' {
            $plan.Remove('prior_state')
            $plan.planned_values.root_module.resources += $ownerConfig
        }
    }
    return ConvertTo-Json $plan -Depth 12 -Compress
}

$removedEntries = [ordered]@{
    'removed reconciliation entry' = "reconcile $([guid]::NewGuid()) {0} $([guid]::NewGuid()) $('A' * 64) $('B' * 64)"
    'removed operation entry' = "operation state-recovery $('A' * 64) $([guid]::NewGuid()) {0}"
    'removed migration result' = "result succeeded {0} migrated:$([guid]::NewGuid()) $('a' * 40) 1 2026-12-21T12:00:00.0000000Z `"tag`" $('A' * 64) $('B' * 64)"
    'removed initialization result' = "result succeeded {0} initialized:$([guid]::NewGuid()) 2026-12-21T12:00:00.0000000Z `"tag`" $('A' * 64) $('B' * 64) $('C' * 64)"
    'removed restore readback' = "restore-readback {0} $([guid]::NewGuid()) $('a' * 40) $('A' * 64) $([guid]::NewGuid()) 1 2 2026-12-21T12:00:00.0000000Z `"tag`" $('A' * 64) $('B' * 64) $('C' * 64) absent $('D' * 64)"
    'removed recovery result' = 'result succeeded {0} recovered'
    'removed cleanup result' = "result succeeded {0} cleaned:$([guid]::NewGuid()) none none $('A' * 64)"
    'removed prepared digest' = "result succeeded {0} applied:$('a' * 40) $('A' * 64) $([guid]::NewGuid()) 1 $('B' * 64)"
    'unrecognised entry' = 'fixture-private {0}'
}

foreach ($mode in 'first local','established remote','absent','withdrawn','ambiguous','other conversation','repository','agent','CI authority','uncleared',
    'compute approval','deployment approval','native planning approval','local planning authority','wrong environment','wrong revision','dirty checkout','wrong root','wrong approved state target','replaced plan',
    'missing plan','tracked plan','linked plan','nonprivate plan','malformed archive','path alias','native receipt for a different path',
    'wrong current workspace','wrong current backend key','wrong saved workspace','wrong saved backend','wrong saved key','local redirect',
    'stale prior state','missing established state','empty remote identity','wrong remote identity','state changes after policy',
    'wrong tenant','wrong subscription','wrong cloud','wrong owner','unknown account','saved provider target','saved provider tenant',
    'saved provider missing owner','saved provider wrong owner','saved provider planned only','saved provider duplicate owner',
    'saved provider wrong mode','saved provider wrong type','saved provider array values','policy','unreadable plan','wrong source',
    'compute plan','context changes after policy','missing journal','unreadable journal','partial failure','uncertain outcome',
    'same identifier new plan','previous failure undiagnosed','diagnosed but stale plan','new reviewed plan after diagnosis',
    'populated without diagnosis','diagnosis for another target','diagnosed local continuation','existing backup','diagnosed existing backup',
    'linked backup','backup appears before claim','Git trace','Git Trace2','Git curl trace','Terraform trace','Azure override','native diagnostics','pending deployment',
    'missing operation clearance','wrong tooling revision','unverified exclusive access','unreviewed remote ETag','unreviewed remote version',
    'unreviewed local digest','missing reviewed identity','missing local readback','mismatched local readback','missing remote readback','mismatched remote readback','timeout',
    'foreign local copy readback','long remote apply','failed sign-in after apply','other user after apply','legacy record first local','legacy record without provenance','legacy record established remote',
    'established remote without provenance','applied record without provenance','applied record without journal','uncertain attempt',
    'oversized approval','unknown approval field','wrong clearance procedure','exclusive context differs','redirected journal','oversized journal',
    'full journal','oversized local state','backend config Count shadow','plan module Count shadow','credential export',
    'removed reconciliation entry','removed operation entry','removed migration result','removed initialization result','removed restore readback',
    'removed recovery result','removed cleanup result','removed prepared digest','unrecognised entry','future plan','uppercase approval ID','hidden checkout edit') {
    Test-Case "local apply $mode" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-apply-fixture-')
        try {
            $backendMode = if ($mode -cin 'established remote','wrong current backend key','wrong saved key','stale prior state',
                'missing established state','empty remote identity','wrong remote identity','state changes after policy','unreviewed remote ETag',
                'unreviewed remote version','missing remote readback','mismatched remote readback','legacy record established remote',
                'established remote without provenance','applied record without provenance','applied record without journal','long remote apply',
                'failed sign-in after apply','other user after apply') { 'remote' } else { 'local' }
            $fixture = Initialize-FixtureApplyCheckout $dir.FullName $backendMode
            $approval = $fixture.Approval
            $root = $approval.Root
            $path = $approval.PlanPath
            $journalPath = Join-Path $dir.FullName 'private/bootstrap-attempts'
            if ($mode -clike 'applied record *') {
                [IO.Directory]::CreateDirectory((Join-Path $approval.Checkout 'infra/owner')).FullName |
                    ForEach-Object { [IO.File]::WriteAllText((Join-Path $_ 'bootstrap-applied.json'),
                        "{`"revision`":`"$($approval.Revision)`",`"lineage`":`"$owner`",`"minimumSerial`":1}") }
                & git -C $approval.Checkout add --all *> $null
                & git -C $approval.Checkout -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false commit --quiet -m 'Synthetic applied record' *> $null
                if ($LASTEXITCODE) { throw 'Synthetic applied record commit failed.' }
                $approval.Revision = & git -C $approval.Checkout rev-parse HEAD 2>$null
            }
            $calls = @{ Terraform = [Collections.Generic.List[string]]::new(); Account = 0; State = 0; GitHub = 0 }
            $deployment = @{ Gate = 'pending'; ComputeApplies = 0 }
            $connections = [Collections.Generic.List[hashtable]]::new()
            $empty = '{"version":4,"serial":0,"lineage":"","resources":[],"outputs":{}}'
            $foundation = ConvertTo-Json (Get-BootstrapFixtureState) -Depth 30 -Compress
            $successor = $foundation.Replace('"serial":1','"serial":2')
            $populated = $mode -cin 'populated without diagnosis','diagnosis for another target','diagnosed local continuation','existing backup','diagnosed existing backup','linked backup'
            $previous = if ($backendMode -ceq 'remote' -or $populated) { $foundation } else { $empty }
            if ($mode -ceq 'empty remote identity') { $previous = $stateJson }
            if ($mode -ceq 'wrong remote identity') { $previous = $foundation.Replace('/containers/tfstate-bootstrap','/containers/wrong-bootstrap') }
            $encoded = Read-OwnerJson (ConvertTo-Json $fixture.Metadata.backend -Depth 6 -Compress)
            if ($mode -ceq 'wrong saved backend') { $encoded.type = 'azurerm' }
            if ($mode -ceq 'wrong saved key') { $encoded.config.key = 'dev.tfstate' }
            if ($mode -ceq 'local redirect') { $encoded.config.path = 'fixture-private.tfstate' }
            $workspace = if ($mode -ceq 'wrong saved workspace') { 'other' } else { 'default' }
            $clock = [DateTimeOffset]::UtcNow
            $stamp = $clock.AddMinutes($(if ($mode -ceq 'future plan') { 5 } else { -2 })).ToString("yyyy-MM-dd'T'HH:mm:ss'Z'",[Globalization.CultureInfo]::InvariantCulture)
            Write-FixtureSavedPlan $approval $encoded $workspace $previous $stamp -OtherSource:($mode -ceq 'wrong source') `
                -ModuleCountShadow:($mode -ceq 'plan module Count shadow')
            $conversation = $approval.Conversation
            $override = Join-Path $root 'backend_override.tf'
            $backup = Join-Path $root 'terraform.tfstate.backup'
            $primary = Join-Path $root 'terraform.tfstate'
            if ($populated) { [IO.File]::WriteAllText($primary,$foundation); $approval.StateDigest = (Get-FileHash -LiteralPath $primary).Hash }
            $backupPresent = $mode -cin 'existing backup','diagnosed existing backup','linked backup'
            $history = $foundation.Replace('"serial":1','"serial":0')
            if ($mode -ceq 'linked backup') {
                $backupTarget = Join-Path $dir.FullName 'private-history.tfstate'
                [IO.File]::WriteAllText($backupTarget,$history)
                $null = New-Item -ItemType HardLink -Path $backup -Target $backupTarget
            }
            elseif ($backupPresent) { [IO.File]::WriteAllText($backup,$history) }
            $crash = Join-Path $root 'crash.log'
            if ($mode -cin 'partial failure','uncertain outcome','missing local readback','mismatched local readback','timeout') {
                [IO.File]::WriteAllText($crash,'fixture-private prior recovery')
            }
            switch ($mode) {
                'absent' { $approval = $null }
                'withdrawn' { $approval.Status = 'withdrawn' }
                'ambiguous' { $approval.Status = @('explicit','explicit') }
                'other conversation' { $conversation = 'fixture-other' }
                'repository' { $approval.Source = 'repository' }
                'agent' { $approval.Source = 'agent' }
                'CI authority' { $approval.Source = 'CI' }
                'uncleared' { $approval.SecurityCleared = $false }
                'compute approval' { $approval.Intent = 'dev compute apply' }
                'deployment approval' { $approval.Intent = 'GitHub deployment approval' }
                'native planning approval' { $approval.Intent = 'bootstrap native remote plan' }
                'local planning authority' { $approval.Intent = 'bootstrap local plan' }
                'wrong environment' { $approval.Environment = 'prod' }
                'wrong revision' { $approval.Revision = 'b' * 64 }
                'dirty checkout' { [IO.File]::AppendAllText((Join-Path $root 'backend.tf'), '# private edit') }
                'uppercase approval ID' { $approval.Id = $approval.Id.ToUpperInvariant() }
                'hidden checkout edit' {
                    & git -C $approval.Checkout update-index --skip-worktree infra/bootstrap/backend.tf *> $null
                    if ($LASTEXITCODE) { throw 'Synthetic hidden edit failed.' }
                    [IO.File]::AppendAllText((Join-Path $root 'backend.tf'), '# private edit')
                    if (& git -C $approval.Checkout status --porcelain 2>$null) { throw 'Synthetic edit is not hidden.' }
                }
                'wrong root' { $approval.Root = (Split-Path $root) }
                'wrong approved state target' { $approval.StateTarget = 'fixture-private' }
                'unreviewed remote ETag' { $approval.StateETag = '"other"' }
                'unreviewed remote version' { $approval.StateVersion = '2026-12-21T11:00:00.0000000Z' }
                'unreviewed local digest' { $approval.StateDigest = 'F' * 64 }
                'missing reviewed identity' { $approval.Remove('StateDigest') }
                'replaced plan' { [IO.File]::AppendAllText($path,'fixture-private') }
                'missing plan' { [IO.File]::Delete($path) }
                'tracked plan' {
                    & git -C $approval.Checkout add --force -- $path *> $null
                    if ($LASTEXITCODE) { throw 'Synthetic plan tracking failed.' }
                    & git -C $approval.Checkout -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false commit --quiet -m 'Tracked synthetic plan' *> $null
                    if ($LASTEXITCODE) { throw 'Synthetic plan commit failed.' }
                    $approval.Revision = & git -C $approval.Checkout rev-parse HEAD 2>$null
                }
                'linked plan' {
                    $original = Join-Path $dir.FullName 'linked-original.tfplan'
                    [IO.File]::Move($path,$original)
                    $null = New-Item -ItemType HardLink -Path $path -Target $original
                }
                'nonprivate plan' {
                    $acl = Get-Acl -LiteralPath $path
                    $users = [Security.Principal.SecurityIdentifier]::new('S-1-5-32-545')
                    $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($users,'Read','Allow'))
                    Set-Acl -LiteralPath $path -AclObject $acl
                }
                'malformed archive' {
                    [IO.File]::WriteAllText($path,'fixture-private malformed archive')
                    $approval.Digest = (Get-FileHash -LiteralPath $path).Hash
                }
                'path alias' { $approval.PlanPath = Join-Path $root '../bootstrap/foundation.tfplan' }
                'wrong current workspace' { [IO.File]::WriteAllText((Join-Path $root '.terraform/environment'),'other') }
                'wrong current backend key' {
                    $fixture.Metadata.backend.config.key = 'dev.tfstate'
                    [IO.File]::WriteAllText((Join-Path $root '.terraform/terraform.tfstate'),(ConvertTo-Json $fixture.Metadata -Depth 6 -Compress))
                }
                { $_ -cin 'missing journal','applied record without journal' } { [IO.File]::Delete($journalPath) }
                'unreadable journal' { [IO.File]::AppendAllText($journalPath,'fixture-private') }
                'oversized journal' { [IO.File]::AppendAllText($journalPath,('x' * 1MB)) }
                'oversized approval' { $approval.PlanName = 'fixture-private' * 100 }
                'unknown approval field' { $approval.Note = 'fixture-private' }
                'oversized local state' { [IO.File]::WriteAllText($primary,('x' * (16MB + 1))) }
                'backend config Count shadow' {
                    $fixture.Metadata.backend.config['Count'] = 2
                    [IO.File]::WriteAllText((Join-Path $root '.terraform/terraform.tfstate'),(ConvertTo-Json $fixture.Metadata -Depth 6 -Compress))
                }
                'redirected journal' {
                    $redirect = Join-Path $dir.FullName 'redirected'
                    $null = New-Item -ItemType Junction -Path $redirect -Target (Split-Path $journalPath)
                    $journalPath = Join-Path $redirect 'bootstrap-attempts'
                }
                { $_ -clike 'legacy record *' -or $_ -cin 'applied record without provenance' } {
                    [IO.File]::AppendAllText($journalPath,(Get-FixtureLegacySuccess $primary))
                }
                'uncertain attempt' {
                    [IO.File]::AppendAllText($journalPath,"claim $('D' * 64) $([guid]::NewGuid()) $($clock.AddMinutes(-5).Ticks) local:$(Get-OwnerLocalApplyScope $primary $owner)`n")
                }
                { $removedEntries.Contains([string]$_) } {
                    $ticks = $clock.AddMinutes(-5).Ticks
                    $entry = $removedEntries[[string]$_].Replace('{0}',"$ticks")
                    # Only a result line needs a pending claim. Without it, the entry stands alone after a completed success.
                    if ($entry.StartsWith('result ')) { $entry = "claim $('D' * 64) $([guid]::NewGuid()) $ticks local:$('E' * 64)`n$entry" }
                    [IO.File]::AppendAllText($journalPath,(Get-FixtureLegacySuccess $primary) + "$entry`n")
                    $reader = [IO.File]::Open($journalPath,[IO.FileMode]::Open,[IO.FileAccess]::Read)
                    $refusal = ''
                    try { $null = Read-BootstrapApplyJournal $reader }
                    catch { $refusal = $_.Exception.Message }
                    finally { $reader.Dispose() }
                    if ($refusal -cne 'Malformed private journal entry.') { throw "The entry itself was not refused: $refusal" }
                }
            }
            if ($mode -cin 'same identifier new plan','previous failure undiagnosed','diagnosed but stale plan','new reviewed plan after diagnosis',
                'diagnosis for another target','diagnosed local continuation','diagnosed existing backup') {
                $oldId = if ($mode -ceq 'same identifier new plan') { $approval.Id } else { [guid]::NewGuid().ToString() }
                $oldTime = $clock.AddMinutes($(if ($mode -ceq 'diagnosed but stale plan') { -1 } else { -5 }))
                $oldDigest = 'D' * 64
                if ($approval.Digest -ceq $oldDigest) { throw 'Prior approval must have a different digest.' }
                $oldStatus = if ($mode -ceq 'same identifier new plan') { 'succeeded' } else { 'failed' }
                $priorTarget = if ($mode -ceq 'diagnosis for another target') { Join-Path $dir.FullName 'another-root/terraform.tfstate' } else { $primary }
                $priorScope = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData(
                    [Text.Encoding]::UTF8.GetBytes($priorTarget.ToUpperInvariant() + "`n" + $owner)))
                [IO.File]::AppendAllText($journalPath,"claim $oldDigest $oldId $($oldTime.Ticks) local:$priorScope`nresult $oldStatus $($oldTime.Ticks)`n")
                if ($mode -cnotin 'same identifier new plan','previous failure undiagnosed') { $approval.DiagnosedAttempt = $oldId }
            }
            $clearance = Get-FixtureApplyClearance
            $exclusivity = Get-FixtureApplyExclusivity $fixture.Approval
            switch ($mode) {
                'missing operation clearance' { $clearance = $null }
                'wrong tooling revision' { $clearance.ToolingRevision = 'b' * 64 }
                'unverified exclusive access' { $exclusivity.Status = 'unverified' }
                'wrong clearance procedure' { $clearance.Procedure = 'bootstrap local plan' }
                'exclusive context differs' { $exclusivity.Context.SourceEvidence = 'F' * 64 }
            }
            if ($mode -cnotin 'missing journal','unreadable journal','applied record without journal','legacy record without provenance',
                'legacy record established remote','established remote without provenance','applied record without provenance') {
                $planningContext = $exclusivity.Context.Clone()
                if ($mode -ceq 'native receipt for a different path') { $planningContext.Source = Join-Path $root 'another.tfplan' }
                [IO.File]::AppendAllText($journalPath,"native-plan $(Get-BootstrapNativePlanProof $planningContext)`n")
            }
            # Leaves room for less than the claim.
            if ($mode -ceq 'full journal') { Add-FixtureOwnerJournalLines $journalPath 100 }
            $journalBefore = if (Test-Path -LiteralPath $journalPath) { (Get-FileHash -LiteralPath $journalPath).Hash }
            $planBefore = if (Test-Path -LiteralPath $path) { (Get-FileHash -LiteralPath $path).Hash }
            $overrideBefore = if (Test-Path -LiteralPath $override) { [IO.File]::ReadAllText($override) }
            $primaryBefore = if ($populated) { (Get-FileHash -LiteralPath $primary).Hash }
            $backupBefore = if ($backupPresent) { (Get-FileHash -LiteralPath $backup).Hash }
            $fixtureMode = $mode
            if ($mode -ceq 'timeout') {
                $timeoutWorker = Join-Path $dir.FullName 'timeout.ps1'
                $workerPid = Join-Path $dir.FullName 'pid'
                [IO.File]::WriteAllText($timeoutWorker,@'
param($Backup, $WorkerPid)
if ($null -ne [Console]::In.ReadLine()) { exit 2 }
[IO.File]::WriteAllText($Backup,'fixture-private recovery written by Terraform')
[IO.File]::WriteAllText($WorkerPid,[string]$PID)
[Console]::Out.WriteLine('fixture-private native stdout')
[Console]::Error.WriteLine('fixture-private native stderr')
Start-Sleep -Seconds 60
'@)
                function Get-BootstrapApplyProcessInfo {
                    $info = [Diagnostics.ProcessStartInfo]::new((Get-Command pwsh -CommandType Application | Select-Object -First 1).Source)
                    foreach ($argument in '-NoProfile','-NonInteractive','-File',$timeoutWorker,$backup,$workerPid) {
                        $info.ArgumentList.Add($argument)
                    }
                    return $info
                }
                function Get-BootstrapApplyTimeoutMilliseconds { 10000 }
            }
            function Get-BootstrapApplyJournalPath { $journalPath }
            function gh { $calls.GitHub++; $deployment.Gate = 'approved'; throw 'Unexpected simulated GitHub call.' }
            function Connect-Owner {
                $calls.Account++
                if ($fixtureMode -ceq 'backup appears before claim' -and $calls.Account -eq 2) { [IO.File]::WriteAllText($backup,$history) }
                if ($fixtureMode -ceq 'unknown account') { throw 'fixture-private account failure' }
                $account = @{ id = $subscription; tenantId = $tenant; state = 'Enabled'; environmentName = 'AzureCloud'; user = @{ type = 'user' } }
                if ($fixtureMode -ceq 'wrong tenant') { $account.tenantId = $reviewer }
                if ($fixtureMode -ceq 'wrong subscription') { $account.id = $reviewer }
                if ($fixtureMode -ceq 'wrong cloud') { $account.environmentName = 'fixture-private' }
                Assert-OwnerContext $account
                $id = if ($fixtureMode -ceq 'wrong owner' -or ($fixtureMode -ceq 'context changes after policy' -and $calls.Account -gt 1)) { $reviewer } else { $owner }
                if ($calls.Account -eq 3) {
                    if ($fixtureMode -ceq 'failed sign-in after apply') { throw 'fixture-private sign-in after apply' }
                    if ($fixtureMode -ceq 'other user after apply') { $id = $reviewer }
                }
                $connections.Add((Get-FixtureOwnerTransport $id))
                return $connections[-1]
            }
            function Send-OwnerRequest {
                param($Transport,$Url,$Method)
                if ($Transport.Deadline.IsCancellationRequested) { throw 'fixture-private cancelled request' }
                $calls.State++
                if ($Method -or $Url -cne "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" -or $Transport.Owner -ne $owner) { throw 'Unexpected fixture state operation.' }
                if ($fixtureMode -ceq 'missing established state') { return @{ Status = 404 } }
                $body = if ($fixtureMode -ceq 'stale prior state') { $previous.Replace('"serial":1','"serial":2') } else { $previous }
                $etag = if ($fixtureMode -ceq 'state changes after policy' -and $calls.State -gt 1) { '"changed"' } else { '"stable"' }
                $version = '2026-12-21T12:00:00.0000000Z'
                if ($calls.State -eq 3) {
                    if ($calls.Terraform[-1] -cne "-chdir=$root|workspace|show") { throw 'Readback did not recheck the backend.' }
                    if ($fixtureMode -ceq 'missing remote readback') { return @{ Status = 404 } }
                    $etag = '"successor"'; $version = '2026-12-21T12:00:01.0000000Z'; $body = $successor
                    if ($fixtureMode -ceq 'mismatched remote readback') { $body = $body.Replace('/tables/health','/tables/other') }
                }
                return @{ Status = 200; ETag = $etag; 'x-ms-version-id' = $version; Body = $body
                    'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available' }
            }
            function terraform {
                $global:LASTEXITCODE = 0
                $calls.Terraform.Add(($args -join '|'))
                if ($fixtureMode -ceq 'native diagnostics') {
                    $diagnostic = '[Console]::Error.WriteLine("fixture-private native stderr")'
                    if ($args[1] -ceq 'apply') { $diagnostic += '; [Console]::WriteLine("fixture-private native stdout")' }
                    & pwsh -NoProfile -NonInteractive -Command $diagnostic
                    if ($LASTEXITCODE) { throw 'Native diagnostic fixture process failed.' }
                }
                Write-Warning 'fixture-private Terraform diagnostic'
                if (($args -join '|') -ceq "-chdir=$root|workspace|show") {
                    if ($fixtureMode -ceq 'wrong current workspace') { return 'other' }
                    return 'default'
                }
                if (($args -join '|') -ceq "-chdir=$root|show|-json|$path") {
                    if ($fixtureMode -ceq 'unreadable plan') { $global:LASTEXITCODE = 2; return 'fixture-private show failure' }
                    return Get-FixtureBootstrapExport $fixtureMode
                }
                if (($args -join '|') -cne "-chdir=$root|apply|-input=false|$path") {
                    if ($args -ccontains 'apply') { $deployment.ComputeApplies++ }
                    throw 'Unexpected Terraform mutation.'
                }
                try { $write = [IO.File]::OpenWrite($path) }
                catch { $write = $null }
                if ($write) { $write.Dispose(); throw 'Confirmed plan was writable during execution.' }
                # A long apply: the connection made before it is past its deadline.
                if ($fixtureMode -ceq 'long remote apply') { $connections[-1].Deadline.Cancel() }
                if ($fixtureMode -ceq 'partial failure' -or $fixtureMode -ceq 'uncertain outcome') {
                    [IO.File]::WriteAllText($backup,'fixture-private recovery written by Terraform')
                    [IO.File]::WriteAllText((Join-Path $root 'terraform.tfstate'),$stateJson)
                    if ($fixtureMode -ceq 'uncertain outcome') { throw 'fixture-private interrupted apply' }
                    $global:LASTEXITCODE = 1
                }
                elseif ($fixtureMode -cin 'missing local readback','mismatched local readback') {
                    [IO.File]::WriteAllText($backup,'fixture-private recovery written by Terraform')
                    if ($fixtureMode -ceq 'mismatched local readback') { [IO.File]::WriteAllText($primary,$stateJson) }
                }
                elseif ($backendMode -ceq 'local') {
                    [IO.File]::WriteAllText($primary,$successor)
                    if ($fixtureMode -ceq 'foreign local copy readback') {
                        [IO.File]::WriteAllText($backup,$foundation.Replace('"lineage":"' + $owner,'"lineage":"' + $reviewer))
                    }
                }
                'fixture-private apply output'
            }
            $overrideVariable = switch ($mode) {
                'Git trace' { 'GIT_TRACE' }
                'Git Trace2' { 'GIT_TRACE2_EVENT' }
                'Git curl trace' { 'GIT_CURL_VERBOSE' }
                'Terraform trace' { 'TF_LOG' }
                'Azure override' { 'AZURE_CONFIG_DIR' }
            }
            if ($overrideVariable) {
                $oldEnvironment = [Environment]::GetEnvironmentVariable($overrideVariable)
                function git { $calls.Git++; throw 'Unsafe shell reached Git.' }
                $calls.Git = 0
                try {
                    [Environment]::SetEnvironmentVariable($overrideVariable,'1')
                    $result = @(Invoke-BootstrapSavedPlan $approval $conversation $clearance $exclusivity *>&1)
                }
                finally {
                    if ($null -eq $oldEnvironment) { Remove-Item -LiteralPath "Env:$overrideVariable" }
                    else { [Environment]::SetEnvironmentVariable($overrideVariable,$oldEnvironment) }
                }
                if ($calls.Git) { throw 'Trace or execution override reached a subprocess.' }
            }
            else { $result = @(Invoke-BootstrapSavedPlan $approval $conversation $clearance $exclusivity *>&1) }
            $expected = switch ($mode) {
                { $_ -cin 'first local','established remote','new reviewed plan after diagnosis','diagnosed local continuation','native diagnostics','pending deployment',
                    'legacy record first local','long remote apply' } { 'Bootstrap saved-plan apply: succeeded.' }
                'partial failure' { 'Bootstrap saved-plan apply: failed.' }
                'uncertain outcome' { 'Bootstrap saved-plan apply stopped: apply outcome uncertain.' }
                { $_ -cin 'missing local readback','mismatched local readback','foreign local copy readback','missing remote readback','mismatched remote readback','timeout',
                    'failed sign-in after apply','other user after apply' } { 'Bootstrap saved-plan apply: uncertain.' }
                { $_ -cin 'absent','withdrawn','ambiguous','other conversation','repository','agent','CI authority','uncleared','compute approval','deployment approval',
                    'native planning approval','local planning authority','wrong environment','missing reviewed identity','oversized approval',
                    'unknown approval field','uppercase approval ID' } { 'Bootstrap saved-plan apply stopped: owner authority.' }
                { $_ -cin 'wrong revision','dirty checkout','hidden checkout edit','wrong root','wrong approved state target' -or $overrideVariable } { 'Bootstrap saved-plan apply stopped: checkout or shell.' }
                { $_ -cin 'missing operation clearance','wrong tooling revision','wrong clearance procedure' } { 'Bootstrap saved-plan apply stopped: operation clearance.' }
                { $_ -cin 'unverified exclusive access','exclusive context differs' } { 'Bootstrap saved-plan apply stopped: exclusive access.' }
                { $_ -cin 'native receipt for a different path','legacy record without provenance','legacy record established remote',
                    'established remote without provenance','applied record without provenance' } { 'Bootstrap saved-plan apply stopped: native plan provenance.' }
                { $_ -cin 'existing backup','diagnosed existing backup','linked backup','backup appears before claim' } { 'Bootstrap saved-plan apply stopped: local backup destination.' }
                { $_ -cin 'wrong tenant','wrong subscription','wrong cloud','wrong owner','unknown account','stale prior state','missing established state',
                    'empty remote identity','wrong remote identity','populated without diagnosis','diagnosis for another target',
                    'unreviewed remote ETag','unreviewed remote version','unreviewed local digest','oversized local state' } { 'Bootstrap saved-plan apply stopped: Azure context or state.' }
                { $_ -clike 'saved provider *' -or $_ -cin 'policy','unreadable plan','compute plan','credential export' } { 'Bootstrap saved-plan apply stopped: saved plan policy.' }
                { $_ -cin 'missing journal','unreadable journal','same identifier new plan','previous failure undiagnosed','applied record without journal',
                    'uncertain attempt','redirected journal','oversized journal','full journal' -or $removedEntries.Contains([string]$_) } { 'Bootstrap saved-plan apply stopped: private attempt record.' }
                { $_ -cin 'context changes after policy','state changes after policy' } { 'Bootstrap saved-plan apply stopped: execution context changed.' }
                default { 'Bootstrap saved-plan apply stopped: saved plan or backend.' }
            }
            $applies = @($calls.Terraform | Where-Object { $_ -like '*|apply|*' })
            $executed = $mode -cin 'first local','established remote','partial failure','uncertain outcome','new reviewed plan after diagnosis',
                'diagnosed local continuation','native diagnostics','pending deployment','missing local readback','mismatched local readback',
                'missing remote readback','mismatched remote readback','timeout','foreign local copy readback','legacy record first local',
                'long remote apply','failed sign-in after apply','other user after apply'
            if ($result.Count -ne 1 -or [string]$result[0] -cne $expected -or $applies.Count -ne [int]$executed -or
                @($calls.Terraform | Where-Object { $_ -cnotin "-chdir=$root|workspace|show", "-chdir=$root|show|-json|$path", "-chdir=$root|apply|-input=false|$path" }).Count) {
                $verdict = @($result | Where-Object { $_ -is [string] -and $_ -clike 'Bootstrap saved-plan apply*' }) -join ', '
                throw "Incorrect or unredacted apply verdict or invocation: $verdict ($($calls.Terraform.Count) Terraform calls)"
            }
            if (($expected -clike '*stopped: owner authority.' -or $expected -clike '*stopped: private attempt record.' -or
                $expected -clike '*stopped: operation clearance.' -or $expected -clike '*stopped: exclusive access.' -or
                $expected -clike '*stopped: native plan provenance.' -or $overrideVariable -or $mode -ceq 'hidden checkout edit') -and
                $mode -cne 'full journal' -and
                ($calls.Terraform.Count -or $calls.Account -or $calls.State)) { throw 'Refused authority or shell reached Terraform or Azure.' }
            # The plan time is read after the backend check, which asks Terraform for the workspace.
            if ($mode -ceq 'future plan' -and ($calls.Account -or $calls.State)) { throw 'A future-dated plan reached Azure.' }
            if (($populated -and $mode -cne 'diagnosed local continuation' -and (Get-FileHash -LiteralPath $primary).Hash -cne $primaryBefore) -or
                ($backupPresent -and (Get-FileHash -LiteralPath $backup).Hash -cne $backupBefore) -or
                ($mode -ceq 'linked backup' -and ((Get-Item -LiteralPath $backup).LinkType -cne 'HardLink' -or
                    (Get-FileHash -LiteralPath $backupTarget).Hash -cne $backupBefore)) -or
                ($mode -ceq 'backup appears before claim' -and [IO.File]::ReadAllText($backup) -cne $history) -or
                ($mode -ceq 'diagnosed local continuation' -and (Test-Path -LiteralPath $backup))) { throw 'Local recovery material changed unexpectedly.' }
            if ($mode -ceq 'pending deployment' -and ($calls.GitHub -or $deployment.ComputeApplies -or $deployment.Gate -cne 'pending')) {
                throw 'Bootstrap permission changed the simulated deployment gate.'
            }
            if ($executed) {
                $expectedCalls = @("-chdir=$root|workspace|show", "-chdir=$root|show|-json|$path", "-chdir=$root|workspace|show", "-chdir=$root|apply|-input=false|$path")
                $signIns = 2 + [int]($mode -cnotin 'partial failure','uncertain outcome','timeout')
                $readback = $mode -cnotin 'partial failure','uncertain outcome','timeout','failed sign-in after apply','other user after apply'
                $stateCalls = if ($backendMode -ceq 'remote') { 2 + [int]$readback } else { 0 }
                $terraformCalls = 4 + [int]$readback
                if (($calls.Terraform[0..3] -join "`n") -cne ($expectedCalls -join "`n") -or $calls.Account -ne $signIns -or
                    $calls.State -ne $stateCalls -or $calls.Terraform.Count -ne $terraformCalls -or
                    ($readback -and $calls.Terraform[4] -cne "-chdir=$root|workspace|show")) { throw 'The verified plan did not run exactly once with independent readback.' }
                if ($expected -ceq 'Bootstrap saved-plan apply: succeeded.' -and $backendMode -ceq 'local' -and
                    [IO.File]::ReadAllText($primary) -cne $successor) { throw 'Successful local state differs from independent readback.' }
                $record = [IO.File]::ReadAllText($journalPath)
                if ($expected -ceq 'Bootstrap saved-plan apply: succeeded.') {
                    if ($record -cnotmatch "`nclaim $($approval.Digest) $($approval.Id) [0-9]{18} $($backendMode):[A-F0-9]{64}`nresult succeeded [0-9]{18} applied:$($approval.Revision) $(Get-BootstrapAppliedTargetScope $owner) $owner $((Read-OwnerState $successor).serial)`n\z") {
                        throw 'Apply did not record the verified source and state identity.'
                    }
                }
                elseif ($record.Contains(' applied:')) { throw 'Unverified apply issued source provenance.' }
                $approval.Id = [guid]::NewGuid().ToString()
                $claimedJournal = (Get-FileHash -LiteralPath $journalPath).Hash
                $repeat = Invoke-BootstrapSavedPlan $approval $conversation $clearance $exclusivity
                if ($repeat -cne 'Bootstrap saved-plan apply stopped: private attempt record.' -or $calls.Terraform.Count -ne $terraformCalls -or
                    $calls.Account -ne $signIns -or $calls.State -ne $stateCalls -or
                    (Get-FileHash -LiteralPath $journalPath).Hash -cne $claimedJournal) {
                    throw 'The same plan could be reused under a new attestation.'
                }
                if ($mode -cin 'partial failure','uncertain outcome') {
                    if ([IO.File]::ReadAllText($backup) -cne 'fixture-private recovery written by Terraform' -or
                        [IO.File]::ReadAllText($crash) -cne 'fixture-private prior recovery' -or
                        [IO.File]::ReadAllText((Join-Path $root 'terraform.tfstate')) -cne $stateJson) { throw 'Recovery material changed.' }
                }
                if ($mode -cin 'missing local readback','mismatched local readback','foreign local copy readback','missing remote readback','mismatched remote readback','timeout',
                    'failed sign-in after apply','other user after apply') {
                    if ($backendMode -ceq 'local' -and $mode -cne 'foreign local copy readback' -and
                        ([IO.File]::ReadAllText($backup) -cne 'fixture-private recovery written by Terraform' -or
                        [IO.File]::ReadAllText($crash) -cne 'fixture-private prior recovery')) { throw 'Uncertain apply lost recovery material.' }
                    if ($mode -ceq 'timeout' -and (Get-Process -Id ([int][IO.File]::ReadAllText($workerPid)) -ErrorAction SilentlyContinue)) {
                        throw 'Timed out worker was still running.'
                    }
                    $record = Open-OwnerOperationJournal $root
                    try {
                        $attempt = Read-BootstrapApplyJournal $record
                        if ($attempt.Status -cne 'uncertain' -or $attempt.Pending) { throw 'Uncertain outcome was not durably recorded.' }
                    }
                    finally { $record.Dispose() }
                    $fresh = $approval.Clone()
                    $fresh.PlanName = 'fresh.tfplan'
                    $fresh.PlanPath = Join-Path $root $fresh.PlanName
                    Write-FixtureSavedPlan $fresh $encoded $workspace $previous ($clock.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'",[Globalization.CultureInfo]::InvariantCulture))
                    $blocked = Invoke-BootstrapSavedPlan $fresh $conversation $clearance (Get-FixtureApplyExclusivity $fresh)
                    if ($blocked -cne 'Bootstrap saved-plan apply stopped: private attempt record.' -or
                        (Get-FileHash -LiteralPath $journalPath).Hash -cne $claimedJournal -or $calls.Terraform.Count -ne $terraformCalls -or
                        $calls.State -ne $stateCalls -or $calls.Account -ne $signIns) { throw 'A new ordinary plan bypassed uncertain history.' }
                }
            }
            elseif ($mode -cin 'missing journal','applied record without journal') {
                if (Test-Path -LiteralPath $journalPath) { throw 'Refusal recreated a missing record.' }
            }
            elseif ((Get-FileHash -LiteralPath $journalPath).Hash -cne $journalBefore) { throw 'Refusal consumed authority or changed the record.' }
            $journalCount = if ($mode -cin 'missing journal','applied record without journal') { 0 } else { 1 }
            if (($planBefore -and (Get-FileHash -LiteralPath $path).Hash -cne $planBefore) -or
                ($overrideBefore -and [IO.File]::ReadAllText($override) -cne $overrideBefore) -or
                @(Get-ChildItem -LiteralPath (Split-Path $journalPath) -Force).Count -ne $journalCount) { throw 'Plan, override or private export cleanup changed unexpectedly.' }
        }
        finally {
            $junction = Join-Path $dir.FullName 'redirected'
            if ([IO.Directory]::Exists($junction)) { [IO.Directory]::Delete($junction) }
            Remove-Item -LiteralPath $dir.FullName -Force -Recurse
        }
    }
}

foreach ($backendMode in 'local','remote') {
    foreach ($transfer in 'copied','renamed') {
        Test-Case "local apply refuses $transfer snapshot for $backendMode" {
            $dir = [IO.Directory]::CreateTempSubdirectory('denz-snapshot-apply-refusal-')
            try {
                $origin = Initialize-FixtureApplyCheckout (Join-Path $dir.FullName 'inspection') local
                $target = Initialize-FixtureApplyCheckout (Join-Path $dir.FullName 'apply') $backendMode
                $approval = $target.Approval
                $body = ConvertTo-Json (Get-BootstrapFixtureState) -Depth 30 -Compress
                [IO.File]::WriteAllText($origin.Approval.StateTarget,$body)
                $stamp = [DateTimeOffset]::UtcNow.AddMinutes(-1).ToString("yyyy-MM-dd'T'HH:mm:ss'Z'",[Globalization.CultureInfo]::InvariantCulture)
                Write-FixtureSavedPlan $origin.Approval $origin.Metadata.backend default $body $stamp
                $calls = [Collections.Generic.List[string]]::new()
                function terraform {
                    $calls.Add($args[1])
                    $global:LASTEXITCODE = 0
                    if (($args -join '|') -cne "-chdir=$($origin.Approval.Root)|show|-json|$($origin.Approval.PlanPath)") {
                        throw 'fixture-private unexpected Terraform operation'
                    }
                    Get-FixtureBootstrapExport 'first local'
                }
                function Connect-Owner { $calls.Add('sign-in'); throw 'fixture-private unexpected sign-in' }
                function Send-OwnerRequest { $calls.Add('state'); throw 'fixture-private unexpected state request' }
                Assert-BootstrapApplyPolicy $origin.Approval.Root $origin.Approval.PlanPath (Join-Path $dir.FullName 'inspection/private') $owner

                $approval.PlanName = 'owner-reviewed.tfplan'
                $approval.PlanPath = Join-Path $approval.Root $approval.PlanName
                if ($transfer -ceq 'copied') { [IO.File]::Copy($origin.Approval.PlanPath,$approval.PlanPath) }
                else { [IO.File]::Move($origin.Approval.PlanPath,$approval.PlanPath) }
                $approval.Digest = (Get-FileHash -LiteralPath $approval.PlanPath).Hash
                if ($approval.Digest -cne $origin.Approval.Digest) { throw 'Snapshot plan transfer changed its bytes.' }
                if ($backendMode -ceq 'local') {
                    [IO.File]::WriteAllText($approval.StateTarget,$body)
                    $approval.StateDigest = (Get-FileHash -LiteralPath $approval.StateTarget).Hash
                }
                $journalPath = Join-Path $dir.FullName 'apply/private/bootstrap-attempts'
                function Get-BootstrapApplyJournalPath { $journalPath }
                $before = [IO.File]::ReadAllText($journalPath)
                $result = @(Invoke-BootstrapSavedPlan $approval $approval.Conversation (Get-FixtureApplyClearance) `
                    (Get-FixtureApplyExclusivity $approval) *>&1)
                if ($result.Count -ne 1 -or $result[0] -cne 'Bootstrap saved-plan apply stopped: native plan provenance.' -or
                    ($calls -join ',') -cne 'show' -or [IO.File]::ReadAllText($journalPath) -cne $before -or
                    (Get-FileHash -LiteralPath $approval.PlanPath).Hash -cne $approval.Digest -or
                    [IO.File]::ReadAllText($origin.Approval.StateTarget) -cne $body -or
                    ($backendMode -ceq 'local' -and [IO.File]::ReadAllText($approval.StateTarget) -cne $body)) {
                    throw 'Snapshot apply refusal did not preserve the reviewed plan, state and attempt record.'
                }
            }
            finally { Remove-Item -LiteralPath $dir.FullName -Force -Recurse }
        }
    }
}

Test-Case 'local apply racing process and interruption' {
    $dir = [IO.Directory]::CreateTempSubdirectory('denz-apply-interruption-')
    try {
        $fixture = Initialize-FixtureApplyCheckout $dir.FullName local
        $options = $fixture.Approval
        $snapshot = '{"version":4,"serial":0,"lineage":"","resources":[],"outputs":{}}'
        $stamp = [DateTimeOffset]::UtcNow.AddMinutes(-2).ToString("yyyy-MM-dd'T'HH:mm:ss'Z'",[Globalization.CultureInfo]::InvariantCulture)
        Write-FixtureSavedPlan $options $fixture.Metadata.backend default $snapshot $stamp
        $proof = Get-BootstrapNativePlanProof (Get-FixtureApplyExclusivity $options).Context
        $journalPath = Join-Path $dir.FullName 'private/bootstrap-attempts'
        [IO.File]::AppendAllText($journalPath,"native-plan $proof`n")
        $worker = Join-Path $dir.FullName 'worker.ps1'
        [IO.File]::WriteAllText((Join-Path $dir.FullName 'synthetic-options.json'),(ConvertTo-Json $options -Compress))
        [IO.File]::WriteAllText((Join-Path $dir.FullName 'synthetic-export.json'),(Get-FixtureBootstrapExport 'first local'))
        [IO.File]::WriteAllText($worker,@'
param([string]$Helper, [switch]$Compete)
$ErrorActionPreference = 'Stop'
. $Helper
$request = ConvertFrom-Json -AsHashtable ([IO.File]::ReadAllText((Join-Path $PSScriptRoot 'synthetic-options.json')))
function Get-OwnerToolingRevision { 'a' * 64 }
$clearance = @{ Status = 'independently cleared'; Procedure = 'bootstrap apply'; ToolingRevision = Get-OwnerToolingRevision }
$context = @{}
foreach ($key in 'Checkout','Root','Revision','Environment','Workspace','Backend','Owner','Cloud','Tenant','Subscription') {
    $context[$key] = $request[$key]
}
$context.Target = $request.StateTarget
$context.Source = $request.PlanPath
$context.SourceEvidence = $request.Digest
$context.TargetEvidence = $request.StateDigest
$exclusive = @{ Status = 'verified exclusive'; Procedure = 'bootstrap apply'; Conversation = $request.Conversation; Context = $context }
function Get-BootstrapApplyJournalPath { Join-Path $PSScriptRoot 'private/bootstrap-attempts' }
function Connect-Owner {
    if ($Compete) { throw 'Competing process reached Azure.' }
    return @{ Owner = $request.Owner; Deadline = [Threading.CancellationTokenSource]::new(); Client = [Net.Http.HttpClient]::new() }
}
function terraform {
    if ($Compete) { throw 'Competing process reached Terraform.' }
    $global:LASTEXITCODE = 0
    $command = $args -join '|'
    if ($command -ceq "-chdir=$($request.Root)|workspace|show") { return 'default' }
    if ($command -ceq "-chdir=$($request.Root)|show|-json|$($request.PlanPath)") {
        return [IO.File]::ReadAllText((Join-Path $PSScriptRoot 'synthetic-export.json'))
    }
    if ($command -cne "-chdir=$($request.Root)|apply|-input=false|$($request.PlanPath)") { throw 'Wrong synthetic invocation.' }
    $competing = @(pwsh -NoProfile -File (Join-Path $PSScriptRoot 'worker.ps1') $Helper -Compete *>&1)
    if ($LASTEXITCODE -or $competing.Count -ne 1 -or $competing[0] -cne 'Bootstrap saved-plan apply stopped: private attempt record.') {
        throw 'Concurrent authority was not refused.'
    }
    [IO.File]::WriteAllText((Join-Path $request.Root 'terraform.tfstate.backup'),'fixture-private retained')
    [IO.File]::WriteAllText((Join-Path $PSScriptRoot 'competing-refused'),'refused before execution')
    Stop-Process -Id $PID
}
function Invoke-BootstrapApplyProcess {
    param($Root,$Plan)
    & terraform "-chdir=$Root" apply '-input=false' $Plan *> $null
}
Invoke-BootstrapSavedPlan $request $request.Conversation $clearance $exclusive
'@)
        $helper = Join-Path $PSScriptRoot 'local-apply.ps1'
        $null = & pwsh -NoProfile -File $worker $helper *>&1
        if (!$LASTEXITCODE -or [IO.File]::ReadAllText((Join-Path $dir.FullName 'competing-refused')) -cne 'refused before execution') {
            throw 'The first simulated process did not die during the apply after concurrent refusal.'
        }
        $result = @(& pwsh -NoProfile -File $worker $helper -Compete *>&1)
        $journal = [IO.File]::ReadAllText($journalPath)
        if ($LASTEXITCODE -or $result.Count -ne 1 -or $result[0] -cne 'Bootstrap saved-plan apply stopped: private attempt record.' -or
            $journal -cnotmatch "\Adenz-bootstrap-attempts-v1`nnative-plan $proof`nclaim $($options.Digest) $($options.Id) [0-9]{18} local:[A-F0-9]{64}`n\z" -or
            [IO.File]::ReadAllText((Join-Path $options.Root 'terraform.tfstate.backup')) -cne 'fixture-private retained') {
            throw 'Interrupted execution was not durably claimed or recovery was lost.'
        }
    }
    finally { Remove-Item -LiteralPath $dir.FullName -Force -Recurse }
}

Test-Case 'local apply pinned native saved-plan archive' {
    $dir = [IO.Directory]::CreateTempSubdirectory('denz-apply-format-')
    $binary = (Get-Command terraform -CommandType Application).Source
    $checkpoint = $env:CHECKPOINT_DISABLE
    try {
        $env:CHECKPOINT_DISABLE = '1'
        $root = $dir.FullName
        [IO.File]::WriteAllText((Join-Path $root 'backend.tf'), "terraform {`n  backend `"local`" {}`n}`n")
        [IO.File]::WriteAllText((Join-Path $root 'source.tfstate'), $stateJson)
        [IO.File]::WriteAllText((Join-Path $root 'main.tf'), @'
data "terraform_remote_state" "offline" {
  backend = "local"
  config = {
    path = "source.tfstate"
  }
}

resource "terraform_data" "offline" {
  input = data.terraform_remote_state.offline.outputs
}
'@)
        & $binary "-chdir=$root" init '-input=false' '-lockfile=readonly' *> $null
        if ($LASTEXITCODE) { throw 'Offline test backend did not initialize.' }
        & $binary "-chdir=$root" plan '-input=false' '-out=synthetic.tfplan' *> $null
        if ($LASTEXITCODE) { throw 'Offline synthetic plan was not created.' }
        $archivePath = Join-Path $root 'synthetic.tfplan'
        $export = & $binary "-chdir=$root" show -json $archivePath 2>$null
        if ($LASTEXITCODE) { throw 'Offline synthetic plan was not exported.' }
        $plan = Read-OwnerJson $export
        $dataAddress = 'data.terraform_remote_state.offline'
        $priorData = @($plan.prior_state.values.root_module.resources | Where-Object address -CEQ $dataAddress)
        if ($priorData.Count -ne 1 -or $priorData[0].mode -cne 'data' -or $priorData[0].type -cne 'terraform_remote_state' -or
            @($plan.planned_values.root_module.resources | Where-Object address -CEQ $dataAddress).Count) {
            throw 'The native plan export did not place the data source only in refreshed prior state.'
        }
        $archive = [IO.File]::OpenRead($archivePath)
        try {
            if (!(Test-Path -LiteralPath (Join-Path $root '.terraform.lock.hcl'))) {
                # A built-in-only plan embeds the canonical lock header without writing a local lock file.
                [IO.File]::WriteAllText((Join-Path $root '.terraform.lock.hcl'),
                    "# This file is maintained automatically by `"terraform init`".`n# Manual edits may be lost in future updates.`n")
            }
            $metadata = Read-OwnerJson ([IO.File]::ReadAllText((Join-Path $root '.terraform/terraform.tfstate')))
            $embedded = Read-BootstrapPlanSnapshot $archive $root @{ Backend = $metadata.backend; Files = @('backend.tf','main.tf') }
            if ($embedded.Prior.lineage -cne '' -or $embedded.Prior.serial -ne 0 -or $embedded.Prior.outputs.Count -or
                $embedded.Prior.resources.Count -ne 1 -or $embedded.Prior.resources[0].mode -cne 'data' -or
                $embedded.Prior.resources[0].type -cne 'terraform_remote_state' -or $embedded.Previous.resources.Count -or
                $embedded.Previous.outputs.Count) {
                throw 'The native plan did not capture a first-run data read with empty pre-refresh state.'
            }
            $localState = Get-BootstrapApplyState $root local $null $embedded
            if ($localState -cne '' -or (Test-Path -LiteralPath (Join-Path $root 'terraform.tfstate'))) {
                throw 'The first-run data read was not accepted without creating state.'
            }
        }
        finally { $archive.Dispose() }
        [IO.File]::WriteAllText((Join-Path $root 'terraform.tfstate'),$stateJson)
        & $binary "-chdir=$root" plan '-input=false' '-out=established.tfplan' *> $null
        if ($LASTEXITCODE) { throw 'Offline versioned-state plan was not created.' }
        $archive = [IO.File]::OpenRead((Join-Path $root 'established.tfplan'))
        try {
            $embedded = Read-BootstrapPlanSnapshot $archive $root @{ Backend = $metadata.backend; Files = @('backend.tf','main.tf') }
            if ($embedded.Previous.lineage -cne '' -or $embedded.Previous.serial -ne 0 -or
                $embedded.Prior.lineage -cne $owner -or $embedded.Prior.serial -ne 1) { throw 'Current state lineage and serial were not recovered from the correct entry.' }
        }
        finally { $archive.Dispose() }
    }
    finally { $env:CHECKPOINT_DISABLE = $checkpoint; $dir.Delete($true) }
}

foreach ($snapshotCase in 'managed mode','unknown mode','missing mode','malformed mode','previous resources','previous outputs',
    'refreshed lineage','refreshed serial','refreshed outputs','wrong case mode','mixed data and invalid mode','mixed data and managed mode',
    'soft hyphen in mode','soft hyphen lineage') {
    Test-Case "local apply first bootstrap rejects $snapshotCase" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-apply-state-')
        try {
            $empty = '{"version":4,"serial":0,"lineage":"","resources":[],"outputs":{}}'
            $snapshot = @{ Prior = Read-OwnerJson $empty; Previous = Read-OwnerJson $empty }
            $resource = switch ($snapshotCase) {
                'managed mode' { '{"mode":"managed"}' }
                'unknown mode' { '{"mode":"unknown"}' }
                'missing mode' { '{}' }
                'malformed mode' { '{"mode":["data"]}' }
                'wrong case mode' { '{"mode":"Data"}' }
                'soft hyphen in mode' { '{"mode":"da\u00adta"}' }
                default { '{"mode":"data"}' }
            }
            $snapshot.Prior.resources = @((Read-OwnerJson $resource))
            switch ($snapshotCase) {
                'previous resources' { $snapshot.Previous.resources = $snapshot.Prior.resources }
                'previous outputs' { $snapshot.Previous.outputs = @{ fixture = @{ value = 'synthetic' } } }
                'refreshed lineage' { $snapshot.Prior.lineage = 'synthetic-lineage' }
                'soft hyphen lineage' { $snapshot.Prior.lineage = "`u{00AD}" }
                'refreshed serial' { $snapshot.Prior.serial = 1L }
                'refreshed outputs' { $snapshot.Prior.outputs = @{ fixture = @{ value = 'synthetic' } } }
                'mixed data and invalid mode' { $snapshot.Prior.resources += (Read-OwnerJson '{"mode":"unknown"}') }
                'mixed data and managed mode' { $snapshot.Prior.resources += (Read-OwnerJson '{"mode":"managed"}') }
            }
            Get-BootstrapApplyState $dir.FullName local $null $snapshot
        }
        finally { $dir.Delete($true) }
    } 'First bootstrap state differs.'
}

function Assert-FixtureWorkflowSeparation {
    param([string]$InfraWorkflow,[string]$Deploy)
    $static = ($infraWorkflow -csplit '(?m)^  infra-plan-read:')[0]
    $planLine = '(?m)^.*(?:^|[ \t;&|!()])(?:terraform|''terraform''|"terraform")[ \t]+(?:\S+[ \t]+)*plan(?=[ \t]|$).*$'
    $prPlans = @([regex]::Matches($InfraWorkflow,$planLine) | ForEach-Object { $_.Value.Trim() })
    $deployPlans = @([regex]::Matches($Deploy,$planLine) | ForEach-Object { $_.Value.Trim() })
    $workdirs = @([regex]::Matches($Deploy,'(?m)^\s*working-directory:[^\n]+') | ForEach-Object { $_.Value.Trim() })
    $prStep = [regex]::Match($InfraWorkflow,'(?ms)^  infra-plan-read:\n(?:(?!^  \S).)*?^        id: plan\n(?:(?!^      - |^  \S).)*').Value
    $deployStep = [regex]::Match($Deploy,'(?ms)^  deploy-dev:\n    if: github\.ref == ''refs/heads/main''\n.*?^    environment: dev\n.*?^        id: terraform\n        shell: bash\n        working-directory: infra\n(?:(?!^      - |^  \S).)*').Value
    if ($static -notmatch '(?s)for root in infra infra/bootstrap infra/identity; do\s+terraform -chdir="\$root" init -backend=false -input=false -lockfile=readonly\s+terraform -chdir="\$root" validate\s+terraform -chdir="\$root" test' -or
        $static -match 'azure/login|id-token:\s*write|terraform[^\n]+\b(?:plan|apply)\b' -or
        $infraWorkflow -match 'terraform[^\n]+\bapply\b|local-apply\.ps1|Invoke-BootstrapSavedPlan' -or
        $InfraWorkflow -match '(?m)^\s*(?:working-directory:|defaults:|cd[ \t])' -or $Deploy -match '(?m)^\s*(?:defaults:|cd[ \t])' -or
        $prPlans.Count -ne 1 -or $prPlans[0] -cne 'terraform -chdir=infra plan -input=false -lock=false -var-file=env/dev.tfvars -out="$plan_file" >/dev/null 2>&1 \' -or
        $deployPlans.Count -ne 1 -or $deployPlans[0] -cne 'if ! terraform plan -input=false -var-file=env/dev.tfvars -out="$plan" >/dev/null 2>&1; then' -or
        !$prStep.Contains($prPlans[0],[StringComparison]::Ordinal) -or !$deployStep.Contains($deployPlans[0],[StringComparison]::Ordinal) -or
        $workdirs.Count -ne 1 -or $workdirs[0] -cne 'working-directory: infra' -or
        $deploy -match 'infra/bootstrap|local-apply\.ps1|Invoke-BootstrapSavedPlan|pending_deployments' -or
        $deployStep -cnotmatch 'terraform apply -json -input=false "\$plan"') {
        throw 'CI bootstrap or protected deployment boundary changed.'
    }
}

foreach ($workflowMode in 'current workflows','extra credentialed bootstrap plan','extra single-quoted bootstrap plan',
    'extra double-quoted bootstrap plan','moved dev workdir') {
    Test-Case "local apply CI separation $workflowMode" {
        $repository = (Resolve-Path "$PSScriptRoot/../..").Path
        $infraWorkflow = [IO.File]::ReadAllText((Join-Path $repository '.github/workflows/infra.yml')) -creplace "`r`n","`n"
        $deploy = [IO.File]::ReadAllText((Join-Path $repository '.github/workflows/deploy-dev.yml')) -creplace "`r`n","`n"
        $executable = switch ($workflowMode) {
            'extra credentialed bootstrap plan' { 'terraform' }
            'extra single-quoted bootstrap plan' { "'terraform'" }
            'extra double-quoted bootstrap plan' { '"terraform"' }
        }
        if ($executable) {
            $infraWorkflow = $infraWorkflow.Replace('          terraform -chdir=infra plan',
                "          $executable -chdir=infra/bootstrap plan -input=false`n          terraform -chdir=infra plan")
        }
        if ($workflowMode -ceq 'moved dev workdir') { $deploy = $deploy.Replace('working-directory: infra','working-directory: backend') }
        Assert-FixtureWorkflowSeparation $infraWorkflow $deploy
    } $(if ($workflowMode -cne 'current workflows') { 'CI bootstrap or protected deployment boundary changed.' })
}
