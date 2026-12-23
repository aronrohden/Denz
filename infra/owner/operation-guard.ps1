#Requires -Version 7.4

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

function Get-BootstrapApplyCheckout {
    param([string]$Checkout, [string]$Revision)
    Assert-OwnerPinnedCheckout $Checkout $Revision
    $root = (Get-BootstrapApplyItem (Join-Path $Checkout 'infra/bootstrap') -Directory).FullName
    $tracked = @(& git -C $root ls-files -v -- . 2>$null)
    if ($LASTEXITCODE -or @($tracked | Where-Object { $_ -cnotlike 'H *' }).Count) { throw 'Bootstrap checkout cannot be verified.' }
    $sources = @($tracked | Where-Object { $_ -cmatch '^H [a-z][a-z0-9_.-]*\.tf\z' } | ForEach-Object { $_.Substring(2) })
    if ('backend.tf' -cnotin $sources -or 'H .terraform.lock.hcl' -cnotin $tracked) { throw 'Bootstrap sources unavailable.' }
    return @{ Root = $root; Sources = $sources }
}

function Get-BootstrapApplyBackend {
    param($Checkout, [string]$Mode, [switch]$AllowRecoveryCopies, [switch]$MetadataOnly)
    $root = $Checkout.Root
    $metadataPath = Join-Path $root '.terraform/terraform.tfstate'
    $metadata = Read-OwnerJson (Read-OwnerOperationFile $metadataPath 64KB)
    $backend = $metadata.backend
    if ($metadata.version -ne 3 -or $metadata.terraform_version -cne '1.14.9' -or
        $backend.config -isnot [Collections.IDictionary]) { throw 'Unverified backend metadata.' }
    $null = Get-BootstrapLocalFile $root
    $files = @($Checkout.Sources)
    if ($Mode -ceq 'local') {
        $override = Get-BootstrapApplyItem (Join-Path $root 'backend_override.tf')
        if ($backend.type -cne 'local' -or $backend.config.psbase.Count -ne 2 -or
            !$backend.config.Contains('path') -or !$backend.config.Contains('workspace_dir') -or
            $null -ne $backend.config.path -or $null -ne $backend.config.workspace_dir -or
            ![string]::Equals((Read-OwnerOperationFile $override.FullName 1KB),$bootstrapLocalOverride,[StringComparison]::Ordinal)) {
            throw 'Unexpected local backend.'
        }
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
            $allowed = if ($AllowRecoveryCopies) { @('terraform.tfstate','terraform.tfstate.backup') }
            elseif ($Mode -ceq 'local') { @('terraform.tfstate') }
            if ($item.Name -cnotin $allowed) {
                throw 'Unexpected input or local state artifact.'
            }
            $null = Get-BootstrapApplyItem $item.FullName
        }
    }
    Assert-BootstrapWorkspaceMetadata $root
    if (!$MetadataOnly) { Assert-DefaultWorkspace $root *> $null }
    return @{ Backend = $backend; Files = $files }
}

function Assert-BootstrapWorkspaceMetadata {
    param([string]$Root)
    $directory = Get-BootstrapApplyItem (Join-Path $Root '.terraform') -Directory
    $selection = Get-BootstrapApplyItem (Join-Path $directory.FullName 'environment') -AllowMissing
    if ($selection -and (Read-OwnerOperationFile $selection.FullName 1KB) -cne 'default') {
        throw 'Default Terraform workspace not verified.'
    }
}

function Get-BootstrapApplyJournalPath {
    Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'Denz/owner/bootstrap-attempts'
}

function Read-BootstrapApplyJournal {
    param([IO.FileStream]$Journal, $Approval)
    if ($Journal.Length -gt 1MB) { throw 'Private journal exceeds its bound.' }
    $Journal.Position = 0
    $reader = [IO.StreamReader]::new($Journal,[Text.UTF8Encoding]::new($false,$true),$false,4096,$true)
    try { $contents = $reader.ReadToEnd() }
    finally { $reader.Dispose() }
    $lines = $contents -csplit "`n"
    if ($lines[0] -cne 'denz-bootstrap-attempts-v1' -or $lines[-1] -cne '' -or $lines.Count -lt 2) { throw 'Private journal is unverified.' }
    $digests = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $ids = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $nativePlans = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $last = @{ Time = [DateTimeOffset]::MinValue; Status = 'none'; Id = ''; LocalScope = ''; Scope = '' }
    $applied = $null
    $claim = $false
    foreach ($line in $lines | Select-Object -Skip 1 -SkipLast 1) {
        if ($line -cmatch '^native-plan ([A-F0-9]{64})\z') {
            if (!$nativePlans.Add($Matches[1])) { throw 'Repeated private journal entry.' }
            continue
        }
        if ($line -cmatch '^claim ([A-F0-9]{64}) ([0-9a-f-]{36}) ([0-9]{18})(?: local:([A-F0-9]{64})| remote:([A-F0-9]{64}))?\z') {
            $digest,$id,$ticks,$localScope,$scope = $Matches[1],$Matches[2],$Matches[3],$Matches[4],$Matches[5]
            Assert-Identifier $id
            if (!$digests.Add($digest)) { throw 'Repeated private journal entry.' }
            if ($last.Status -cin 'failed','uncertain' -and $last.Scope -and $last.Scope -cne $scope) { throw 'Unresolved state operation.' }
            $status = 'uncertain'
            # A newer apply attempt may have changed the foundation even if it did not complete.
            $applied = $null
        }
        elseif ($line -cmatch '^result (succeeded|failed|uncertain) ([0-9]{18})(?: applied:([a-f0-9]{40}|[a-f0-9]{64}) ([A-F0-9]{64}) ([0-9A-Fa-f-]{36}) ([0-9]{1,19}))?\z' -and
            $last.Status -ceq 'uncertain' -and $claim) {
            $status,$ticks = $Matches[1],$Matches[2]
            if ($Matches[3]) {
                if ($status -cne 'succeeded' -or !($last.Scope -or $last.LocalScope)) { throw 'Unverified bootstrap apply result.' }
                $applied = @{ Id = $last.Id; Revision = $Matches[3]; TargetScope = $Matches[4]; Lineage = $Matches[5]; Serial = [long]$Matches[6] }
                if ($last.LocalScope) { $applied.LocalScope = $last.LocalScope }
                if ($last.Scope) { $applied.RemoteScope = $last.Scope }
                Assert-Identifier $applied.Lineage
            }
        }
        else { throw 'Malformed private journal entry.' }
        $time = [DateTimeOffset]::new([long]$ticks,[TimeSpan]::Zero)
        if ($time -lt $last.Time -or $time -gt [DateTimeOffset]::UtcNow) { throw 'Unverified journal chronology.' }
        $claim = !$line.StartsWith('result ',[StringComparison]::Ordinal)
        if ($claim -and !$ids.Add($id)) { throw 'Repeated private journal entry.' }
        $last = @{ Time = $time; Status = $status; Id = $id; LocalScope = $localScope; Scope = $scope; Pending = $claim }
    }
    if ($digests.Contains($Approval.Digest) -or $ids.Contains($Approval.Id)) { throw 'The plan or approval was already claimed.' }
    if ($null -ne $Approval -and $last.Status -cin 'failed','uncertain' -and
        ($Approval.DiagnosedAttempt -isnot [string] -or $Approval.DiagnosedAttempt -cne $last.Id)) { throw 'Owner diagnosis has not been attested.' }
    $last.NativePlans = $nativePlans
    $last.AppliedBootstrap = $applied
    return $last
}

function Assert-BootstrapApplyJournalCapacity {
    param([IO.FileStream]$Journal, [string[]]$Entries)
    $length = $Journal.Length
    foreach ($entry in $Entries) { $length += [Text.Encoding]::UTF8.GetByteCount("$entry`n") }
    if ($length -gt 1MB) { throw 'Private journal exceeds its bound.' }
}

function Write-BootstrapApplyJournal {
    param([IO.FileStream]$Journal, [string]$Entry)
    Assert-BootstrapApplyJournalCapacity $Journal $Entry
    $bytes = [Text.Encoding]::UTF8.GetBytes("$Entry`n")
    $Journal.Position = $Journal.Length
    $Journal.Write($bytes)
    $Journal.Flush($true)
}

function Assert-OwnerEvidenceFields {
    param($Evidence, [string[]]$Required, [string[]]$Optional = @())
    if ($Evidence -isnot [Collections.IDictionary] -or $Evidence.psbase.Count -gt ($Required.Count + $Optional.Count)) {
        throw 'Unverified operation evidence.'
    }
    foreach ($key in $Evidence.psbase.Keys) {
        if ($key -isnot [string] -or $key -cnotin ($Required + $Optional)) { throw 'Unverified operation evidence.' }
    }
    foreach ($key in $Required) {
        if ($key -cnotin $Evidence.psbase.Keys -or $null -eq $Evidence[$key]) { throw 'Unverified operation evidence.' }
    }
}

function Assert-OwnerEvidenceText {
    param($Value, [int]$Limit = 1024)
    if ($Value -isnot [string] -or !$Value.Length -or $Value.Length -gt $Limit -or $Value -match '[\p{Cc}\p{Cf}]') {
        throw 'Unverified operation evidence.'
    }
}

function Get-OwnerToolingRevision {
    $tooling = (Get-BootstrapApplyItem $ownerToolingRoot -Directory).FullName
    $revision = & git -C $tooling rev-parse --verify HEAD 2>$null
    if ($LASTEXITCODE -or $revision -isnot [string] -or $revision -cnotmatch '^(?:[a-f0-9]{40}|[a-f0-9]{64})\z' -or
        $revision -cne $ownerToolingRevision) {
        throw 'Unverified tooling revision.'
    }
    $dirty = & git --no-optional-locks -C $tooling -c core.fsmonitor=false status --porcelain --untracked-files=all 2>$null
    if ($LASTEXITCODE -or $dirty) { throw 'Unverified tooling revision.' }
    $tracked = @(& git -C $tooling ls-files -v -- @ownerToolingFiles 2>$null)
    if ($LASTEXITCODE -or $tracked.Count -ne $ownerToolingFiles.Count) { throw 'Unverified tooling revision.' }
    foreach ($relative in $ownerToolingFiles) {
        $file = Get-BootstrapApplyItem (Join-Path $tooling $relative)
        if ("H $relative" -cnotin $tracked -or (Get-FileHash -LiteralPath $file.FullName).Hash -cne $ownerToolingDigests[$relative]) {
            throw 'Unverified tooling revision.'
        }
    }
    foreach ($name in $ownerToolingFunctions.Keys) {
        $loaded = (Get-Command -Name $name -CommandType Function -ErrorAction SilentlyContinue).ScriptBlock
        $original = $ownerToolingFunctions[$name]
        if (!$loaded -or $loaded.File -cne $original.File -or
            ![string]::Equals($loaded.Ast.Extent.Text,$original.Ast.Extent.Text,[StringComparison]::Ordinal)) {
            throw 'Unverified loaded tooling.'
        }
    }
    return $revision
}

function Assert-OwnerOperationClearance {
    param($Clearance, [string]$Procedure)
    Assert-OwnerEvidenceFields $Clearance @('Status','Procedure','ToolingRevision')
    if ($Clearance.Status -isnot [string] -or $Clearance.Status -cne 'independently cleared' -or
        $Clearance.Procedure -isnot [string] -or $Clearance.Procedure -cne $Procedure -or
        $Clearance.ToolingRevision -isnot [string] -or $Clearance.ToolingRevision -cnotmatch '^(?:[a-f0-9]{40}|[a-f0-9]{64})\z' -or
        $Clearance.ToolingRevision -cne (Get-OwnerToolingRevision)) { throw 'Operation clearance does not match.' }
}

function Assert-OwnerOperationContext {
    param($Context)
    $fields = @('Checkout','Root','Revision','Environment','Workspace','Backend','Owner','Cloud','Tenant','Subscription','Target')
    Assert-OwnerEvidenceFields $Context $fields @('Source','SourceEvidence','TargetEvidence')
    foreach ($key in $Context.psbase.Keys) { Assert-OwnerEvidenceText $Context[$key] }
    if ($Context.Revision -cnotmatch '^(?:[a-f0-9]{40}|[a-f0-9]{64})\z' -or
        $Context.Workspace -cne 'default' -or $Context.Cloud -cne 'AzureCloud' -or
        $Context.Environment -cnotin 'shared/dev','dev' -or $Context.Backend -cnotin 'local','remote' -or
        $Context.Tenant -ine $tenant -or $Context.Subscription -ine $subscription) { throw 'Wrong operation context.' }
    Assert-Identifier $Context.Owner
}

function Assert-OwnerOperationExclusivity {
    param($Exclusivity, [string]$Procedure, $ObservedContext, [string]$CurrentConversation)
    Assert-OwnerEvidenceFields $Exclusivity @('Status','Procedure','Conversation','Context')
    Assert-OwnerOperationContext $Exclusivity.Context
    if ($Exclusivity.Status -isnot [string] -or $Exclusivity.Status -cne 'verified exclusive' -or
        $Exclusivity.Procedure -isnot [string] -or $Exclusivity.Procedure -cne $Procedure -or
        $Exclusivity.Conversation -isnot [string] -or $CurrentConversation -cnotmatch '^[A-Za-z0-9_-]{1,128}\z' -or
        $Exclusivity.Conversation -cne $CurrentConversation -or !(Test-OwnerJsonEqual $Exclusivity.Context $ObservedContext)) {
        throw 'Exclusive access has not been verified.'
    }
}

function Assert-OwnerOperationAuthority {
    param($Approval, $Clearance, $Exclusivity, [string]$Procedure, $ObservedContext, [string]$CurrentConversation)
    # The caller verifies the original instruction and withdrawals and checks exclusion of other writers outside this process.
    if ($Procedure -cne 'bootstrap native remote plan') { throw 'Unknown state operation.' }
    Assert-OwnerEvidenceFields $Approval @('Status','Source','Conversation','Procedure','Id','Context','Lease') @('DiagnosedAttempt')
    foreach ($key in $Approval.psbase.Keys | Where-Object { $_ -cnotin 'Context','Lease' }) { Assert-OwnerEvidenceText $Approval[$key] 128 }
    Assert-Identifier $Approval.Id
    if ($Approval.Id -cne $Approval.Id.ToLowerInvariant() -or $Approval.Status -cne 'explicit' -or $Approval.Source -cne 'owner' -or
        $Approval.Procedure -cne $Procedure -or $Approval.Conversation -cne $CurrentConversation) { throw 'No matching owner authority.' }
    if ($Approval.Lease -isnot [bool] -or !$Approval.Lease) { throw 'No matching lease authority.' }
    if ($Approval.Contains('DiagnosedAttempt')) { Assert-Identifier $Approval.DiagnosedAttempt }
    Assert-OwnerOperationContext $Approval.Context
    Assert-OwnerOperationContext $ObservedContext
    if (!(Test-OwnerJsonEqual $Approval.Context $ObservedContext)) { throw 'Approved operation context differs.' }
    Assert-OwnerOperationClearance $Clearance $Procedure
    Assert-OwnerOperationExclusivity $Exclusivity $Procedure $ObservedContext $CurrentConversation
}

function Get-OwnerOperationFingerprint {
    param([string]$Text)
    return [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($Text)))
}

function Get-OwnerLocalApplyScope {
    param([string]$Target, [string]$Owner)
    return Get-OwnerOperationFingerprint ($Target.ToUpperInvariant() + "`n" + $Owner.ToLowerInvariant())
}

function Get-BootstrapNativePlanProof {
    param($Context)
    $procedure = if ($Context.Backend -ceq 'local') { 'bootstrap local plan' } else { 'bootstrap native remote plan' }
    $fields = @('Checkout','Root','Revision','Environment','Workspace','Backend','Owner','Cloud','Tenant','Subscription',
        'Target','TargetEvidence','Source','SourceEvidence')
    $facts = @('denz-bootstrap-native-plan-v1',$procedure) + @($fields | ForEach-Object { $Context[$_] })
    return Get-OwnerOperationFingerprint (ConvertTo-Json -InputObject $facts -Compress)
}

function Open-OwnerOperationJournal {
    param([string]$Root)
    $journal = Get-BootstrapApplyItem (Get-BootstrapApplyJournalPath)
    foreach ($directory in $Root,$journal.Directory.FullName) {
        $drive = [IO.DriveInfo]::new([IO.Path]::GetPathRoot($directory))
        if ($drive.DriveType -ne 'Fixed' -or $drive.DriveFormat -cne 'NTFS') { throw 'Local NTFS storage required.' }
    }
    Assert-BootstrapApplyPrivatePath $journal.Directory.FullName
    Assert-BootstrapApplyPrivatePath $journal.FullName
    return [IO.File]::Open($journal.FullName,[IO.FileMode]::Open,[IO.FileAccess]::ReadWrite,[IO.FileShare]::None)
}

function Get-VerifiedBootstrapRecoveryCopies {
    param([string]$Root, $RemoteState, [string]$Owner)
    $copies = @{}
    $primarySerial = $RemoteState.serial
    foreach ($name in 'terraform.tfstate','terraform.tfstate.backup') {
        $file = Get-BootstrapApplyItem (Join-Path $Root $name) -AllowMissing
        if (!$file) { continue }
        Assert-BootstrapApplyPrivatePath $file.FullName
        $body = Read-OwnerOperationFile $file.FullName
        $state = Read-OwnerState $body
        $primary = $name -ceq 'terraform.tfstate' -or !$copies.Count
        if ($state.lineage -cne $RemoteState.lineage -or $state.serial -gt $primarySerial -or
            ($primary -and $name -ceq 'terraform.tfstate.backup' -and $state.serial -ne $RemoteState.serial)) {
            throw 'Unverified recovery copy identity.'
        }
        Assert-BootstrapStateInventory $state $Owner
        if ($primary) { $primarySerial = $state.serial }
        if ($primary -or $state.serial -eq $RemoteState.serial) {
            if (!(Test-OwnerJsonEqual $state.resources $RemoteState.resources) -or
                !(Test-OwnerJsonEqual $state.outputs $RemoteState.outputs)) { throw 'Recovery copy differs from remote state.' }
        }
        $copies[$name] = Get-OwnerOperationFingerprint $body
    }
    return $copies
}

function Complete-OwnerOperationAttempt {
    param([IO.FileStream]$Journal, [string]$Id, [ValidateSet('succeeded','failed','uncertain')][string]$Outcome, $AppliedBootstrap)
    $Journal.Position = 0
    $last = Read-BootstrapApplyJournal $Journal
    if ($last.Id -cne $Id -or !$last.Pending) { throw 'No matching pending attempt.' }
    $proof = if ($null -ne $AppliedBootstrap) {
        Assert-OwnerEvidenceFields $AppliedBootstrap @('Revision','TargetScope','Lineage','Serial')
        Assert-Identifier $AppliedBootstrap.Lineage
        if ($Outcome -cne 'succeeded' -or !($last.Scope -or $last.LocalScope) -or
            $AppliedBootstrap.Revision -isnot [string] -or $AppliedBootstrap.Revision -cnotmatch '\A(?:[a-f0-9]{40}|[a-f0-9]{64})\z' -or
            $AppliedBootstrap.TargetScope -isnot [string] -or $AppliedBootstrap.TargetScope -cnotmatch '\A[A-F0-9]{64}\z' -or
            $AppliedBootstrap.Serial -isnot [long] -or $AppliedBootstrap.Serial -lt 0) {
            throw 'Unverified bootstrap apply result.'
        }
        " applied:$($AppliedBootstrap.Revision) $($AppliedBootstrap.TargetScope) $($AppliedBootstrap.Lineage) $($AppliedBootstrap.Serial)"
    }
    Write-BootstrapApplyJournal $Journal "result $Outcome $([DateTimeOffset]::UtcNow.Ticks)$proof"
}

function Get-OwnerLocalStateEvidence {
    param([string]$Root)
    $file = @(Get-ChildItem -LiteralPath $Root -Force | Where-Object { $_.Name.TrimEnd(' ','.') -ieq 'terraform.tfstate' })
    if (!$file.Count) { return 'absent' }
    if ($file.Count -ne 1 -or $file[0].Name -cne 'terraform.tfstate') { throw 'Unverified local state path.' }
    $body = Read-OwnerOperationFile $file[0].FullName
    $null = Read-OwnerState $body
    return Get-OwnerOperationFingerprint $body
}
