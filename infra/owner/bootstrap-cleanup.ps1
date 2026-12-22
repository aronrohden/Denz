#Requires -Version 7.4
$script:bootstrapCleanupReview = $null

function Get-BootstrapCleanupBackend {
    param($Context)
    Assert-OwnerStateOperationTarget 'state cleanup' $Context
    $metadata = Get-SnapshotFileDigest (Join-Path $Context.Root '.terraform/terraform.tfstate') 64KB
    $workspace = Join-Path $Context.Root '.terraform/environment'
    $selection = if (Get-BootstrapApplyItem $workspace -AllowMissing) { Get-SnapshotFileDigest $workspace 1KB } else { 'absent' }
    Get-OwnerOperationFingerprint "$metadata`n$selection"
}

function Test-BootstrapCleanupArtifact {
    param([string]$Path)
    $Path -match '(?:\.tfstate(?:\..*)?|\.tfplan(?:\.json)?|[\\/]plan-[0-9a-f-]{36}\.json|[\\/]crash(?:\..*)?\.log|[\\/]inspection-source\.json)\z'
}

function Test-BootstrapCleanupProviderFile {
    param([string]$Path)
    $Path -cmatch '\\.terraform\\providers\\registry\.terraform\.io\\[a-z0-9-]+\\(?<provider>[a-z0-9-]+)\\(?<version>[0-9]+\.[0-9]+\.[0-9]+)\\windows_(?:amd64|arm64|386)\\(?:LICENSE\.txt|terraform-provider-\k<provider>_v\k<version>(?:_x[0-9]+)?\.exe)\z'
}

function Get-BootstrapCleanupDigest {
    param([string]$Path)
    Get-SnapshotFileDigest $Path (Get-BootstrapCleanupFileLimit $Path)
}

function Get-BootstrapCleanupFileLimit {
    param([string]$Path)
    if (Test-BootstrapCleanupProviderFile $Path) { 512MB } else { 16MB }
}

function Assert-BootstrapCleanupStreams {
    param([string]$Path)
    # The filesystem provider enumerates no default stream for a directory.
    $streams = @(Get-Item -LiteralPath $Path -Force -Stream '*' -ErrorAction Stop)
    if (@($streams | Where-Object Stream -CNotIn ':$DATA','::$DATA').Count) { throw 'Unexpected alternate data stream in cleanup storage.' }
}

function Get-BootstrapCleanupPaths {
    param([string]$Root, [string]$PrivateRoot, [string[]]$ExternalDirectories, [string]$ExcludeSnapshot)
    $directories = [Collections.Generic.Queue[string]]::new()
    $directories.Enqueue($Root)
    $directories.Enqueue($PrivateRoot)
    foreach ($directory in $ExternalDirectories) { $directories.Enqueue($directory) }
    $seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $retained = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $tracked = @(& git -C $Root ls-files -- . 2>$null)
    if ($LASTEXITCODE) { throw 'Could not establish the retained checkout inventory.' }
    foreach ($path in $tracked) {
        if ($path -cnotmatch '\A(?:\.gitignore|\.terraform\.lock\.hcl|[a-z][a-z0-9_.-]*\.tf|tests/[a-z][a-z0-9_.-]*\.tftest\.hcl)\z') {
            throw 'Unexpected tracked file in the bootstrap root.'
        }
        $null = $retained.Add([IO.Path]::GetFullPath((Join-Path $Root $path)))
    }
    $null = $retained.Add((Get-BootstrapApplyJournalPath))
    $null = $retained.Add((Join-Path $PrivateRoot 'inspection-sources'))
    $entries = 0
    while ($directories.Count) {
        $directory = $directories.Dequeue()
        if ($directory -ceq $ExcludeSnapshot -or !$seen.Add($directory)) { continue }
        $null = Get-BootstrapApplyItem $directory -Directory
        $drive = [IO.DriveInfo]::new([IO.Path]::GetPathRoot($directory))
        if ($drive.DriveType -ne 'Fixed' -or $drive.DriveFormat -cne 'NTFS') { throw 'Local NTFS cleanup storage required.' }
        Assert-BootstrapApplyPrivatePath $directory
        Assert-BootstrapCleanupStreams $directory
        $names = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
        foreach ($item in Get-ChildItem -LiteralPath $directory -Force) {
            if (++$entries -gt 20000) { throw 'Cleanup search exceeds its bound.' }
            $path = $item.FullName
            if ($item.Name -cne $item.Name.TrimEnd(' ','.') -or $path -cne [IO.Path]::GetFullPath($path) -or
                !$names.Add($item.Name)) { throw 'Ambiguous entry in cleanup storage.' }
            if ($item.Name -ieq '.git') { throw 'Unexpected repository metadata in cleanup storage.' }
            if ($item.LinkType -or ($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw 'Linked local cleanup entry.' }
            if ($item.PSIsContainer) {
                $directories.Enqueue($path)
                continue
            }
            Assert-BootstrapCleanupStreams $path
            if ($retained.Contains($path)) { continue }
            $metadataParent = Split-Path $directory -Parent
            $privateMetadata = (Split-Path $metadataParent -Parent) -ceq $PrivateRoot -and
                $directory -ceq (Join-Path $metadataParent '.terraform')
            $snapshotMetadata = $privateMetadata -and $metadataParent -cmatch '[\\/]snapshot-[0-9a-f]{32}\z'
            $devMetadata = $privateMetadata -and $metadataParent -cmatch '[\\/]dev-init-[0-9a-f-]{36}\z'
            if ($snapshotMetadata -or $devMetadata -or $directory -ceq (Join-Path $Root '.terraform')) {
                if ($item.Name -ceq 'terraform.tfstate') {
                    $metadata = Read-OwnerJson (Read-OwnerOperationFile $path 64KB)
                    Assert-OwnerEvidenceFields $metadata @('version','terraform_version','backend') @('resources','outputs')
                    Assert-OwnerEvidenceFields $metadata.backend @('type','config') @('hash')
                    if ($metadata.version -ne 3 -or $metadata.terraform_version -cne '1.14.9' -or
                        ($metadata.backend.Contains('hash') -and $metadata.backend.hash -isnot [long]) -or
                        ($null -ne $metadata.resources -and ($metadata.resources -isnot [array] -or $metadata.resources.Length)) -or
                        ($null -ne $metadata.outputs -and ($metadata.outputs -isnot [Collections.IDictionary] -or $metadata.outputs.psbase.Count))) {
                        throw 'Unverified preserved backend metadata.'
                    }
                    if ($snapshotMetadata) {
                        $config = $metadata.backend.config
                        if ($metadata.backend.type -cne 'local' -or $config -isnot [Collections.IDictionary] -or
                            $config.psbase.Count -ne 2 -or 'path' -cnotin $config.psbase.Keys -or 'workspace_dir' -cnotin $config.psbase.Keys -or
                            $null -ne $config.path -or $null -ne $config.workspace_dir) { throw 'Unverified snapshot backend metadata.' }
                    }
                    else {
                        $key = if ($devMetadata) { 'dev' } else { 'bootstrap' }
                        Assert-RemoteBackendConfig $metadata.backend $key
                    }
                    continue
                }
                if ($item.Name -ceq 'environment') {
                    Assert-BootstrapWorkspaceMetadata $metadataParent
                    continue
                }
            }
            if ($path -match '[\\/]\.terraform[\\/]terraform\.tfstate\z') { throw 'Unknown backend metadata location.' }
            $path
        }
    }
}

function Get-BootstrapCleanupInventory {
    param($Files, $Context, [string]$PrivateRoot, [string[]]$ExternalDirectories, [string]$ExcludeSnapshot)
    if ($Files -isnot [Collections.IDictionary] -or $Files.psbase.Count -gt 256) { throw 'Unverified cleanup inventory.' }
    $actual = @(Get-BootstrapCleanupPaths $Context.Root $PrivateRoot $ExternalDirectories $ExcludeSnapshot)
    Assert-SameInventory @($Files.psbase.Keys) $actual -Ordinal
    $sources = Read-SnapshotSourceJournal $PrivateRoot
    foreach ($path in $actual | Sort-Object -CaseSensitive) {
        Assert-OwnerEvidenceText $path
        if ($path.StartsWith($Context.Checkout + '\',[StringComparison]::OrdinalIgnoreCase)) {
            & git -C $Context.Root check-ignore -q -- $path 2>$null
            if ($LASTEXITCODE -ne 0) { throw 'Cleanup cannot remove a tracked or unverified checkout file.' }
        }
        $record = $Files[$path]
        Assert-OwnerEvidenceFields $record @('Digest','Provenance')
        Assert-OwnerEvidenceText $record.Provenance 512
        if ($record.Digest -isnot [string] -or $record.Digest -cnotmatch '\A[A-F0-9]{64}\z' -or
            (Get-BootstrapCleanupDigest $path) -cne $record.Digest) { throw 'Cleanup file changed or was not reviewed.' }
        if ((Split-Path $path -Leaf) -ieq 'inspection-source.json') {
            $directory = Split-Path $path -Parent
            $name = Split-Path $directory -Leaf
            if ((Split-Path $directory -Parent) -cne $PrivateRoot -or (Split-Path $path -Leaf) -cne 'inspection-source.json' -or
                $name -cnotmatch '\Asnapshot-[0-9a-f]{32}\z' -or $sources[$name] -cne $record.Digest) {
                throw 'Inspection source has no matching capture journal entry.'
            }
        }
        @{ Path = $path; Digest = $record.Digest; Provenance = $record.Provenance }
    }
}

function Read-BootstrapCleanupState {
    param($Transport, $Context, $ExpectedState, $Proof)
    $destination = Read-BootstrapRecoveryDestination $Transport
    if (!$destination.Blob -or $destination.Identity -cne $Context.TargetEvidence -or
        $destination.Blob.Digest -cne $Context.SourceEvidence) { throw 'Cleanup target differs from review.' }
    $state = if ($Proof.Recovery) { (Assert-BootstrapRecoverySnapshot $destination $Proof.Recovery $Context).State }
    else { Read-OwnerState ([Text.UTF8Encoding]::new($false,$true).GetString($destination.Blob.Bytes)) }
    if ($state.lineage -cne $ExpectedState.Lineage -or $state.lineage -cne $Proof.Lineage -or
        $state.serial -ne $ExpectedState.Serial -or (!$Proof.Recovery -and $state.serial -lt $Proof.Serial)) {
        throw 'Cleanup state identity is unverified.'
    }
    Assert-BootstrapStateInventory $state $Context.Owner
    $blob = $destination.Blob
    $remote = @{ Target = $destination.Target; Version = $blob.Version; ETag = $blob.ETag; Digest = $blob.Digest
        Bytes = $blob.Bytes; State = $state; HistoryDigest = Get-BootstrapRecoveryHistoryDigest $destination.History }
    if ($Proof.Migration) { Assert-CurrentBootstrapMigrationReceipt $remote $Proof.Migration }
    return $remote
}

function Get-BootstrapCleanupOrder {
    param($Journal, $Context, $History, $Proof, $Remote, $Files, $RecoveryCopies, $Prior)
    $primary = Join-Path $Context.Root 'terraform.tfstate'
    $migration = $History.VerifiedMigration
    $restore = $Proof.Recovery
    $migrationPath = if ($migration) { Join-Path (Split-Path $Journal.Name -Parent) "migration-$($migration.Id).tfstate" }
    $rollbackPath = if ($restore) { Get-BootstrapRecoveryRollbackPath $Journal $Context $restore.Id }
    $protected = if ($rollbackPath -and $Files.Contains($rollbackPath)) { $rollbackPath } else { $migrationPath }
    if ($restore -and !$Prior) {
        $snapshotContext = $Context.Clone()
        $records = @(foreach ($path in $RecoveryCopies.psbase.Keys | Sort-Object -CaseSensitive) { "$path`n$($RecoveryCopies[$path])" })
        $snapshotContext.FileInventoryDigest = Get-OwnerOperationFingerprint (ConvertTo-Json -InputObject $records -Compress)
        $null = Assert-BootstrapSnapshotRecoveryCopies $Journal $restore $snapshotContext $RecoveryCopies
    }
    elseif (!$restore) {
        $null = Get-VerifiedBootstrapRecoveryCopies $Context.Root $Remote.State $Context.Owner
        $null = Get-VerifiedExternalBootstrapRecoveryInventory $RecoveryCopies $Context $Remote.State
    }
    if ($migrationPath -and $Files.Contains($migrationPath)) {
        $copy = Read-OwnerState (Read-OwnerOperationFile $migrationPath)
        if ($copy.lineage -cne $Proof.Lineage -or $copy.serial -ne ($migration.Serial - 1L) -or
            ($Proof.Migration -and (!(Test-OwnerJsonEqual $copy.resources $Remote.State.resources) -or
             !(Test-OwnerJsonEqual $copy.outputs $Remote.State.outputs))) -or
            ($Files.Contains($primary) -and $Proof.Migration -and $Files[$primary].Digest -cne $Files[$migrationPath].Digest)) {
            throw 'Protected migration copy is unverified.'
        }
        Assert-BootstrapStateInventory $copy $Context.Owner
    }
    elseif ($migrationPath -and $History.VerifiedCleanup.MigrationId -cne $migration.Id -and !$Prior) {
        throw 'Protected migration copy is missing.'
    }
    if ($rollbackPath -and $Files.Contains($rollbackPath)) {
        Assert-BootstrapRecoveryRollback $rollbackPath $restore.RollbackDigest
        if ($restore.RollbackDigest -ceq 'absent') { throw 'Unexpected protected rollback.' }
    }
    $privateRoot = Split-Path $Journal.Name -Parent
    foreach ($path in $Files.psbase.Keys | Where-Object {
        ($_ -match '\.tfstate(?:\..*)?\z' -or !(Test-BootstrapCleanupArtifact $_)) -and $_ -cnotin $migrationPath,$rollbackPath
    }) {
        $directory = Split-Path $path -Parent
        if ((Test-BootstrapCleanupProviderFile $path) -or ((Split-Path $directory -Parent) -ceq $privateRoot -and
            (Split-Path $directory -Leaf) -cmatch '\Asnapshot-[0-9a-f]{32}\z' -and
            (Split-Path $path -Leaf) -cmatch '\A(?:[a-z][a-z0-9_.-]*\.tf|dev\.tfvars|\.terraform\.lock\.hcl)\z') -or
            ((Split-Path $directory -Parent) -ceq $privateRoot -and (Split-Path $directory -Leaf) -cmatch '\Adev-init-[0-9a-f-]{36}\z' -and
             (Split-Path $path -Leaf) -ceq 'backend.tf')) { continue }
        $copy = Read-OwnerState (Read-OwnerOperationFile $path)
        if ((Split-Path $directory -Parent) -ceq $privateRoot -and (Split-Path $directory -Leaf) -cmatch '\Asnapshot-[0-9a-f]{32}\z' -and
            (Split-Path $path -Leaf) -ceq 'terraform.tfstate') {
            $source = Get-BootstrapApplyItem (Join-Path $directory 'inspection-source.json') -AllowMissing
            if ($source) {
                Assert-BootstrapApplyPrivatePath $source.FullName
                $binding = Read-OwnerJson (Read-OwnerOperationFile $source.FullName 4KB)
                Assert-OwnerEvidenceFields $binding @('Path','Target','Digest')
                if ($binding.Path -cne $path -or $binding.Digest -cne $Files[$path].Digest -or
                    $binding.Target -cnotin $Context.Target,"$stateOrigin/tfstate-dev/dev.tfstate") { throw 'Inspection source binding differs.' }
                if ($binding.Target -ceq "$stateOrigin/tfstate-dev/dev.tfstate") { continue }
            }
        }
        if ($copy.lineage -cne $Proof.Lineage) { throw 'Historical cleanup copy has an unrelated lineage.' }
        Assert-BootstrapStateInventory $copy $Context.Owner
    }
    if ($Prior) {
        foreach ($record in $Prior.Files) {
            if ($Files.Contains($record.Path) -and $Files[$record.Path].Digest -cne $record.Digest) { throw 'Previously reviewed survivor changed.' }
            if (!$Files.Contains($record.Path) -and (Get-BootstrapApplyItem $record.Path -AllowMissing)) {
                throw 'Previously reviewed survivor is missing from the new inventory.'
            }
        }
        if ($Prior.Protected -and !$Files.Contains($Prior.Protected) -and @($Prior.Files | Where-Object { $Files.Contains($_.Path) }).Count) {
            throw 'Protected copy disappeared before the earlier inventory was removed.'
        }
    }
    return $protected
}

function Initialize-BootstrapCleanupFileType {
    if ('Denz.Owner.CleanupFile' -as [type]) { return }
    Add-Type -TypeDefinition @'
using System;
using System.ComponentModel;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using Microsoft.Win32.SafeHandles;

namespace Denz.Owner {
    public static class CleanupFile {
        private const uint GenericRead = 0x80000000;
        private const uint DeleteAccess = 0x00010000;
        private const uint OpenExisting = 3;
        private const uint OpenReparsePoint = 0x00200000;
        private const uint DeleteOnClose = 0x04000000;
        private const int FileStandardInfo = 1;
        private const int FileStreamInfo = 7;
        private const int FileAttributeTagInfo = 9;

        [DllImport("ktmw32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
        private static extern SafeFileHandle CreateTransaction(IntPtr security, IntPtr unitOfWork, uint options,
            uint isolationLevel, uint isolationFlags, uint timeout, string description);

        [DllImport("ktmw32.dll", SetLastError = true)]
        private static extern bool CommitTransaction(SafeFileHandle transaction);

        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, ExactSpelling = true, SetLastError = true)]
        private static extern SafeFileHandle CreateFileTransactedW(string path, uint access, uint share, IntPtr security,
            uint disposition, uint flags, IntPtr template, SafeFileHandle transaction, IntPtr miniVersion, IntPtr extended);

        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, ExactSpelling = true, SetLastError = true)]
        private static extern uint GetFinalPathNameByHandleW(SafeFileHandle handle, StringBuilder path, uint size, uint flags);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool GetFileInformationByHandleEx(SafeFileHandle handle, int kind, [Out] byte[] buffer, uint size);

        private static byte[] ReadInfo(SafeFileHandle handle, int kind, int size) {
            var buffer = new byte[size];
            if (!GetFileInformationByHandleEx(handle, kind, buffer, (uint)buffer.Length)) throw new Win32Exception();
            return buffer;
        }

        public static SafeFileHandle BeginDeletion() {
            var transaction = CreateTransaction(IntPtr.Zero, IntPtr.Zero, 0, 0, 0, 0, null);
            if (!transaction.IsInvalid) return transaction;
            var error = new Win32Exception();
            transaction.Dispose();
            throw error;
        }

        public static SafeFileHandle OpenExclusive(string path, SafeFileHandle transaction) {
            string extendedPath = @"\\?\" + path;
            // Sharing alone does not lock other NTFS streams. The transacted delete intent does,
            // and closing the transaction without committing rolls back even an already closed file.
            var handle = CreateFileTransactedW(extendedPath, GenericRead | DeleteAccess, 0, IntPtr.Zero,
                OpenExisting, OpenReparsePoint | DeleteOnClose, IntPtr.Zero, transaction, IntPtr.Zero, IntPtr.Zero);
            if (handle.IsInvalid) {
                var error = new Win32Exception();
                handle.Dispose();
                throw error;
            }
            try {
                var actual = new StringBuilder(extendedPath.Length + 1);
                uint length = GetFinalPathNameByHandleW(handle, actual, (uint)actual.Capacity, 0);
                var attributes = (FileAttributes)BitConverter.ToUInt32(ReadInfo(handle, FileAttributeTagInfo, 8), 0);
                // FILE_STANDARD_INFO.NumberOfLinks follows AllocationSize and EndOfFile.
                uint links = BitConverter.ToUInt32(ReadInfo(handle, FileStandardInfo, 24), 16);
                if (length != extendedPath.Length || !String.Equals(actual.ToString(), extendedPath, StringComparison.Ordinal) ||
                    (attributes & (FileAttributes.Directory | FileAttributes.ReparsePoint)) != 0 || links != 1) {
                    throw new IOException("Unverified cleanup handle identity.");
                }
                return handle;
            }
            catch {
                handle.Dispose();
                throw;
            }
        }

        public static void AssertDefaultStream(SafeFileHandle handle, long length) {
            var info = ReadInfo(handle, FileStreamInfo, 4096);
            // FILE_STREAM_INFO requires one entry (NextEntryOffset = 0) with the unnamed data stream.
            const int nameOffset = 24;
            const string defaultStream = "::$DATA";
            int nameLength = BitConverter.ToInt32(info, 4);
            if (BitConverter.ToUInt32(info, 0) != 0 || nameLength != defaultStream.Length * 2 ||
                BitConverter.ToInt64(info, 8) != length || Encoding.Unicode.GetString(info, nameOffset, nameLength) != defaultStream) {
                throw new IOException("Unexpected alternate data stream in cleanup handle.");
            }
        }

        public static void CommitDeletion(SafeFileHandle transaction) {
            if (!CommitTransaction(transaction)) throw new Win32Exception();
        }
    }
}
'@
}

function Confirm-BootstrapCleanupFileStreams {
    param([IO.FileStream]$File, [string]$Path)
    [Denz.Owner.CleanupFile]::AssertDefaultStream($File.SafeFileHandle,$File.Length)
}

function Remove-BootstrapCleanupFile {
    param([string]$Path, [string]$Digest)
    $null = Get-BootstrapApplyItem $Path
    Assert-BootstrapApplyPrivatePath $Path
    Initialize-BootstrapCleanupFileType
    $transaction = [Denz.Owner.CleanupFile]::BeginDeletion()
    try {
        $handle = [Denz.Owner.CleanupFile]::OpenExclusive($Path,$transaction)
        try {
            $file = [IO.FileStream]::new($handle,[IO.FileAccess]::Read)
            try {
                if ($file.Length -gt (Get-BootstrapCleanupFileLimit $Path) -or (Get-FileHash -InputStream $file -Algorithm SHA256).Hash -cne $Digest) {
                    throw 'Approved file changed before deletion.'
                }
                Confirm-BootstrapCleanupFileStreams $file $Path
            }
            finally { $file.Dispose() }
        }
        finally { $handle.Dispose() }
        [Denz.Owner.CleanupFile]::CommitDeletion($transaction)
    }
    finally { $transaction.Dispose() }
    if (Get-BootstrapApplyItem $Path -AllowMissing) { throw 'Approved file still exists.' }
}

function Invoke-BootstrapCleanup {
    param($Context, $Clearance, $SnapshotClearance, $Exclusivity, [string]$CurrentConversation, [string]$AttemptId,
        $ExpectedState, $Files, $RecoveryCopies, [string[]]$ExternalDirectories, [string]$PriorReview, [string]$DiagnosisDigest,
        $Approval, [ref]$Evidence, [ref]$PrivateDirectory)
    $ErrorActionPreference = 'Stop'
    $PSNativeCommandUseErrorActionPreference = $false
    $ProgressPreference = $VerbosePreference = $DebugPreference = 'SilentlyContinue'
    $journal = $transport = $null
    $claimed = $false
    $procedure = 'state cleanup'
    try {
        if ($null -eq $Approval) { $script:bootstrapCleanupReview = $null }
        if ($null -ne $Evidence) { $Evidence.Value = $null }
        if ($null -ne $PrivateDirectory) { $PrivateDirectory.Value = $null }
        Assert-BootstrapApplyShell
        Assert-OwnerOperationClearance $Clearance $procedure
        Assert-OwnerOperationClearance $SnapshotClearance 'bootstrap snapshot check'
        Assert-OwnerOperationContext $Context
        Assert-OwnerOperationExclusivity $Exclusivity $procedure $Context $CurrentConversation
        Assert-Identifier $AttemptId
        Assert-OwnerEvidenceFields $ExpectedState @('Lineage','Serial')
        Assert-Identifier $ExpectedState.Lineage
        if ($AttemptId -cne $AttemptId.ToLowerInvariant() -or $ExpectedState.Serial -isnot [long] -or $ExpectedState.Serial -lt 0 -or
            $Context.Environment -cne 'shared/dev' -or $Context.Backend -cne 'remote' -or $Context.Contains('Source') -or
            $Context.Target -cne "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" -or $Context.SourceEvidence -cnotmatch '\A[A-F0-9]{64}\z' -or
            !$Context.TargetEvidence -or $ExternalDirectories.Count -gt 16 -or $RecoveryCopies -isnot [Collections.IDictionary] -or
            $RecoveryCopies.psbase.Count -gt 64) { throw 'Cleanup context is unverified.' }
        if ($null -ne $Approval) {
            Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
            if ($Approval.Id -cne $AttemptId) { throw 'Cleanup attempt differs from approval.' }
        }
        $journal = Open-OwnerOperationJournal $Context.Root
        $history = Read-BootstrapApplyJournal $journal $Approval
        $privateRoot = Split-Path $journal.Name -Parent
        foreach ($external in $ExternalDirectories) {
            Assert-OwnerEvidenceText $external
            $null = Get-BootstrapApplyItem $external -Directory
            if ($external -ceq [IO.Path]::GetPathRoot($external)) { throw 'Cleanup requires a dedicated external copy directory.' }
            foreach ($restricted in @($Context.Root,$ownerToolingRoot)) {
                if ($external.Equals($restricted,[StringComparison]::OrdinalIgnoreCase) -or
                    $external.StartsWith($restricted + '\',[StringComparison]::OrdinalIgnoreCase) -or
                    $restricted.StartsWith($external + '\',[StringComparison]::OrdinalIgnoreCase)) { throw 'External search overlaps controlled storage.' }
            }
            if ($external -match '(?:\A|\\)\.git(?:\\|\z)' -or $external -ceq $privateRoot -or
                $privateRoot.StartsWith($external + '\',[StringComparison]::OrdinalIgnoreCase)) { throw 'External search overlaps owner evidence.' }
        }
        $prior = $null
        $diagnosed = ''
        if ($PriorReview -or $DiagnosisDigest) {
            if ($PriorReview.Length -gt 1MB -or $DiagnosisDigest -cnotmatch '\A[A-F0-9]{64}\z' -or
                !$history.Pending -or $history.Operation -cne $procedure -or $history.Id -ceq $AttemptId -or
                $history.OperationReview -cne (Get-OwnerOperationFingerprint $PriorReview)) { throw 'Cleanup diagnosis is unverified.' }
            $prior = Read-OwnerJson $PriorReview
            foreach ($directory in $prior.ExternalDirectories) {
                if ($directory -cnotin $ExternalDirectories) { throw 'Prior cleanup location must be inspected again.' }
            }
            $diagnosed = $history.Id
            if ($prior.Attempt -cne $diagnosed -or $prior.Target -cne $Context.Target -or $prior.Owner -cne $Context.Owner -or
                $prior.Root -cne $Context.Root -or $prior.Revision -cne $Context.Revision -or ($null -ne $Approval -and
                ($Approval.DiagnosedAttempt -cne $diagnosed -or (Read-OwnerReviewTime $Approval.ReviewedAt) -le $history.Time))) {
                throw 'Fresh cleanup diagnosis is required.'
            }
        }
        elseif ($Approval.DiagnosedAttempt -or $Approval.ReviewedAt) { throw 'Unexpected cleanup diagnosis.' }
        $proof = Read-BootstrapSnapshotSourceProof $journal $Context $diagnosed
        $backend = Get-BootstrapCleanupBackend $Context
        $checkout = Get-BootstrapApplyCheckout $Context.Checkout $Context.Revision
        $transport = Connect-Owner
        if ($transport.Owner -ine $Context.Owner) { throw 'Cleanup owner differs from review.' }
        Assert-StateStorageAccount $transport
        $null = Get-OwnerToken $transport 'https://storage.azure.com'
        $transport.ReadOnly = $true
        $transport.InspectionKey = 'bootstrap'
        $remote = Read-BootstrapCleanupState $transport $Context $ExpectedState $proof
        $migrationId = if ($history.VerifiedMigration) { $history.VerifiedMigration.Id } else { 'none' }
        $recoveryId = if ($proof.Recovery) { $proof.Recovery.Id } else { 'none' }
        if ($prior -and ($prior.BackendDigest -cne $backend -or $prior.ApplyId -cne $proof.Id -or
            $prior.MigrationId -cne $migrationId -or $prior.RecoveryId -cne $recoveryId)) { throw 'Prior cleanup proof changed.' }
        $filesToRemove = @{}
        foreach ($record in @(Get-BootstrapCleanupInventory $Files $Context $privateRoot $ExternalDirectories)) {
            $filesToRemove[$record.Path] = @{ Digest = $record.Digest; Provenance = $record.Provenance }
        }
        foreach ($path in $RecoveryCopies.psbase.Keys) {
            if (!$filesToRemove.Contains($path) -or $filesToRemove[$path].Digest -cne $RecoveryCopies[$path]) { throw 'Unreviewed external recovery copy.' }
        }
        $copiesDigest = Get-OwnerOperationFingerprint (ConvertTo-Json -InputObject @($RecoveryCopies.psbase.Keys | Sort-Object -CaseSensitive |
            ForEach-Object { "$_`n$($RecoveryCopies[$_])" }) -Compress)
        $protected = Get-BootstrapCleanupOrder $journal $Context $history $proof $remote $filesToRemove $RecoveryCopies $prior
        if ($null -eq $Approval) {
            if ($Context.Contains('FileInventoryDigest')) { throw 'Cleanup preview requires an unbound context.' }
            $directory = New-SnapshotWorkDirectory $journal @($ownerToolingRoot,$Context.Checkout)
            if ($null -ne $PrivateDirectory) { $PrivateDirectory.Value = $directory }
            $working = Initialize-IsolatedStatePlan $checkout.Root $checkout.Sources $directory $remote $journal
            # Identify installed packages before planning; every file is still digest-bound in the review.
            $installed = @{}
            foreach ($path in Get-BootstrapCleanupPaths $Context.Root $privateRoot $ExternalDirectories) {
                if ($path.StartsWith((Join-Path $directory '.terraform/providers') + '\',[StringComparison]::Ordinal) -and
                    (Test-BootstrapCleanupProviderFile $path)) { $installed[$path] = Get-BootstrapCleanupDigest $path }
            }
            $generated = $null
            $plan = Invoke-IsolatedStatePlan $working $remote $transport {
                Assert-OwnerOperationClearance $Clearance $procedure
                Assert-OwnerOperationClearance $SnapshotClearance 'bootstrap snapshot check'
                Assert-OwnerOperationExclusivity $Exclusivity $procedure $Context $CurrentConversation
                if ((Get-BootstrapCleanupBackend $Context) -cne $backend -or (Read-BootstrapApplyJournal $journal).JournalDigest -cne $history.JournalDigest) {
                    throw 'Cleanup evidence changed during snapshot.'
                }
                $null = Get-BootstrapCleanupInventory $filesToRemove $Context $privateRoot $ExternalDirectories $directory
            } -InspectionFiles ([ref]$generated)
            if (@(Get-BootstrapSnapshotChanges $plan).Count) { throw 'Cleanup requires a clean snapshot.' }
            $reviewedRemote = Read-BootstrapCleanupState $transport $Context $ExpectedState $proof
            if ($remote.HistoryDigest -cne $reviewedRemote.HistoryDigest) { throw 'History changed during cleanup snapshot.' }
            foreach ($name in $working.Digests.psbase.Keys) {
                $generated[(Join-Path $directory $name)] = $working.Digests[$name]
            }
            foreach ($path in $installed.psbase.Keys) { $generated[$path] = $installed[$path] }
            foreach ($path in $generated.psbase.Keys) {
                $filesToRemove[$path] = @{ Digest = $generated[$path]; Provenance = 'This isolated cleanup snapshot check' }
            }
            $inventory = @(Get-BootstrapCleanupInventory $filesToRemove $Context $privateRoot $ExternalDirectories)
            $record = [ordered]@{ Attempt = $AttemptId; Conversation = $CurrentConversation; Context = Get-BootstrapRecoveryContextDigest $Context -ForReview
                Target = $Context.Target; Owner = $Context.Owner; Root = $Context.Root; Revision = $Context.Revision
                ApplyId = $proof.Id; MigrationId = $migrationId; RecoveryId = $recoveryId; JournalDigest = $history.JournalDigest
                BackendDigest = $backend; TargetEvidence = $Context.TargetEvidence; StateDigest = $remote.Digest; HistoryDigest = $remote.HistoryDigest
                Lineage = $remote.State.lineage; Serial = $remote.State.serial; Protected = $protected; Diagnosis = $DiagnosisDigest
                ExternalDirectories = @($ExternalDirectories | Sort-Object -CaseSensitive); Snapshot = $directory; Files = $inventory
                RecoveryCopiesDigest = $copiesDigest; ToolingRevision = $Clearance.ToolingRevision; ReviewedTicks = [DateTimeOffset]::UtcNow.Ticks }
            $recordText = ConvertTo-Json $record -Compress -Depth 8
            $script:bootstrapCleanupReview = $recordText
            if ($null -ne $Evidence) { $Evidence.Value = @{ ReviewDigest = Get-OwnerOperationFingerprint $recordText; Record = $recordText; Files = $inventory } }
            return 'Bootstrap cleanup: verified review. Separate approval required.'
        }

        $recordText = $script:bootstrapCleanupReview
        if (!$recordText -or $Context.FileInventoryDigest -cne (Get-OwnerOperationFingerprint $recordText)) { throw 'A fresh cleanup review is required.' }
        $review = Read-OwnerJson $recordText
        $inventory = @(Get-BootstrapCleanupInventory $filesToRemove $Context $privateRoot $ExternalDirectories)
        if ($review.Attempt -cne $AttemptId -or $review.Conversation -cne $CurrentConversation -or
            $review.Context -cne (Get-BootstrapRecoveryContextDigest $Context -ForReview) -or $review.JournalDigest -cne $history.JournalDigest -or
            $review.BackendDigest -cne $backend -or $review.HistoryDigest -cne $remote.HistoryDigest -or $review.Protected -cne $protected -or
            $review.Diagnosis -cne $DiagnosisDigest -or $review.RecoveryCopiesDigest -cne $copiesDigest -or $review.ToolingRevision -cne $Clearance.ToolingRevision -or
            $review.Lineage -cne $ExpectedState.Lineage -or $review.Serial -ne $ExpectedState.Serial -or
            !(Test-OwnerJsonEqual $review.ExternalDirectories @($ExternalDirectories | Sort-Object -CaseSensitive)) -or
            !(Test-OwnerJsonEqual $review.Files $inventory) -or $review.ReviewedTicks -lt [DateTimeOffset]::UtcNow.AddMinutes(-15).Ticks) {
            throw 'Cleanup approval is stale or differs from the verified review.'
        }
        $scope = Get-OwnerOperationFingerprint $Context.Target.ToUpperInvariant()
        $diagnosis = if ($diagnosed) { " diagnosed:$diagnosed" }
        $claim = "operation state-cleanup $scope $AttemptId $([DateTimeOffset]::UtcNow.Ticks)$diagnosis reviewed:$($Context.FileInventoryDigest)"
        $result = "result succeeded $([DateTimeOffset]::UtcNow.Ticks) cleaned:$($proof.Id) $migrationId $recoveryId $backend"
        Assert-BootstrapApplyJournalCapacity $journal @($claim,$result)
        Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
        $claimed = $true
        Write-BootstrapApplyJournal $journal $claim
        $script:bootstrapCleanupReview = $null
        $pending = Read-BootstrapApplyJournal $journal
        if (!$pending.Pending -or $pending.Id -cne $AttemptId -or $pending.OperationReview -cne $Context.FileInventoryDigest) { throw 'Cleanup claim is unverified.' }
        $primary = Join-Path $Context.Root 'terraform.tfstate'
        # Keep each source binding until its state has been removed, so an interrupted cleanup can revalidate a survivor.
        $ordered = @($inventory | Where-Object { $_.Path -cnotin $primary,$protected -and (Split-Path $_.Path -Leaf) -cne 'inspection-source.json' }) +
            @($inventory | Where-Object { (Split-Path $_.Path -Leaf) -ceq 'inspection-source.json' }) + @($inventory | Where-Object Path -CEQ $primary) +
            @($inventory | Where-Object Path -CEQ $protected)
        foreach ($file in $ordered) {
            Assert-BootstrapApplyShell
            $current = Read-BootstrapCleanupState $transport $Context $ExpectedState $proof
            if ($current.HistoryDigest -cne $remote.HistoryDigest) { throw 'Remote recovery history changed before removal.' }
            if ((Get-BootstrapCleanupBackend $Context) -cne $backend -or (Read-BootstrapApplyJournal $journal).JournalDigest -cne $pending.JournalDigest) {
                throw 'Preserved cleanup evidence changed.'
            }
            $null = Get-BootstrapCleanupInventory $filesToRemove $Context $privateRoot $ExternalDirectories
            Assert-CurrentStateSnapshot $transport $remote
            Assert-OwnerOperationClearance $SnapshotClearance 'bootstrap snapshot check'
            Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
            Remove-BootstrapCleanupFile $file.Path $file.Digest
            $filesToRemove.Remove($file.Path)
        }
        $final = Read-BootstrapCleanupState $transport $Context $ExpectedState $proof
        Assert-CurrentStateSnapshot $transport $final
        $null = Get-BootstrapCleanupInventory @{} $Context $privateRoot $ExternalDirectories
        foreach ($record in $prior.Files) {
            if (Get-BootstrapApplyItem $record.Path -AllowMissing) { throw 'Previously reviewed cleanup file remains.' }
        }
        if ($final.HistoryDigest -cne $remote.HistoryDigest -or (Get-BootstrapCleanupBackend $Context) -cne $backend -or
            (Read-BootstrapApplyJournal $journal).JournalDigest -cne $pending.JournalDigest) { throw 'Cleanup readback differs.' }
        Assert-OwnerOperationClearance $SnapshotClearance 'bootstrap snapshot check'
        Assert-OwnerOperationAuthority $Approval $Clearance $Exclusivity $procedure $Context $CurrentConversation
        Write-BootstrapApplyJournal $journal "result succeeded $([DateTimeOffset]::UtcNow.Ticks) cleaned:$($proof.Id) $migrationId $recoveryId $backend"
        $stored = Read-BootstrapApplyJournal $journal
        if ($stored.Pending -or $stored.VerifiedCleanup.Id -cne $AttemptId -or
            !(Test-OwnerJsonEqual $proof (Read-BootstrapSnapshotSourceProof $journal $Context))) { throw 'Durable cleanup readback differs.' }
        return 'Bootstrap cleanup: verified.'
    }
    catch {
        if ($claimed) { return 'Bootstrap cleanup: unresolved. Stop and diagnose before a fresh review and approval.' }
        return 'Bootstrap cleanup: incomplete verification. No removal started.'
    }
    finally {
        if ($journal) { $journal.Dispose() }
        if ($transport) { $transport.Deadline.Dispose(); $transport.Client.Dispose() }
    }
}
