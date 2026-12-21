#Requires -Version 7.4
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/test-build.ps1"

function Start-Run {
    param([string] $Name, [int] $Port)

    $root = Join-Path $temp.FullName $Name
    Copy-Item -LiteralPath $testBin -Destination $root -Recurse
    # Wait on the in-process runner that loads the DLLs, not a build launcher.
    $start = [Diagnostics.ProcessStartInfo]::new('dotnet')
    $start.WorkingDirectory = $root
    $start.RedirectStandardOutput = $true
    $start.RedirectStandardError = $true
    $start.Environment['DENZ_TEST_OVERLAP'] = '1'
    $start.Environment['DENZ_TEST_AZURITE_PORT'] = "$Port"
    foreach ($arg in 'Denz.Api.Tests.dll', '-method', $method, '-failSkips', '-failWarns', '-result-xml', 'result.xml') {
        $start.ArgumentList.Add($arg)
    }
    $process = [Diagnostics.Process]::Start($start)
    $run = @{
        Process = $process
        Output = $process.StandardOutput.ReadToEndAsync()
        Error = $process.StandardError.ReadToEndAsync()
        Name = $Name
        Bin = $root
    }
    $runs.Add($run)
    return $run
}

function Wait-Exit {
    param($Run, [int] $Milliseconds)

    if (!$Run.Process.WaitForExit($Milliseconds)) { throw "$($Run.Name): fixture shutdown timed out." }
    if (![Threading.Tasks.Task]::WaitAll(@($Run.Output, $Run.Error), 5000)) {
        throw "$($Run.Name): child output streams did not close."
    }
}

function Assert-Running {
    param($Run, [string] $Stage)

    if (!$Run.Process.HasExited) { return }
    Wait-Exit $Run 5000
    # Raw child output may contain HTTP or environment details.
    $type = [regex]::Match($Run.Output.Result + $Run.Error.Result, '\b[A-Za-z]+Exception\b').Value
    throw "$($Run.Name): exited during $Stage (exit $($Run.Process.ExitCode); $type)."
}

function Wait-Ready {
    param($Run)

    $time = [Diagnostics.Stopwatch]::StartNew()
    while (!(Test-Path "$($Run.Bin)/ready")) {
        Assert-Running $Run 'table setup'
        if ($time.Elapsed.TotalSeconds -gt 75) { throw "$($Run.Name): timed out waiting for an isolated test table." }
        Start-Sleep -Milliseconds 100
    }
    $port, $table = (Get-Content "$($Run.Bin)/ready" -Raw).Split(' ')
    if ($table -cnotmatch '^denzhealth[0-9a-f]{32}$') { throw 'Invalid table marker.' }
    $Run.Port = [int] $port
    $Run.Table = $table
}

function Resume-Run {
    param($Run, [string[]] $Removed = @())

    $path = "$($Run.Bin)/resume"
    [IO.File]::WriteAllLines("$path.tmp", $Removed)
    [IO.File]::Move("$path.tmp", $path)
}

function Complete-Run {
    param($Run, [string[]] $Removed = @())

    Resume-Run $Run $Removed
    Wait-Exit $Run 20000
    if ($Run.Process.ExitCode) { Assert-Running $Run 'peer verification or teardown' }
    $result = [xml] (Get-Content "$($Run.Bin)/result.xml" -Raw)
    $passed = $result.SelectNodes('//test[@result="Pass"]')
    if ($passed.Count -ne 1 -or $passed[0].name -cne $method) { throw "$($Run.Name): expected one passing overlap test." }
}

function Assert-Stopped {
    param([int] $Port)

    $client = [Net.Sockets.TcpClient]::new()
    try {
        $client.ConnectAsync([Net.IPAddress]::Loopback, $Port).WaitAsync([TimeSpan]::FromSeconds(5)).GetAwaiter().GetResult()
        throw 'An owned Table listener survived fixture teardown.'
    }
    catch [Net.Sockets.SocketException] {
        if ($_.Exception.SocketErrorCode -ne 'ConnectionRefused') { throw }
    }
    finally { $client.Dispose() }
}

function Close-Runs {
    # Let the fixtures dispose in reverse order: peers first, owner last.
    $problems = @()
    for ($i = $runs.Count - 1; $i -ge 0; $i--) {
        $run = $runs[$i]
        try {
            if (!$run.Process.HasExited) {
                if (!(Test-Path "$($run.Bin)/resume")) { Resume-Run $run }
                if (!$run.Process.WaitForExit(10000)) { $run.Process.Kill($true) }
            }
            Wait-Exit $run 5000
        }
        catch { $problems += $run.Name }
        finally { $run.Process.Dispose() }
    }
    if ($problems.Count) { throw "Incomplete shutdown: $($problems -join ', ')." }
    for ($attempt = 1; $attempt -le 20; $attempt++) {
        try { [IO.Directory]::Delete($temp.FullName, $true); return }
        catch [IO.IOException], [UnauthorizedAccessException] {
            if ($attempt -eq 20) { throw 'Temporary test output remained locked after shutdown.' }
            Start-Sleep -Milliseconds 250
        }
    }
}

$method = 'Denz.Api.Tests.Health.TableStorageProbeTests.MissingEntityIsAvailable'
$temp = [IO.Directory]::CreateTempSubdirectory('denz-overlap-')
$runs = [Collections.Generic.List[object]]::new()
$table = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
$failure = $null
try {
    $source = Join-Path $temp.FullName 'source'
    Copy-IsolatedBackend $source
    & dotnet build $source --warnaserror -p:RestoreLockedMode=true *> $null
    if ($LASTEXITCODE) { throw "Isolated test build failed (exit $LASTEXITCODE)." }
    $testBin = "$source/tests/Denz.Api.Tests/bin/Debug/net10.0"
    $table.Start()
    foreach ($name in 'owner', 'other') {
        $run = Start-Run $name $table.LocalEndpoint.Port
        $accept = $table.AcceptTcpClientAsync()
        $time = [Diagnostics.Stopwatch]::StartNew()
        while (!$accept.IsCompleted) {
            Assert-Running $run 'unsigned discovery'
            if ($time.Elapsed.TotalSeconds -gt 15) { throw "${name}: expected unsigned discovery." }
            Start-Sleep -Milliseconds 50
        }
        $client = $accept.GetAwaiter().GetResult()
        try {
            $stream = $client.GetStream()
            $stream.ReadTimeout = 5000
            $reader = [IO.StreamReader]::new($stream)
            if ($reader.ReadLine() -cne 'GET /devstoreaccount1/Tables HTTP/1.1') { throw 'Unexpected discovery request.' }
            while ($header = $reader.ReadLine()) {
                if ($header -match 'authorization|cookie|x-ms-') { throw 'Credential sent to an unknown listener.' }
            }
            # A TCP listener and even a matching Server header are insufficient.
            $stream.Write([Text.Encoding]::ASCII.GetBytes("HTTP/1.1 403 Forbidden`r`nServer: Azurite-Table/3.38.0`r`nContent-Length: 0`r`n`r`n"))
        }
        finally { $client.Dispose() }
    }
    $owner, $other = $runs
    Wait-Ready $owner
    Wait-Ready $other
    if ($owner.Port -eq $other.Port -or $table.LocalEndpoint.Port -in $owner.Port, $other.Port -or
        $owner.Table -eq $other.Table -or $table.Pending()) { throw 'Conflicting ports were used or fixtures shared owned data.' }
    Complete-Run $other
    Assert-Stopped $other.Port
    Write-Output 'Passed: occupied injected port, unsigned discovery only, concurrent private ports and isolated teardown.'

    # From the two later runs the first emulator is external. Its own test stays
    # alive and checks that both peers deleted only their own tables.
    $first = Start-Run 'first' $owner.Port
    $last = Start-Run 'last' $owner.Port
    Wait-Ready $first
    Wait-Ready $last
    if ($first.Port -ne $owner.Port -or $last.Port -ne $owner.Port -or
        @($owner.Table, $first.Table, $last.Table | Sort-Object -Unique).Count -ne 3) {
        throw 'External Azurite was not reused with three distinct tables.'
    }
    Complete-Run $first
    Complete-Run $last @($first.Table)
    Complete-Run $owner @($first.Table, $last.Table)
    Assert-Stopped $owner.Port
    Write-Output 'Passed: both peers reused external Azurite, removed only their own tables and left the owner healthy.'
}
catch {
    $failure = $_
    throw
}
finally {
    try {
        $table.Stop()
        Close-Runs
    }
    catch {
        if (!$failure) { throw }
        Write-Warning "Secondary cleanup failure in $($temp.Name): $($_.Exception.GetType().Name)"
    }
}
