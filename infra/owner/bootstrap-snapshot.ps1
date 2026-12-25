#Requires -Version 7.4

function Invoke-SnapshotTerraform {
    param([string]$Root, [string[]]$Arguments, [switch]$CaptureOutput)
    $binary = Get-Command terraform -CommandType Application | Select-Object -First 1
    $info = [Diagnostics.ProcessStartInfo]::new($binary.Source)
    $info.WorkingDirectory = $Root
    foreach ($argument in $Arguments) { $info.ArgumentList.Add($argument) }
    $info.Environment['CHECKPOINT_DISABLE'] = '1'
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardInput = $info.RedirectStandardOutput = $info.RedirectStandardError = $true
    $info.StandardOutputEncoding = [Text.UTF8Encoding]::new($false,$true)
    $clock = [Diagnostics.Stopwatch]::StartNew()
    $process = [Diagnostics.Process]::Start($info)
    try {
        $process.StandardInput.Close()
        $errorRead = $process.StandardError.BaseStream.CopyToAsync([IO.Stream]::Null)
        $output = $null
        if ($CaptureOutput) {
            $buffer = [char[]]::new(16MB + 1)
            $outputRead = $process.StandardOutput.ReadBlockAsync($buffer,0,$buffer.Length)
        }
        else { $outputRead = $process.StandardOutput.BaseStream.CopyToAsync([IO.Stream]::Null) }
        $reads = @($outputRead,$errorRead)
        while ($reads.Count) {
            $remaining = [int][Math]::Max(0,600000 - $clock.ElapsedMilliseconds)
            $index = [Threading.Tasks.Task]::WaitAny([Threading.Tasks.Task[]]$reads,$remaining)
            if ($index -lt 0) { throw 'Private Terraform command timed out.' }
            $completed = $reads[$index]
            if (!$completed.IsCompletedSuccessfully) { throw 'Private Terraform output could not be read.' }
            if ($completed -eq $outputRead -and $CaptureOutput) {
                if ($outputRead.Result -eq $buffer.Length) { throw 'Private Terraform output exceeded its bound.' }
                $output = [string]::new($buffer,0,$outputRead.Result).TrimEnd("`r","`n")
            }
            $reads = @($reads | Where-Object { $_ -ne $completed })
        }
        $remaining = [int][Math]::Max(0,600000 - $clock.ElapsedMilliseconds)
        if (!$process.WaitForExit($remaining)) { throw 'Private Terraform command timed out.' }
        return @{ ExitCode = $process.ExitCode; Output = $output }
    }
    finally {
        if (!$process.HasExited) { $process.Kill($true); $null = $process.WaitForExit(5000) }
        $process.Dispose()
    }
}

function Get-SnapshotFileDigest {
    param([string]$Path, [int]$Limit = 16MB)
    $file = Get-BootstrapApplyItem $Path
    Assert-BootstrapApplyPrivatePath $file.FullName
    $stream = [IO.File]::Open($file.FullName,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
    try {
        if ($stream.Length -gt $Limit) { throw 'Private snapshot evidence exceeds its bound.' }
        (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash
    }
    finally { $stream.Dispose() }
}

function Assert-IsolatedSnapshotFiles {
    param([string]$Root, $Digests)
    $null = Get-BootstrapApplyItem $Root -Directory
    Assert-BootstrapApplyPrivatePath $Root
    foreach ($name in $Digests.Keys) {
        if ((Get-SnapshotFileDigest (Join-Path $Root $name)) -cne $Digests[$name]) { throw 'Isolated snapshot inputs changed.' }
    }
    foreach ($item in Get-ChildItem -LiteralPath $Root -Force) {
        if ($item.Name -cnotin $Digests.Keys -and $item.Name -cnotin '.terraform','inspection.tfplan' -and
            $item.Name -cnotmatch '\Aplan-[0-9a-f-]{36}\.json\z') { throw 'Unexpected isolated snapshot artifact.' }
    }
}

function Assert-IsolatedSnapshotBackend {
    param($Working)
    Assert-IsolatedSnapshotFiles $Working.Root $Working.Digests
    Assert-BootstrapWorkspaceMetadata $Working.Root
    if ((Get-SnapshotFileDigest (Join-Path $Working.Root '.terraform/terraform.tfstate') 64KB) -cne $Working.MetadataDigest) {
        throw 'Isolated backend metadata changed.'
    }
}

# Azure refresh returns [] for collections that state holds as null.
function Test-SameButEmptyList {
    param($Before, $After)
    if ($null -eq $Before) { return $null -eq $After -or ($After -is [array] -and !$After.Count) }
    if ($Before -is [array] -and !$Before.Count -and $null -eq $After) { return $true }
    if ($Before -is [Collections.IDictionary]) {
        if ($After -isnot [Collections.IDictionary] -or $Before.psbase.Count -ne $After.psbase.Count) { return $false }
        foreach ($key in $Before.psbase.Keys) {
            if (@($After.psbase.Keys) -cnotcontains $key -or !(Test-SameButEmptyList $Before[$key] $After[$key])) { return $false }
        }
        return $true
    }
    if ($Before -is [array]) {
        if ($After -isnot [array] -or $Before.Count -ne $After.Count) { return $false }
        for ($i = 0; $i -lt $Before.Count; $i++) {
            if (!(Test-SameButEmptyList $Before[$i] $After[$i])) { return $false }
        }
        return $true
    }
    return Test-OwnerJsonEqual $Before $After
}

function Get-BootstrapSnapshotChanges {
    param($Plan)
    $changes = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($item in Get-PlanChangedResource $Plan) { $null = $changes.Add($item) }
    if ($Plan.Contains('resource_drift')) {
        if ($Plan.resource_drift -isnot [array]) { throw 'Incomplete resource drift evidence.' }
        $targets = Get-BootstrapResourceTarget
        $seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
        foreach ($item in $Plan.resource_drift) {
            $actions = $item.change.actions
            if ($item.address -isnot [string] -or ($item.address -cnotin $targets.Keys -and !$changes.Contains($item.address)) -or
                $item.mode -cne 'managed' -or
                !$seen.Add($item.address) -or $item.previous_address -or $item.deposed -or
                $actions -isnot [array] -or $actions.Count -ne 1 -or $actions[0] -cnotin 'update','delete') {
                throw 'Unverified resource drift evidence.'
            }
            if ($actions[0] -ceq 'update' -and $item.change.before -is [Collections.IDictionary] -and
                (Test-SameButEmptyList $item.change.before $item.change.after)) { continue }
            $null = $changes.Add($item.address)
        }
    }
    return $changes
}

function Get-BootstrapAppliedTargetScope {
    param([string]$Owner)
    # Local first apply and later remote applies refer to the same logical foundation target.
    Get-OwnerOperationFingerprint ("$stateOrigin/tfstate-bootstrap/bootstrap.tfstate" + "`n" + $Owner.ToLowerInvariant())
}
