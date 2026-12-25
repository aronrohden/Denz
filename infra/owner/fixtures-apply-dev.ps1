#Requires -Version 7.4
# infra/apply-dev.ps1 with stand-ins for Azure, disposable Git clones, and pinned Terraform with built-in resources and local state.
. "$PSScriptRoot/../apply-dev.ps1"
function Send-OwnerRequest { throw 'External request in fixture.' }
$devRepository = $devPrivateDirectory = $null
$realDevTerraform = ${function:Invoke-DevTerraform}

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

function New-FixtureDevClone {
    param([string]$Directory, [string]$Main)
    $origin = Join-Path $Directory 'origin'
    $statePath = Join-Path $Directory 'dev.tfstate'
    $null = & git init --quiet -b main $origin 2>$null
    $files = [ordered]@{
        '.gitignore' = ".terraform/`n*.tfstate`n*.tfstate.*`n*.tfplan`n*_override.tf`n"
        'infra/bootstrap/backend.tf' = "terraform {`n  backend `"local`" {`n    path = `"$($statePath.Replace('\','/'))`"`n  }`n}`n"
        'infra/bootstrap/main.tf' = $Main
        'infra/bootstrap/.terraform.lock.hcl' = "# synthetic`n"
        'infra/env/dev.tfvars' = "env = `"dev`"`n"
        'infra/function.tf' = "# synthetic`n"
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
    return @{ Origin = $origin; Clone = $clone; Root = (Join-Path $clone 'infra/bootstrap'); State = $statePath }
}

function Get-FixtureDevState {
    @{ version = 4; terraform_version = '1.14.9'; serial = 1; lineage = $foundationStateLineage; outputs = @{}; check_results = $null
        resources = @(@{ mode = 'data'; type = 'azurerm_client_config'; name = 'owner'; instances = @(@{ attributes = @{ id = 'fixture'; object_id = $owner } }) }) }
}

function Set-FixtureDevMain {
    param($Dev, [string]$Main)
    Add-FixtureDevCommit $Dev.Clone 'infra/bootstrap/main.tf' $Main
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
    $resources = (Get-Content -LiteralPath $Dev.State -Raw | ConvertFrom-Json).resources
    @($resources | Where-Object { $_.instances.Count } | ForEach-Object { "$($_.type).$($_.name)" } | Sort-Object)
}

function Get-FixturePlanFile {
    Get-ChildItem -LiteralPath $devPrivateDirectory -Recurse -File -ErrorAction SilentlyContinue |
        Where-Object Name -In 'plan.tfplan','plan.json','plan.txt','confirm.tfplan','confirm.json'
}

function Invoke-FixtureDevRun {
    $code = -1
    $lines = @(Invoke-DevApply ([ref]$code) *>&1 | ForEach-Object { "$_" })
    return @{ Code = $code; Output = ($lines -join "`n") }
}

# Runs a case in a fresh clone. The functions below are the only Azure and console the command sees.
function Invoke-FixtureDev {
    param([scriptblock]$Check, [string]$Main = $fixtureMain)
    $dir = [IO.Directory]::CreateTempSubdirectory('denz-apply-dev-')
    try {
        $dev = New-FixtureDevClone $dir.FullName $Main
        $devRepository = $dev.Clone
        $devPrivateDirectory = Join-Path $dir.FullName 'private'
        $azure = @{ State = (Get-FixtureDevState); Body = $null; Status = 200; Lease = 'available'
            Requests = [Collections.Generic.List[string]]::new() }
        $console = @{ Answer = 'yes'; Hook = $null; Prompts = [Collections.Generic.List[string]]::new() }
        $calls = [Collections.Generic.List[string]]::new()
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
            if ($Url -like '*comp=list*') {
                return @{ Status = 200; Body = "<EnumerationResults><Blobs><Blob><Name>bootstrap.tfstate</Name><VersionId>$version</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob></Blobs><NextMarker /></EnumerationResults>" }
            }
            if ($Url -cne "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate") { throw 'Unexpected state target.' }
            if ($azure.Status -ne 200) { return @{ Status = $azure.Status; Body = '' } }
            $text = if ($null -ne $azure.Body) { $azure.Body } else { ConvertTo-Json $azure.State -Depth 10 -Compress }
            $bytes = [Text.Encoding]::UTF8.GetBytes($text)
            $reply = @{ Status = 200; Length = [long]$bytes.Length; ETag = '"stable"'; 'x-ms-version-id' = $version
                'x-ms-lease-status' = $(if ($azure.Lease -ceq 'leased') { 'locked' } else { 'unlocked' }); 'x-ms-lease-state' = $azure.Lease }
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
        Assert-Fixture (($calls -join ',') -ceq 'version,init,plan,show,show,apply,plan') "Unexpected Terraform calls: $calls"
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
            $console.Hook = {
                $plan = Join-Path $devPrivateDirectory 'foundation/plan.tfplan'
                switch ($change) {
                    'altered' { [IO.File]::AppendAllText($plan,'x') }
                    'replaced' { [IO.File]::WriteAllText($plan,'another plan') }
                    'removed' { [IO.File]::Delete($plan) }
                }
            }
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
    param([string[]]$Arguments, [string]$Export)
    $result = @{ ExitCode = 0; Output = ''; Errors = '' }
    switch ($Arguments[0]) {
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
                param([string]$Directory, [string[]]$Arguments)
                $calls.Add($Arguments[0])
                Invoke-FixtureDevTerraform $Arguments $export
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
                param([string]$Directory, [string[]]$Arguments)
                $calls.Add($Arguments[0])
                Invoke-FixtureDevTerraform $Arguments $export
            }
            $console.Answer = 'delete'
            $run = Invoke-FixtureDevRun
            Assert-Fixture ($run.Code -eq 1 -and $run.Output.Contains("would delete or replace protected resources: $address. No apply is offered.")) `
                "Not refused: $($run.Output)"
            Assert-Fixture (!$console.Prompts.Count -and 'apply' -cnotin $calls) 'An apply was offered.'
        }
    }
}

Test-Case 'apply dev continues after a partial failure' {
    Invoke-FixtureDev {
        $allow = Join-Path (Split-Path $dev.Clone -Parent) 'allow'
        Set-FixtureDevMain $dev @"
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
        $run = Invoke-FixtureDevRun
        Assert-Fixture ($run.Code -eq 1 -and $run.Output -clike '*synthetic failure of the second resource*' -and
            $run.Output -clike '*foundation apply failed. What was achieved is kept.*') "Error not shown: $($run.Output)"
        Assert-Fixture ((Get-FixtureStateResource $dev) -join ',' -ceq 'terraform_data.first') 'The first resource was not kept.'
        Assert-Fixture (!(Get-FixturePlanFile)) 'Plan files remain.'

        [IO.File]::WriteAllText($allow,'')
        $console.Prompts.Clear()
        $again = Invoke-FixtureDevRun
        Assert-Fixture ($again.Code -eq 0 -and $console.Prompts.Count -eq 1 -and $again.Output -cmatch 'add\s+terraform_data\.second' -and
            $again.Output -cnotmatch 'terraform_data\.first' -and
            $again.Output -clike '*Plan: 1 to add, 0 to change, 0 to replace, 0 to delete.*') "Not only the remainder: $($again.Output)"
        Assert-Fixture ((Get-FixtureStateResource $dev) -join ',' -ceq 'terraform_data.first,terraform_data.second') 'Not completed.'
    }
}

Test-Case 'apply dev warns about unsaved state and plans nothing until it is restored' {
    Invoke-FixtureDev {
        $null = Invoke-FixtureDevRun
        Set-FixtureDevMain $dev ($fixtureMain.Replace('"one"','"two"'))
        # Terraform cannot write its backup over a directory, so the state cannot be saved.
        $console.Hook = {
            [IO.File]::Delete("$($dev.State).backup")
            $null = [IO.Directory]::CreateDirectory("$($dev.State).backup")
        }
        $run = Invoke-FixtureDevRun
        $errored = Join-Path $dev.Root 'errored.tfstate'
        Assert-Fixture ($run.Code -eq 1 -and (Test-Path -LiteralPath $errored) -and $run.Output -clike '*Failed to save state*' -and
            $run.Output.Contains("WARNING: Terraform could not save the state to Azure. Unsaved state is in $errored.")) "No warning: $($run.Output)"
        $unsaved = (Get-FileHash -LiteralPath $errored).Hash
        $calls.Clear()
        $console.Prompts.Clear()
        $again = Invoke-FixtureDevRun
        Assert-Fixture ($again.Code -eq 1 -and $again.Output.Contains("Stopped: Unsaved state exists: $errored.") -and
            $again.Output -clike '*One-off state restore*') "Planned over unsaved state: $($again.Output)"
        Assert-Fixture (($calls -join ',') -ceq 'version' -and !$console.Prompts.Count) "Terraform went on: $calls"
        Assert-Fixture ((Get-FileHash -LiteralPath $errored).Hash -ceq $unsaved) 'The unsaved state changed.'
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
    'hidden edit' = 'Commit or remove these changes under infra/ first:*infra/bootstrap/main.tf*'
    'main changed compute' = 'main has infrastructure changes that this branch lacks.*git merge origin/main*'
    'main changed foundation' = 'main has infrastructure changes that this branch lacks.*git merge origin/main*'
    'main changed environment' = 'main has infrastructure changes that this branch lacks.*git merge origin/main*'
    'origin unreachable' = 'Cannot fetch main from origin.*'
}
foreach ($scenario in $sourceCases.Keys) {
    Test-Case "apply dev source check: $scenario" {
        Invoke-FixtureDev {
            $main = Join-Path $dev.Root 'main.tf'
            switch ($scenario) {
                'modified file' { [IO.File]::AppendAllText($main,"# local`n") }
                'untracked file' { [IO.File]::WriteAllText((Join-Path $dev.Clone 'infra/new.tf'),'') }
                'ignored override' { [IO.File]::WriteAllText((Join-Path $dev.Root 'extra_override.tf'),'') }
                'hidden edit' {
                    $null = Invoke-FixtureGit $dev.Clone update-index --skip-worktree infra/bootstrap/main.tf
                    [IO.File]::AppendAllText($main,"# local`n")
                }
                'main changed compute' { Add-FixtureDevCommit $dev.Origin 'infra/function.tf' "# main`n" }
                'main changed foundation' { Add-FixtureDevCommit $dev.Origin 'infra/bootstrap/main.tf' "# main`n" }
                'main changed environment' { Add-FixtureDevCommit $dev.Origin 'infra/env/dev.tfvars' "# main`n" }
                'origin unreachable' { $null = Invoke-FixtureGit $dev.Clone remote set-url origin "$($dev.Origin)-absent" }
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
}
foreach ($scenario in $identityCases.Keys) {
    Test-Case "apply dev tools and sign-in check: $scenario" {
        Invoke-FixtureDev {
            $previousClient, $previousVariable = $env:ARM_CLIENT_ID, $env:TF_VAR_location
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
            finally { $env:ARM_CLIENT_ID, $env:TF_VAR_location = $previousClient, $previousVariable }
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

# The script in its own process, so it has to load everything it uses by itself.
Test-Case 'apply dev script runs on its own' {
    $dir = [IO.Directory]::CreateTempSubdirectory('denz-apply-dev-script-')
    try {
        $dev = New-FixtureDevClone $dir.FullName $fixtureMain
        $worker = Join-Path $dir.FullName 'worker.ps1'
        [IO.File]::WriteAllText($worker,@'
param($Script, $Clone, $Private, $State)
. $Script
$devRepository = $Clone
$devPrivateDirectory = $Private
$bytes = [Text.Encoding]::UTF8.GetBytes($State)
function Connect-Owner {
    @{ Owner = '11111111-1111-4111-8111-111111111111'; Deadline = [Threading.CancellationTokenSource]::new()
        Client = [Net.Http.HttpClient]::new(); 'https://storage.azure.com' = 'fixture-token' }
}
function Send-OwnerRequest {
    param($Transport, $Url, $Method = 'GET', [switch]$StateBytes)
    $version = '2026-12-21T12:00:00.0000000Z'
    if ($Url -like '*comp=list*') {
        return @{ Status = 200; Body = "<EnumerationResults><Blobs><Blob><Name>bootstrap.tfstate</Name><VersionId>$version</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob></Blobs><NextMarker /></EnumerationResults>" }
    }
    @{ Status = 200; Bytes = $bytes; Length = [long]$bytes.Length; ETag = '"stable"'; 'x-ms-version-id' = $version
        'x-ms-lease-status' = 'unlocked'; 'x-ms-lease-state' = 'available' }
}
function Read-Host { 'yes' }
$code = -1
Invoke-DevApply ([ref]$code)
exit $code
'@)
        $script = Join-Path $PSScriptRoot '../apply-dev.ps1'
        $state = ConvertTo-Json (Get-FixtureDevState) -Depth 10 -Compress
        $output = @(pwsh -NoProfile -NonInteractive -File $worker $script $dev.Clone (Join-Path $dir.FullName 'private') $state *>&1) -join "`n"
        Assert-Fixture ($LASTEXITCODE -eq 0 -and $output -clike '*A second plan confirms that nothing is left to change.*') "Failed: $output"
        Assert-Fixture ((Get-FixtureStateResource $dev) -join ',' -ceq 'terraform_data.group') 'Not applied.'
        $output = @(pwsh -NoProfile -NonInteractive -File $script -Unknown *>&1) -join "`n"
        Assert-Fixture ($LASTEXITCODE -ne 0 -and $output -clike "*parameter name 'Unknown'*") "Unknown parameter accepted: $output"
    }
    finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
}
