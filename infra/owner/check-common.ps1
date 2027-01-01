#Requires -Version 7.4
# Shared by the read-only checks and infra/apply-dev.ps1.
# The policy functions need the tooling root and policy digests that bootstrap-check.ps1 records.
$foundationStateLineage = '77f19748-67f4-fc10-84dc-e07c63bc0e46'

function Assert-OwnerShell {
    if (!$IsWindows -and !$IsLinux) { throw 'Unsupported operating system.' }
    $unsafe = @(Get-ChildItem Env: | Where-Object Name -Match '^(ARM_|AZAPI_|TF_(CLI_ARGS|LOG|DATA_DIR|WORKSPACE|VAR_|CLOUD_|CLI_CONFIG_FILE)|AZURE_HTTP_USER_AGENT|GH_(DEBUG|HOST|REPO)|GITHUB_ACTIONS$)')
    if ($unsafe.Count) { throw 'Unsafe authentication or tooling overrides.' }
}

function Test-DenzOrigin {
    param([string]$Url)
    return $Url -match '\A(?:https://github\.com/|git@github\.com:|ssh://git@github\.com/)aronrohden/Denz(?:\.git)?\z'
}

function Get-BootstrapApplyItem {
    param([string]$Path, [switch]$Directory, [switch]$AllowMissing)
    $rootLength = [IO.Path]::GetPathRoot($Path).Length
    if (![IO.Path]::IsPathFullyQualified($Path) -or $Path -cne [IO.Path]::GetFullPath($Path) -or
        $Path -match '^[/\\]{2}' -or $Path.Substring($rootLength) -match '[:<>"|?*]|[ .](?:\\|\z)|(?:\A|\\)(?:CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])(?:\.|\\|\z)') {
        throw 'Unverified local path.'
    }
    $parents = [Collections.Generic.Stack[string]]::new()
    $parent = $Path
    while ($parent) {
        $parents.Push($parent)
        $parent = [IO.Path]::GetDirectoryName($parent)
    }
    while ($parents.Count) {
        $component = $parents.Pop()
        try { $entry = Get-Item -LiteralPath $component -Force -ErrorAction Stop }
        catch [Management.Automation.ItemNotFoundException] {
            if ($AllowMissing -and !$parents.Count) { return }
            throw
        }
        if ($entry.LinkType -or ($entry.Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw 'Linked local path.' }
        if ($entry.FullName -cne $component) { throw 'Unverified local path spelling.' }
        if ($entry.PSIsContainer -ne ($parents.Count -gt 0 -or $Directory.IsPresent)) { throw 'Unverified local path type.' }
    }
    return $entry
}

function Read-OwnerOperationFile {
    param([string]$Path, [int]$Limit = 16MB)
    $file = Get-BootstrapApplyItem $Path
    $stream = [IO.File]::Open($file.FullName,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
    try {
        if ($stream.Length -gt $Limit) { throw 'Private evidence exceeds its bound.' }
        $bytes = [byte[]]::new($stream.Length)
        $stream.ReadExactly($bytes)
        return [Text.UTF8Encoding]::new($false,$true).GetString($bytes)
    }
    finally { $stream.Dispose() }
}

function Assert-BootstrapApplyShell {
    Assert-OwnerShell
    if (@(Get-ChildItem Env: | Where-Object Name -Match '^(CI$|TF_|ARM_|AZAPI_|AZURE_|TERRAFORM_CONFIG$|GIT_(SSL_NO_VERIFY$|SSH(_COMMAND)?$|TRACE|CURL_VERBOSE$|DIR|WORK_TREE|INDEX_FILE|COMMON_DIR|CONFIG|OBJECT_DIRECTORY|ALTERNATE_OBJECT_DIRECTORIES|NAMESPACE|REPLACE_REF_BASE|CEILING_DIRECTORIES))').Count) {
        throw 'Unverified shell overrides.'
    }
    if ($IsWindows) {
        $files = "$HOME/.terraformrc", "$env:APPDATA/terraform.rc"
        $directory = "$env:APPDATA/terraform.d"
    }
    else {
        # Terraform reads HOME as it is now, and the user database without it. $HOME is fixed when PowerShell starts.
        $userHome = if ($env:HOME) { $env:HOME } else { $HOME }
        $files = "$userHome/.terraformrc"
        $directory = "$userHome/.terraform.d"
    }
    foreach ($path in $files) {
        if (Test-Path -LiteralPath $path) { throw 'Unverified Terraform CLI configuration.' }
    }
    if ((Test-Path -LiteralPath $directory) -and
        @(Get-ChildItem -LiteralPath $directory -Force | Where-Object Name -Match '\.tfrc(\.json)?\z').Count) {
        throw 'Unverified Terraform CLI configuration.'
    }
}

# A top folder holds the private copies. Below it, Terraform and Git create files with the umask on Linux.
function Assert-BootstrapApplyPrivatePath {
    param([string]$Path, [switch]$TopFolder)
    if ($IsLinux) {
        Assert-LinuxPrivatePath $Path -TopFolder:$TopFolder
        return
    }
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    try { $trusted = @($identity.User.Value,'S-1-5-18','S-1-5-32-544') }
    finally { $identity.Dispose() }
    $acl = Get-Acl -LiteralPath $Path
    $sidType = [Security.Principal.SecurityIdentifier]
    if ($acl.GetOwner($sidType).Value -notin $trusted -or @($acl.GetAccessRules($true,$true,$sidType) | Where-Object {
        $_.AccessControlType -eq 'Allow' -and $_.IdentityReference.Value -notin $trusted
    }).Count) { throw 'Unverified private access permissions.' }
}

function Assert-LinuxPrivatePath {
    param([string]$Path, [switch]$TopFolder)
    if ($TopFolder) { $null = Get-BootstrapApplyItem $Path -Directory }
    $user = (Get-Item -LiteralPath "/proc/$PID").UnixStat.UserId
    $others = [IO.UnixFileMode]'GroupRead, GroupWrite, GroupExecute, OtherRead, OtherWrite, OtherExecute'
    $component = $Path
    while ($component) {
        $entry = Get-Item -LiteralPath $component -Force
        if ($entry.UnixStat.UserId -ne $user) { break }
        if ($entry.PSIsContainer -and !([IO.File]::GetUnixFileMode($component) -band $others)) { return }
        $component = if (!$TopFolder) { [IO.Path]::GetDirectoryName($component) }
    }
    throw 'Unverified private access permissions.'
}

function Assert-OwnerPinnedCheckout {
    param([string]$Checkout, [string]$Revision)
    $directory = Get-BootstrapApplyItem $Checkout -Directory
    $top = & git -C $Checkout rev-parse --show-toplevel 2>$null
    if ($LASTEXITCODE -or $top -isnot [string] -or [IO.Path]::GetFullPath($top) -cne $directory.FullName) { throw 'Checkout differs.' }
    $head = & git -C $Checkout rev-parse --verify HEAD 2>$null
    if ($LASTEXITCODE -or $head -cne $Revision) { throw 'Revision differs.' }
    $dirty = & git --no-replace-objects --no-optional-locks -C $Checkout -c core.fsmonitor=false status --porcelain --untracked-files=all 2>$null
    if ($LASTEXITCODE -or $dirty) { throw 'Checkout is dirty.' }
}

function Assert-BootstrapWorkspaceMetadata {
    param([string]$Root)
    $directory = Get-BootstrapApplyItem (Join-Path $Root '.terraform') -Directory
    $selection = Get-BootstrapApplyItem (Join-Path $directory.FullName 'environment') -AllowMissing
    if ($selection -and (Read-OwnerOperationFile $selection.FullName 1KB) -cne 'default') {
        throw 'Default Terraform workspace not verified.'
    }
}

# The request function then allows only GET and HEAD on this root's state blob and its listing.
function Get-StateReadTransport {
    param($Transport, [ValidateSet('bootstrap','dev')][string]$Key)
    $null = Get-OwnerToken $Transport 'https://storage.azure.com'
    $read = $Transport.Clone()
    $read.ReadOnly = $true
    $read.InspectionKey = $Key
    return $read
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
        if ($module -isnot [array] -or $module.Count -ne 1 -or $module[0] -isnot [Collections.IDictionary] -or
            $module[0].Dir -cne '.' -or $module[0].Key -cne '' -or $module[0].psbase.Count -ne 2) {
            throw 'Unexpected plan configuration root.'
        }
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
        $null = [DateTimeOffset]::ParseExact($utf8.GetString($fields[21]),"yyyy-MM-dd'T'HH:mm:ss'Z'",
            [Globalization.CultureInfo]::InvariantCulture,[Globalization.DateTimeStyles]::AssumeUniversal)
        return @{ Previous = $previous; Prior = $prior }
    }
    finally { $archive.Dispose() }
}

function Assert-BootstrapApplyPolicy {
    param([string]$Root, [string]$Plan, [string]$PrivateDirectory, [string]$Owner, [switch]$AllowNoChanges)
    $result = Invoke-SnapshotTerraform $Root @('show','-json',$Plan) -CaptureOutput
    if ($result.ExitCode -ne 0) { throw 'Snapshot plan export unavailable.' }
    $export = $result.Output
    if ($export -isnot [string] -or $export.Length -gt 16MB) { throw 'Saved plan export unavailable.' }
    $json = Join-Path $PrivateDirectory ("plan-" + [guid]::NewGuid() + '.json')
    $planJson = Read-OwnerJson $export
    Assert-BootstrapReviewedPlan $planJson $Owner -AllowNoChanges:$AllowNoChanges
    Invoke-OwnerPlanPolicy $json bootstrap -Export -Content $export
    return $planJson
}

function Assert-BootstrapReviewedPlan {
    param($Plan, [string]$Owner, [switch]$AllowNoChanges)
    Assert-CredentialFreeJson $Plan
    if ($Plan.applyable -isnot [bool] -or (!$Plan.applyable -and !$AllowNoChanges) -or $Plan.variables.location.value -cne 'swedencentral' -or
        $Plan.configuration.root_module.module_calls -or $Plan.planned_values.root_module.child_modules) {
        throw 'Plan is outside the bootstrap root or is not applicable.'
    }
    if ($AllowNoChanges -and ($Plan.applyable -or @(Get-PlanChangedResource $Plan).Count)) {
        throw 'Saved plan disagrees with the no-change exit code.'
    }
    Assert-BootstrapPlanScope $Plan $Owner
}

function Assert-BootstrapPlanScope {
    param($Plan, [string]$Owner)
    $targets = Get-BootstrapResourceTarget
    foreach ($change in $Plan.resource_changes) {
        # A resource applied from a branch shows as a deletion until it is merged.
        $deletion = ($change.change.actions -join ',') -ceq 'delete'
        if (($change.address -cnotin $targets.Keys -and !$deletion) -or $change.previous_address) {
            throw 'Unexpected bootstrap resource change.'
        }
    }
    # Terraform records data sources read during planning in the refreshed prior state.
    $ownerConfig = @($Plan.prior_state.values.root_module.resources | Where-Object {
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
}

function Invoke-OwnerPlanPolicy {
    param([string]$Path, [string]$Environment, [switch]$Export, [string]$Content)
    $temporaryExport = $null
    $policyStreams = [Collections.Generic.List[IO.FileStream]]::new()
    try {
        if ($Export) { Write-BootstrapPolicyExport $Path $Content ([ref]$temporaryExport) }
        $policy = Join-Path $ownerToolingRoot 'infra/policy/plan-check.ps1'
        foreach ($name in 'plan-check.ps1','plan-shape.ps1','monitoring-rules.ps1','plan-summary.ps1') {
            $relative = "infra/policy/$name"
            $policyFile = (Get-BootstrapApplyItem (Join-Path $ownerToolingRoot $relative)).FullName
            $stream = [IO.File]::Open($policyFile,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
            $policyStreams.Add($stream)
            if ((Get-FileHash -InputStream $stream).Hash -cne $ownerPolicyDigests[$relative]) { throw 'Unverified policy tooling.' }
        }
        & $policy -Environment $Environment -PlanPath $Path *> $null
        if ($LASTEXITCODE -ne 0) { throw 'Owner plan policy failed.' }
    }
    finally {
        foreach ($stream in $policyStreams) { $stream.Dispose() }
        if ($temporaryExport) { [IO.File]::Delete($temporaryExport) }
    }
}

function Write-BootstrapPolicyExport {
    param([string]$Path, [string]$Export, [ref]$PrivateExportPath)
    $directory = Get-BootstrapApplyItem (Split-Path $Path -Parent) -Directory
    Assert-BootstrapApplyPrivatePath $directory.FullName
    $scratch = [IO.File]::Open($Path,[IO.FileMode]::CreateNew)
    try {
        Assert-BootstrapApplyPrivatePath (Get-BootstrapApplyItem $Path).FullName
        if ($null -ne $PrivateExportPath) { $PrivateExportPath.Value = $Path }
        $scratch.Write([Text.Encoding]::UTF8.GetBytes($Export))
    }
    finally { $scratch.Dispose() }
}
