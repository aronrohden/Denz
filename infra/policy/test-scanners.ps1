#requires -Version 7.4
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$repo = (Resolve-Path "$PSScriptRoot/../..").Path
$temp = [IO.Directory]::CreateTempSubdirectory('denz-scan-')

try {
    $fixture = Join-Path $temp.FullName 'storage.tf'
    @'
resource "azurerm_storage_account" "fixture" {
  name                     = "stdenzfixturedevswc"
  resource_group_name      = "rg-denz-dev-swc"
  location                 = "swedencentral"
  account_tier             = "Standard"
  account_replication_type = "LRS"
  https_traffic_only_enabled = false
  min_tls_version = "TLS1_0"
}
'@ | Set-Content -LiteralPath $fixture
    # An unformatted but syntactically valid source must fail the exact CI check.
    $format = & terraform "-chdir=$($temp.FullName)" fmt -check -recursive
    if ($LASTEXITCODE -eq 0 -or $format -notcontains 'storage.tf') { throw 'Formatting gate did not name the unformatted file.' }
    Write-Output 'Passed: formatting gate names storage.tf.'

    # Test both entry points with an actual high-severity storage finding.
    foreach ($mode in 'config', 'fs') {
        $argsForScan = @('--config', "$repo/trivy.yaml", '--severity', 'HIGH,CRITICAL', '--exit-code', '1',
            '--misconfig-scanners', 'terraform', '--tf-vars', "$repo/infra/env/dev.tfvars", '--format', 'json', '--quiet')
        if ($mode -eq 'fs') { $argsForScan += @('--scanners', 'misconfig') }
        $json = & trivy $mode @argsForScan $temp.FullName
        if ($LASTEXITCODE -ne 1) { throw "$mode failed to refuse the insecure fixture." }
        $findings = @((($json -join "`n") | ConvertFrom-Json).Results.Misconfigurations)
        foreach ($id in 'AZU-0008', 'AZU-0011', 'AZU-0012') {
            if ($id -notin $findings.ID -and "AVD-$id" -notin $findings.AVDID) {
                throw "$mode did not report the expected storage finding $id."
            }
        }
        Write-Output "Passed: $mode reports AVD-AZU-0012 on an unapproved account."
    }
} finally {
    $temp.Delete($true)
}
