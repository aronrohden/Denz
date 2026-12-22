#Requires -Version 7.4
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/tls-posture.ps1"

function Test-Transport {
    param([bool] $Blob, [string] $Protocol, [string] $Case, [bool] $ShouldPass = $false)

    $target = if ($Blob) { 'https://storage.invalid/container?restype=container' } else { 'https://app.invalid/api/health' }
    $calls = [Collections.Generic.List[string]]::new()
    function Invoke-TransportProbe {
        param($Url, $Version, [switch] $Storage)

        $calls.Add("$Version $Url")
        if ($Storage.IsPresent -ne $Blob) { throw 'Wrong service.' }
        $hello = "* TLSv$Version (OUT), TLS handshake, Client hello (1):"
        $alert = '* TLSv1.0 (IN), TLS alert, protocol version (582):'
        if ($Version -eq $Protocol) {
            switch ($Case) {
                'local' { return @{ Exit = 35; Lines = @('no protocols available', 'RESULT 000 0 ') } }
                'network' { return @{ Exit = 6; Lines = @('could not resolve host', 'RESULT 000 0 ') } }
                'no offer' { return @{ Exit = 35; Lines = @($alert, 'RESULT 000 0 ') } }
                'wrong offer' { return @{ Exit = 35; Lines = @('* TLSv1.2 (OUT), TLS handshake, Client hello (1):', $alert, 'RESULT 000 0 ') } }
                'local alert' { return @{ Exit = 35; Lines = @($hello, $alert.Replace('(IN)', '(OUT)'), 'RESULT 000 0 ') } }
                'connection reset' { return @{ Exit = 35; Lines = @($hello, 'connection reset', 'RESULT 000 0 ') } }
                'missing result' { return @{ Exit = 35; Lines = @($hello, $alert) } }
                'generic denial' { return @{ Exit = 0; Lines = @($hello, 'RESULT 403 0 AuthorizationFailure') } }
                'wrong code' { return @{ Exit = 0; Lines = @($hello, 'RESULT 400 0 Other') } }
                'storage rejection' { return @{ Exit = 0; Lines = @($hello, 'RESULT 400 0 TlsVersionNotPermitted') } }
                'storage leak' { return @{ Exit = 0; Lines = @($hello, 'RESULT 400 1 TlsVersionNotPermitted') } }
                'HTTP leak' { return @{ Exit = 0; Lines = @('RESULT 400 5 AccountRequiresHttps') } }
                'served' { return @{ Exit = 0; Lines = @($hello, 'RESULT 200 0 ') } }
            }
        }
        if (!$Version) { return @{ Exit = 0; Lines = @('RESULT 400 0 AccountRequiresHttps') } }
        if ($Version -eq '1.2') {
            $result = if ($Blob) { 'RESULT 401 0 NoAuthenticationInformation' } else { 'RESULT 200 155 ' }
            return @{ Exit = 0; Lines = @($result) }
        }
        return @{ Exit = 35; Lines = @($hello, $alert, 'RESULT 000 0 ') }
    }
    $passed = $true
    try { Assert-TransportPosture $target -Storage:$Blob }
    catch { $passed = $false }
    $actual = $calls -join ','
    $expected = "1.2 $target,1.0 $target,1.1 $target"
    if ($Blob) { $expected += ', ' + $target.Replace('https:', 'http:') }
    if ($passed -ne $ShouldPass -or ($passed -and $actual -cne $expected) -or
        (!$passed -and !$calls[-1].StartsWith("$Protocol "))) {
        throw "Incorrect transport evidence verdict: blob=$Blob $Protocol $Case"
    }
    Write-Output "Passed: blob=$Blob $Protocol $Case"
}

foreach ($blob in $true, $false) {
    foreach ($version in '1.0', '1.1', '1.2') {
        $options = Get-TransportOption 'https://fixture.invalid/' $version -Storage:$blob
        if ($options[0] -ne '--disable' -or $options[-1] -ne 'https://fixture.invalid/' -or
            '--location' -in $options -or '--insecure' -in $options -or '--user' -in $options -or
            ('--head' -in $options) -ne $blob -or "--tlsv$version" -notin $options -or
            ($version -ne '1.2' -and ($options -join ' ') -notlike "*--tls-max $version --ciphers DEFAULT:@SECLEVEL=0*")) {
            throw 'Unexpected transport flags.'
        }
        Write-Output "Passed: blob=$blob TLS $version client options"
    }
    Test-Transport $blob '1.2' 'modern control and peer rejection' $true
    Test-Transport $blob '1.2' 'network'
    foreach ($protocol in '1.0', '1.1') {
        foreach ($case in 'local', 'network', 'no offer', 'wrong offer', 'local alert', 'connection reset',
            'missing result', 'generic denial', 'wrong code', 'storage leak', 'served') {
            Test-Transport $blob $protocol $case
        }
        Test-Transport $blob $protocol 'storage rejection' $blob
    }
}
foreach ($case in 'HTTP leak', 'wrong code', 'generic denial', 'served') { Test-Transport $true '' $case }

function Test-CurlResolution {
    $root = Join-Path ([IO.Path]::GetTempPath()) "denz-curl-$([guid]::NewGuid())"
    $path = $env:PATH
    try {
        $windows = $env:OS -eq 'Windows_NT'
        foreach ($name in 'first', 'second') {
            $dir = Join-Path $root $name
            New-Item -ItemType Directory -Path $dir | Out-Null
            if ($windows) {
                [IO.File]::WriteAllText((Join-Path $dir 'curl.cmd'), "@echo off`r`necho FAKE-$name`r`necho RESULT 200 0`r`n")
            }
            else {
                $file = Join-Path $dir 'curl'
                [IO.File]::WriteAllText($file, "#!/bin/sh`necho FAKE-$name`necho ""ARGS=$#""`necho 'RESULT 200 0 '`n")
                & chmod +x $file
            }
        }
        $sep = [IO.Path]::PathSeparator
        $env:PATH = (Join-Path $root 'first') + $sep + (Join-Path $root 'second') + $sep + $path
        if (@(Get-Command curl -CommandType Application -All).Count -lt 2) { throw 'The fixture must expose two curl commands.' }
        $crowded = Join-Path $root 'crowded'
        New-Item -ItemType Directory -Path $crowded | Out-Null
        foreach ($name in 'a', 'b', 'c') { [IO.File]::WriteAllText((Join-Path $crowded $name), '') }
        Push-Location -LiteralPath $crowded
        try { $probe = Invoke-TransportProbe 'https://app.invalid/api/health' '' }
        finally { Pop-Location }
        if (!$windows) {
            $expected = (Get-TransportOption 'https://app.invalid/api/health' '').Count
            if (@($probe.Lines -ceq "ARGS=$expected").Count -ne 1) {
                throw 'A bare * must reach curl literally, not expand to the files in the working directory.'
            }
        }
        if ($probe.Exit -ne 0 -or @($probe.Lines -cmatch 'FAKE-first').Count -ne 1 -or @($probe.Lines -cmatch 'FAKE-second').Count -ne 0) {
            throw 'The first curl on PATH must run once when several are present.'
        }
    }
    finally {
        $env:PATH = $path
        Remove-Item -LiteralPath $root -Recurse -Force -ErrorAction SilentlyContinue
    }
    Write-Output 'Passed: the first curl on PATH is used when several are present'
}
Test-CurlResolution