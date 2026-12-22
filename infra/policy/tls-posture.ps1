#Requires -Version 5.1

function Get-TransportOption {
    param([string] $Url, [string] $Version, [switch] $Storage)

    $options = @('--disable', '--silent', '--show-error', '--verbose', '--stderr', '-', '--noproxy', '*',
        '--http1.1', '--max-time', '12', '--connect-timeout', '5', '--max-filesize', '65536')
    if ($Storage) {
        # HEAD reads container metadata and never requests the owner's package contents.
        $options += @('--head', '--header', 'x-ms-version: 2023-11-03')
    }
    if ($Version) {
        $options += @('--proto', '=https', "--tlsv$Version")
        if ($Version -in '1.0', '1.1') {
            $options += @('--tls-max', $Version, '--ciphers', 'DEFAULT:@SECLEVEL=0')
        }
    }
    else { $options += @('--proto', '=http') }
    $sink = if ($env:OS -eq 'Windows_NT') { 'NUL' } else { '/dev/null' }
    return $options + @('--output', $sink, '--write-out', '\nRESULT %{http_code} %{size_download} %header{x-ms-error-code}\n', '--', $Url)
}

function Invoke-TransportProbe {
    param([string] $Url, [string] $Version, [switch] $Storage)

    $curl = (Get-Command curl -CommandType Application | Select-Object -First 1).Source
    $options = Get-TransportOption $Url $Version -Storage:$Storage
    # PowerShell on Linux expands an unquoted '*' (--noproxy '*') against the current directory,
    # so run from an empty directory where it matches nothing.
    $empty = Join-Path ([IO.Path]::GetTempPath()) "denz-tls-$([guid]::NewGuid())"
    New-Item -ItemType Directory -Path $empty | Out-Null
    Push-Location -LiteralPath $empty
    try {
        $trace = @(& $curl @options 2>&1)
        $exit = $LASTEXITCODE
    }
    finally {
        Pop-Location
        Remove-Item -LiteralPath $empty -Recurse -Force -ErrorAction SilentlyContinue
    }
    return @{ Exit = $exit; Lines = $trace }
}

function Read-TransportEvidence {
    param([string] $Url, [string] $Version, [switch] $Storage)

    $probe = Invoke-TransportProbe $Url $Version -Storage:$Storage
    $results = @($probe.Lines -cmatch '^RESULT ')
    if ($results.Count -ne 1 -or $results[0] -cnotmatch '^RESULT ([0-9]{3}) ([0-9]+) ([a-zA-Z]*)$') {
        throw 'Missing transport evidence.'
    }
    $code = [int] $Matches[1]
    $bytes = [long] $Matches[2]
    $errorCode = $Matches[3]
    if ($Storage -and $bytes -ne 0) { throw 'Unexpected storage data.' }
    if ($Version -in '1.0', '1.1') {
        # OpenSSL-backed curl distinguishes an outbound offer from a received fatal
        # alert. A local protocol error can produce the same curl exit code.
        $offer = '^\* TLSv' + [regex]::Escape($Version) + ' \(OUT\), TLS handshake, Client hello \(1\):$'
        $alert = '^\* TLSv1\.[0-3] \(IN\), TLS alert, (protocol version \(582\)|handshake failure \(552\)):$'
        $hello = @($probe.Lines -cmatch $offer)
        $peer = @($probe.Lines -cmatch $alert)
        if ($hello.Count -ne 1) { throw 'Legacy TLS client capability unverified.' }
        if ($probe.Exit -eq 35 -and $code -eq 0 -and $bytes -eq 0 -and $peer.Count -eq 1 -and
            [Array]::IndexOf($probe.Lines, $hello[0]) -lt [Array]::IndexOf($probe.Lines, $peer[0])) { return }
        if ($Storage -and $probe.Exit -eq 0 -and $code -eq 400 -and $errorCode -ceq 'TlsVersionNotPermitted') { return }
        throw 'Legacy TLS rejection unverified.'
    }
    if ($probe.Exit -ne 0) { throw 'Transport control failed.' }
    if (!$Version) {
        if (!$Storage -or $code -ne 400 -or $errorCode -cne 'AccountRequiresHttps') { throw 'HTTP refusal unverified.' }
    }
    elseif ($Storage) {
        if ($code -notin 401, 403, 409 -or $errorCode -cnotin 'NoAuthenticationInformation', 'PublicAccessNotPermitted') {
            throw 'Modern storage HTTPS control failed.'
        }
    }
    elseif ($code -ne 200) { throw 'Modern backend HTTPS control failed.' }
}

function Assert-TransportPosture {
    param([uri] $Url, [switch] $Storage)

    if ($Url.Scheme -ne 'https' -or !$Url.IsDefaultPort -or $Url.UserInfo -or $Url.Fragment) { throw 'Invalid probe origin.' }
    foreach ($version in '1.2', '1.0', '1.1') {
        Read-TransportEvidence $Url.AbsoluteUri $version -Storage:$Storage
    }
    if ($Storage) {
        Read-TransportEvidence ('http://' + $Url.AbsoluteUri.Substring(8)) '' -Storage
    }
}
