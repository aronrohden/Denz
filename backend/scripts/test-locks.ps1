#Requires -Version 7.4
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$backend = (Resolve-Path "$PSScriptRoot/..").Path
$worker = 'worker-extensions/packages.lock.json'
$app = 'src/Denz.Api'
$revision = 'a' * 64

function Copy-BackendSource {
    param([string] $Root)

    $sources = Get-ChildItem $backend -File -Recurse -Include *.cs,*.csproj,*.slnx,Directory.Build.*,packages.lock.json,host.json,*.html
    foreach ($file in @($sources) + @(Get-ChildItem "$backend/contracts" -File -Recurse)) {
        $relative = [IO.Path]::GetRelativePath($backend, $file.FullName)
        if ($relative -match '(^|[\\/])(bin|obj)[\\/]') { continue }
        $destination = Join-Path $Root $relative
        [void] [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($destination))
        $file.CopyTo($destination) | Out-Null
    }
}

function Test-ProductionPackage {
    $temp = [IO.Directory]::CreateTempSubdirectory('denz-package-')
    $root = $temp.FullName
    try {
        Copy-BackendSource $root
        [void] [IO.Directory]::CreateDirectory("$root/scripts")
        Copy-Item "$PSScriptRoot/publish-dev.ps1" "$root/scripts/"
        . "$root/scripts/publish-dev.ps1"
        $head = & git rev-parse --verify HEAD 2>$null
        if ($LASTEXITCODE -or $head -cnotmatch '\A(?:[a-f0-9]{40}|[a-f0-9]{64})\z') { throw 'Missing checkout revision.' }
        [IO.File]::WriteAllText("$root/$app/local.settings.json", '{"Values":{"PrivateSetting":"fixture-private"}}')
        Invoke-BackendBuild $root $head
        $zip = [IO.Compression.ZipFile]::OpenRead("$root/package.zip")
        try {
            foreach ($entry in 'host.json', 'Denz.Api.dll', '.azurefunctions/Microsoft.Azure.Functions.Worker.Extensions.dll') {
                if (!$zip.GetEntry($entry).Length) { throw "Missing ZIP entry: $entry." }
            }
            if ($zip.Entries.FullName -match '(^|[\\/])local\.settings\.json$') { throw 'Developer settings in ZIP.' }
            [IO.Compression.ZipFileExtensions]::ExtractToFile($zip.GetEntry('Denz.Api.dll'), "$root/extracted.dll")
            $version = [Diagnostics.FileVersionInfo]::GetVersionInfo("$root/extracted.dll").ProductVersion
            if (![StringComparer]::Ordinal.Equals($version, $head)) { throw 'Wrong packaged revision.' }
        }
        finally { $zip.Dispose() }
        Write-Output 'Passed: production ZIP contains the checkout SHA and worker, excludes synthetic local settings'
    }
    finally { $temp.Delete($true) }
}

function Test-CleanGraph {
    param([string] $Command, [string] $Case)

    $temp = [IO.Directory]::CreateTempSubdirectory('denz-lock-')
    $root = $temp.FullName
    try {
        Copy-BackendSource $root
        $target = if ($Command -eq 'publish') { "$root/$app" } else { $root }
        $options = @('--warnaserror')
        if ($Command -eq 'test') { $options += @('--filter', 'FullyQualifiedName~HealthFunctionTests') }
        if ($Command -eq 'publish') { $options += @('-o', "$root/package", "-p:SourceRevisionId=$revision") }

        $expected = switch ($Case) {
            'reviewed' { '' }
            'missing worker' {
                Remove-Item "$root/$worker"
                'Missing reviewed WorkerExtensions'
            }
            'wrong worker' {
                Copy-Item "$root/$app/packages.lock.json" "$root/$worker" -Force
                'WorkerExtensions.csproj.*NU1004'
            }
            'app drift' {
                $project = "$root/$app/Denz.Api.csproj"
                $xml = [xml] (Get-Content $project -Raw)
                $xml.Project.ItemGroup.PackageReference[0].Version = '0.0.1'
                $xml.Save($project)
                'Denz.Api.csproj.*NU1004'
            }
            'forced restore' {
                $options += '-p:RestoreForceEvaluate=true'
                'requires locked restore'
            }
        }
        $before = Get-ChildItem $root -Recurse -Filter packages.lock.json | Get-FileHash
        $diagnostic = @{ Matched = $false }
        & dotnet $Command $target @options 2>&1 | ForEach-Object {
            if ($expected -and "$_" -match $expected) { $diagnostic.Matched = $true }
        }
        if (($expected -and ($LASTEXITCODE -eq 0 -or !$diagnostic.Matched)) -or
            (!$expected -and $LASTEXITCODE -ne 0)) {
            throw "$Command ($Case) gave an unexpected result (exit $LASTEXITCODE)."
        }
        foreach ($lock in $before) {
            if ((Get-FileHash $lock.Path).Hash -cne $lock.Hash) { throw "$Command rewrote a reviewed lock." }
        }
        if ($Case -eq 'missing worker' -and (Test-Path "$root/$worker")) { throw 'Missing lock was regenerated.' }
        if (!$expected) {
            $assets = @(Get-ChildItem "$root/$app/obj" -Recurse -Filter project.assets.json |
                Where-Object FullName -Match '[\\/]WorkerExtensions[\\/]')
            if ($assets.Count -ne 1) { throw 'Expected one generated worker restore.' }
            $graph = Get-Content $assets[0] -Raw | ConvertFrom-Json -AsHashtable
            $settings = $graph.project.restore.restoreLockProperties
            if ($settings.restoreLockedMode -ne $true -or $settings.nuGetLockFilePath -ne (Resolve-Path "$root/$worker").Path) {
                throw 'The nested restore did not use the reviewed worker lock in locked mode.'
            }
            if ($Command -eq 'publish' -and (
                [Diagnostics.FileVersionInfo]::GetVersionInfo("$root/package/Denz.Api.dll").ProductVersion -cne $revision -or
                !(Test-Path "$root/package/.azurefunctions/Microsoft.Azure.Functions.Worker.Extensions.dll") -or
                (Test-Path "$root/package/local.settings.json"))) {
                throw 'Invalid published SHA or worker package.'
            }
        }
        Write-Output "Passed: clean $Command ($Case)"
    }
    finally { $temp.Delete($true) }
}

if ($MyInvocation.InvocationName -eq '.') { return }

Test-ProductionPackage
foreach ($command in 'build', 'test', 'publish') {
    foreach ($case in 'reviewed', 'missing worker', 'wrong worker', 'app drift', 'forced restore') {
        Test-CleanGraph $command $case
    }
}

$scan = & trivy fs --scanners vuln --list-all-pkgs --format json --skip-dirs '**/obj' --skip-dirs '**/bin' `
    --severity HIGH,CRITICAL --ignore-unfixed --exit-code 1 $backend | ConvertFrom-Json
if ($LASTEXITCODE) { throw 'Backend Trivy scan failed.' }
foreach ($path in "$app/packages.lock.json", 'tools/Denz.AccountTool/packages.lock.json',
    'tests/Denz.Api.Tests/packages.lock.json', $worker) {
    $result = @($scan.Results | Where-Object { $_.Target -ceq $path -and $_.Type -eq 'nuget' })
    if ($result.Count -ne 1) { throw "Trivy did not discover $path." }
    $lock = Get-Content "$backend/$path" -Raw | ConvertFrom-Json -AsHashtable
    $detected = $result[0].Packages | ForEach-Object { "$($_.Name)@$($_.Version)" }
    foreach ($framework in $lock.dependencies.Values) {
        foreach ($name in $framework.Keys) {
            if ($framework[$name].type -eq 'Project') { continue }
            if ("$name@$($framework[$name].resolved)" -notin $detected) { throw "Missing $name in Trivy result for $path." }
        }
    }
    Write-Output "Passed: Trivy discovered $path ($($detected.Count) packages)"
}
