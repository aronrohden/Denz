#Requires -Version 7.4
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/test-locks.ps1"
. "$PSScriptRoot/update-openapi.ps1"

function Test-LockDiagnostic {
    function dotnet {
        $global:LASTEXITCODE = 1
        Write-Output ('::error::fixture-private' * 10000)
        Write-Error 'fixture-private' -ErrorAction Continue
    }
    $message = ''
    $log = [Collections.Generic.List[string]]::new()
    try { Test-CleanGraph build reviewed *>&1 | ForEach-Object { $log.Add("$_") } }
    catch { $message = $_.Exception.Message }
    if ($log.Count -or $message -cne 'build (reviewed) gave an unexpected result (exit 1).') {
        throw 'Lock verification exposed build diagnostics or missed the failure.'
    }
    Write-Output 'Passed: private build output, bounded exit diagnostic'
}

function Test-HostDiagnostic {
    $script = '[Console]::Write("fixture-private" * 100000); [Console]::Error.Write("::error::fixture-private" * 100000); exit 17'
    $fixture = Invoke-FixtureProcess -File (Get-Process -Id $PID).Path -Directory $PSScriptRoot `
        -Arguments @('-NoProfile', '-NonInteractive', '-Command', $script) -Settings @{}
    try {
        if (!$fixture.Process.WaitForExit(20000) -or $fixture.Process.ExitCode -ne 17) {
            throw 'Failed to exercise noisy host failure.'
        }
    }
    finally { $log = @(Close-FixtureProcess $fixture *>&1) }
    if ($log.Count -or $fixture.Stdout.Result -is [string] -or $fixture.Stderr.Result -is [string]) {
        throw 'Host failure retained or exposed raw diagnostics.'
    }
    Write-Output 'Passed: high-volume host stdout and stderr drained privately'
}

Test-LockDiagnostic
Test-HostDiagnostic
