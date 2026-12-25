#Requires -Version 7.4
$ErrorActionPreference = 'Stop'

function Copy-IsolatedBackend {
    param([string] $Destination)

    $backend = (Resolve-Path "$PSScriptRoot/..").Path
    $sources = Get-ChildItem $backend -Recurse -File -Include *.cs,*.csproj,*.slnx,Directory.Build.*,packages.lock.json,host.json,local.settings.sample.json,*.html
    foreach ($file in @($sources) + @(Get-ChildItem "$backend/contracts" -Recurse -File)) {
        $relative = [IO.Path]::GetRelativePath($backend, $file.FullName)
        if ($relative -match '(^|[\\/])(bin|obj)[\\/]') { continue }
        $path = Join-Path $Destination $relative
        [void] [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($path))
        $file.CopyTo($path) | Out-Null
    }
}

if ($MyInvocation.InvocationName -eq '.') { return }

$temp = [IO.Directory]::CreateTempSubdirectory('denz-build-')
try {
    $root = $temp.FullName
    Copy-IsolatedBackend $root
    $app = "$root/src/Denz.Api"
    $tests = "$root/tests/Denz.Api.Tests/bin/Debug/net10.0"
    $sample = Get-Content "$app/local.settings.sample.json" -Raw | ConvertFrom-Json -AsHashtable
    if ($sample.IsEncrypted -ne $false -or $sample.Count -ne 2 -or $sample.Values.Count -ne 5 -or
        $sample.Values.Privacy__ContactEmail -cne 'privacy@example.com' -or
        $sample.Values.AzureWebJobsStorage -cne 'UseDevelopmentStorage=true' -or
        $sample.Values.DenzStorage -cne 'UseDevelopmentStorage=true' -or
        $sample.Values.AZURE_FUNCTIONS_ENVIRONMENT -cne 'Development' -or
        $sample.Values.FUNCTIONS_WORKER_RUNTIME -cne 'dotnet-isolated') {
        throw 'Expected only isolated worker, local emulator and placeholder page settings.'
    }
    Copy-Item "$app/local.settings.sample.json" "$app/local.settings.json"
    & dotnet build $root --warnaserror -p:RestoreLockedMode=true
    if ($LASTEXITCODE -or [Diagnostics.FileVersionInfo]::GetVersionInfo("$tests/Denz.Api.dll").ProductVersion -cne 'dev') {
        throw 'Expected a clean, locked local build reporting dev.'
    }
    foreach ($case in 'local', 'published-dev', 'revision') {
        $version = if ($case -eq 'revision') { '0123456789abcdef' * 4 } else { 'dev' }
        if ($case -ne 'local') {
            $options = @()
            if ($version -ne 'dev') { $options += "-p:SourceRevisionId=$version" }
            $out = "$root/$case"
            & dotnet publish $app -c Release -o $out --warnaserror -p:RestoreLockedMode=true @options
            if ($LASTEXITCODE -or (Test-Path "$out/local.settings.json") -or
                !(Test-Path "$out/.azurefunctions/Microsoft.Azure.Functions.Worker.Extensions.dll") -or
                [Diagnostics.FileVersionInfo]::GetVersionInfo("$out/Denz.Api.dll").ProductVersion -cne $version) {
                throw "Invalid isolated publish: $case."
            }
            Copy-Item "$out/Denz.Api.dll" $tests -Force
        }
        & dotnet test $root --no-build --filter 'FullyQualifiedName~BuiltAssemblyEnforcesLocalBoundaryAndReportsExactVersion|FullyQualifiedName~HostedManagedIdentity' `
            --environment "DENZ_TEST_VERSION=$version" `
            -- RunConfiguration.TreatNoTestsAsError=true
        if ($LASTEXITCODE) { throw "Storage boundary or health version failure: $case." }
        Write-Output "Passed: $case assembly, exact version, both health responses and emulator boundary."
    }
}
finally { $temp.Delete($true) }
