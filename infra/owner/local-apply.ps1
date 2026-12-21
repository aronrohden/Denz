#Requires -Version 7.4
. "$PSScriptRoot/verify.ps1" StateStorage
$script:bootstrapApplyPolicy = "$PSScriptRoot/../policy/plan-check.ps1"

function Get-BootstrapApplyItem {
    param([string]$Path, [switch]$Directory)
    if (![IO.Path]::IsPathFullyQualified($Path) -or $Path -cne [IO.Path]::GetFullPath($Path) -or
        $Path -match '^[/\\]{2}' -or $Path.Substring([IO.Path]::GetPathRoot($Path).Length).Contains(':')) {
        throw 'Unverified local path.'
    }
    $item = Get-Item -LiteralPath $Path -Force
    if ($item.PSIsContainer -ne $Directory.IsPresent) { throw 'Unverified local path type.' }
    $entry = $item
    while ($entry) {
        if ($entry.LinkType -or ($entry.Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw 'Linked local path.' }
        $entry = if ($entry -is [IO.FileInfo]) { $entry.Directory } else { $entry.Parent }
    }
    return $item
}

function Assert-BootstrapApplyShell {
    Assert-OwnerShell
    if (!$IsWindows -or @(Get-ChildItem Env: | Where-Object Name -Match '^(CI$|TF_|ARM_|AZAPI_|AZURE_|GIT_(TRACE|CURL_VERBOSE$|DIR|WORK_TREE|INDEX_FILE|COMMON_DIR|CONFIG|OBJECT_DIRECTORY|ALTERNATE_OBJECT_DIRECTORIES|NAMESPACE|REPLACE_REF_BASE|CEILING_DIRECTORIES))').Count) {
        throw 'Unverified shell overrides.'
    }
    foreach ($path in @("$HOME/.terraformrc", "$env:APPDATA/terraform.rc")) {
        if (Test-Path -LiteralPath $path) { throw 'Unverified Terraform CLI configuration.' }
    }
}

function Assert-BootstrapBackupDestination {
    param([string]$Root)
    # Enumerate names rather than testing the target of a link at Terraform's backup path.
    if (Get-ChildItem -LiteralPath $Root -Force | Where-Object { $_.Name.TrimEnd(' ','.') -ieq 'terraform.tfstate.backup' }) {
        throw 'Terraform backup destination is occupied.'
    }
}

function Assert-BootstrapApplyPrivatePath {
    param([string]$Path)
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    try { $trusted = @($identity.User.Value,'S-1-5-18','S-1-5-32-544') }
    finally { $identity.Dispose() }
    $acl = Get-Acl -LiteralPath $Path
    $sidType = [Security.Principal.SecurityIdentifier]
    if ($acl.GetOwner($sidType).Value -notin $trusted -or @($acl.GetAccessRules($true,$true,$sidType) | Where-Object {
        $_.AccessControlType -eq 'Allow' -and $_.IdentityReference.Value -notin $trusted
    }).Count) { throw 'Unverified private access permissions.' }
}

function Get-BootstrapApplyCheckout {
    param([string]$Checkout, [string]$Revision)
    $directory = Get-BootstrapApplyItem $Checkout -Directory
    $top = & git -C $Checkout rev-parse --show-toplevel 2>$null
    if ($LASTEXITCODE -or $top -isnot [string] -or [IO.Path]::GetFullPath($top) -cne $directory.FullName) { throw 'Checkout differs.' }
    $head = & git -C $Checkout rev-parse --verify HEAD 2>$null
    if ($LASTEXITCODE -or $head -cne $Revision) { throw 'Revision differs.' }
    $dirty = & git --no-optional-locks -C $Checkout -c core.fsmonitor=false status --porcelain --untracked-files=all 2>$null
    if ($LASTEXITCODE -or $dirty) { throw 'Checkout is dirty.' }
    $root = (Get-BootstrapApplyItem (Join-Path $Checkout 'infra/bootstrap') -Directory).FullName
    $tracked = @(& git -C $root ls-files -v -- . 2>$null)
    if ($LASTEXITCODE -or @($tracked | Where-Object { $_ -cnotlike 'H *' }).Count) { throw 'Bootstrap checkout cannot be verified.' }
    $sources = @($tracked | Where-Object { $_ -cmatch '^H [a-z][a-z0-9_.-]*\.tf\z' } | ForEach-Object { $_.Substring(2) })
    if ('backend.tf' -cnotin $sources -or 'H .terraform.lock.hcl' -cnotin $tracked) { throw 'Bootstrap sources unavailable.' }
    return @{ Root = $root; Sources = $sources }
}

function Get-BootstrapApplyBackend {
    param($Checkout, [string]$Mode)
    $root = $Checkout.Root
    $metadataPath = Join-Path $root '.terraform/terraform.tfstate'
    $null = Get-BootstrapApplyItem $metadataPath
    $metadata = Read-OwnerJson ([IO.File]::ReadAllText($metadataPath))
    $backend = $metadata.backend
    if ($metadata.version -ne 3 -or $metadata.terraform_version -cne '1.14.9' -or
        $backend.config -isnot [Collections.IDictionary]) { throw 'Unverified backend metadata.' }
    $null = Get-BootstrapLocalFile $root
    $files = @($Checkout.Sources)
    if ($Mode -ceq 'local') {
        $override = Get-BootstrapApplyItem (Join-Path $root 'backend_override.tf')
        if ($backend.type -cne 'local' -or $backend.config.Count -ne 2 -or
            !$backend.config.Contains('path') -or !$backend.config.Contains('workspace_dir') -or
            $null -ne $backend.config.path -or $null -ne $backend.config.workspace_dir -or
            [IO.File]::ReadAllText($override.FullName) -cne $bootstrapLocalOverride) { throw 'Unexpected local backend.' }
        $files += $override.Name
    }
    else {
        Assert-RemoteBackendConfig $backend bootstrap
        if ($backend.config.client_id) { throw 'Unexpected backend client override.' }
    }
    $actual = @(Get-ChildItem -LiteralPath $root -Force | Where-Object Name -Match '\.tf(\.json)?\z')
    Assert-SameInventory $files @($actual.Name) -Ordinal
    foreach ($item in $actual) { $null = Get-BootstrapApplyItem $item.FullName }
    foreach ($item in Get-ChildItem -LiteralPath $root -Force) {
        if ($item.Name -match '\.tfvars(\.json)?\z|\.tfstate(\..*)?\z|^\.terraform\.tfstate\.lock\.info\z') {
            if ($Mode -cne 'local' -or $item.Name -cne 'terraform.tfstate') {
                throw 'Unexpected input or local state artifact.'
            }
            $null = Get-BootstrapApplyItem $item.FullName
        }
    }
    $selection = Join-Path $root '.terraform/environment'
    if (Test-Path -LiteralPath $selection) { $null = Get-BootstrapApplyItem $selection }
    Assert-DefaultWorkspace $root *> $null
    return @{ Backend = $backend; Files = $files }
}

function Read-BootstrapPlanVarint {
    param([IO.BinaryReader]$Reader)
    [uint64]$value = 0
    for ($shift = 0; $shift -lt 64; $shift += 7) {
        $byte = $Reader.ReadByte()
        if ($shift -eq 63 -and $byte -gt 1) { throw 'Invalid plan field.' }
        $value = $value -bor ([uint64]($byte -band 127) -shl $shift)
        if ($byte -lt 128) { return $value }
    }
    throw 'Invalid plan field.'
}

function Read-BootstrapPlanFields {
    param([byte[]]$Bytes, [int[]]$Fields)
    $result = @{}
    $reader = [IO.BinaryReader]::new([IO.MemoryStream]::new($Bytes, $false))
    try {
        while ($reader.BaseStream.Position -lt $Bytes.Length) {
            $tag = Read-BootstrapPlanVarint $reader
            $field = [int]($tag -shr 3)
            if (!$field) { throw 'Invalid plan field.' }
            switch ($tag -band 7) {
                0 { $value = Read-BootstrapPlanVarint $reader }
                2 {
                    $length = Read-BootstrapPlanVarint $reader
                    if ($length -gt ($Bytes.Length - $reader.BaseStream.Position)) { throw 'Invalid plan field length.' }
                    if ($field -in $Fields) { $value = $reader.ReadBytes([int]$length) }
                    else { $reader.BaseStream.Position += [long]$length }
                }
                default { throw 'Unsupported plan field.' }
            }
            if ($field -in $Fields) {
                if ($result.ContainsKey($field)) { throw 'Ambiguous plan field.' }
                $result[$field] = $value
            }
        }
    }
    finally { $reader.Dispose() }
    return $result
}

function Read-BootstrapBackendText {
    param([IO.BinaryReader]$Reader, [int]$Tag)
    $length = switch ($Tag) {
        { ($_ -band 224) -eq 160 } { $_ -band 31 }
        217 { $Reader.ReadByte() }
        default { throw 'Unsupported backend setting.' }
    }
    $bytes = $Reader.ReadBytes($length)
    if ($bytes.Length -ne $length) { throw 'Incomplete backend setting.' }
    return [Text.UTF8Encoding]::new($false,$true).GetString($bytes)
}

function Read-BootstrapPlanBackendConfig {
    param([byte[]]$Bytes)
    # Terraform 1.14.9 encodes the backend schema's flat object as cty MessagePack.
    $config = [Collections.Specialized.OrderedDictionary]::new([StringComparer]::Ordinal)
    $reader = [IO.BinaryReader]::new([IO.MemoryStream]::new($Bytes, $false))
    try {
        $tag = $reader.ReadByte()
        $count = switch ($tag) {
            { ($_ -band 240) -eq 128 } { $_ -band 15 }
            222 { 256 * $reader.ReadByte() + $reader.ReadByte() }
            default { throw 'Unsupported backend object.' }
        }
        if (!$count -or $count -gt 64) { throw 'Unsupported backend object size.' }
        for ($index = 0; $index -lt $count; $index++) {
            $name = Read-BootstrapBackendText $reader ($reader.ReadByte())
            $value = switch ($reader.ReadByte()) {
                192 { $null }
                194 { $false }
                195 { $true }
                default { Read-BootstrapBackendText $reader $_ }
            }
            $config.Add($name,$value)
        }
        if ($reader.BaseStream.Position -ne $Bytes.Length) { throw 'Trailing backend data.' }
    }
    finally { $reader.Dispose() }
    return $config
}

function Read-BootstrapPlanEntry {
    param($Entries, [string]$Name)
    $entry = $Entries[$Name]
    if (!$entry -or $entry.Length -gt 16MB) { throw 'Missing or excessive plan entry.' }
    $bytes = [byte[]]::new($entry.Length)
    $stream = $entry.Open()
    try { $stream.ReadExactly($bytes); if ($stream.ReadByte() -ne -1) { throw 'Invalid plan entry size.' } }
    finally { $stream.Dispose() }
    return ,$bytes
}

function Read-BootstrapPlanSnapshot {
    param([IO.FileStream]$Stream, [string]$Root, $Current)
    $Stream.Position = 0
    $archive = [IO.Compression.ZipArchive]::new($Stream,[IO.Compression.ZipArchiveMode]::Read,$true)
    try {
        $entries = [Collections.Generic.Dictionary[string,object]]::new([StringComparer]::Ordinal)
        foreach ($entry in $archive.Entries) { $entries.Add($entry.FullName,$entry) }
        Assert-SameInventory (@('tfplan','tfstate','tfstate-prev','tfconfig/modules.json','.terraform.lock.hcl') +
            @($Current.Files | ForEach-Object { "tfconfig/m-/$_" })) @($entries.Keys) -Ordinal
        $utf8 = [Text.UTF8Encoding]::new($false,$true)
        $module = Read-OwnerJson ($utf8.GetString((Read-BootstrapPlanEntry $entries 'tfconfig/modules.json'))) -AllowArray
        if ($module -isnot [array] -or $module.Count -ne 1 -or $module[0].Dir -cne '.' -or
            $module[0].Key -cne '' -or $module[0].Count -ne 2) { throw 'Unexpected plan configuration root.' }
        foreach ($name in $Current.Files) {
            $file = Get-BootstrapApplyItem (Join-Path $Root $name)
            $saved = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData((Read-BootstrapPlanEntry $entries "tfconfig/m-/$name")))
            if ($file.Length -gt 16MB -or $saved -cne (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash) {
                throw 'Plan source snapshot differs.'
            }
        }
        $lock = Get-BootstrapApplyItem (Join-Path $Root '.terraform.lock.hcl')
        $embeddedLock = $utf8.GetString((Read-BootstrapPlanEntry $entries '.terraform.lock.hcl'))
        if (($embeddedLock -creplace "`r`n","`n") -cne ([IO.File]::ReadAllText($lock.FullName) -creplace "`r`n","`n")) {
            throw 'Plan dependency locks differ.'
        }
        # Field numbers are from Terraform v1.14.9 internal/plans/planproto/planfile.proto.
        $fields = Read-BootstrapPlanFields (Read-BootstrapPlanEntry $entries 'tfplan') @(1,5,13,14,16,17,21,29,32)
        if ($fields[1] -ne 3 -or $fields[14] -isnot [byte[]] -or $utf8.GetString($fields[14]) -cne '1.14.9' -or
            @($fields.Keys | Where-Object { $_ -in 5,16,17,29,32 }).Count) { throw 'Unexpected saved plan format or mode.' }
        $backend = Read-BootstrapPlanFields $fields[13] @(1,2,3)
        $config = Read-BootstrapPlanFields $backend[2] @(1)
        if ($utf8.GetString($backend[1]) -cne $Current.Backend.type -or $utf8.GetString($backend[3]) -cne 'default' -or
            !(Test-OwnerJsonEqual (Read-BootstrapPlanBackendConfig $config[1]) $Current.Backend.config)) {
            throw 'Saved backend or workspace differs.'
        }
        $previous = Read-OwnerJson ($utf8.GetString((Read-BootstrapPlanEntry $entries 'tfstate-prev')))
        $prior = Read-OwnerJson ($utf8.GetString((Read-BootstrapPlanEntry $entries 'tfstate')))
        # backend_plan.go gives tfstate-prev a stub header and preserves the actual lineage and serial in tfstate.
        foreach ($state in $previous,$prior) {
            if ($state.version -ne 4 -or $state.lineage -isnot [string] -or $state.serial -isnot [long] -or
                $state.resources -isnot [array] -or $state.outputs -isnot [Collections.IDictionary]) { throw 'Unverified plan state snapshot.' }
            Assert-CredentialFreeJson $state
        }
        if ($previous.lineage -cne '' -or $previous.serial -ne 0) { throw 'Unverified previous-run state header.' }
        $timestamp = [DateTimeOffset]::ParseExact($utf8.GetString($fields[21]),"yyyy-MM-dd'T'HH:mm:ss'Z'",
            [Globalization.CultureInfo]::InvariantCulture,[Globalization.DateTimeStyles]::AssumeUniversal)
        return @{ Previous = $previous; Prior = $prior; Created = $timestamp }
    }
    finally { $archive.Dispose() }
}

function Get-BootstrapApplyState {
    param([string]$Root, [string]$Mode, $Transport, $Snapshot, [switch]$LocalContinuation)
    if ($Mode -ceq 'remote') {
        $reply = Send-OwnerRequest $Transport "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate"
        if ($reply.Status -ne 200 -or $reply.ETag -isnot [string] -or $reply.ETag -cnotmatch '^"[a-zA-Z0-9]+"\z' -or
            $reply.'x-ms-version-id' -isnot [string] -or !$reply.'x-ms-version-id') {
            throw 'Established bootstrap state unavailable.'
        }
        $current = Read-OwnerState $reply.Body
        $targets = Get-BootstrapResourceTarget
        foreach ($target in 'azurerm_resource_group.shared','azapi_resource.state','azapi_resource.state_container["tfstate-bootstrap"]') {
            $type,$name = ($target -creplace '\[.*\]$','') -csplit '\.',2
            $resources = @($current.resources | Where-Object { !$_.module -and $_.mode -ceq 'managed' -and $_.type -ceq $type -and $_.name -ceq $name })
            if ($resources.Count -ne 1 -or $resources[0].instances -isnot [array]) { throw 'Established bootstrap identity unavailable.' }
            $key = if ($target.EndsWith(']')) { 'tfstate-bootstrap' }
            $instances = @($resources[0].instances | Where-Object { $_.index_key -ceq $key -and !$_.deposed -and !$_.status })
            if ($instances.Count -ne 1 -or $instances[0].attributes.id -isnot [string] -or $instances[0].attributes.id -ine $targets[$target]) {
                throw 'Established bootstrap identity differs.'
            }
        }
    }
    else {
        $path = Join-Path $Root 'terraform.tfstate'
        if (!(Test-Path -LiteralPath $path)) {
            if ($Snapshot.Prior.lineage.Length -ne 0 -or
                $Snapshot.Prior.serial -ne 0 -or $Snapshot.Prior.outputs.Count -or
                $Snapshot.Previous.resources.Count -or $Snapshot.Previous.outputs.Count) { throw 'First bootstrap state differs.' }
            # Refresh can read data sources even when there was no persisted state before planning.
            foreach ($resource in $Snapshot.Prior.resources) {
                if ($resource -isnot [Collections.IDictionary] -or $resource['mode'] -isnot [string] -or
                    ![string]::Equals($resource['mode'], 'data', [StringComparison]::Ordinal)) { throw 'First bootstrap state differs.' }
            }
            return ''
        }
        $null = Get-BootstrapApplyItem $path
        $current = Read-OwnerState ([IO.File]::ReadAllText($path))
        if (!$LocalContinuation -and ($current.resources.Count -or $current.outputs.Count -or
            $Snapshot.Prior.resources.Count -or $Snapshot.Prior.outputs.Count)) { throw 'Populated local state requires a diagnosed continuation.' }
    }
    if ($Snapshot.Prior.lineage -cne $current.lineage -or $Snapshot.Prior.serial -cne $current.serial -or
        !(Test-OwnerJsonEqual $Snapshot.Previous.resources $current.resources) -or
        !(Test-OwnerJsonEqual $Snapshot.Previous.outputs $current.outputs)) {
        throw 'The state changed since planning.'
    }
    if ($Mode -ceq 'remote') { return "$($reply.ETag) $($reply.'x-ms-version-id')" }
    return (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
}

function Get-BootstrapApplyJournalPath {
    Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'Denz/owner/bootstrap-attempts'
}

function Read-BootstrapApplyJournal {
    param([IO.FileStream]$Journal, $Approval)
    if ($Journal.Length -gt 1MB) { throw 'Private journal exceeds its bound.' }
    $reader = [IO.StreamReader]::new($Journal,[Text.UTF8Encoding]::new($false,$true),$false,4096,$true)
    try { $contents = $reader.ReadToEnd() }
    finally { $reader.Dispose() }
    $lines = $contents -csplit "`n"
    if ($lines[0] -cne 'denz-bootstrap-attempts-v1' -or $lines[-1] -cne '' -or $lines.Count -lt 2) { throw 'Private journal is unverified.' }
    $digests = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $ids = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $last = @{ Time = [DateTimeOffset]::MinValue; Status = 'none'; Id = ''; LocalScope = '' }
    $claim = $false
    foreach ($line in $lines | Select-Object -Skip 1 -SkipLast 1) {
        if ($line -cmatch '^claim ([A-F0-9]{64}) ([0-9a-f-]{36}) ([0-9]{18})(?: local:([A-F0-9]{64}))?\z') {
            $digest,$id,$ticks,$localScope = $Matches[1],$Matches[2],$Matches[3],$Matches[4]
            Assert-Identifier $id
            if (!$digests.Add($digest) -or !$ids.Add($id)) { throw 'Repeated private journal entry.' }
            $status = 'uncertain'
        }
        elseif ($line -cmatch '^result (succeeded|failed|uncertain) ([0-9]{18})\z' -and $last.Status -ceq 'uncertain' -and $claim) {
            $status,$ticks = $Matches[1],$Matches[2]
        }
        else { throw 'Malformed private journal entry.' }
        $time = [DateTimeOffset]::new([long]$ticks,[TimeSpan]::Zero)
        if ($time -lt $last.Time -or $time -gt [DateTimeOffset]::UtcNow) { throw 'Unverified journal chronology.' }
        $claim = $line.StartsWith('claim ',[StringComparison]::Ordinal)
        $last = @{ Time = $time; Status = $status; Id = $id; LocalScope = $localScope }
    }
    if ($digests.Contains($Approval.Digest) -or $ids.Contains($Approval.Id)) { throw 'The plan or approval was already claimed.' }
    if ($last.Status -cin 'failed','uncertain' -and
        ($Approval.DiagnosedAttempt -isnot [string] -or $Approval.DiagnosedAttempt -cne $last.Id)) { throw 'Owner diagnosis has not been attested.' }
    return $last
}

function Write-BootstrapApplyJournal {
    param([IO.FileStream]$Journal, [string]$Entry)
    $Journal.Position = $Journal.Length
    $Journal.Write([Text.Encoding]::UTF8.GetBytes("$Entry`n"))
    $Journal.Flush($true)
}

function Assert-BootstrapApplyPolicy {
    param([string]$Root, [string]$Plan, [string]$PrivateDirectory, [string]$Owner)
    $export = & terraform "-chdir=$Root" show -json $Plan 2>$null 3>$null 4>$null 5>$null 6>$null
    if ($LASTEXITCODE -or $export -isnot [string] -or $export.Length -gt 16MB) { throw 'Saved plan export unavailable.' }
    $planJson = Read-OwnerJson $export
    Assert-CredentialFreeJson $planJson
    if ($planJson.applyable -isnot [bool] -or !$planJson.applyable -or $planJson.variables.location.value -cne 'swedencentral' -or
        $planJson.configuration.root_module.module_calls -or $planJson.planned_values.root_module.child_modules) {
        throw 'Plan is outside the bootstrap root or is not applicable.'
    }
    $targets = Get-BootstrapResourceTarget
    foreach ($change in $planJson.resource_changes) {
        if ($change.address -cnotin $targets.Keys -or $change.previous_address) { throw 'Unexpected bootstrap resource change.' }
    }
    # Terraform records data sources read during planning in the refreshed prior state.
    $ownerConfig = @($planJson.prior_state.values.root_module.resources | Where-Object {
        $_.address -is [string] -and [string]::Equals($_.address, 'data.azurerm_client_config.owner', [StringComparison]::Ordinal)
    })
    if ($ownerConfig.Count -ne 1 -or $ownerConfig[0].mode -isnot [string] -or
        ![string]::Equals($ownerConfig[0].mode, 'data', [StringComparison]::Ordinal) -or $ownerConfig[0].type -isnot [string] -or
        ![string]::Equals($ownerConfig[0].type, 'azurerm_client_config', [StringComparison]::Ordinal)) {
        throw 'Saved provider context differs.'
    }
    $identity = $ownerConfig[0].values
    if ($identity -isnot [Collections.IDictionary] -or
        $identity.object_id -isnot [string] -or ![string]::Equals($identity.object_id, $Owner, [StringComparison]::OrdinalIgnoreCase) -or
        $identity.tenant_id -isnot [string] -or ![string]::Equals($identity.tenant_id, $tenant, [StringComparison]::OrdinalIgnoreCase) -or
        $identity.subscription_id -isnot [string] -or ![string]::Equals($identity.subscription_id, $subscription, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'Saved provider context differs.'
    }
    $json = Join-Path $PrivateDirectory ("plan-" + [guid]::NewGuid() + '.json')
    $scratch = [IO.File]::Open($json,[IO.FileMode]::CreateNew)
    try {
        try { $scratch.Write([Text.Encoding]::UTF8.GetBytes($export)) }
        finally { $scratch.Dispose() }
        & $bootstrapApplyPolicy -Environment bootstrap -PlanPath $json *> $null
        if ($LASTEXITCODE -ne 0) { throw 'Bootstrap plan policy failed.' }
    }
    finally { [IO.File]::Delete($json) }
}

function Invoke-BootstrapSavedPlan {
    param($Approval, [string]$CurrentConversation)
    $ErrorActionPreference = 'Stop'
    $PSNativeCommandUseErrorActionPreference = $false
    $ProgressPreference = 'SilentlyContinue'
    $VerbosePreference = 'SilentlyContinue'
    $DebugPreference = 'SilentlyContinue'
    $journal = $plan = $transport = $null
    $stage = 'owner authority'
    try {
        # The caller must inspect the original owner message and any withdrawal in this conversation.
        if ($Approval -isnot [Collections.IDictionary]) { throw 'No matching attestation.' }
        foreach ($key in 'Status','Source','Conversation','Intent','Environment','Cloud','Workspace','Backend','Tenant','Subscription',
            'StateTarget','Revision','Digest','PlanName','PlanPath','Checkout','Root','Id','Owner') {
            if ($Approval[$key] -isnot [string] -or !$Approval[$key]) { throw 'No matching attestation.' }
        }
        if ($Approval.Status -cne 'explicit' -or
            $Approval.Source -cne 'owner' -or $Approval.SecurityCleared -cne $true -or $Approval.SecurityCleared -isnot [bool] -or
            $CurrentConversation -cnotmatch '^[A-Za-z0-9_-]{1,128}\z' -or $Approval.Conversation -cne $CurrentConversation -or
            $Approval.Intent -cne 'bootstrap apply' -or $Approval.Environment -cne 'shared/dev' -or $Approval.Cloud -cne 'AzureCloud' -or
            $Approval.Workspace -cne 'default' -or $Approval.Backend -cnotin 'local','remote' -or
            $Approval.Tenant -ne $tenant -or $Approval.Subscription -ne $subscription -or
            $Approval.Revision -cnotmatch '^(?:[a-f0-9]{40}|[a-f0-9]{64})\z' -or $Approval.Digest -cnotmatch '^[A-F0-9]{64}\z' -or
            $Approval.PlanName -cnotmatch '^[a-zA-Z0-9][a-zA-Z0-9_.-]{0,127}\.tfplan\z') { throw 'No matching attestation.' }
        Assert-Identifier $Approval.Id
        Assert-Identifier $Approval.Owner
        if ($Approval.Id -cne $Approval.Id.ToLowerInvariant()) { throw 'Unverified authorization ID.' }
        $stage = 'checkout or shell'
        Assert-BootstrapApplyShell
        $checkout = Get-BootstrapApplyCheckout $Approval.Checkout $Approval.Revision
        $root = $checkout.Root
        if ($Approval.Root -cne $root) { throw 'Approved root differs.' }
        $target = if ($Approval.Backend -ceq 'local') { Join-Path $root 'terraform.tfstate' } else { "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" }
        if ($Approval.StateTarget -cne $target) { throw 'Approved state target differs.' }
        Assert-BootstrapApplyPrivatePath $root
        $stage = 'private attempt record'
        $journalFile = Get-BootstrapApplyItem (Get-BootstrapApplyJournalPath)
        foreach ($directory in $checkout.Root,$journalFile.Directory.FullName) {
            $drive = [IO.DriveInfo]::new([IO.Path]::GetPathRoot($directory))
            if ($drive.DriveType -ne 'Fixed' -or $drive.DriveFormat -cne 'NTFS') { throw 'Local NTFS storage required.' }
        }
        Assert-BootstrapApplyPrivatePath $journalFile.Directory.FullName
        Assert-BootstrapApplyPrivatePath $journalFile.FullName
        $journal = [IO.File]::Open($journalFile.FullName,[IO.FileMode]::Open,[IO.FileAccess]::ReadWrite,[IO.FileShare]::None)
        $last = Read-BootstrapApplyJournal $journal $Approval
        $localScope = ''
        if ($Approval.Backend -ceq 'local') {
            $stage = 'local backup destination'
            Assert-BootstrapBackupDestination $root
            $localScope = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData(
                [Text.Encoding]::UTF8.GetBytes($target.ToUpperInvariant() + "`n" + $Approval.Owner.ToLowerInvariant())))
        }
        $localContinuation = $localScope -and $last.Status -cin 'failed','uncertain' -and $last.LocalScope -ceq $localScope
        $stage = 'saved plan or backend'
        $path = (Get-BootstrapApplyItem (Join-Path $root $Approval.PlanName)).FullName
        if ($Approval.PlanPath -cne $path) { throw 'Approved saved plan path differs.' }
        Assert-BootstrapApplyPrivatePath $path
        & git -C $root check-ignore --quiet -- $Approval.PlanName *> $null
        if ($LASTEXITCODE) { throw 'Saved plan is not private to the checkout.' }
        $plan = [IO.File]::Open($path,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
        if ($plan.Length -gt 16MB -or (Get-FileHash -InputStream $plan -Algorithm SHA256).Hash -cne $Approval.Digest) { throw 'Saved plan differs.' }
        $backend = Get-BootstrapApplyBackend $checkout $Approval.Backend
        $snapshot = Read-BootstrapPlanSnapshot $plan $root $backend
        if ($snapshot.Created -gt [DateTimeOffset]::UtcNow -or
            ($last.Status -cin 'failed','uncertain' -and $snapshot.Created -le $last.Time)) { throw 'A fresh plan is required.' }
        $stage = 'Azure context or state'
        $transport = Connect-Owner
        if ($transport.Owner -ne $Approval.Owner) { throw 'Signed-in owner differs.' }
        $state = Get-BootstrapApplyState $root $Approval.Backend $transport $snapshot -LocalContinuation:$localContinuation
        $stage = 'saved plan policy'
        Assert-BootstrapApplyPolicy $root $path $journalFile.Directory.FullName $transport.Owner
        $stage = 'execution context changed'
        Assert-BootstrapApplyShell
        $checkout = Get-BootstrapApplyCheckout $Approval.Checkout $Approval.Revision
        $finalBackend = Get-BootstrapApplyBackend $checkout $Approval.Backend
        $null = Read-BootstrapPlanSnapshot $plan $root $finalBackend
        if ((Get-BootstrapApplyState $root $Approval.Backend $transport $snapshot -LocalContinuation:$localContinuation) -cne $state) { throw 'State changed before execution.' }
        $transport.Deadline.Dispose()
        $transport.Client.Dispose()
        $transport = Connect-Owner
        if ($transport.Owner -ne $Approval.Owner) { throw 'Signed-in owner changed.' }
        if ($localScope) {
            $stage = 'local backup destination'
            Assert-BootstrapBackupDestination $root
        }
        $stage = 'private attempt record'
        $scope = if ($localScope) { " local:$localScope" }
        Write-BootstrapApplyJournal $journal "claim $($Approval.Digest) $($Approval.Id) $([DateTimeOffset]::UtcNow.Ticks)$scope"
        $stage = 'apply outcome uncertain'
        $global:LASTEXITCODE = $null
        & terraform "-chdir=$root" apply '-input=false' $path *> $null
        $status = switch ($LASTEXITCODE) { 0 { 'succeeded' } 1 { 'failed' } default { 'uncertain' } }
        Write-BootstrapApplyJournal $journal "result $status $([DateTimeOffset]::UtcNow.Ticks)"
        return "Bootstrap saved-plan apply: $status."
    }
    catch { return "Bootstrap saved-plan apply stopped: $stage." }
    finally {
        if ($transport) { $transport.Deadline.Dispose(); $transport.Client.Dispose() }
        if ($plan) { $plan.Dispose() }
        if ($journal) { $journal.Dispose() }
    }
}
