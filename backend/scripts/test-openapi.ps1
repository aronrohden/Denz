#Requires -Version 7.4
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/update-openapi.ps1"

# D8 owner approval covers this exact extension version and the ASP.NET Core host.
$package = 'Microsoft.Azure.Functions.Worker.Extensions.OpenApi'
$references = ([xml] (Get-Content $project -Raw)).Project.ItemGroup.PackageReference
$extension = @($references | Where-Object Include -CEQ $package)
if ($extension.Count -ne 1 -or $extension[0].Version -cne '1.6.0') { throw 'Unexpected OpenAPI extension reference.' }
foreach ($directory in 'src/Denz.Api', 'tests/Denz.Api.Tests') {
    $lock = Get-Content "$PSScriptRoot/../$directory/packages.lock.json" -Raw | ConvertFrom-Json -AsHashtable
    if ($lock.dependencies.'net10.0'[$package].resolved -cne '1.6.0') { throw 'Unexpected locked OpenAPI extension.' }
}
Write-Output 'Passed: D8 OpenAPI extension 1.6.0 in the app and both lock graphs.'

$json = Get-Content "$PSScriptRoot/../openapi/denz-api.json" -Raw
Assert-HealthContract (ConvertFrom-Json $json -AsHashtable)
Write-Output 'Passed: committed anonymous health operation and both response schemas.'

function Test-InvalidContract {
    param([string] $Case, [scriptblock] $Change, [string] $Expected)

    $doc = ConvertFrom-Json $json -AsHashtable
    & $Change $doc.paths.'/api/health'.get
    $message = ''
    try { Assert-HealthContract $doc }
    catch { $message = $_.Exception.Message }
    if (!$message.StartsWith($Expected, [StringComparison]::Ordinal)) { throw "Unexpected contract verdict: $Case." }
    Write-Output "Passed: rejected $Case"
}

Test-InvalidContract 'missing GET' { $doc.paths.'/api/health'.Remove('get') } 'The generated OpenAPI'
Test-InvalidContract 'global authentication' { $doc.security = @(@{ token = @() }) } 'GET /api/health must not require'
Test-InvalidContract 'operation authentication' { param($operation) $operation.security = @(@{ token = @() }) } 'GET /api/health must not require'
foreach ($code in '200', '503') {
    $prefix = "GET /api/health HTTP $code must"
    Test-InvalidContract "missing $code" { param($operation) $operation.responses.Remove($code) } $prefix
    Test-InvalidContract "missing $code JSON" { param($operation) $operation.responses[$code].content.Remove('application/json') } $prefix
    Test-InvalidContract "unresolved $code schema" {
        param($operation)
        $operation.responses[$code].content.'application/json'.schema.'$ref' = '#/components/schemas/absent'
    } $prefix
    Test-InvalidContract "nullable $code response object" {
        param($operation)
        $name = "nullableHealthResponse$code"
        $schema = ConvertFrom-Json (ConvertTo-Json $doc.components.schemas.healthResponse -Depth 10) -AsHashtable
        $schema.nullable = $true
        # Only the response under test resolves to the nullable component.
        $doc.components.schemas[$name] = $schema
        $operation.responses[$code].content.'application/json'.schema.'$ref' = "#/components/schemas/$name"
    } "$prefix not allow a null response body."
    foreach ($field in 'status', 'storage', 'version') {
        Test-InvalidContract "$code non-string $field" {
            param($operation)
            $schema = ConvertFrom-Json (ConvertTo-Json $doc.components.schemas.healthResponse -Depth 10) -AsHashtable
            $schema.properties[$field].type = 'integer'
            $operation.responses[$code].content.'application/json'.schema = $schema
        } $prefix
        Test-InvalidContract "$code optional $field" {
            param($operation)
            $schema = ConvertFrom-Json (ConvertTo-Json $doc.components.schemas.healthResponse -Depth 10) -AsHashtable
            $schema.required = @($schema.required -cne $field)
            $operation.responses[$code].content.'application/json'.schema = $schema
        } $prefix
    }
}
