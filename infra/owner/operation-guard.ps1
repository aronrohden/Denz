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
    param($Checkout, [string]$Mode, [switch]$AllowRecoveryCopies, [switch]$MetadataOnly, [switch]$PreparedMigration, [switch]$CleanupInventory)
    $root = $Checkout.Root
    $metadataPath = Join-Path $root '.terraform/terraform.tfstate'
    $metadata = Read-OwnerJson (Read-OwnerOperationFile $metadataPath 64KB)
    $backend = $metadata.backend
    if ($metadata.version -ne 3 -or $metadata.terraform_version -cne '1.14.9' -or
        $backend.config -isnot [Collections.IDictionary]) { throw 'Unverified backend metadata.' }
    $null = Get-BootstrapLocalFile $root
    $files = @($Checkout.Sources)
    if ($Mode -ceq 'local') {
        $override = Get-BootstrapApplyItem (Join-Path $root 'backend_override.tf') -AllowMissing:$PreparedMigration
        if ($backend.type -cne 'local' -or $backend.config.psbase.Count -ne 2 -or
            !$backend.config.Contains('path') -or !$backend.config.Contains('workspace_dir') -or
            $null -ne $backend.config.path -or $null -ne $backend.config.workspace_dir -or
            ($override -and ![string]::Equals((Read-OwnerOperationFile $override.FullName 1KB),$bootstrapLocalOverride,[StringComparison]::Ordinal))) {
            throw 'Unexpected local backend.'
        }
        if ($override) { $files += $override.Name }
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
            if ($CleanupInventory -and $item.Name -match '\.tfstate(\..*)?\z' -and $item.Name -ine '.terraform.tfstate.lock.info') { continue }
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
    param([string]$Root, [switch]$AllowMissingDataDirectory)
    $directory = Get-BootstrapApplyItem (Join-Path $Root '.terraform') -Directory -AllowMissing:$AllowMissingDataDirectory
    if (!$directory) { return }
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
    $last = @{ Time = [DateTimeOffset]::MinValue; Status = 'none'; Id = ''; LocalScope = ''; Scope = ''; Operation = '' }
    $applied = $null
    $legacy = $reconciled = $null
    $latestProven = $recovery = $null
    $recoverySeen = $false
    $bootstrapScope = Get-OwnerOperationFingerprint ("$stateOrigin/tfstate-bootstrap/bootstrap.tfstate".ToUpperInvariant())
    $verifiedMigration = $null
    $migrationSeen = $false
    $remoteBootstrapSeen = $false
    $devScope = Get-OwnerOperationFingerprint ("$stateOrigin/tfstate-dev/dev.tfstate".ToUpperInvariant())
    $devStateSeen = $false
    $verifiedDevInitialization = $null
    $verifiedCleanup = $null
    $offset = $lines[0].Length + 1
    $claim = $false
    foreach ($line in $lines | Select-Object -Skip 1 -SkipLast 1) {
        $readback = $false
        $operationReview = $null
        $start = $offset
        $offset += $line.Length + 1
        if ($line -cmatch '^native-plan ([A-F0-9]{64})\z') {
            if ($last.Pending -and $last.Operation -cin 'state recovery','state cleanup' -and $last.OperationReview) { throw 'Unresolved state operation.' }
            if (!$nativePlans.Add($Matches[1])) { throw 'Repeated private journal entry.' }
            continue
        }
        if ($line -cmatch '^claim ([A-F0-9]{64}) ([0-9a-f-]{36}) ([0-9]{18})(?: local:([A-F0-9]{64})| remote:([A-F0-9]{64}))?\z') {
            $digest,$id,$ticks,$localScope,$scope = $Matches[1],$Matches[2],$Matches[3],$Matches[4],$Matches[5]
            Assert-Identifier $id
            if (!$digests.Add($digest)) { throw 'Repeated private journal entry.' }
            if ($last.Status -cin 'failed','uncertain' -and ($last.Operation -cne 'bootstrap apply' -or
                ($last.Scope -and $last.Scope -cne $scope))) { throw 'Unresolved state operation.' }
            $operation = 'bootstrap apply'
            if ($scope) { $remoteBootstrapSeen = $true }
            $status = 'uncertain'
            # A newer apply attempt may have changed the foundation even if it did not complete.
            $applied = $legacy = $null
            $recovery = $null
            $recoverySeen = $false
            $planDigest = $digest
            $claimedAt = [long]$ticks
        }
        elseif ($line -cmatch '^reconcile ([0-9a-f-]{36}) ([0-9]{18}) ([0-9a-f-]{36}) ([A-F0-9]{64}) ([A-F0-9]{64})\z') {
            $id,$ticks,$original,$historyDigest,$evidenceDigest = $Matches[1],$Matches[2],$Matches[3],$Matches[4],$Matches[5]
            Assert-Identifier $id
            if (!$legacy -or $legacy.Id -cne $original -or $reconciled -or $migrationSeen -or $last.Status -cne 'succeeded' -or
                $last.Operation -cne 'bootstrap apply' -or $historyDigest -cne (Get-OwnerOperationFingerprint $contents.Substring(0,$start))) {
                throw 'Unverified reconciliation claim.'
            }
            $operation = 'bootstrap provenance reconciliation'
            $status = 'uncertain'
            $localScope = $legacy.LocalScope
            $scope = ''
        }
        elseif ($line -cmatch '^operation (bootstrap-migration|dev-initialization|state-recovery|state-cleanup) ([A-F0-9]{64}) ([0-9a-f-]{36}) ([0-9]{18})(?: diagnosed:([0-9a-f-]{36}))?(?: reviewed:([A-F0-9]{64}))?\z') {
            $operation = $Matches[1].Replace('-',' ')
            $scope,$id,$ticks,$diagnosis,$operationReview = $Matches[2],$Matches[3],$Matches[4],$Matches[5],$Matches[6]
            if ($operationReview -and ($operation -cnotin 'bootstrap migration','dev initialization','state recovery','state cleanup' -or
                ($operation -cin 'state recovery','state cleanup' -and ($scope -cne $bootstrapScope -or !$latestProven)))) {
                throw 'Unverified operation claim.'
            }
            if ($last.Pending -and $last.Operation -ceq 'state cleanup' -and $last.OperationReview -and !$operationReview) {
                throw 'Unresolved guarded cleanup.'
            }
            if ($operationReview -and $operation -ceq 'bootstrap migration' -and ($migrationSeen -or $remoteBootstrapSeen -or
                $last.Status -cne 'succeeded' -or $last.Operation -cnotin 'bootstrap apply','bootstrap provenance reconciliation' -or
                !(($applied -and $applied.LocalScope -and $applied.PreparedDigest) -or ($legacy -and $reconciled.Id -ceq $legacy.Id)) -or
                $scope -cne (Get-OwnerOperationFingerprint ("$stateOrigin/tfstate-bootstrap/bootstrap.tfstate".ToUpperInvariant())))) {
                throw 'Unverified migration claim.'
            }
            if ($operationReview -and $operation -ceq 'dev initialization') {
                $source = if ($applied) { $applied } else { $reconciled }
                if ($scope -cne $devScope -or $devStateSeen -or !$verifiedMigration -or !$source -or
                    $source.Id -cne $verifiedMigration.ApplyId -or $source.Revision -cne $verifiedMigration.Revision -or
                    $remoteBootstrapSeen -or $last.Status -cne 'succeeded') { throw 'Unverified dev initialization claim.' }
            }
            if ($scope -ceq $devScope -or $operation -ceq 'dev initialization') {
                $devStateSeen = $true
                $verifiedDevInitialization = $null
            }
            if ($operation -ceq 'bootstrap migration') { $migrationSeen = $true; $verifiedMigration = $null }
            if ($operation -ceq 'state recovery' -and $scope -ceq $bootstrapScope) {
                $remoteBootstrapSeen = $true
                $recoverySeen = $true
                $recovery = $null
            }
            Assert-Identifier $id
            if ($last.Status -cin 'failed','uncertain') {
                if ($diagnosis -cne $last.Id -or ($last.Scope -and $last.Scope -cne $scope) -or
                    $operation -cnotin $last.Operation,'state recovery') { throw 'Unresolved state operation.' }
            }
            elseif ($diagnosis) { throw 'Unverified journal diagnosis.' }
            $localScope = ''
            $status = 'uncertain'
        }
        elseif ($line -cmatch '^result succeeded ([0-9]{18}) migrated:([0-9a-f-]{36}) ([a-f0-9]{40}|[a-f0-9]{64}) ([0-9]{1,19}) (\S{28}) ("[a-zA-Z0-9]{1,64}") ([A-F0-9]{64}) ([A-F0-9]{64})\z' -and
            $claim -and $last.Operation -ceq 'bootstrap migration' -and $last.OperationReview) {
            $ticks = $Matches[1]
            $verifiedMigration = @{ Id = $last.Id; ApplyId = $Matches[2]; Revision = $Matches[3]; Serial = [long]$Matches[4]; Version = $Matches[5]
                ETag = $Matches[6]; Digest = $Matches[7]; HistoryDigest = $Matches[8]; Review = $last.OperationReview }
            $source = if ($applied) { $applied } else { $reconciled }
            if (!$source -or $source.Id -cne $verifiedMigration.ApplyId -or $source.Revision -cne $verifiedMigration.Revision -or
                $source.Serial -eq [long]::MaxValue -or
                $verifiedMigration.Serial -ne ($source.Serial + 1L) -or $verifiedMigration.Version -cnotmatch $ownerStateVersionPattern) {
                throw 'Unverified migration result.'
            }
            $null = [DateTimeOffset]::ParseExact($verifiedMigration.Version,"yyyy-MM-dd'T'HH:mm:ss.fffffff'Z'",
                [Globalization.CultureInfo]::InvariantCulture,[Globalization.DateTimeStyles]::AssumeUniversal)
            $status = 'succeeded'
        }
        elseif ($line -cmatch '^result succeeded ([0-9]{18}) initialized:([0-9a-f-]{36}) (\S{28}) ("[a-zA-Z0-9]{1,64}") ([A-F0-9]{64}) ([A-F0-9]{64}) ([A-F0-9]{64})\z' -and
            $claim -and $last.Operation -ceq 'dev initialization' -and $last.OperationReview) {
            $ticks = $Matches[1]
            $verifiedDevInitialization = @{ Id = $last.Id; MigrationId = $Matches[2]; Version = $Matches[3]; ETag = $Matches[4]
                Digest = $Matches[5]; HistoryDigest = $Matches[6]; ContextDigest = $Matches[7]; Review = $last.OperationReview }
            if ($verifiedDevInitialization.MigrationId -cne $verifiedMigration.Id -or
                $verifiedDevInitialization.Version -cnotmatch $ownerStateVersionPattern) { throw 'Unverified dev initialization result.' }
            $null = [DateTimeOffset]::ParseExact($verifiedDevInitialization.Version,"yyyy-MM-dd'T'HH:mm:ss.fffffff'Z'",
                [Globalization.CultureInfo]::InvariantCulture,[Globalization.DateTimeStyles]::AssumeUniversal)
            $status = 'succeeded'
        }
        elseif ($line -cmatch '^restore-readback ([0-9]{18}) ([0-9a-f-]{36}) ([a-f0-9]{40}|[a-f0-9]{64}) ([A-F0-9]{64}) ([0-9A-Fa-f-]{36}) ([0-9]{1,19}) ([0-9]{1,19}) (\S{28}) ("[a-zA-Z0-9]{1,64}") ([A-F0-9]{64}) ([A-F0-9]{64}) ([A-F0-9]{64}) ([A-F0-9]{64}|absent) ([A-F0-9]{64})\z' -and
            $claim -and $last.Operation -ceq 'state recovery' -and $last.OperationReview -and !$recovery) {
            $ticks = $Matches[1]
            $recovery = @{ Id = $last.Id; ApplyId = $Matches[2]; Revision = $Matches[3]; TargetScope = $Matches[4]; Lineage = $Matches[5]
                OriginalSerial = [long]$Matches[6]; Serial = [long]$Matches[7]; Version = $Matches[8]; ETag = $Matches[9]; Digest = $Matches[10]
                HistoryDigest = $Matches[11]; LocalDigest = $Matches[12]; RollbackDigest = $Matches[13]; ContextDigest = $Matches[14] }
            if ($recovery.Version -cnotmatch $ownerStateVersionPattern -or
                $recovery.ApplyId -cne $latestProven.Id -or $recovery.Revision -cne $latestProven.Revision -or
                $recovery.TargetScope -cne $latestProven.TargetScope -or $recovery.Lineage -cne $latestProven.Lineage -or
                $recovery.OriginalSerial -ne $latestProven.Serial) { throw 'Unverified recovery readback.' }
            $null = [DateTimeOffset]::ParseExact($recovery.Version,"yyyy-MM-dd'T'HH:mm:ss.fffffff'Z'",
                [Globalization.CultureInfo]::InvariantCulture,[Globalization.DateTimeStyles]::AssumeUniversal)
            $operationReview = $last.OperationReview
            $readback = $true
        }
        elseif ($line -cmatch '^result succeeded ([0-9]{18}) recovered\z' -and $claim -and $recovery -and $last.Id -ceq $recovery.Id) {
            $ticks = $Matches[1]
            $status = 'succeeded'
            $applied = $latestProven
        }
        elseif ($line -cmatch '^result succeeded ([0-9]{18}) cleaned:([0-9a-f-]{36}) ([0-9a-f-]{36}|none) ([0-9a-f-]{36}|none) ([A-F0-9]{64})\z' -and
            $claim -and $last.Operation -ceq 'state cleanup' -and $last.OperationReview) {
            $ticks = $Matches[1]
            $verifiedCleanup = @{ Id = $last.Id; ApplyId = $Matches[2]; MigrationId = $Matches[3]; RecoveryId = $Matches[4]
                BackendDigest = $Matches[5]; Review = $last.OperationReview }
            $migrationId = if ($verifiedMigration) { $verifiedMigration.Id } else { 'none' }
            $recoveryId = if ($recovery) { $recovery.Id } else { 'none' }
            if ($verifiedCleanup.ApplyId -cne $latestProven.Id -or $verifiedCleanup.MigrationId -cne $migrationId -or
                $verifiedCleanup.RecoveryId -cne $recoveryId) { throw 'Unverified cleanup result.' }
            $status = 'succeeded'
        }
        elseif ($line -cmatch '^result (succeeded|failed|uncertain) ([0-9]{18})(?: (applied|reconciled):([a-f0-9]{40}|[a-f0-9]{64}) ([A-F0-9]{64}) ([0-9A-Fa-f-]{36}) ([0-9]{1,19})(?: ([A-F0-9]{64}))?)?\z' -and
            $last.Status -ceq 'uncertain' -and $claim) {
            $status,$ticks = $Matches[1],$Matches[2]
            if ($last.OperationReview -and ($status -ceq 'succeeded' -or $last.Operation -cin 'state recovery','state cleanup')) {
                throw 'Unverified guarded operation result.'
            }
            if ($Matches[3] -ceq 'applied') {
                if ($status -cne 'succeeded' -or $last.Operation -cne 'bootstrap apply' -or
                    !($last.Scope -or $last.LocalScope) -or ($Matches[8] -and !$last.LocalScope)) { throw 'Unverified bootstrap apply result.' }
                $applied = @{ Id = $last.Id; Revision = $Matches[4]; TargetScope = $Matches[5]; Lineage = $Matches[6]; Serial = [long]$Matches[7] }
                if ($last.LocalScope) { $applied.LocalScope = $last.LocalScope }
                if ($last.Scope) { $applied.RemoteScope = $last.Scope }
                if ($Matches[8]) { $applied.PreparedDigest = $Matches[8] }
                Assert-Identifier $applied.Lineage
                $latestProven = $applied
            }
            elseif ($last.Operation -ceq 'bootstrap provenance reconciliation' -and $status -ceq 'succeeded') {
                if ($Matches[3] -cne 'reconciled' -or !$Matches[8]) { throw 'Unverified reconciliation result.' }
                $reconciled = @{ Id = $legacy.Id; ReconciliationId = $last.Id; Revision = $Matches[4]; TargetScope = $Matches[5]
                    Lineage = $Matches[6]; Serial = [long]$Matches[7]; PreparedDigest = $Matches[8]; LocalScope = $legacy.LocalScope
                    HistoryDigest = $historyDigest; EvidenceDigest = $evidenceDigest }
                Assert-Identifier $reconciled.Lineage
                $latestProven = $reconciled
            }
            elseif ($Matches[3]) { throw 'Unverified operation result.' }
            elseif ($status -ceq 'succeeded' -and $last.Operation -ceq 'bootstrap apply' -and !$last.Scope) {
                $latestProven = $null
                $legacy = @{ Id = $last.Id; PlanDigest = $planDigest; LocalScope = $last.LocalScope
                    ClaimedAt = [DateTimeOffset]::new($claimedAt,[TimeSpan]::Zero); CompletedAt = [DateTimeOffset]::new([long]$ticks,[TimeSpan]::Zero) }
            }
            elseif ($status -ceq 'succeeded' -and $last.Operation -ceq 'bootstrap apply') { $latestProven = $null }
        }
        else { throw 'Malformed private journal entry.' }
        $time = [DateTimeOffset]::new([long]$ticks,[TimeSpan]::Zero)
        if ($time -lt $last.Time -or $time -gt [DateTimeOffset]::UtcNow) { throw 'Unverified journal chronology.' }
        $claim = !$line.StartsWith('result ',[StringComparison]::Ordinal)
        if ($claim -and !$readback -and !$ids.Add($id)) { throw 'Repeated private journal entry.' }
        $last = @{ Time = $time; Status = $status; Id = $id; LocalScope = $localScope; Scope = $scope; Operation = $operation; Pending = $claim }
        if ($claim -and $operationReview) { $last.OperationReview = $operationReview }
    }
    if ($digests.Contains($Approval.Digest) -or $ids.Contains($Approval.Id)) { throw 'The plan or approval was already claimed.' }
    if ($null -ne $Approval -and $last.Status -cin 'failed','uncertain' -and
        ($Approval.DiagnosedAttempt -isnot [string] -or $Approval.DiagnosedAttempt -cne $last.Id)) { throw 'Owner diagnosis has not been attested.' }
    $last.NativePlans = $nativePlans
    $last.AppliedBootstrap = $applied
    $last.LegacyBootstrap = $legacy
    $last.ReconciledBootstrap = if ($legacy -and $reconciled.Id -ceq $legacy.Id) { $reconciled }
    $last.MigrationSeen = $migrationSeen
    $last.RemoteBootstrapSeen = $remoteBootstrapSeen
    $last.VerifiedMigration = $verifiedMigration
    $last.DevStateSeen = $devStateSeen
    $last.VerifiedDevInitialization = $verifiedDevInitialization
    $last.LatestProvenBootstrap = $latestProven
    $last.BootstrapRecoverySeen = $recoverySeen
    $last.BootstrapRecovery = $recovery
    $last.VerifiedCleanup = $verifiedCleanup
    $last.JournalDigest = Get-OwnerOperationFingerprint $contents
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
    Assert-OwnerEvidenceFields $Context $fields @('Source','SourceEvidence','TargetEvidence','FileInventoryDigest')
    foreach ($key in $Context.psbase.Keys) { Assert-OwnerEvidenceText $Context[$key] }
    if ($Context.Revision -cnotmatch '^(?:[a-f0-9]{40}|[a-f0-9]{64})\z' -or
        $Context.Workspace -cne 'default' -or $Context.Cloud -cne 'AzureCloud' -or
        $Context.Environment -cnotin 'shared/dev','dev' -or $Context.Backend -cnotin 'local','remote' -or
        ($Context.Contains('FileInventoryDigest') -and $Context.FileInventoryDigest -cnotmatch '^[A-F0-9]{64}\z') -or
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
    if ($Procedure -cnotin 'bootstrap provenance reconciliation','bootstrap migration','dev initialization','state recovery','state cleanup','bootstrap native remote plan') {
        throw 'Unknown state operation.'
    }
    $required = @('Status','Source','Conversation','Procedure','Id','Context')
    if ($Procedure -ceq 'bootstrap native remote plan') { $required += 'Lease' }
    if ($Procedure -ceq 'bootstrap migration') { $required += 'MigrationEffects' }
    if ($Procedure -ceq 'dev initialization') { $required += 'InitializationEffects' }
    Assert-OwnerEvidenceFields $Approval $required @('DiagnosedAttempt','ReviewedAt')
    foreach ($key in $Approval.psbase.Keys | Where-Object { $_ -cnotin 'Context','Lease','MigrationEffects','InitializationEffects' }) { Assert-OwnerEvidenceText $Approval[$key] 128 }
    Assert-Identifier $Approval.Id
    if ($Approval.Id -cne $Approval.Id.ToLowerInvariant() -or $Approval.Status -cne 'explicit' -or $Approval.Source -cne 'owner' -or
        $Approval.Procedure -cne $Procedure -or $Approval.Conversation -cne $CurrentConversation) { throw 'No matching owner authority.' }
    if ($Procedure -ceq 'bootstrap native remote plan' -and ($Approval.Lease -isnot [bool] -or !$Approval.Lease)) {
        throw 'No matching lease authority.'
    }
    if ($Procedure -ceq 'bootstrap migration') {
        $effects = @('FirstUse','SourceLock','ZeroByteCreation','EmptyStateInitialization','LeaseAcquisition','LeaseRelease','LeaseMetadataWrites','ConfirmedCopy')
        Assert-OwnerEvidenceFields $Approval.MigrationEffects $effects
        foreach ($effect in $effects) {
            if ($Approval.MigrationEffects[$effect] -isnot [bool] -or !$Approval.MigrationEffects[$effect]) {
                throw 'No matching first-use migration authority.'
            }
        }
    }
    if ($Procedure -ceq 'dev initialization') {
        $effects = @('FirstUse','ZeroByteCreation','EmptyStateInitialization','LeaseAcquisition','LeaseRelease','LeaseMetadataWrites','PrivateWorkingRoot')
        Assert-OwnerEvidenceFields $Approval.InitializationEffects $effects
        foreach ($effect in $effects) {
            if ($Approval.InitializationEffects[$effect] -isnot [bool] -or !$Approval.InitializationEffects[$effect]) {
                throw 'No matching first-use initialization authority.'
            }
        }
    }
    if ($Approval.Contains('DiagnosedAttempt')) { Assert-Identifier $Approval.DiagnosedAttempt }
    if ($Approval.Contains('ReviewedAt')) { $null = Read-OwnerReviewTime $Approval.ReviewedAt }
    Assert-OwnerOperationContext $Approval.Context
    Assert-OwnerOperationContext $ObservedContext
    if (!(Test-OwnerJsonEqual $Approval.Context $ObservedContext)) { throw 'Approved operation context differs.' }
    Assert-OwnerOperationClearance $Clearance $Procedure
    Assert-OwnerOperationExclusivity $Exclusivity $Procedure $ObservedContext $CurrentConversation
}

function Read-OwnerReviewTime {
    param([string]$Value)
    $reviewed = [DateTimeOffset]::MinValue
    if (![DateTimeOffset]::TryParseExact($Value,'o',[Globalization.CultureInfo]::InvariantCulture,[Globalization.DateTimeStyles]::None,[ref]$reviewed) -or
        $reviewed -gt [DateTimeOffset]::UtcNow) { throw 'Unverified private review.' }
    return $reviewed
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

function Assert-OwnerLocalOperationEvidence {
    param($Context, [string]$Field, [switch]$BootstrapInventory)
    $location = $Context[$Field]
    $file = Get-BootstrapApplyItem $location -AllowMissing
    $privatePath = if ($file) { $file.FullName } else { Split-Path $location -Parent }
    Assert-BootstrapApplyPrivatePath $privatePath
    $body = if ($file) { Read-OwnerOperationFile $file.FullName }
    $actual = if ($file) { Get-OwnerOperationFingerprint $body } else { 'absent' }
    if (($Field -ceq 'Source' -and !$file) -or $Context["${Field}Evidence"] -cne $actual) { throw 'Local state evidence changed.' }
    if ($file) {
        try { $state = Read-OwnerState $body }
        catch { throw 'Unverified local state evidence.' }
        if ($state.version -isnot [long]) { throw 'Unverified local state evidence.' }
        if ($BootstrapInventory) { Assert-BootstrapStateInventory $state $Context.Owner }
    }
}

function Assert-OwnerStateOperationTarget {
    param([string]$Procedure, $Context)
    $bootstrap = $Context.Environment -ceq 'shared/dev'
    $stateKey = if ($bootstrap) { 'bootstrap' } else { 'dev' }
    $root = Join-Path $Context.Checkout $(if ($bootstrap) { 'infra/bootstrap' } else { 'infra' })
    $primary = Join-Path $root 'terraform.tfstate'
    $remote = "$stateOrigin/tfstate-$stateKey/$stateKey.tfstate"
    if ($Context.Root -cne $root) { throw 'Operation root differs from pinned checkout.' }
    $null = Get-BootstrapApplyItem $root -Directory
    Assert-BootstrapApplyPrivatePath $root
    switch -CaseSensitive ($Procedure) {
        'dev initialization' {
            if ($bootstrap -or $Context.Backend -cne 'remote' -or $Context.Contains('Source') -or $Context.Contains('SourceEvidence') -or
                $Context.Target -cne $remote -or $Context.TargetEvidence -cne 'absent') { throw 'Unverified dev initialization target.' }
            $tracked = & git -C $root ls-files -v -- env/dev.backend.hcl 2>$null
            if ($LASTEXITCODE -or $tracked -cne 'H env/dev.backend.hcl') { throw 'Unverified pinned dev backend.' }
            $config = Read-OwnerOperationFile (Join-Path $root 'env/dev.backend.hcl') 1KB
            if ($config -cnotmatch '\Astorage_account_name\s*=\s*"stdenzsharedswc"\s+container_name\s*=\s*"tfstate-dev"\s+key\s*=\s*"dev\.tfstate"\s*\z') {
                throw 'Unverified dev initialization backend.'
            }
        }
        default {
            $target = if ($Context.Backend -ceq 'local') { $primary } else { $remote }
            if ($Context.Target -cne $target -or (!$bootstrap -and $Context.Backend -ceq 'local') -or
                ($Procedure -ceq 'state cleanup' -and $Context.TargetEvidence -ceq 'absent') -or
                ($Procedure -ceq 'state recovery' -and $Context.Source -ceq $Context.Target)) { throw 'Unverified operation target.' }
        }
    }
    if ($bootstrap) {
        $checkout = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
        $null = Get-BootstrapApplyBackend $checkout $Context.Backend -AllowRecoveryCopies -MetadataOnly -CleanupInventory:($Procedure -ceq 'state cleanup')
    }
    else {
        Assert-BootstrapWorkspaceMetadata $root -AllowMissingDataDirectory:($Procedure -ceq 'dev initialization')
        $metadata = Get-BootstrapApplyItem (Join-Path $root '.terraform') -Directory -AllowMissing
        if ($metadata) {
            $file = Get-BootstrapApplyItem (Join-Path $metadata.FullName 'terraform.tfstate') -AllowMissing
            if ($file) {
                $backend = (Read-OwnerJson (Read-OwnerOperationFile $file.FullName 64KB)).backend
                Assert-RemoteBackendConfig $backend dev
                if ($backend.config.client_id) { throw 'Unexpected backend client override.' }
            }
            elseif ($Procedure -cne 'dev initialization') { throw 'Unverified dev backend metadata.' }
        }
    }
}

function Start-OwnerOperationAttempt {
    param([IO.FileStream]$Journal, $Approval, $Clearance, $Exclusivity, [string]$Procedure, $ObservedContext,
        [string]$CurrentConversation, $Transport)
    if ($Procedure -cin 'bootstrap migration','dev initialization') { throw 'A dedicated procedure is required.' }
    if ($Procedure -ceq 'state recovery' -and $ObservedContext.Target -ceq "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate") {
        throw 'A dedicated procedure is required.'
    }
    Assert-BootstrapApplyShell
    Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $Procedure $ObservedContext $CurrentConversation
    if ($Procedure -ceq 'bootstrap native remote plan') { throw 'Remote initialization prevention is unavailable.' }
    if ($Procedure -cnotin 'state recovery','state cleanup') {
        throw 'A dedicated procedure is required.'
    }
    if ($Journal.Name -cne (Get-BootstrapApplyJournalPath) -or
        $Transport.Owner -isnot [string] -or $Transport.Owner -ine $ObservedContext.Owner) { throw 'Unverified execution context.' }
    Assert-OwnerPinnedCheckout $ObservedContext.Checkout $ObservedContext.Revision
    $last = Read-BootstrapApplyJournal $Journal $Approval
    if ($Procedure -ceq 'state cleanup' -and $ObservedContext.Environment -ceq 'shared/dev' -and $last.BootstrapRecoverySeen) {
        throw 'Reviewed recovery cleanup is required.'
    }
    if (!$ObservedContext.TargetEvidence -or ($ObservedContext.Source -and !$ObservedContext.SourceEvidence) -or
        ($Procedure -ceq 'state recovery' -and !$ObservedContext.Source) -or
        ($Procedure -ceq 'state cleanup' -and !$ObservedContext.FileInventoryDigest)) {
        throw 'State preflight evidence is incomplete.'
    }
    Assert-OwnerStateOperationTarget $Procedure $ObservedContext
    $remoteEvidence = [ordered]@{}
    $localFields = @()
    foreach ($field in 'Source','Target') {
        $location = $ObservedContext[$field]
        if (!$location) { continue }
        if ($location.StartsWith("$stateOrigin/",[StringComparison]::Ordinal)) {
            $key = $location.Substring($stateOrigin.Length)
            $version = if ($field -ceq 'Source') { '(?:\?versionid=\d{4}-\d{2}-\d{2}T\d{2}%3A\d{2}%3A\d{2}\.\d{7}Z)?' } else { '' }
            $stateKey = if ($ObservedContext.Environment -ceq 'shared/dev') { 'bootstrap' } else { 'dev' }
            if ($key -cnotmatch ("\A/tfstate-$stateKey/$stateKey\.tfstate" + $version + '\z')) {
                throw 'Unverified remote state path.'
            }
            $remoteEvidence[$field] = $location
        }
        else {
            Assert-OwnerLocalOperationEvidence $ObservedContext $field -BootstrapInventory:($ObservedContext.Environment -ceq 'shared/dev')
            $localFields += $field
        }
    }
    $scope = Get-OwnerOperationFingerprint $ObservedContext.Target.ToUpperInvariant()
    $diagnosis = ''
    if ($last.Status -cin 'failed','uncertain') {
        if ($Procedure -cnotin $last.Operation,'state recovery' -or !$Approval.ReviewedAt) { throw 'Private diagnosis required.' }
        $legacyScope = Get-OwnerLocalApplyScope $ObservedContext.Target $ObservedContext.Owner
        if ($last.Scope -cne $scope -and $last.LocalScope -cne $legacyScope) { throw 'Diagnosed target differs.' }
        $reviewed = Read-OwnerReviewTime $Approval.ReviewedAt
        if ($reviewed -le $last.Time) { throw 'Fresh private review required.' }
        $diagnosis = " diagnosed:$($last.Id)"
    }
    if ($last.MigrationSeen -and !$last.VerifiedMigration) { throw 'Unresolved state operation.' }
    foreach ($field in $remoteEvidence.Keys) {
        $current = Get-OwnerRemoteOperationEvidence $Transport $remoteEvidence[$field] -RequireBootstrapInventory:($ObservedContext.Environment -ceq 'shared/dev')
        if (($field -ceq 'Source' -and $current -ceq 'absent') -or $current -cne $ObservedContext["${field}Evidence"]) {
            throw 'Remote state evidence differs from review.'
        }
    }
    if ($remoteEvidence.Count) {
        foreach ($field in $localFields) {
            Assert-OwnerLocalOperationEvidence $ObservedContext $field -BootstrapInventory:($ObservedContext.Environment -ceq 'shared/dev')
        }
        Assert-OwnerStateOperationTarget $Procedure $ObservedContext
    }
    $action = $Procedure.Replace(' ','-')
    Write-BootstrapApplyJournal $Journal "operation $action $scope $($Approval.Id) $([DateTimeOffset]::UtcNow.Ticks)$diagnosis"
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
    if ($last.Id -cne $Id -or !$last.Pending -or $last.Operation -ceq 'bootstrap provenance reconciliation') {
        throw 'No matching pending attempt.'
    }
    if ($last.Operation -cin 'bootstrap migration','dev initialization' -or ($last.Operation -ceq 'state cleanup' -and $last.OperationReview) -or
        ($last.Operation -ceq 'state recovery' -and $last.Scope -ceq (Get-OwnerOperationFingerprint ("$stateOrigin/tfstate-bootstrap/bootstrap.tfstate".ToUpperInvariant())))) {
        throw 'A dedicated procedure is required.'
    }
    $proof = if ($null -ne $AppliedBootstrap) {
        Assert-OwnerEvidenceFields $AppliedBootstrap @('Revision','TargetScope','Lineage','Serial') @('PreparedDigest')
        Assert-Identifier $AppliedBootstrap.Lineage
        if ($last.Operation -cne 'bootstrap apply' -or $Outcome -cne 'succeeded' -or !($last.Scope -or $last.LocalScope) -or
            $AppliedBootstrap.Revision -isnot [string] -or $AppliedBootstrap.Revision -cnotmatch '\A(?:[a-f0-9]{40}|[a-f0-9]{64})\z' -or
            $AppliedBootstrap.TargetScope -isnot [string] -or $AppliedBootstrap.TargetScope -cnotmatch '\A[A-F0-9]{64}\z' -or
            $AppliedBootstrap.Serial -isnot [long] -or $AppliedBootstrap.Serial -lt 0 -or
            ($AppliedBootstrap.Contains('PreparedDigest') -and (!$last.LocalScope -or
                $AppliedBootstrap.PreparedDigest -isnot [string] -or $AppliedBootstrap.PreparedDigest -cnotmatch '\A[A-F0-9]{64}\z'))) {
            throw 'Unverified bootstrap apply result.'
        }
        $prepared = if ($AppliedBootstrap.PreparedDigest) { " $($AppliedBootstrap.PreparedDigest)" }
        " applied:$($AppliedBootstrap.Revision) $($AppliedBootstrap.TargetScope) $($AppliedBootstrap.Lineage) $($AppliedBootstrap.Serial)$prepared"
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
