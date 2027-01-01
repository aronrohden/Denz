#Requires -Version 7.4
# infra/apply-dev.ps1 with stand-ins for Azure, disposable Git clones, and pinned Terraform with built-in resources and local state.
. "$PSScriptRoot/../apply-dev.ps1"
function Send-OwnerRequest { throw 'External request in fixture.' }
$devRepository = $devPrivateDirectory = $null
$realDevTerraform = ${function:Invoke-DevTerraform}
$realDevOriginCheck = ${function:Test-DenzOrigin}
$productionDevRoots = $devRoots

$fixtureMain = @'
resource "terraform_data" "group" {
  input = "one"
}
'@
$fixtureResources = @'
resource "terraform_data" "group" {
  input = "one"
}
resource "terraform_data" "account" {
  triggers_replace = "one"
}
resource "terraform_data" "old" {
  input = "old"
}
'@
$fixtureChangedResources = @'
resource "terraform_data" "group" {
  input = "two"
}
resource "terraform_data" "account" {
  triggers_replace = "two"
}
resource "terraform_data" "added" {
  input = "added"
}
'@

function Assert-Fixture {
    param($Condition, [string]$Message)
    if (!$Condition) { throw $Message }
}

function Add-FixtureDevCommit {
    param([string]$Repository, [string]$Path, [string]$Content)
    $file = Join-Path $Repository $Path
    $null = [IO.Directory]::CreateDirectory((Split-Path $file -Parent))
    [IO.File]::WriteAllText($file,$Content)
    $null = Invoke-FixtureGit $Repository add --all
    $null = Invoke-FixtureGit $Repository commit --quiet -m "Synthetic $Path"
}

$fixtureCompute = "variable `"env`" {}`n"
$fixtureComputeResource = "${fixtureCompute}resource `"terraform_data`" `"function`" {`n  input = var.env`n}`n"

function New-FixtureDevClone {
    param([string]$Directory, [string]$Main, [string]$Compute = $fixtureCompute)
    $origin = Join-Path $Directory 'origin'
    $statePath = Join-Path $Directory 'foundation.tfstate'
    $computeStatePath = Join-Path $Directory 'compute.tfstate'
    $null = & git init --quiet -b main $origin 2>$null
    $files = [ordered]@{
        '.gitignore' = ".terraform/`n*.tfstate`n*.tfstate.*`n*.tfplan`n*_override.tf`n"
        'infra/bootstrap/backend.tf' = "terraform {`n  backend `"local`" {`n    path = `"$($statePath.Replace('\','/'))`"`n  }`n}`n"
        'infra/bootstrap/main.tf' = $Main
        'infra/bootstrap/.terraform.lock.hcl' = "# synthetic`n"
        'infra/env/dev.tfvars' = "env = `"dev`"`n"
        'infra/env/dev.backend.hcl' = "path = `"$($computeStatePath.Replace('\','/'))`"`n"
        'infra/backend.tf' = "terraform {`n  backend `"local`" {}`n}`n"
        'infra/function.tf' = $Compute
        'infra/.terraform.lock.hcl' = "# synthetic`n"
        'backend/scripts/publish-dev.ps1' = "# synthetic`n"
    }
    foreach ($name in $files.Keys) {
        $file = Join-Path $origin $name
        $null = [IO.Directory]::CreateDirectory((Split-Path $file -Parent))
        [IO.File]::WriteAllText($file,$files[$name])
    }
    $null = Invoke-FixtureGit $origin add --all
    $null = Invoke-FixtureGit $origin commit --quiet -m 'Synthetic main'
    $clone = Join-Path $Directory 'clone'
    $null = & git clone --quiet -c core.autocrlf=false -- $origin $clone 2>$null
    if ($LASTEXITCODE) { throw 'Synthetic clone failed.' }
    $null = Invoke-FixtureGit $clone checkout --quiet -b feature
    return @{ Origin = $origin; Clone = $clone; Root = (Join-Path $clone 'infra/bootstrap'); State = $statePath; File = 'infra/bootstrap/main.tf'
        Compute = @{ Clone = $clone; Root = (Join-Path $clone 'infra'); State = $computeStatePath; File = 'infra/function.tf' } }
}

function Get-FixtureDevState {
    param([string]$Lineage = $foundationStateLineage)
    @{ version = 4; terraform_version = '1.14.9'; serial = 1; lineage = $Lineage; outputs = @{}; check_results = $null
        resources = @(@{ mode = 'data'; type = 'azurerm_client_config'; name = 'owner'; instances = @(@{ attributes = @{ id = 'fixture'; object_id = $owner } }) }) }
}

function Set-FixtureDevMain {
    param($Dev, [string]$Main)
    Add-FixtureDevCommit $Dev.Clone $Dev.File $Main
}

# Changes the same state from a second working directory, as a deployment or another PC would.
function Invoke-FixtureOutsideApply {
    param($Dev, [string]$Directory, [string]$Main)
    $other = (New-Item -ItemType Directory (Join-Path $Directory 'other-pc')).FullName
    foreach ($name in 'backend.tf','.terraform.lock.hcl') { [IO.File]::Copy((Join-Path $Dev.Root $name),(Join-Path $other $name)) }
    [IO.File]::WriteAllText((Join-Path $other 'main.tf'),$Main)
    foreach ($arguments in @('init','-input=false'),@('apply','-input=false','-auto-approve')) {
        $result = & $realDevTerraform $other $arguments
        if ($result.ExitCode) { throw "Outside apply failed: $($result.Errors)" }
    }
}

function Get-FixtureStateDigest {
    param($Dev)
    if (!(Test-Path -LiteralPath $Dev.State)) { return 'absent' }
    return (Get-FileHash -LiteralPath $Dev.State).Hash
}

function Get-FixtureStateResource {
    param($Dev)
    if (!(Test-Path -LiteralPath $Dev.State)) { return }
    $resources = (Get-Content -LiteralPath $Dev.State -Raw | ConvertFrom-Json).resources
    @($resources | Where-Object { $_.instances.Count } | ForEach-Object { "$($_.type).$($_.name)" } | Sort-Object)
}

function Get-FixturePlanFile {
    Get-ChildItem -LiteralPath $devPrivateDirectory -Recurse -File -ErrorAction SilentlyContinue |
        Where-Object Name -In 'plan.tfplan','plan.json','plan.txt','source.txt','confirm.tfplan','confirm.json'
}

function Invoke-FixtureDevRun {
    $code = -1
    $lines = @(Invoke-DevApply ([ref]$code) @args *>&1 | ForEach-Object { "$_" })
    return @{ Code = $code; Output = ($lines -join "`n") }
}

# On Linux the change comes from a program outside .NET, which no file hold of the command can bind.
function Set-FixtureChangedPlan {
    param([string]$Plan, [string]$Change)
    if ($IsLinux) {
        $command = switch ($Change) {
            'altered' { 'printf x >> "$1"' }
            'replaced' { 'printf "another plan" > "$1.new" && mv "$1.new" "$1"' }
            'removed' { 'rm "$1"' }
        }
        & sh -c $command sh $Plan
        if ($LASTEXITCODE) { throw 'The plan was not changed.' }
        return
    }
    switch ($Change) {
        'altered' { [IO.File]::AppendAllText($Plan,'x') }
        'replaced' { [IO.File]::WriteAllText($Plan,'another plan') }
        'removed' { [IO.File]::Delete($Plan) }
    }
}

# Runs a case in a fresh clone. The functions below are the only Azure and console the command sees.
function Invoke-FixtureDev {
    param([scriptblock]$Check, [string]$Main = $fixtureMain, [string]$Compute = $fixtureCompute)
    $dir = [IO.Directory]::CreateTempSubdirectory('denz-apply-dev-')
    try {
        $dev = New-FixtureDevClone $dir.FullName $Main $Compute
        $devRepository = $dev.Clone
        $devPrivateDirectory = Join-Path $dir.FullName 'private'
        $azure = @{ State = (Get-FixtureDevState); Body = $null; Status = 200; Lease = 'available'
            Compute = @{ State = (Get-FixtureDevState '61f2964d-e334-507d-aafb-a55e5ac02c45'); Body = $null; Status = 200; Lease = 'available' }
            Requests = [Collections.Generic.List[string]]::new() }
        $console = @{ Answer = 'yes'; Hook = $null; Prompts = [Collections.Generic.List[string]]::new() }
        $calls = [Collections.Generic.List[string]]::new()
        # The command's expected backends, pointed at the local state files that stand in for Azure.
        $devRoots = [ordered]@{}
        foreach ($name in $productionDevRoots.Keys) { $devRoots[$name] = $productionDevRoots[$name].Clone() }
        $devRoots.foundation.Backend = @{ type = 'local'; config = @{ path = $dev.State.Replace('\','/') } }
        $devRoots.compute.Backend = @{ type = 'local'; config = @{ path = $dev.Compute.State.Replace('\','/') } }
        function Test-DenzOrigin {
            param([string]$Url)
            return [IO.Path]::GetFullPath($Url) -iin $dev.Origin,"$($dev.Origin)-absent"
        }
        function Invoke-DevTerraform {
            param([string]$Directory, [string[]]$Arguments, [string]$DataDirectory, [switch]$Live)
            $calls.Add($Arguments[0])
            & $realDevTerraform $Directory $Arguments $DataDirectory -Live:$Live
        }
        function Connect-Owner {
            $transport = Get-FixtureOwnerTransport $owner
            $transport['https://storage.azure.com'] = 'fixture-token'
            return $transport
        }
        function Send-OwnerRequest {
            param($Transport, $Url, $Method = 'GET', [switch]$Anonymous, [switch]$StateBytes, $Headers, $Body)
            if (!$Transport.ReadOnly -or $Method -cnotin 'GET','HEAD' -or $Anonymous -or $Headers -or $Body) { throw 'Unexpected transport action.' }
            $azure.Requests.Add("$Method $Url")
            $version = '2026-12-21T12:00:00.0000000Z'
            $key = $Transport.InspectionKey
            $blob = if ($key -ceq 'dev') { $azure.Compute } else { $azure }
            if ($Url -like '*comp=list*') {
                return @{ Status = 200; Body = "<EnumerationResults><Blobs><Blob><Name>$key.tfstate</Name><VersionId>$version</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob></Blobs><NextMarker /></EnumerationResults>" }
            }
            if ($Url -cne "$stateOrigin/tfstate-$key/$key.tfstate") { throw 'Unexpected state target.' }
            if ($blob.Status -ne 200) { return @{ Status = $blob.Status; Body = '' } }
            $text = if ($null -ne $blob.Body) { $blob.Body } else { ConvertTo-Json $blob.State -Depth 10 -Compress }
            $bytes = [Text.Encoding]::UTF8.GetBytes($text)
            $reply = @{ Status = 200; Length = [long]$bytes.Length; ETag = '"stable"'; 'x-ms-version-id' = $version
                'x-ms-lease-status' = $(if ($blob.Lease -ceq 'leased') { 'locked' } else { 'unlocked' }); 'x-ms-lease-state' = $blob.Lease }
            if ($Method -ceq 'GET') { $reply.Bytes = $bytes }
            return $reply
        }
        function Read-Host {
            param($Prompt)
            $console.Prompts.Add($Prompt)
            if ($console.Hook) { $null = & $console.Hook }
            return $console.Answer
        }
        . $Check
    }
    finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
}

Test-Case 'apply dev applies from a clone that never applied, then has nothing to change' {
    Invoke-FixtureDev {
        $run = Invoke-FixtureDevRun
        Assert-Fixture ($run.Code -eq 0 -and $console.Prompts.Count -eq 1) "Not applied: $($run.Output)"
        Assert-Fixture ((Get-FixtureStateResource $dev) -join ',' -ceq 'terraform_data.group') 'State lacks the change.'
        Assert-Fixture ($run.Output -clike '*A second plan confirms that nothing is left to change.*') "Not confirmed: $($run.Output)"
        Assert-Fixture (($calls -join ',') -ceq 'version,init,plan,show,show,apply,plan,init,plan' -and
            $run.Output -clike '*compute: no changes.*') "Unexpected Terraform calls: $calls"
        $commit = Invoke-FixtureGit $dev.Clone rev-parse HEAD
        Assert-Fixture ($run.Output -clike "*foundation plan from branch feature, commit $commit*") "Source not shown: $($run.Output)"
        Assert-Fixture ($run.Output -cmatch 'add\s+terraform_data\.group' -and
            $run.Output -clike '*Plan: 1 to add, 0 to change, 0 to replace, 0 to delete.*' -and
            $run.Output -cnotmatch 'change\s+outputs') "Plan not summarised: $($run.Output)"
        Assert-Fixture (!(Get-FixturePlanFile)) 'Plan files remain.'

        $before = Get-FixtureStateDigest $dev
        $calls.Clear()
        $console.Prompts.Clear()
        $again = Invoke-FixtureDevRun
        Assert-Fixture ($again.Code -eq 0 -and $again.Output -clike '*foundation: no changes.*') "Unexpected result: $($again.Output)"
        Assert-Fixture (!$console.Prompts.Count -and 'apply' -cnotin $calls) 'A plan without changes asked or applied.'
        Assert-Fixture ((Get-FixtureStateDigest $dev) -ceq $before) 'State changed.'
        Assert-Fixture (!(Get-FixturePlanFile)) 'Plan files remain.'
    }
}

Test-Case 'apply dev names the changes that remain after the apply' {
    Invoke-FixtureDev -Main "resource `"terraform_data`" `"clock`" {`n  input = timestamp()`n}`n" {
        $run = Invoke-FixtureDevRun
        Assert-Fixture ($run.Code -eq 0 -and $run.Output -cmatch 'Warning: these changes remain:\n\s+change\s+terraform_data\.clock') `
            "Remaining changes not named: $($run.Output)"
        Assert-Fixture (!(Get-FixturePlanFile)) 'Plan files remain.'
    }
}

foreach ($answer in 'no','','y','YES','delete','no answer') {
    Test-Case "apply dev declined with answer '$answer' applies nothing" {
        Invoke-FixtureDev {
            $console.Answer = $answer
            if ($answer -ceq 'no answer') { $console.Hook = { throw 'No console.' } }
            $run = Invoke-FixtureDevRun
            Assert-Fixture ($run.Code -eq 1 -and $console.Prompts.Count -eq 1 -and 'apply' -cnotin $calls) "Applied or not asked: $($run.Output)"
            Assert-Fixture ((Get-FixtureStateDigest $dev) -ceq 'absent') 'State changed.'
            Assert-Fixture (!(Get-FixturePlanFile)) 'The plan was not removed.'
        }
    }
}

Test-Case 'apply dev refuses a plan made before the state changed' {
    Invoke-FixtureDev {
        $console.Hook = {
            Invoke-FixtureOutsideApply $dev (Split-Path $dev.Clone -Parent) "resource `"terraform_data`" `"elsewhere`" {}`n"
            $console.After = Get-FixtureStateDigest $dev
        }
        $run = Invoke-FixtureDevRun
        Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike '*Saved plan is stale*') "Outdated plan not refused: $($run.Output)"
        Assert-Fixture ((Get-FixtureStateDigest $dev) -ceq $console.After) 'The refused apply changed state.'
        Assert-Fixture ((Get-FixtureStateResource $dev) -join ',' -ceq 'terraform_data.elsewhere') 'The outdated plan was applied.'
    }
}

Test-Case 'apply dev refuses a second use of the same plan' {
    Invoke-FixtureDev {
        $console.Hook = {
            $console.Plan = Join-Path $devPrivateDirectory 'foundation/plan.tfplan'
            $console.Digest = (Get-FileHash -LiteralPath $console.Plan).Hash
            [IO.File]::Copy($console.Plan,"$($dev.State).plan-copy")
        }
        $run = Invoke-FixtureDevRun
        Assert-Fixture ($run.Code -eq 0) "Not applied: $($run.Output)"
        $data = Join-Path $devPrivateDirectory 'foundation/data'
        $before = Get-FixtureStateDigest $dev
        $refusal = ''
        try { $null = Invoke-DevSavedPlan $dev.Root $data $console.Plan $console.Digest }
        catch { $refusal = $_.Exception.Message }
        Assert-Fixture ($refusal -ceq 'The plan is gone. Nothing was applied.') "The used plan is still available: $refusal"
        [IO.File]::Copy("$($dev.State).plan-copy",$console.Plan)
        $second = Invoke-DevSavedPlan $dev.Root $data $console.Plan $console.Digest
        Assert-Fixture ($second.ExitCode -eq 1 -and $second.Errors -clike '*Saved plan is stale*') "Second use not refused: $($second.Errors)"
        Assert-Fixture ((Get-FixtureStateDigest $dev) -ceq $before) 'The second use changed state.'
    }
}

foreach ($change in 'altered','replaced','removed') {
    Test-Case "apply dev refuses a plan file that was $change after it was shown" {
        Invoke-FixtureDev {
            $console.Hook = { Set-FixtureChangedPlan (Join-Path $devPrivateDirectory 'foundation/plan.tfplan') $change }
            $run = Invoke-FixtureDevRun
            $expected = if ($change -ceq 'removed') { 'The plan is gone.' } else { 'The plan file differs from the one shown.' }
            Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike "*Stopped: $expected Nothing was applied.*") "Not refused: $($run.Output)"
            Assert-Fixture ('apply' -cnotin $calls -and (Get-FixtureStateDigest $dev) -ceq 'absent') 'Something was applied.'
            Assert-Fixture (!(Get-FixturePlanFile)) 'Plan files remain.'
        }
    }
}

# The export of a valid bootstrap change with one value broken, checked by the real policy.
function Get-FixtureDevPolicyExport {
    param([string]$Violation)
    $plan = ConvertFrom-Json (Get-FixtureSnapshotExport 'drift') -AsHashtable -Depth 100
    $address,$break = switch ($Violation) {
        'none' { 'azurerm_resource_group.shared', { } }
        'insecure setting' {
            'azapi_resource.state', { param($values)
                $values.type = 'Microsoft.Storage/storageAccounts@2025-06-01'
                $values.body.properties.allowSharedKeyAccess = $true
            }
        }
        'forbidden type' { 'azapi_resource.health', { param($values) $values.type = 'Microsoft.Insights/components@2020-02-02' } }
        'unknown type' { 'azapi_resource.health', { param($values) $values.type = 'Microsoft.Compute/virtualMachines@2025-04-01' } }
        'wrong name' { 'azurerm_resource_group.shared', { param($values) $values.name = 'rg-other' } }
        'wrong tag' { 'azurerm_resource_group.shared', { param($values) $values.tags.env = 'prod' } }
        'wrong region' { 'azurerm_resource_group.shared', { param($values) $values.location = 'westeurope' } }
    }
    # The policy requires the planned and prior values to agree with the changes.
    foreach ($resource in $plan.resource_changes) {
        if ($resource.address -ceq $address) { & $break $resource.change.before; & $break $resource.change.after }
    }
    foreach ($resource in @($plan.planned_values.root_module.resources) + @($plan.prior_state.values.root_module.resources)) {
        if ($resource.address -ceq $address) { & $break $resource.values }
    }
    return ConvertTo-Json $plan -Depth 30 -Compress
}

# Stands in for Terraform where a case needs Azure resource types, which built-in resources cannot produce.
function Invoke-FixtureDevTerraform {
    param([string]$Directory, [string[]]$Arguments, [string]$DataDirectory, [string]$Export)
    $result = @{ ExitCode = 0; Output = ''; Errors = '' }
    switch ($Arguments[0]) {
        'init' {
            $root = $devRoots.Values | Where-Object { (Join-Path $devRepository $_.Directory) -ceq $Directory }
            $null = [IO.Directory]::CreateDirectory($DataDirectory)
            [IO.File]::WriteAllText((Join-Path $DataDirectory 'terraform.tfstate'),(ConvertTo-Json @{ backend = $root.Backend } -Depth 5))
        }
        'version' { $result.Output = '{"terraform_version":"1.14.9"}' }
        'plan' {
            $result.ExitCode = 2
            [IO.File]::WriteAllText($Arguments[-1].Substring(5),'synthetic plan')
        }
        'show' { $result.Output = if ($Arguments[1] -ceq '-json') { $Export } else { 'synthetic plan text' } }
    }
    return $result
}

$policyViolations = [ordered]@{
    'insecure setting' = 'azapi_resource.state: ARM storage control allowSharedKeyAccess'
    'forbidden type' = 'azapi_resource.health: forbidden monitoring resource type.'
    'unknown type' = 'azapi_resource.health: top-level Azure resource type is missing from the CAF policy catalog.'
    'wrong name' = 'azurerm_resource_group.shared: resource name does not match'
    'wrong tag' = "azurerm_resource_group.shared: required tag 'env' is missing or incorrect."
    'wrong region' = 'azurerm_resource_group.shared: location must be swedencentral.'
    'none' = ''
}
foreach ($violation in $policyViolations.Keys) {
    Test-Case "apply dev policy check: $violation" {
        Invoke-FixtureDev {
            $export = Get-FixtureDevPolicyExport $violation
            function Invoke-DevTerraform {
                param([string]$Directory, [string[]]$Arguments, [string]$DataDirectory)
                $calls.Add($Arguments[0])
                Invoke-FixtureDevTerraform $Directory $Arguments $DataDirectory $export
            }
            $console.Answer = 'no'
            $run = Invoke-FixtureDevRun
            if ($violation -ceq 'none') {
                Assert-Fixture ($console.Prompts.Count -eq 1) "The valid plan was not offered: $($run.Output)"
            }
            else {
                Assert-Fixture ($run.Code -eq 1 -and $run.Output.Contains($policyViolations[$violation]) -and
                    $run.Output -clike '*The plan breaks the infrastructure policy. No apply is offered.*') "Violation not named: $($run.Output)"
                Assert-Fixture (!$console.Prompts.Count -and 'apply' -cnotin $calls) 'An apply was offered.'
            }
            Assert-Fixture (!(Get-FixturePlanFile)) 'Plan files remain.'
        }
    }
}

foreach ($when in 'planning','applying') {
    Test-Case "apply dev stops while the state is in use when $when" {
        Invoke-FixtureDev {
            if ($when -ceq 'planning') { $azure.Lease = 'leased' }
            else { $console.Hook = { $azure.Lease = 'leased' } }
            $run = Invoke-FixtureDevRun
            Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike '*Stopped: The bootstrap state is in use*') "Lock not reported: $($run.Output)"
            Assert-Fixture ('apply' -cnotin $calls -and ($when -ceq 'applying' -or 'init' -cnotin $calls)) "Terraform went on: $calls"
            Assert-Fixture ((Get-FixtureStateDigest $dev) -ceq 'absent') 'State changed.'
            Assert-Fixture (!(Get-FixturePlanFile)) 'Plan files remain.'
        }
    }
}

foreach ($answer in 'yes','delete') {
    Test-Case "apply dev plan with deletions answered '$answer'" {
        Invoke-FixtureDev -Main $fixtureResources {
            $null = Invoke-FixtureDevRun
            Set-FixtureDevMain $dev $fixtureChangedResources
            $before = Get-FixtureStateDigest $dev
            $console.Prompts.Clear()
            $console.Answer = $answer
            $run = Invoke-FixtureDevRun
            foreach ($line in 'add\s+terraform_data\.added','change\s+terraform_data\.group','replace\s+terraform_data\.account','delete\s+terraform_data\.old') {
                Assert-Fixture ($run.Output -cmatch $line) "Change not listed ($line): $($run.Output)"
            }
            Assert-Fixture ($run.Output -clike '*Plan: 1 to add, 1 to change, 1 to replace, 1 to delete.*') "Wrong totals: $($run.Output)"
            Assert-Fixture ($run.Output -cmatch 'will be deleted or replaced:\n\s+replace\s+terraform_data\.account\n\s+delete\s+terraform_data\.old(\n|$)') `
                "Deletions not named: $($run.Output)"
            Assert-Fixture ($console.Prompts.Count -eq 1 -and $console.Prompts[0] -clike 'Type delete *') "Wrong question: $($console.Prompts)"
            if ($answer -ceq 'yes') {
                Assert-Fixture ($run.Code -eq 1 -and (Get-FixtureStateDigest $dev) -ceq $before) 'An ordinary yes applied deletions.'
            }
            else {
                Assert-Fixture ($run.Code -eq 0 -and
                    (Get-FixtureStateResource $dev) -join ',' -ceq 'terraform_data.account,terraform_data.added,terraform_data.group') `
                    "Deletions not applied: $($run.Output)"
            }
            Assert-Fixture (!(Get-FixturePlanFile)) 'Plan files remain.'
        }
    }
}

$protectedMain = @'
resource "terraform_data" "storage" {
  triggers_replace = "one"
  lifecycle {
    prevent_destroy = true
  }
}
'@
Test-Case 'apply dev offers nothing when a resource with prevent_destroy would be replaced' {
    Invoke-FixtureDev -Main $protectedMain {
        $null = Invoke-FixtureDevRun
        Set-FixtureDevMain $dev ($protectedMain.Replace('"one"','"two"'))
        $before = Get-FixtureStateDigest $dev
        $console.Prompts.Clear()
        $console.Answer = 'delete'
        $run = Invoke-FixtureDevRun
        Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike '*Instance cannot be destroyed*' -and
            $run.Output -clike '*Planning failed. No apply is offered.*') "Planning did not fail: $($run.Output)"
        Assert-Fixture (!$console.Prompts.Count -and (Get-FixtureStateDigest $dev) -ceq $before) 'An apply was offered.'
    }
}

foreach ($address in 'azapi_resource.state','azapi_resource.state_container["tfstate-dev"]','azapi_resource.external_tenant') {
    Test-Case "apply dev offers nothing when $address would be deleted with its protection" {
        Invoke-FixtureDev {
            $export = ConvertFrom-Json (Get-FixtureSnapshotExport 'drift') -AsHashtable -Depth 100
            foreach ($resource in $export.resource_changes) {
                if ($resource.address -ceq $address) { $resource.change.actions = @('delete'); $resource.change.after = $null }
            }
            $export.planned_values.root_module.resources = @($export.planned_values.root_module.resources | Where-Object address -CNE $address)
            $export = ConvertTo-Json $export -Depth 30 -Compress
            function Invoke-DevTerraform {
                param([string]$Directory, [string[]]$Arguments, [string]$DataDirectory)
                $calls.Add($Arguments[0])
                Invoke-FixtureDevTerraform $Directory $Arguments $DataDirectory $export
            }
            $console.Answer = 'delete'
            $run = Invoke-FixtureDevRun
            Assert-Fixture ($run.Code -eq 1 -and $run.Output.Contains("would move, delete or replace protected resources: $address. No apply is offered.")) `
                "Not refused: $($run.Output)"
            Assert-Fixture (!$console.Prompts.Count -and 'apply' -cnotin $calls) 'An apply was offered.'
        }
    }
}

foreach ($root in 'foundation','compute') {
Test-Case "apply dev continues after a partial failure of $root" {
    Invoke-FixtureDev {
        $target = if ($root -ceq 'compute') { $dev.Compute } else { $dev }
        $allow = Join-Path (Split-Path $dev.Clone -Parent) 'allow'
        Set-FixtureDevMain $target @"
resource "terraform_data" "first" {}
resource "terraform_data" "second" {
  input = "second"
  lifecycle {
    precondition {
      condition     = fileexists("$($allow.Replace('\','/'))") || terraform_data.first.id == ""
      error_message = "synthetic failure of the second resource"
    }
  }
}
"@
        $run = Invoke-FixtureDevRun -Root $root
        Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike '*synthetic failure of the second resource*' -and
            $run.Output -clike "*$root apply failed. What was achieved is kept.*") "Error not shown: $($run.Output)"
        Assert-Fixture ((Get-FixtureStateResource $target) -join ',' -ceq 'terraform_data.first') 'The first resource was not kept.'
        Assert-Fixture (!(Get-FixturePlanFile)) 'Plan files remain.'

        [IO.File]::WriteAllText($allow,'')
        $console.Prompts.Clear()
        $again = Invoke-FixtureDevRun -Root $root
        Assert-Fixture ($again.Code -eq 0 -and $console.Prompts.Count -eq 1 -and $again.Output -cmatch 'add\s+terraform_data\.second' -and
            $again.Output -cnotmatch 'terraform_data\.first' -and
            $again.Output -clike '*Plan: 1 to add, 0 to change, 0 to replace, 0 to delete.*') "Not only the remainder: $($again.Output)"
        Assert-Fixture ((Get-FixtureStateResource $target) -join ',' -ceq 'terraform_data.first,terraform_data.second') 'Not completed.'
    }
}
}

foreach ($root in 'foundation','compute') {
Test-Case "apply dev warns about unsaved $root state and plans nothing until it is restored" {
    Invoke-FixtureDev -Compute $fixtureComputeResource {
        $target = if ($root -ceq 'compute') { $dev.Compute } else { $dev }
        $null = Invoke-FixtureDevRun
        $changed = if ($root -ceq 'compute') { $fixtureComputeResource.Replace('var.env','"${var.env}-two"') } else { $fixtureMain.Replace('"one"','"two"') }
        Set-FixtureDevMain $target $changed
        # Terraform cannot write its backup over a directory, so the state cannot be saved.
        $console.Hook = {
            [IO.File]::Delete("$($target.State).backup")
            $null = [IO.Directory]::CreateDirectory("$($target.State).backup")
        }
        $run = Invoke-FixtureDevRun -Root $root
        $errored = Join-Path $target.Root 'errored.tfstate'
        Assert-Fixture ($run.Code -eq 1 -and (Test-Path -LiteralPath $errored) -and $run.Output -clike '*Failed to save state*' -and
            $run.Output.Contains("WARNING: Terraform could not save the state to Azure. Unsaved state is in $errored.")) "No warning: $($run.Output)"
        $unsaved = (Get-FileHash -LiteralPath $errored).Hash
        $calls.Clear()
        $console.Prompts.Clear()
        $again = Invoke-FixtureDevRun -Root $root
        Assert-Fixture ($again.Code -eq 1 -and $again.Output.Contains("Stopped: Unsaved state exists: $errored.") -and
            $again.Output -clike '*One-off state restore*') "Planned over unsaved state: $($again.Output)"
        Assert-Fixture (($calls -join ',') -ceq 'version' -and !$console.Prompts.Count) "Terraform went on: $calls"
        Assert-Fixture ((Get-FileHash -LiteralPath $errored).Hash -ceq $unsaved) 'The unsaved state changed.'
    }
}
}

Test-Case 'apply dev plans a branch that contains all infrastructure changes of main' {
    Invoke-FixtureDev {
        Add-FixtureDevCommit $dev.Origin 'infra/owner/notes.ps1' '# main only'
        Add-FixtureDevCommit $dev.Origin 'infra/README.md' 'main only'
        Set-FixtureDevMain $dev ($fixtureMain.Replace('"one"','"branch"'))
        $commit = Invoke-FixtureGit $dev.Clone rev-parse HEAD
        $console.Answer = 'no'
        $run = Invoke-FixtureDevRun
        Assert-Fixture ($console.Prompts.Count -eq 1 -and $run.Output -clike "*from branch feature, commit $commit*") "Not planned: $($run.Output)"
    }
}

$sourceCases = @{
    'modified file' = 'Commit or remove these changes under infra/ first:*infra/bootstrap/main.tf*'
    'untracked file' = 'Commit or remove these changes under infra/ first:*infra/new.tf*'
    'ignored override' = 'Commit or remove these changes under infra/ first:*infra/bootstrap/extra_override.tf*'
    'ignored compute override' = 'Commit or remove these changes under infra/ first:*infra/extra_override.tf*'
    'hidden edit' = 'Commit or remove these changes under infra/ first:*infra/bootstrap/main.tf*'
    'main changed compute' = 'main has infrastructure changes that this branch lacks.*git merge origin/main*'
    'main changed foundation' = 'main has infrastructure changes that this branch lacks.*git merge origin/main*'
    'main changed environment' = 'main has infrastructure changes that this branch lacks.*git merge origin/main*'
    'origin unreachable' = 'Cannot fetch main from origin.*'
    'modified publish script' = 'Commit or remove these changes under infra/ first:*backend/scripts/publish-dev.ps1*'
    'main changed policy' = 'main has infrastructure changes that this branch lacks.*'
    'main changed compute lock' = 'main has infrastructure changes that this branch lacks.*'
    'foreign origin' = 'origin is not the Denz repository*'
}
foreach ($scenario in $sourceCases.Keys) {
    Test-Case "apply dev source check: $scenario" {
        Invoke-FixtureDev {
            $main = Join-Path $dev.Root 'main.tf'
            switch ($scenario) {
                'modified file' { [IO.File]::AppendAllText($main,"# local`n") }
                'untracked file' { [IO.File]::WriteAllText((Join-Path $dev.Clone 'infra/new.tf'),'') }
                'ignored override' { [IO.File]::WriteAllText((Join-Path $dev.Root 'extra_override.tf'),'') }
                'ignored compute override' { [IO.File]::WriteAllText((Join-Path $dev.Compute.Root 'extra_override.tf'),'') }
                'hidden edit' {
                    $null = Invoke-FixtureGit $dev.Clone update-index --skip-worktree infra/bootstrap/main.tf
                    [IO.File]::AppendAllText($main,"# local`n")
                }
                'main changed compute' { Add-FixtureDevCommit $dev.Origin 'infra/function.tf' "# main`n" }
                'main changed foundation' { Add-FixtureDevCommit $dev.Origin 'infra/bootstrap/main.tf' "# main`n" }
                'main changed environment' { Add-FixtureDevCommit $dev.Origin 'infra/env/dev.tfvars' "# main`n" }
                'origin unreachable' { $null = Invoke-FixtureGit $dev.Clone remote set-url origin "$($dev.Origin)-absent" }
                'modified publish script' { [IO.File]::AppendAllText((Join-Path $dev.Clone 'backend/scripts/publish-dev.ps1'),"# local`n") }
                'main changed policy' { Add-FixtureDevCommit $dev.Origin 'infra/policy/plan-check.ps1' "# main`n" }
                'main changed compute lock' { Add-FixtureDevCommit $dev.Origin 'infra/.terraform.lock.hcl' "# main`n" }
                'foreign origin' {
                    ${function:Test-DenzOrigin} = $realDevOriginCheck
                    $null = Invoke-FixtureGit $dev.Clone remote set-url origin 'https://github.com/someone/Denz.git'
                }
            }
            $run = Invoke-FixtureDevRun
            Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike "Stopped: $($sourceCases[$scenario])") "Source accepted: $($run.Output)"
            Assert-Fixture (($calls -join ',') -ceq 'version' -and !$azure.Requests.Count -and !$console.Prompts.Count) "Went on: $calls"
        }
    }
}

$identityCases = @{
    'signed out' = 'Sign-in not verified: Cannot identify account.*'
    'wrong tenant' = 'Sign-in not verified: Wrong Azure context.*'
    'wrong subscription' = 'Sign-in not verified: Wrong Azure context.*'
    'service principal' = 'Sign-in not verified: Wrong Azure context.*'
    'another user' = 'The signed-in user is not the owner of the dev foundation.'
    'wrong terraform version' = 'Terraform 1.14.9 is required.'
    'authentication override' = 'Unsafe authentication or tooling overrides.'
    'variable override' = 'Unsafe authentication or tooling overrides.'
    'terraform CLI configuration' = 'Unverified Terraform CLI configuration.'
    'Git override' = 'Unverified shell overrides.'
}
foreach ($scenario in $identityCases.Keys) {
    Test-Case "apply dev tools and sign-in check: $scenario" {
        Invoke-FixtureDev {
            $previousClient, $previousVariable, $previousData, $previousGit = $env:ARM_CLIENT_ID, $env:TF_VAR_location, $env:APPDATA, $env:GIT_DIR
            $previousHome = $env:HOME
            try {
                if ($scenario -cin 'signed out','wrong tenant','wrong subscription','service principal') {
                    ${function:Connect-Owner} = $realConnectOwner
                    function az {
                        $global:LASTEXITCODE = [int]($scenario -ceq 'signed out')
                        if ($scenario -ceq 'signed out') { return }
                        $account = @{ id = $subscription; tenantId = $tenant; state = 'Enabled'; environmentName = 'AzureCloud'; user = @{ type = 'user' } }
                        switch ($scenario) {
                            'wrong tenant' { $account.tenantId = $reviewer }
                            'wrong subscription' { $account.id = $reviewer }
                            'service principal' { $account.user.type = 'servicePrincipal' }
                        }
                        ConvertTo-Json $account -Compress
                    }
                }
                switch ($scenario) {
                    'another user' { $azure.State.resources[0].instances[0].attributes.object_id = $reviewer }
                    'authentication override' { $env:ARM_CLIENT_ID = 'fixture' }
                    'variable override' { $env:TF_VAR_location = 'fixture' }
                    'terraform CLI configuration' {
                        $settings = Join-Path (Split-Path $dev.Clone -Parent) 'settings'
                        if ($IsWindows) { $env:APPDATA = $settings; $folder = "$settings/terraform.d" }
                        else { $env:HOME = $settings; $folder = "$settings/.terraform.d" }
                        $null = [IO.Directory]::CreateDirectory($folder)
                        [IO.File]::WriteAllText("$folder/extra.tfrc",'')
                    }
                    'Git override' { $env:GIT_DIR = Join-Path $dev.Origin '.git' }
                    'wrong terraform version' {
                        function Invoke-DevTerraform {
                            param([string]$Directory, [string[]]$Arguments)
                            $calls.Add($Arguments[0])
                            @{ ExitCode = 0; Output = '{"terraform_version":"1.14.8"}' }
                        }
                    }
                }
                $run = Invoke-FixtureDevRun
                Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike "Stopped: $($identityCases[$scenario])") "Accepted: $($run.Output)"
                Assert-Fixture ('init' -cnotin $calls -and 'plan' -cnotin $calls -and !$console.Prompts.Count) "Terraform opened state: $calls"
            }
            finally {
                $env:ARM_CLIENT_ID, $env:TF_VAR_location = $previousClient, $previousVariable
                $env:APPDATA = $previousData
                $env:HOME = $previousHome
                [Environment]::SetEnvironmentVariable('GIT_DIR',($previousGit ?? [NullString]::Value))
            }
        }
    }
}

foreach ($scenario in 'missing','empty','oversized','malformed','unreadable','another origin') {
    Test-Case "apply dev state check: $scenario" {
        Invoke-FixtureDev {
            switch ($scenario) {
                'missing' { $azure.Status = 404 }
                'empty' { $azure.Body = '' }
                'oversized' { $azure.Body = ' ' * (16MB + 1) }
                'malformed' { $azure.Body = '{not state' }
                'unreadable' { $azure.Status = 403 }
                'another origin' { $azure.State.lineage = $reviewer }
            }
            $run = Invoke-FixtureDevRun
            Assert-Fixture ($run.Code -eq 1 -and
                $run.Output -clike 'Stopped: The bootstrap state in Azure is not usable:*No new state is created. Restore it:*One-off state restore*') `
                "Accepted: $($run.Output)"
            Assert-Fixture (($calls -join ',') -ceq 'version' -and !$console.Prompts.Count) "Terraform opened state: $calls"
            Assert-Fixture ((Get-FixtureStateDigest $dev) -ceq 'absent') 'New state was created.'
        }
    }
}

Test-Case 'apply dev refuses an unsupported system before sign-in' {
    Invoke-FixtureDev {
        $run = Invoke-OnUnsupportedSystem { Invoke-FixtureDevRun }
        Assert-Fixture ($run.Code -eq 1 -and $run.Output -ceq 'Stopped: Unsupported operating system.') "Not refused: $($run.Output)"
        Assert-Fixture (!$calls.Count -and !$azure.Requests.Count -and !$console.Prompts.Count -and
            !(Test-Path -LiteralPath $devPrivateDirectory)) "Went on: $calls"
    }
}

# The command in a process of its own with stand-ins for Azure. An empty $Private leaves the script's own folder.
# With -Hold it stops at its prompt, with a child process running, and writes the child's ID to that file.
$fixtureDevWorker = @'
param($Script, $Clone, $Private, $State, $FoundationState, $ComputeState, [switch]$PlanOnly, [string]$Apply, [string]$Hold)
. $Script
$devRepository = $Clone
if ($Private) { $devPrivateDirectory = $Private }
$devRoots.foundation.Backend = @{ type = 'local'; config = @{ path = $FoundationState.Replace('\','/') } }
$devRoots.compute.Backend = @{ type = 'local'; config = @{ path = $ComputeState.Replace('\','/') } }
function Test-DenzOrigin { $true }
$states = @{ bootstrap = [Text.Encoding]::UTF8.GetBytes($State) }
$states.dev = [Text.Encoding]::UTF8.GetBytes($State.Replace($foundationStateLineage,'61f2964d-e334-507d-aafb-a55e5ac02c45'))
function Connect-Owner {
    @{ Owner = '11111111-1111-4111-8111-111111111111'; Deadline = [Threading.CancellationTokenSource]::new()
        Client = [Net.Http.HttpClient]::new(); 'https://storage.azure.com' = 'fixture-token' }
}
function Send-OwnerRequest {
    param($Transport, $Url, $Method = 'GET', [switch]$StateBytes)
    $version = '2026-12-21T12:00:00.0000000Z'
    $key = $Transport.InspectionKey
    $bytes = $states[$key]
    if ($Url -like '*comp=list*') {
        return @{ Status = 200; Body = "<EnumerationResults><Blobs><Blob><Name>$key.tfstate</Name><VersionId>$version</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob></Blobs><NextMarker /></EnumerationResults>" }
    }
    @{ Status = 200; Bytes = $bytes; Length = [long]$bytes.Length; ETag = '"stable"'; 'x-ms-version-id' = $version
        'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available' }
}
function Read-Host {
    if ($Hold) {
        $child = [Diagnostics.Process]::Start('sleep','600')
        [IO.File]::WriteAllText("$Hold.new","$($child.Id)")
        [IO.File]::Move("$Hold.new",$Hold)
        Start-Sleep -Seconds 600
    }
    'yes'
}
$code = -1
Invoke-DevApply ([ref]$code) -PlanOnly:$PlanOnly -Apply $Apply
exit $code
'@

function Get-FixtureDevWorkerArgument {
    param($Dev, [string]$Private)
    $worker = Join-Path (Split-Path $Dev.Clone -Parent) 'worker.ps1'
    [IO.File]::WriteAllText($worker,$fixtureDevWorker)
    '-NoProfile','-NonInteractive','-File',$worker,(Join-Path $PSScriptRoot '../apply-dev.ps1'),$Dev.Clone,$Private,
        (ConvertTo-Json (Get-FixtureDevState) -Depth 10 -Compress),$Dev.State,$Dev.Compute.State
}

# The script in its own process, so it has to load everything it uses by itself.
Test-Case 'apply dev script runs on its own' {
    $dir = [IO.Directory]::CreateTempSubdirectory('denz-apply-dev-script-')
    try {
        $dev = New-FixtureDevClone $dir.FullName $fixtureMain
        $arguments = Get-FixtureDevWorkerArgument $dev (Join-Path $dir.FullName 'private')
        $script = Join-Path $PSScriptRoot '../apply-dev.ps1'
        $output = @(pwsh @arguments *>&1) -join "`n"
        Assert-Fixture ($LASTEXITCODE -eq 0 -and $output -clike '*A second plan confirms that nothing is left to change.*') "Failed: $output"
        Assert-Fixture ((Get-FixtureStateResource $dev) -join ',' -ceq 'terraform_data.group') 'Not applied.'
        Assert-Fixture ($output -clike '*compute: no changes.*') "Compute not planned: $output"
        $output = @(pwsh -NoProfile -NonInteractive -File $script -Unknown *>&1) -join "`n"
        Assert-Fixture ($LASTEXITCODE -ne 0 -and $output -clike "*parameter name 'Unknown'*") "Unknown parameter accepted: $output"
    }
    finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
}

$rootCases = [ordered]@{ 'neither' = 0; 'foundation' = 1; 'compute' = 1; 'both' = 2 }
foreach ($changed in $rootCases.Keys) {
    Test-Case "apply dev roots with changes: $changed" {
        $main = if ($changed -cin 'foundation','both') { $fixtureMain } else { '' }
        $compute = if ($changed -cin 'compute','both') { $fixtureComputeResource } else { $fixtureCompute }
        Invoke-FixtureDev -Main $main -Compute $compute {
            $run = Invoke-FixtureDevRun
            Assert-Fixture ($run.Code -eq 0 -and $console.Prompts.Count -eq $rootCases[$changed]) "Unexpected result: $($run.Output)"
            $expected = @('version')
            foreach ($name in 'foundation','compute') {
                $expected += 'init','plan'
                if ($changed -cin $name,'both') { $expected += 'show','show','apply','plan' }
                else { Assert-Fixture ($run.Output -clike "*${name}: no changes.*") "$name not planned: $($run.Output)" }
            }
            Assert-Fixture (($calls -join ',') -ceq ($expected -join ',')) "Wrong order: $calls"
            Assert-Fixture ((Get-FixtureStateResource $dev) -join ',' -ceq $(if ($changed -cin 'foundation','both') { 'terraform_data.group' } else { '' })) `
                'Wrong foundation state.'
            Assert-Fixture ((Get-FixtureStateResource $dev.Compute) -join ',' -ceq $(if ($changed -cin 'compute','both') { 'terraform_data.function' } else { '' })) `
                'Wrong compute state.'
            Assert-Fixture (!(Get-FixturePlanFile)) 'Plan files remain.'
        }
    }
}

foreach ($outcome in 'declined','failed to plan','failed to apply') {
    Test-Case "apply dev leaves compute alone when the foundation is $outcome" {
        $main = switch ($outcome) {
            'declined' { $fixtureMain }
            'failed to plan' { 'resource "terraform_data" "group" { input = var.missing }' }
            'failed to apply' { "resource `"terraform_data`" `"group`" {`n  provisioner `"local-exec`" {`n    command = `"exit 1`"`n  }`n}`n" }
        }
        Invoke-FixtureDev -Main $main -Compute $fixtureComputeResource {
            if ($outcome -ceq 'declined') { $console.Answer = 'no' }
            $run = Invoke-FixtureDevRun
            $expected = if ($outcome -ceq 'failed to plan') { 'Stopped: Planning failed.' } else { 'Compute was not planned, because it follows the foundation.' }
            Assert-Fixture ($run.Code -eq 1 -and $run.Output.Contains($expected)) "Unexpected result: $($run.Output)"
            Assert-Fixture (@($calls -ceq 'init').Count -eq 1 -and !($azure.Requests -like '*tfstate-dev*') -and
                $run.Output -cnotlike '*compute plan*') "Compute was touched: $calls"
            Assert-Fixture ((Get-FixtureStateDigest $dev.Compute) -ceq 'absent' -and !(Get-FixturePlanFile)) 'Compute changed or plans remain.'
        }
    }
}

foreach ($root in 'foundation','compute') {
    Test-Case "apply dev -Root $root applies only that root" {
        Invoke-FixtureDev -Compute $fixtureComputeResource {
            $run = Invoke-FixtureDevRun -Root $root
            Assert-Fixture ($run.Code -eq 0 -and $console.Prompts.Count -eq 1 -and @($calls -ceq 'init').Count -eq 1) "Unexpected: $($run.Output)"
            $applied, $other = if ($root -ceq 'compute') { $dev.Compute, $dev } else { $dev, $dev.Compute }
            Assert-Fixture ((Get-FixtureStateDigest $applied) -cne 'absent' -and (Get-FixtureStateDigest $other) -ceq 'absent') 'Wrong root applied.'
        }
    }
}

foreach ($scenario in 'missing','unreadable','another origin','leased','another owner') {
    Test-Case "apply dev compute state check: $scenario" {
        Invoke-FixtureDev -Compute $fixtureComputeResource {
            switch ($scenario) {
                'missing' { $azure.Compute.Status = 404 }
                'unreadable' { $azure.Compute.Status = 403 }
                'another origin' { $azure.Compute.State.lineage = $reviewer }
                'leased' { $azure.Compute.Lease = 'leased' }
                'another owner' { $azure.State.resources[0].instances[0].attributes.object_id = $reviewer }
            }
            $expected = switch ($scenario) {
                'leased' { 'The dev state is in use*' }
                'another owner' { 'The signed-in user is not the owner of the dev foundation.' }
                default { 'The dev state in Azure is not usable:*No new state is created. Restore it:*One-off state restore*' }
            }
            $run = Invoke-FixtureDevRun -Root compute
            Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike "Stopped: $expected") "Accepted: $($run.Output)"
            Assert-Fixture (($calls -join ',') -ceq 'version' -and (Get-FixtureStateDigest $dev.Compute) -ceq 'absent') "Terraform went on: $calls"
        }
    }
}

Test-Case 'apply dev fails when the compute state is unusable after the foundation was applied' {
    Invoke-FixtureDev {
        $azure.Compute.Status = 404
        $run = Invoke-FixtureDevRun
        Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike '*Stopped: The dev state in Azure is not usable:*') "Not failed: $($run.Output)"
        Assert-Fixture ((Get-FixtureStateResource $dev) -join ',' -ceq 'terraform_data.group' -and @($calls -ceq 'init').Count -eq 1) `
            "Unexpected: $calls"
    }
}

function Invoke-FixtureDevPlanOnly {
    $run = Invoke-FixtureDevRun -PlanOnly @args
    $run.Digest = if ($run.Output -cmatch 'SHA-256: ([0-9A-F]{64})') { $Matches[1] }
    return $run
}

Test-Case 'apply dev -PlanOnly keeps one plan that -Apply applies once' {
    Invoke-FixtureDev {
        $plan = Invoke-FixtureDevPlanOnly
        $kept = Join-Path $devPrivateDirectory 'foundation/plan.tfplan'
        Assert-Fixture ($plan.Code -eq 2 -and $plan.Digest -ceq (Get-FileHash -LiteralPath $kept).Hash) "Plan not kept: $($plan.Output)"
        Assert-Fixture ($plan.Output -cmatch 'add\s+terraform_data\.group' -and $plan.Output -clike "*-Apply $($plan.Digest)*" -and
            $plan.Output -clike '*Compute was not planned, because it follows the foundation.*' -and
            $plan.Output -cnotlike '*-AllowDelete*') "Summary not shown: $($plan.Output)"
        Assert-Fixture (!$console.Prompts.Count -and 'apply' -cnotin $calls -and (Get-FixtureStateDigest $dev) -ceq 'absent') `
            '-PlanOnly changed something.'
        [IO.File]::Copy($kept,"$($dev.State).plan-copy")

        $planned = Invoke-FixtureGit $dev.Clone rev-parse HEAD
        Add-FixtureDevCommit $dev.Clone 'infra/README.md' 'committed after planning'

        $calls.Clear()
        $run = Invoke-FixtureDevRun -Apply $plan.Digest.ToLowerInvariant()
        Assert-Fixture ($run.Code -eq 0 -and !$console.Prompts.Count) "Not applied: $($run.Output)"
        Assert-Fixture (($calls -join ',') -ceq 'version,show,apply,plan') "A new plan was made: $calls"
        Assert-Fixture ($run.Output.Contains("Applying the foundation plan from branch feature, commit $planned.")) "Source not shown: $($run.Output)"
        Assert-Fixture ((Get-FixtureStateResource $dev) -join ',' -ceq 'terraform_data.group') 'State lacks the change.'
        Assert-Fixture (!(Get-FixturePlanFile)) 'Plan files remain.'

        $after = Get-FixtureStateDigest $dev
        $calls.Clear()
        $again = Invoke-FixtureDevRun -Apply $plan.Digest
        Assert-Fixture ($again.Code -eq 1 -and $again.Output -clike '*No kept plan has this SHA-256*' -and 'apply' -cnotin $calls) `
            "Used plan accepted: $($again.Output)"
        [IO.File]::Copy("$($dev.State).plan-copy",$kept)
        $restored = Invoke-FixtureDevRun -Apply $plan.Digest
        Assert-Fixture ($restored.Code -eq 1 -and $restored.Output -clike '*Saved plan is stale*') "Used plan applied: $($restored.Output)"
        Assert-Fixture ((Get-FixtureStateDigest $dev) -ceq $after) 'The used plan changed state.'
    }
}

Test-Case 'apply dev two steps apply the foundation, then plan and apply compute' {
    Invoke-FixtureDev -Compute $fixtureComputeResource {
        $plan = Invoke-FixtureDevPlanOnly
        Assert-Fixture ($plan.Code -eq 2 -and @($calls -ceq 'init').Count -eq 1) "Compute planned too early: $calls"
        $run = Invoke-FixtureDevRun -Apply $plan.Digest
        Assert-Fixture ($run.Code -eq 0 -and (Get-FixtureStateDigest $dev.Compute) -ceq 'absent') "Unexpected: $($run.Output)"

        $plan = Invoke-FixtureDevPlanOnly
        Assert-Fixture ($plan.Code -eq 2 -and $plan.Output -clike '*foundation: no changes.*' -and
            $plan.Output -cmatch 'add\s+terraform_data\.function' -and (Get-FixtureStateDigest $dev.Compute) -ceq 'absent') `
            "Compute not planned: $($plan.Output)"
        $run = Invoke-FixtureDevRun -Apply $plan.Digest
        Assert-Fixture ($run.Code -eq 0 -and !$console.Prompts.Count) "Not applied: $($run.Output)"
        Assert-Fixture ((Get-FixtureStateResource $dev.Compute) -join ',' -ceq 'terraform_data.function') 'Compute not applied.'
    }
}

Test-Case 'apply dev -PlanOnly without changes keeps nothing' {
    Invoke-FixtureDev -Main '' {
        $plan = Invoke-FixtureDevPlanOnly
        Assert-Fixture ($plan.Code -eq 0 -and !$plan.Digest -and $plan.Output -clike '*compute: no changes.*') "Unexpected: $($plan.Output)"
        Assert-Fixture (!(Get-FixturePlanFile)) 'Plan files remain.'
    }
}

foreach ($scenario in 'unknown hash','changed file','replaced by a newer plan','plan of another root') {
    Test-Case "apply dev -Apply refuses: $scenario" {
        Invoke-FixtureDev {
            $plan = Invoke-FixtureDevPlanOnly
            $digest = $plan.Digest
            $options = @{}
            switch ($scenario) {
                'unknown hash' { $digest = '0' * 64 }
                'changed file' { Set-FixtureChangedPlan (Join-Path $devPrivateDirectory 'foundation/plan.tfplan') altered }
                'replaced by a newer plan' {
                    Set-FixtureDevMain $dev ($fixtureMain.Replace('"one"','"two"'))
                    $null = Invoke-FixtureDevPlanOnly
                }
                'plan of another root' { $options.Root = 'compute' }
            }
            $calls.Clear()
            $run = Invoke-FixtureDevRun -Apply $digest @options
            Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike 'Stopped: No kept plan has this SHA-256*Nothing was applied.') `
                "Accepted: $($run.Output)"
            Assert-Fixture (($calls -join ',') -ceq 'version' -and (Get-FixtureStateDigest $dev) -ceq 'absent') "Something ran: $calls"
        }
    }
}

Test-Case 'apply dev -Apply refuses a plan made before the state changed' {
    Invoke-FixtureDev {
        $plan = Invoke-FixtureDevPlanOnly
        Invoke-FixtureOutsideApply $dev (Split-Path $dev.Clone -Parent) "resource `"terraform_data`" `"elsewhere`" {}`n"
        $before = Get-FixtureStateDigest $dev
        $run = Invoke-FixtureDevRun -Apply $plan.Digest
        Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike '*Saved plan is stale*') "Outdated plan not refused: $($run.Output)"
        Assert-Fixture ((Get-FixtureStateDigest $dev) -ceq $before -and !(Get-FixturePlanFile)) 'State changed or the plan remains.'
    }
}

$blockedCases = @{
    'state in use' = 'The bootstrap state is in use*'
    'main changed' = 'main has infrastructure changes that this branch lacks.*'
    'another user' = 'The signed-in user is not the owner of the dev foundation.'
}
foreach ($scenario in $blockedCases.Keys) {
    Test-Case "apply dev -Apply keeps the plan while blocked: $scenario" {
        Invoke-FixtureDev {
            $plan = Invoke-FixtureDevPlanOnly
            switch ($scenario) {
                'state in use' { $azure.Lease = 'leased' }
                'main changed' { Add-FixtureDevCommit $dev.Origin 'infra/function.tf' "# main`n" }
                'another user' { $azure.State.resources[0].instances[0].attributes.object_id = $reviewer }
            }
            $calls.Clear()
            $run = Invoke-FixtureDevRun -Apply $plan.Digest
            Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike "Stopped: $($blockedCases[$scenario])") "Accepted: $($run.Output)"
            Assert-Fixture (($calls -join ',') -ceq 'version' -and (Get-FixtureStateDigest $dev) -ceq 'absent') "Something ran: $calls"
            Assert-Fixture ((Get-FileHash -LiteralPath (Join-Path $devPrivateDirectory 'foundation/plan.tfplan')).Hash -ceq $plan.Digest) `
                'The plan was not kept.'
        }
    }
}

Test-Case 'apply dev -Apply needs -AllowDelete for deletions' {
    Invoke-FixtureDev -Main $fixtureResources {
        $null = Invoke-FixtureDevRun
        Set-FixtureDevMain $dev $fixtureChangedResources
        $before = Get-FixtureStateDigest $dev
        $console.Prompts.Clear()
        $plan = Invoke-FixtureDevPlanOnly
        Assert-Fixture ($plan.Code -eq 2 -and $plan.Output -clike '*Add -AllowDelete only if that yes covered these deletions.*') `
            "Deletions not flagged: $($plan.Output)"

        $calls.Clear()
        $run = Invoke-FixtureDevRun -Apply $plan.Digest
        Assert-Fixture ($run.Code -eq 1 -and
            $run.Output -cmatch 'would be deleted or replaced:\n\s+replace\s+terraform_data\.account\n\s+delete\s+terraform_data\.old\n' -and
            $run.Output -clike "*Stopped: Nothing was applied. Add -AllowDelete only if the owner's yes covered these deletions.*") `
            "Not refused: $($run.Output)"
        Assert-Fixture ('apply' -cnotin $calls -and (Get-FixtureStateDigest $dev) -ceq $before) 'Deletions were applied.'

        $run = Invoke-FixtureDevRun -Apply $plan.Digest -AllowDelete
        Assert-Fixture ($run.Code -eq 0 -and !$console.Prompts.Count -and
            (Get-FixtureStateResource $dev) -join ',' -ceq 'terraform_data.account,terraform_data.added,terraform_data.group') `
            "Deletions not applied: $($run.Output)"
        Assert-Fixture (!(Get-FixturePlanFile)) 'Plan files remain.'
    }
}

$productionCases = @{
    'name' = @('func-denz-dev-swc', 'func-denz-prod-swc', 'azapi_resource.backend: resource name does not match the dev/swc naming')
    'tag' = @('"env": "dev"', '"env": "prod"', "azapi_resource.backend: required tag 'env' is missing or incorrect.")
}
foreach ($scenario in @('none') + @($productionCases.Keys)) {
    Test-Case "apply dev compute policy check with a production $scenario" {
        Invoke-FixtureDev {
            $export = [IO.File]::ReadAllText((Join-Path $PSScriptRoot '../policy/fixtures/arm-dev.json.fixture'))
            if ($scenario -cne 'none') { $export = $export.Replace($productionCases[$scenario][0],$productionCases[$scenario][1]) }
            function Invoke-DevTerraform {
                param([string]$Directory, [string[]]$Arguments, [string]$DataDirectory)
                $calls.Add($Arguments[0])
                Invoke-FixtureDevTerraform $Directory $Arguments $DataDirectory $export
            }
            $console.Answer = 'no'
            $run = Invoke-FixtureDevRun -Root compute
            if ($scenario -ceq 'none') {
                Assert-Fixture ($console.Prompts.Count -eq 1) "The valid plan was not offered: $($run.Output)"
            }
            else {
                Assert-Fixture ($run.Code -eq 1 -and $run.Output.Contains($productionCases[$scenario][2]) -and
                    $run.Output -clike '*The plan breaks the infrastructure policy. No apply is offered.*') "Not refused: $($run.Output)"
                Assert-Fixture (!$console.Prompts.Count -and 'apply' -cnotin $calls) 'An apply was offered.'
            }
            $kept = Invoke-FixtureDevPlanOnly -Root compute
            Assert-Fixture (($scenario -ceq 'none') -eq [bool](Get-FixturePlanFile) -and ($scenario -ceq 'none') -eq [bool]$kept.Digest) `
                "Wrong plan kept: $($kept.Output)"
        }
    }
}

# The script with marker stand-ins for az and Terraform: a refused argument must reach neither.
Test-Case 'apply dev has no production target and applies nothing without a kept plan hash' {
    $dir = [IO.Directory]::CreateTempSubdirectory('denz-apply-dev-arguments-')
    $path = $env:PATH
    $data = $env:XDG_DATA_HOME
    try {
        # On Linux the script locks its own private folder, which must not be the real one.
        $env:XDG_DATA_HOME = Join-Path $dir.FullName 'data'
        $marker = Join-Path $dir.FullName 'called'
        Set-FixtureStandIn $dir.FullName terraform -Record $marker -Output '{"terraform_version":"1.14.9"}'
        Set-FixtureStandIn $dir.FullName az -Record $marker -ExitCode 1
        $script = Join-Path $PSScriptRoot '../apply-dev.ps1'
        $hash = '0' * 64
        $refused = @(
            @('-Root','prod'), @('-Root','production'), @('-Environment','prod'), @('prod'),
            @('-Apply'), @('-Apply','yes'), @('-AllowDelete'), @('-PlanOnly','-Apply',$hash), @('-PlanOnly','-AllowDelete')
        )
        foreach ($arguments in $refused) {
            $output = @(pwsh -NoProfile -NonInteractive -File $script @arguments *>&1) -join "`n"
            Assert-Fixture ($LASTEXITCODE -ne 0 -and $output -cnotlike '*Stopped:*' -and !(Test-Path -LiteralPath $marker)) `
                "Accepted $($arguments -join ' '): $output"
        }
        $output = @(pwsh -NoProfile -NonInteractive -File $script -Apply $hash *>&1) -join "`n"
        Assert-Fixture ($LASTEXITCODE -eq 1 -and $output -clike '*Stopped: No kept plan has this SHA-256*' -and
            (Get-Content -LiteralPath $marker) -join ',' -ceq 'terraform') "Arguments not passed on: $output"
    }
    finally {
        $env:PATH = $path
        [Environment]::SetEnvironmentVariable('XDG_DATA_HOME',($data ?? [NullString]::Value))
        Remove-Item -LiteralPath $dir.FullName -Recurse -Force
    }
}

$movedCases = @{
    'moved away' = "moved {`n  from = terraform_data.storage`n  to   = terraform_data.elsewhere`n}`n"
    'renamed' = $protectedMain.Replace('"storage"','"elsewhere"') + "`nmoved {`n  from = terraform_data.storage`n  to   = terraform_data.elsewhere`n}`n"
}
foreach ($scenario in $movedCases.Keys) {
    Test-Case "apply dev offers nothing when a protected resource is $scenario by a moved block" {
        Invoke-FixtureDev -Main $protectedMain {
            $devProtected = 'terraform_data.storage'
            $null = Invoke-FixtureDevRun
            Set-FixtureDevMain $dev $movedCases[$scenario]
            $before = Get-FixtureStateDigest $dev
            $console.Prompts.Clear()
            $console.Answer = 'delete'
            $run = Invoke-FixtureDevRun
            Assert-Fixture ($run.Code -eq 1 -and $run.Output.Contains(
                'would move, delete or replace protected resources: terraform_data.storage -> terraform_data.elsewhere. No apply is offered.')) `
                "Not refused: $($run.Output)"
            Assert-Fixture (!$console.Prompts.Count -and (Get-FixtureStateDigest $dev) -ceq $before) 'An apply was offered.'
        }
    }
}

Test-Case 'apply dev lists imports and moves with their old address and totals' {
    Invoke-FixtureDev {
        $null = Invoke-FixtureDevRun
        Set-FixtureDevMain $dev @'
resource "terraform_data" "renamed" {
  input = "one"
}
resource "terraform_data" "imported" {}
moved {
  from = terraform_data.group
  to   = terraform_data.renamed
}
import {
  to = terraform_data.imported
  id = "fixture"
}
'@
        $console.Answer = 'no'
        $run = Invoke-FixtureDevRun
        Assert-Fixture ($run.Output -cmatch 'move\s+terraform_data\.group -> terraform_data\.renamed' -and
            $run.Output -cmatch 'import\s+terraform_data\.imported' -and
            $run.Output -clike '*Plan: 0 to add, 0 to change, 0 to replace, 0 to delete, 1 to import, 1 to move.*') "Not listed: $($run.Output)"
    }
}

foreach ($root in 'foundation','compute') {
    Test-Case "apply dev refuses a branch that points the $root backend elsewhere" {
        Invoke-FixtureDev -Compute $fixtureComputeResource {
            $elsewhere = (Join-Path (Split-Path $dev.Clone -Parent) 'elsewhere.tfstate').Replace('\','/')
            if ($root -ceq 'compute') { Add-FixtureDevCommit $dev.Clone 'infra/env/dev.backend.hcl' "path = `"$elsewhere`"`n" }
            else { Add-FixtureDevCommit $dev.Clone 'infra/bootstrap/backend.tf' "terraform {`n  backend `"local`" {`n    path = `"$elsewhere`"`n  }`n}`n" }
            $run = Invoke-FixtureDevRun -Root $root
            Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike "*Stopped: Terraform opened another backend than dev's: path. Nothing was applied.*") `
                "Accepted: $($run.Output)"
            Assert-Fixture (($calls -join ',') -ceq 'version,init' -and !$console.Prompts.Count -and !(Test-Path -LiteralPath $elsewhere)) `
                "Terraform went on: $calls"
        }
    }
}

foreach ($scenario in 'backend','workspace') {
    Test-Case "apply dev -Apply refuses another $scenario than the one planned with" {
        Invoke-FixtureDev {
            $plan = Invoke-FixtureDevPlanOnly
            $data = Join-Path $devPrivateDirectory 'foundation/data'
            if ($scenario -ceq 'workspace') { [IO.File]::WriteAllText((Join-Path $data 'environment'),'other') }
            else {
                $file = Join-Path $data 'terraform.tfstate'
                [IO.File]::WriteAllText($file,[IO.File]::ReadAllText($file).Replace('foundation.tfstate','elsewhere.tfstate'))
            }
            $calls.Clear()
            $run = Invoke-FixtureDevRun -Apply $plan.Digest
            $expected = if ($scenario -ceq 'workspace') { 'workspace' } else { 'path' }
            Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike "*another backend than dev's: $expected. Nothing was applied.*") "Accepted: $($run.Output)"
            Assert-Fixture (($calls -join ',') -ceq 'version' -and (Get-FixtureStateDigest $dev) -ceq 'absent') "Something ran: $calls"
        }
    }
}

# The values of the committed backend files, as Terraform 1.14.9 records them: every other setting is null.
Test-Case 'apply dev expects the backends of the repository and Entra sign-in' {
    $dir = [IO.Directory]::CreateTempSubdirectory('denz-apply-dev-backend-')
    try {
        $files = @{ foundation = 'bootstrap/backend.tf'; compute = 'backend.tf','env/dev.backend.hcl' }
        foreach ($name in $productionDevRoots.Keys) {
            $written = @{}
            foreach ($file in $files[$name]) {
                foreach ($line in [IO.File]::ReadAllLines((Join-Path $PSScriptRoot "../$file"))) {
                    if ($line -cmatch '\A\s*(\w+)\s*=\s*(?:"([^"]*)"|(true))\s*\z') { $written[$Matches[1]] = if ($Matches[3]) { $true } else { $Matches[2] } }
                }
            }
            $work = @{ Root = $productionDevRoots[$name]; Data = $dir.FullName }
            foreach ($change in 'none','storage_account_name','container_name','key','use_azuread_auth','access_key','endpoint','type') {
                $config = $written.Clone()
                $config.subscription_id = $config.metadata_host = $null
                $type = 'azurerm'
                switch ($change) {
                    'none' { }
                    'use_azuread_auth' { $config[$change] = $false }
                    'type' { $type = 'local' }
                    default { $config[$change] = 'other' }
                }
                [IO.File]::WriteAllText((Join-Path $dir.FullName 'terraform.tfstate'),
                    (ConvertTo-Json @{ version = 3; backend = @{ type = $type; config = $config } } -Depth 5))
                $refusal = ''
                try { Assert-DevBackend $work }
                catch { $refusal = $_.Exception.Message }
                $expected = if ($change -cne 'none') { "Terraform opened another backend than dev's: $change. Nothing was applied." } else { '' }
                Assert-Fixture ($refusal -ceq $expected) "$name with changed $($change): $refusal"
            }
        }
    }
    finally { $dir.Delete($true) }
}

Test-Case 'apply dev checks the source again before planning compute' {
    Invoke-FixtureDev -Compute $fixtureComputeResource {
        $console.Hook = { Add-FixtureDevCommit $dev.Origin 'infra/function.tf' "# main`n" }
        $run = Invoke-FixtureDevRun
        Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike '*Stopped: main has infrastructure changes that this branch lacks.*') `
            "Not refused: $($run.Output)"
        Assert-Fixture ((Get-FixtureStateResource $dev) -join ',' -ceq 'terraform_data.group' -and @($calls -ceq 'init').Count -eq 1) `
            "Compute was planned: $calls"
    }
}

foreach ($status in 404,403) {
    Test-Case "apply dev applies nothing when the state answers $status after the yes" {
        Invoke-FixtureDev {
            $console.Hook = { $azure.Status = $status }
            $run = Invoke-FixtureDevRun
            Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike '*Stopped: The bootstrap state in Azure is not usable:*') "Accepted: $($run.Output)"
            Assert-Fixture ('apply' -cnotin $calls -and (Get-FixtureStateDigest $dev) -ceq 'absent') 'Something was applied.'
        }
    }
}

if ($IsWindows) {
    foreach ($mode in 'asked','kept') {
        Test-Case "apply dev keeps the plan file from being written while Terraform reads it, $mode" {
            Invoke-FixtureDev {
                if ($mode -ceq 'kept') { $plan = Invoke-FixtureDevPlanOnly }
                $blocked = [Collections.Generic.List[string]]::new()
                function Invoke-DevTerraform {
                    param([string]$Directory, [string[]]$Arguments, [string]$DataDirectory, [switch]$Live)
                    # A kept plan is exported under the same hold as it is applied.
                    if ($Arguments[0] -ceq 'apply' -or ($mode -ceq 'kept' -and $Arguments[0] -ceq 'show')) {
                        try { [IO.File]::AppendAllText((Join-Path $devPrivateDirectory 'foundation/plan.tfplan'),'x') }
                        catch [Management.Automation.MethodInvocationException] { $blocked.Add($Arguments[0]) }
                    }
                    & $realDevTerraform $Directory $Arguments $DataDirectory -Live:$Live
                }
                $run = if ($mode -ceq 'kept') { Invoke-FixtureDevRun -Apply $plan.Digest } else { Invoke-FixtureDevRun }
                $expected = if ($mode -ceq 'kept') { 'show,apply' } else { 'apply' }
                Assert-Fixture (($blocked -join ',') -ceq $expected) "Written during: $($run.Output)"
                Assert-Fixture ($run.Code -eq 0 -and (Get-FixtureStateResource $dev) -join ',' -ceq 'terraform_data.group') "Not applied: $($run.Output)"
            }
        }
    }
}
else {
    # Linux has no hold that stops another program, so the comparison before the apply has to catch its change.
    foreach ($mode in 'asked','kept') {
        foreach ($change in 'altered','replaced','removed') {
            Test-Case "apply dev refuses a plan that another program $change during the export, $mode" {
                Invoke-FixtureDev {
                    if ($mode -ceq 'kept') { $plan = Invoke-FixtureDevPlanOnly }
                    $changed = [Collections.Generic.List[string]]::new()
                    function Invoke-DevTerraform {
                        param([string]$Directory, [string[]]$Arguments, [string]$DataDirectory, [switch]$Live)
                        $calls.Add($Arguments[0])
                        $result = & $realDevTerraform $Directory $Arguments $DataDirectory -Live:$Live
                        # The asked form reads the plan twice before its prompt: the change follows the last read.
                        if ($Arguments[0] -ceq 'show' -and ($mode -ceq 'kept' -or $Arguments[1] -cne '-json')) {
                            Set-FixtureChangedPlan (Join-Path $devPrivateDirectory 'foundation/plan.tfplan') $change
                            $changed.Add($Arguments[0])
                        }
                        return $result
                    }
                    $calls.Clear()
                    $run = if ($mode -ceq 'kept') { Invoke-FixtureDevRun -Apply $plan.Digest } else { Invoke-FixtureDevRun }
                    $expected = if ($change -ceq 'removed') { 'The plan is gone.' } else { 'The plan file differs from the one shown.' }
                    Assert-Fixture ($changed.Count -eq 1 -and $run.Code -eq 1 -and $run.Output -clike "*Stopped: $expected Nothing was applied.*") `
                        "Not refused: $($run.Output)"
                    Assert-Fixture ('apply' -cnotin $calls -and (Get-FixtureStateDigest $dev) -ceq 'absent') 'Something was applied.'
                    Assert-Fixture (!(Get-FixturePlanFile)) 'Plan files remain.'
                }
            }
        }
    }
}

Test-Case 'apply dev warns about unsaved state also when the apply is interrupted' {
    Invoke-FixtureDev {
        function Invoke-DevTerraform {
            param([string]$Directory, [string[]]$Arguments, [string]$DataDirectory, [switch]$Live)
            if ($Arguments[0] -ceq 'apply') {
                [IO.File]::WriteAllText((Join-Path $Directory 'errored.tfstate'),'unsaved')
                throw 'Synthetic interruption.'
            }
            & $realDevTerraform $Directory $Arguments $DataDirectory -Live:$Live
        }
        $run = Invoke-FixtureDevRun
        Assert-Fixture ($run.Code -eq 1 -and $run.Output.Contains(
            "WARNING: Terraform could not save the state to Azure. Unsaved state is in $(Join-Path $dev.Root 'errored.tfstate').") -and
            $run.Output -clike '*Stopped: Synthetic interruption.*') "No warning: $($run.Output)"
    }
}

function New-FixturePrivateFolder {
    param([string]$Path)
    if ($IsLinux) { $null = [IO.Directory]::CreateDirectory($Path,[IO.UnixFileMode]'UserRead, UserWrite, UserExecute') }
    else { $null = [IO.Directory]::CreateDirectory($Path) }
}

# Only Linux checks the apply folder itself, which holds the run lock.
$privateFolders = @('foundation') + @(if ($IsLinux) { 'apply' })
foreach ($place in $privateFolders) {
    foreach ($scenario in 'readable by others','linked') {
        $suffix = if ($place -ceq 'apply') { ', the apply folder itself' }
        Test-Case "apply dev refuses a private folder that is $scenario$suffix" {
            Invoke-FixtureDev {
                $folder = if ($place -ceq 'apply') { $devPrivateDirectory } else { Join-Path $devPrivateDirectory $place }
                if ($place -cne 'apply') { New-FixturePrivateFolder $devPrivateDirectory }
                if ($scenario -ceq 'linked') {
                    $target = Join-Path (Split-Path $dev.Clone -Parent) 'target'
                    New-FixturePrivateFolder $target
                    New-FixtureLink $folder $target
                }
                else {
                    New-FixturePrivateFolder $folder
                    Open-FixtureAccess $folder
                }
                $run = Invoke-FixtureDevRun
                $expected = if ($scenario -ceq 'linked') { 'Linked local path.' } else { 'Unverified private access permissions.' }
                Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike "*Stopped: $expected*") "Accepted: $($run.Output)"
                Assert-Fixture ('init' -cnotin $calls -and !(Get-FixturePlanFile)) "Terraform went on: $calls"
                if ($scenario -ceq 'linked') {
                    Assert-Fixture (!(Get-ChildItem -LiteralPath $target -Force)) 'Written through the link.'
                    [IO.Directory]::Delete($folder)
                }
            }
        }
    }
}

foreach ($place in $privateFolders) {
    $suffix = if ($place -ceq 'apply') { ', the apply folder itself' }
    Test-Case "apply dev refuses a private folder opened to others before -Apply$suffix" {
        Invoke-FixtureDev {
            $plan = Invoke-FixtureDevPlanOnly
            Open-FixtureAccess $(if ($place -ceq 'apply') { $devPrivateDirectory } else { Join-Path $devPrivateDirectory $place })
            $calls.Clear()
            $run = Invoke-FixtureDevRun -Apply $plan.Digest
            Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike '*Stopped: Unverified private access permissions.*') "Accepted: $($run.Output)"
            Assert-Fixture (($calls -join ',') -ceq 'version' -and (Get-FixtureStateDigest $dev) -ceq 'absent') "Terraform went on: $calls"
        }
    }
}

if ($IsLinux) {
    # The script keeps its own folder here, below a local data folder that does not exist yet.
    Test-Case 'apply dev refuses a private folder only if unsafe: a missing local data folder is created' {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-apply-dev-data-')
        $data = $env:XDG_DATA_HOME
        try {
            $dev = New-FixtureDevClone $dir.FullName $fixtureMain
            $env:XDG_DATA_HOME = Join-Path $dir.FullName 'missing/share'
            $arguments = Get-FixtureDevWorkerArgument $dev ''
            $output = @(pwsh @arguments *>&1) -join "`n"
            Assert-Fixture ($LASTEXITCODE -eq 0 -and (Get-FixtureStateResource $dev) -join ',' -ceq 'terraform_data.group') "Failed: $output"
            foreach ($folder in 'Denz/apply-dev','Denz/apply-dev/foundation','Denz/apply-dev/compute') {
                $mode = [IO.File]::GetUnixFileMode((Join-Path $env:XDG_DATA_HOME $folder))
                Assert-Fixture ($mode -eq [IO.UnixFileMode]'UserRead, UserWrite, UserExecute') "$folder is $mode"
            }
        }
        finally {
            [Environment]::SetEnvironmentVariable('XDG_DATA_HOME',($data ?? [NullString]::Value))
            Remove-Item -LiteralPath $dir.FullName -Recurse -Force
        }
    }
}

# Only Linux allows one run at a time.
function Get-FixturePlanDigest {
    @(Get-FixturePlanFile | Sort-Object FullName | ForEach-Object { "$($_.FullName) $((Get-FileHash -LiteralPath $_.FullName).Hash)" }) -join "`n"
}

function Invoke-FixtureSecondRun {
    param($Dev, [string[]]$Options)
    $arguments = Get-FixtureDevWorkerArgument $Dev $devPrivateDirectory
    $output = @(pwsh @arguments @Options *>&1) -join "`n"
    return @{ Code = $LASTEXITCODE; Output = $output }
}

if ($IsLinux) {
    $activeRun = 'Stopped: Another run of this command is active on this machine.'
    foreach ($phase in 'planning','asking','applying') {
        Test-Case "apply dev second run is refused while the first is $phase" {
            Invoke-FixtureDev -Compute $fixtureComputeResource {
                $kept = Invoke-FixtureDevPlanOnly -Root compute
                $keptFile = Join-Path $devPrivateDirectory 'compute/plan.tfplan'
                $second = @{}
                $startSecond = {
                    $before = Get-FixturePlanDigest
                    $shown = (Get-FileHash -LiteralPath (Join-Path $devPrivateDirectory 'foundation/plan.tfplan')).Hash
                    $second.Runs = @(
                        Invoke-FixtureSecondRun $dev '-PlanOnly'
                        Invoke-FixtureSecondRun $dev '-Apply',$shown
                        Invoke-FixtureSecondRun $dev '-Apply',$kept.Digest
                    )
                    $second.Unchanged = $before -and (Get-FixturePlanDigest) -ceq $before
                }
                function Invoke-DevTerraform {
                    param([string]$Directory, [string[]]$Arguments, [string]$DataDirectory, [switch]$Live)
                    if ($phase -ceq 'applying' -and $Arguments[0] -ceq 'apply') { . $startSecond }
                    & $realDevTerraform $Directory $Arguments $DataDirectory -Live:$Live
                    if ($phase -ceq 'planning' -and $Arguments[0] -ceq 'plan' -and !$second.Count) { . $startSecond }
                }
                if ($phase -ceq 'asking') { $console.Hook = $startSecond }
                $run = Invoke-FixtureDevRun -Root foundation
                Assert-Fixture ($second.Runs.Count -eq 3) "No second run: $($run.Output)"
                foreach ($other in $second.Runs) {
                    Assert-Fixture ($other.Code -eq 1 -and $other.Output -ceq $activeRun) "Not stopped before planning: $($other.Output)"
                }
                Assert-Fixture $second.Unchanged 'The second run touched the kept plan files.'
                Assert-Fixture ($run.Code -eq 0 -and (Get-FixtureStateResource $dev) -join ',' -ceq 'terraform_data.group' -and
                    (Get-FixtureStateDigest $dev.Compute) -ceq 'absent') "The first run did not finish: $($run.Output)"
                Assert-Fixture ((Get-FileHash -LiteralPath $keptFile).Hash -ceq $kept.Digest) 'The kept plan changed.'
            }
        }
    }

    Test-Case 'apply dev second run starts after the first was killed with its child still running' {
        Invoke-FixtureDev {
            $hold = Join-Path (Split-Path $dev.Clone -Parent) 'hold'
            $info = [Diagnostics.ProcessStartInfo]::new('pwsh')
            foreach ($argument in @(Get-FixtureDevWorkerArgument $dev $devPrivateDirectory) + '-Hold' + $hold) { $info.ArgumentList.Add($argument) }
            $info.RedirectStandardOutput = $info.RedirectStandardError = $true
            $first = [Diagnostics.Process]::Start($info)
            $child = $null
            try {
                $output = $first.StandardOutput.ReadToEndAsync()
                $errors = $first.StandardError.ReadToEndAsync()
                $waited = [Diagnostics.Stopwatch]::StartNew()
                while (!(Test-Path -LiteralPath $hold)) {
                    if ($first.HasExited) { throw "The first run did not reach its prompt: $($output.Result) $($errors.Result)" }
                    Assert-Fixture ($waited.Elapsed.TotalMinutes -lt 5) 'The first run did not reach its prompt.'
                    Start-Sleep -Milliseconds 100
                }
                $child = [Diagnostics.Process]::GetProcessById([int][IO.File]::ReadAllText($hold))
                $refused = Invoke-FixtureDevRun
                Assert-Fixture ($refused.Code -eq 1 -and $refused.Output -ceq $activeRun) "Not refused: $($refused.Output)"

                $first.Kill()
                $first.WaitForExit()
                $run = Invoke-FixtureDevRun
                Assert-Fixture (!$child.HasExited) 'The child of the killed run ended too early.'
                Assert-Fixture ($run.Code -eq 0 -and (Get-FixtureStateResource $dev) -join ',' -ceq 'terraform_data.group') `
                    "Blocked by the killed run: $($run.Output)"
            }
            finally {
                if (!$first.HasExited) { $first.Kill($true) }
                if ($child) { $child.Kill() }
                $first.Dispose()
            }
        }
    }

    Test-Case 'apply dev second run is not reported when the run lock cannot be opened' {
        Invoke-FixtureDev {
            New-FixturePrivateFolder $devPrivateDirectory
            New-FixtureLink (Join-Path $devPrivateDirectory 'run.lock') (Join-Path $devPrivateDirectory 'missing/run.lock')
            $run = Invoke-FixtureDevRun
            Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike '*Stopped: The run lock cannot be opened: Could not find *') `
                "Wrong reason: $($run.Output)"
            Assert-Fixture ('init' -cnotin $calls -and !(Get-FixturePlanFile)) "Terraform went on: $calls"
        }
    }

    Test-Case 'apply dev second run could not be stopped with locking switched off, so nothing runs' {
        Invoke-FixtureDev {
            $plan = Invoke-FixtureDevPlanOnly
            $before = Get-FixturePlanDigest
            $locking = $env:DOTNET_SYSTEM_IO_DISABLEFILELOCKING
            try {
                $env:DOTNET_SYSTEM_IO_DISABLEFILELOCKING = '1'
                foreach ($options in @('-PlanOnly'), @('-Apply',$plan.Digest)) {
                    $run = Invoke-FixtureSecondRun $dev $options
                    Assert-Fixture ($run.Code -eq 1 -and
                        $run.Output -ceq 'Stopped: File locking is switched off or ignored here, so a second run could not be stopped.') `
                        "Not stopped: $($run.Output)"
                }
            }
            finally { [Environment]::SetEnvironmentVariable('DOTNET_SYSTEM_IO_DISABLEFILELOCKING',($locking ?? [NullString]::Value)) }
            Assert-Fixture ($before -and (Get-FixturePlanDigest) -ceq $before -and (Get-FixtureStateDigest $dev) -ceq 'absent') `
                'The kept plan or the state changed.'
        }
    }
}
