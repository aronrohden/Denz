#Requires -Version 7.4

function Get-FixtureOwnerTransport {
    param([string]$Id)
    @{ Owner = $Id; Deadline = [Threading.CancellationTokenSource]::new(); Client = [Net.Http.HttpClient]::new() }
}

function Get-FixtureProtectedPlan {
    param([string]$Mode)
    $settings = @(@{ name = 'AzureWebJobsStorage__clientId'; value = $backend },
        @{ name = 'DenzStorage__clientId'; value = $backend }, @{ name = 'OpenApi__HideDocument'; value = 'true' })
    $before = $settings
    if ($Mode -in 'valid correction','unrelated correction','intent changed') {
        $settings = @($settings[2],$settings[0],$settings[1])
    }
    if ($Mode -eq 'intent changed') { $settings[0] = @{ name = 'OpenApi__HideDocument'; value = 'false' } }
    $properties = @{ siteConfig = @{ appSettings = $settings }; httpsOnly = $true }
    if ($Mode -eq 'unrelated correction') { $properties.httpsOnly = $false }
    $site = @{ name = 'func-denz-dev-swc'; parent_id = $devGroup; body = @{ properties = $properties } }
    $web = @{ name = 'web'; parent_id = $siteId; body = @{ properties = @{
        minTlsVersion = '1.2'; scmMinTlsVersion = '1.2'; http20Enabled = $true; cors = @{ allowedOrigins = @() } } } }
    $actions = if ($Mode -eq 'reference' -or $Mode -eq 'no site correction') { 'no-op' } else { 'update' }
    $plan = @{ format_version = '1.2'; complete = ($Mode -ne 'incomplete correction'); errored = $false; applyable = ($actions -eq 'update')
        planned_values = @{ root_module = @{ resources = @(
            @{ address = 'azapi_resource.backend'; values = $site },
            @{ address = 'azapi_update_resource.web'; values = $web }) } }
        resource_changes = @(@{ address = 'azapi_resource.backend'; change = @{ actions = @($actions); after = $site
            before = @{ body = @{ properties = @{ siteConfig = @{ appSettings = $before } } } }; after_unknown = @{} } }) }
    return $plan
}

function Get-FixtureProtectedSnapshotExport {
    param([string]$Mode)
    $planMode = if ($Mode -cin 'valid correction','no site correction','unrelated correction','intent changed','incomplete correction') { $Mode }
    else { 'reference' }
    $plan = Get-FixtureProtectedPlan $planMode
    $plan.variables = @{ env = @{ value = 'dev' } }
    $site,$web = $plan.planned_values.root_module.resources
    $site.type = 'azapi_resource'; $site.mode = 'managed'
    $web.type = 'azapi_update_resource'; $web.mode = 'managed'
    $site.values.type = 'Microsoft.Web/sites@2025-03-01'
    $site.values.location = 'swedencentral'
    $site.values.tags = @{ project = 'denz'; env = 'dev'; 'managed-by' = 'terraform' }
    $web.values.type = 'Microsoft.Web/sites/config@2025-03-01'
    $siteChange = $plan.resource_changes[0]
    $siteChange.type = $site.type; $siteChange.mode = $site.mode
    $before = $site.values.Clone()
    if ($siteChange.change.actions[0] -cne 'no-op') { $before.body = $siteChange.change.before.body }
    $siteChange.change.before = $before
    $plan.resource_changes += @{ address = $web.address; mode = $web.mode; type = $web.type
        change = @{ actions = @('no-op'); before = $web.values; after = $web.values; after_unknown = @{} } }
    $plan.prior_state = @{ values = @{ root_module = @{ resources = @(
        @{ address = $site.address; type = $site.type; mode = $site.mode; values = $before },$web) } } }
    if ($Mode -ceq 'benign auth-related names') {
        $site.values.body.properties.siteConfig.appSettings += @{ name = 'AuthorizationPolicy'; value = 'Basic tier' }
    }
    $credential = switch ($Mode) {
        'Basic authorization' { @{ name = 'Authorization'; value = $basicFixture } }
        'serialized Basic full value' { @{ name = 'CustomSetting'; value = $basicFixture } }
        'serialized client certificate' { @{ name = 'client_certificate'; value = 'fixture-private' } }
        { $_ -cin 'setting credential','serialized credential' } { @{ name = 'AzureWebJobsStorage__AccountKey'; value = 'fixture-private' } }
    }
    if ($credential) {
        $site.values.body.properties.siteConfig.appSettings += $credential
        if ($Mode -clike 'serialized*') { $site.values.body = ConvertTo-Json $site.values.body -Depth 10 -Compress }
    }
    if ($Mode -ceq 'incomplete reference export') { $plan.complete = $false }
    if ($Mode -ceq 'malformed reference export') { $plan.complete = 'true' }
    return ConvertTo-Json $plan -Depth 25 -Compress
}

function Invoke-FixtureCorrectiveDeployment {
    param([string]$Repository, $Run, [string]$OldRevision, [string]$Plan)
    $bash = if ($IsWindows) {
        # Use Git Bash, including when only Git's cmd directory is on PATH.
        $git = Get-Command git -CommandType Application -All | Select-Object -First 1
        $gitBash = Join-Path (Split-Path (Split-Path $git.Source -Parent) -Parent) 'bin/bash.exe'
        if (Test-Path -LiteralPath $gitBash -PathType Leaf) { $gitBash }
    }
    else {
        (Get-Command bash -CommandType Application -All -ErrorAction SilentlyContinue | Select-Object -First 1).Source
    }
    if (!$bash -or !(Get-Command jq -CommandType Application -ErrorAction SilentlyContinue)) { throw 'The corrective workflow fixture requires Bash and jq on PATH.' }
    Push-Location -LiteralPath $Repository
    try {
        $receipt = @(& $bash backend/scripts/test-deploy-workflow.sh --corrective-approval $Run.id $Run.head_sha $OldRevision $Plan.Replace('\','/') 16116105 2>$null)
        if ($LASTEXITCODE -or $receipt.Count -ne 1 -or $receipt[0] -cne "$($Run.id) $($Run.head_sha)") {
            throw 'The controlled workflow did not prove the exact corrective apply.'
        }
    }
    finally { Pop-Location }
}

function Test-ProtectedSnapshotOrchestration {
    foreach ($mode in 'clean','local apply without migration','bootstrap drift','missing settings','changed settings','unexpected settings','duplicate settings','changed web configuration',
        'inaccessible settings','stale bootstrap during comparison','unknown revision','wrong bootstrap workspace','wrong dev workspace','unsafe health',
        'degraded drift','degraded clean','stale health drift','stale health clean','malformed stale SHA','revision changes during recheck',
        'apply output failure','overlapping apply evidence',
        'review and fresh sign-off','stale health correction','unrelated ancestry','unrelated source','bootstrap source in dev correction',
        'no site correction','unrelated correction','intent changed','incomplete correction','stale correction','protected settings change during correction',
        'setting credential','serialized credential','Basic authorization','serialized Basic full value','serialized client certificate',
        'benign auth-related names','incomplete reference export','malformed reference export','contradictory bootstrap output','contradictory dev output') {
        Test-Case "protected snapshot orchestration $mode" {
            $dir = [IO.Directory]::CreateTempSubdirectory('denz-protected-snapshot-')
            try {
                $fixture = Initialize-FixtureApplyCheckout (Join-Path $dir.FullName 'foundation') remote
                $approval = $fixture.Approval
                $journalPath = Join-Path $dir.FullName 'foundation/private/bootstrap-attempts'
                function Get-BootstrapApplyJournalPath { $journalPath }
                $foundationBody = ConvertTo-Json (Get-BootstrapFixtureState) -Depth 30 -Compress
                $sourceMode = if ($mode -ceq 'clean') { 'after resolved migration' } else { $mode }
                $sourceSerial = if ($mode -ceq 'clean') { 0L } else { 1L }
                Write-FixtureBootstrapSourceProof $approval $sourceMode $owner $sourceSerial (Get-OwnerOperationFingerprint $foundationBody)
                $journalBefore = Get-SnapshotFileDigest $journalPath
                $dev = (Initialize-FixtureApplyCheckout (Join-Path $dir.FullName 'dev') remote).Approval.Checkout
                $candidate = Join-Path $dir.FullName 'candidate'
                $devRoot = Join-Path $dev 'infra'
                $devMetadata = Join-Path $devRoot '.terraform/terraform.tfstate'
                $null = [IO.Directory]::CreateDirectory((Split-Path $devMetadata -Parent))
                $null = [IO.Directory]::CreateDirectory((Join-Path $devRoot 'env'))
                foreach ($name in 'backend.tf','function.tf','.terraform.lock.hcl','env/dev.tfvars') {
                    [IO.File]::Copy((Join-Path $infra $name),(Join-Path $devRoot $name))
                }
                $metadata = Read-FixtureBackendConfig dev
                $metadata.version = 3; $metadata.terraform_version = '1.14.9'
                $metadataBody = ConvertTo-Json $metadata -Depth 6 -Compress
                [IO.File]::WriteAllText($devMetadata,$metadataBody)
                & git -C $dev add -- infra *> $null
                if ($LASTEXITCODE) { throw 'Synthetic dev staging failed.' }
                & git -C $dev -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false commit -qm 'Applied dev fixture' *> $null
                if ($LASTEXITCODE) { throw 'Synthetic dev commit failed.' }
                $sha = & git -C $dev rev-parse HEAD
                $source = if ($mode -ceq 'unrelated ancestry') { $approval.Checkout } else { $dev }
                & git clone --quiet --local -- $source $candidate *> $null
                if ($LASTEXITCODE) { throw 'Synthetic corrective checkout failed.' }
                $candidateRoot = Join-Path $candidate 'infra'
                $candidateMetadata = Join-Path $candidateRoot '.terraform/terraform.tfstate'
                $null = [IO.Directory]::CreateDirectory((Split-Path $candidateMetadata -Parent))
                [IO.File]::WriteAllText($candidateMetadata,$metadataBody)
                if ($mode -ceq 'unrelated ancestry') {
                    $null = [IO.Directory]::CreateDirectory((Join-Path $candidateRoot 'env'))
                    foreach ($name in 'backend.tf','function.tf','.terraform.lock.hcl','env/dev.tfvars') {
                        [IO.File]::Copy((Join-Path $devRoot $name),(Join-Path $candidateRoot $name))
                    }
                }
                [IO.File]::AppendAllText((Join-Path $candidateRoot 'function.tf'),"`n# reviewed synthetic correction`n")
                if ($mode -ceq 'unrelated source') { [IO.File]::WriteAllText((Join-Path $candidate 'fixture-private.txt'),'private') }
                if ($mode -ceq 'bootstrap source in dev correction') { [IO.File]::AppendAllText((Join-Path $candidateRoot 'bootstrap/backend.tf'),"`n# unrelated bootstrap change`n") }
                & git -C $candidate add --all *> $null
                if ($LASTEXITCODE) { throw 'Synthetic correction staging failed.' }
                & git -C $candidate -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false commit -qm 'Candidate dev fixture' *> $null
                if ($LASTEXITCODE) { throw 'Synthetic corrective commit failed.' }
                $candidateSha = & git -C $candidate rev-parse HEAD
                if ($mode -ceq 'wrong dev workspace') { [IO.File]::WriteAllText((Join-Path $devRoot '.terraform/environment'),'other') }
                if ($mode -ceq 'wrong bootstrap workspace') { [IO.File]::WriteAllText((Join-Path $approval.Root '.terraform/environment'),'other') }
                $foundation = [Text.Encoding]::UTF8.GetBytes($foundationBody)
                $devBytes = [Text.Encoding]::UTF8.GetBytes($stateJson)
                $inspection = Get-FixtureSnapshotInspection $approval $foundation
                $check = @{ DevCheckout = $dev; Revision = $sha; RunId = '17'; BootstrapContext = $inspection.Context
                    SnapshotClearance = $inspection.Clearance; Exclusivity = $inspection.Exclusivity; CurrentConversation = $inspection.CurrentConversation
                    ExpectedState = $inspection.ExpectedState; RecoveryCopies = $inspection.RecoveryCopies
                    Clearance = @{ Status = 'independently cleared'; ToolingRevision = Get-OwnerToolingRevision; Procedure = 'protected verification' } }
                $correction = $mode -cin 'review and fresh sign-off','stale health correction','unrelated ancestry','unrelated source','bootstrap source in dev correction',
                    'no site correction','unrelated correction','intent changed','incomplete correction','stale correction','protected settings change during correction'
                if ($correction) {
                    $check.CorrectionCheckout = $candidate
                    $check.CorrectionRevision = if ($mode -ceq 'stale correction') { $sha } else { $candidateSha }
                }
                $events = [Collections.Generic.List[string]]::new()
                $historyRefusal = switch ($mode) {
                    'apply output failure' { 'Successful apply not verified.' }
                    'overlapping apply evidence' { 'Protected apply intervals overlap or cannot be ordered.' }
                }
                $runs = @{ ExpectedRevision = $sha; ExpectedId = '17'; History = 0; Settings = 0; Plans = 0; BootstrapHeads = 0
                    Gate = 'pending'; DevPlans = 0; CorrectionExport = $null; HistoryFailure = $null }
                $appliedRun = Get-FixtureDeploymentRun 17 $sha
                if ($mode -ceq 'apply output failure' -or $mode -clike 'stale health *') { $appliedRun.conclusion = 'failure' }
                $appliedJob = Get-FixtureDeploymentJob $appliedRun 1 0
                $deploymentGate = @{ Run = Get-FixtureDeploymentRun 18 $candidateSha waiting; Job = $null }
                if ($mode -ceq 'apply output failure') { $appliedJob.steps[0].conclusion = 'failure' }
                if ($mode -ceq 'overlapping apply evidence') {
                    $appliedJob.steps[0].completed_at = $date.AddMinutes(8)
                    $appliedJob.completed_at = $date.AddMinutes(9)
                    $deploymentGate.Run.status = 'completed'
                    $deploymentGate.Job = Get-FixtureDeploymentJob $deploymentGate.Run 1 2
                }
                $realAppliedRevision = ${function:Assert-DeploymentRevision}
                function Read-GitHubEvidence {
                    param([string]$Endpoint,[switch]$Paginate)
                    if (!$Paginate) { throw 'Expected paginated GitHub evidence.' }
                    switch -CaseSensitive ($Endpoint) {
                        "$repoApi/actions/workflows/deploy-dev.yml/runs?branch=main&per_page=100" {
                            if ($historyRefusal) { $events.Add('history-runs') }
                            return @{ total_count = 2L; workflow_runs = @($appliedRun,$deploymentGate.Run) }
                        }
                        "$repoApi/actions/runs/17/attempts/1/jobs?per_page=100" {
                            if ($historyRefusal) { $events.Add('history-jobs-17') }
                            return @{ total_count = 1L; jobs = @($appliedJob) }
                        }
                        "$repoApi/actions/runs/18/attempts/1/jobs?per_page=100" {
                            if ($historyRefusal) { $events.Add('history-jobs-18') }
                            if ($deploymentGate.Job) { return @{ total_count = 1L; jobs = @($deploymentGate.Job) } }
                            return @{ total_count = 0L; jobs = @() }
                        }
                        default { throw 'Unexpected GitHub evidence request.' }
                    }
                }
                function Connect-Owner { Get-FixtureOwnerTransport $owner }
                function Get-DenzPrincipal { @{ backendClient = $backend } }
                function gh { $runs.Gate = 'approved'; throw 'Unexpected deployment approval.' }
                function Assert-DeploymentRevision {
                    param($Revision,$RunId)
                    $events.Add('history')
                    $runs.History++
                    if ($mode -ceq 'revision changes during recheck' -and $runs.History -gt 1) {
                        $deploymentGate.Run.status = 'completed'
                        $deploymentGate.Job = Get-FixtureDeploymentJob $deploymentGate.Run 1 5
                    }
                    if ($historyRefusal -or $mode -cin 'review and fresh sign-off','revision changes during recheck' -or $mode -clike 'stale health *') {
                        try { return & $realAppliedRevision $Revision $RunId }
                        catch { $runs.HistoryFailure = $_.Exception.Message; throw }
                    }
                    if ($Revision -cne $runs.ExpectedRevision -or $RunId -cne $runs.ExpectedId -or $mode -ceq 'unknown revision') {
                        throw 'fixture-private deployment evidence unavailable'
                    }
                    return @{ id = $RunId; head_sha = $Revision }
                }
                function Read-OwnerResource {
                    param($Transport,$Path)
                    if ($Transport.Owner -cne $owner) { throw 'Wrong fixture owner.' }
                    if ($Path -ceq $siteId) {
                        if ($historyRefusal) { $events.Add('health-site') }
                        return @{ properties = @{ defaultHostName = 'func-denz-dev-swc.azurewebsites.net' } }
                    }
                    if ($Path -ceq "$siteId/config/web") {
                        $events.Add('web')
                        return @{ properties = @{ minTlsVersion = '1.2'; scmMinTlsVersion = '1.2'
                            http20Enabled = ($mode -cne 'changed web configuration'); cors = $null } }
                    }
                    throw 'Unexpected ARM resource.'
                }
                function Send-OwnerRequest {
                    param($Transport,$Url,$Method = 'GET',[switch]$Anonymous,[switch]$StateBytes)
                    if ($Transport.Owner -cne $owner) { throw 'Wrong fixture owner.' }
                    if ($Url -ceq 'https://func-denz-dev-swc.azurewebsites.net/api/health' -and $Anonymous -and $Method -ceq 'GET') {
                        $events.Add('health')
                        $degraded = $mode -clike 'degraded *'
                        $health = if ($degraded) { @{ status = 'degraded'; storage = 'unavailable' } } else { @{ status = 'ok'; storage = 'ok' } }
                        $health.version = if ($mode -clike 'stale health*') { 'b' * 64 }
                        elseif ($deploymentGate.Job) { $deploymentGate.Job.head_sha }
                        else { $runs.ExpectedRevision }
                        if ($mode -ceq 'malformed stale SHA') { $health.version = 'fixture-private' }
                        if ($mode -ceq 'unsafe health') { $health.detail = 'fixture-private' }
                        return @{ Status = $(if ($degraded) { 503 } else { 200 }); Body = ConvertTo-Json $health -Compress }
                    }
                    if ($Url -ceq "$arm$siteId/config/appsettings/list?api-version=2025-03-01" -and !$Anonymous -and $Method -ceq 'POST') {
                        $events.Add('settings'); $runs.Settings++
                        if ($mode -ceq 'inaccessible settings' -or $runs.BlockSettings) { return @{ Status = 403; Body = 'fixture-private' } }
                        $settings = @{ AzureWebJobsStorage__clientId = $backend; DenzStorage__clientId = $backend; OpenApi__HideDocument = 'true' }
                        if (($correction -or $mode -cin 'changed settings','degraded drift','stale health drift') -and !$deploymentGate.Job) {
                            $settings.OpenApi__HideDocument = 'fixture-private'
                        }
                        if ($mode -ceq 'missing settings' -or ($mode -ceq 'protected settings change during correction' -and $runs.Settings -gt 1)) {
                            $settings.Remove('OpenApi__HideDocument')
                        }
                        if ($mode -ceq 'unexpected settings') { $settings.FixturePrivate = 'fixture-private' }
                        if ($mode -ceq 'benign auth-related names') { $settings.AuthorizationPolicy = 'Basic tier' }
                        $response = ConvertTo-Json @{ id = "$siteId/config/appsettings"; properties = $settings } -Compress
                        if ($mode -ceq 'duplicate settings') {
                            $response = $response.Replace('"OpenApi__HideDocument":"true"',
                                '"OpenApi__HideDocument":"true","openapi__hidedocument":"fixture-private"')
                        }
                        return @{ Status = 200; Body = $response }
                    }
                    if ($Anonymous -or $Method -cnotin 'GET','HEAD') { throw 'Unexpected storage operation.' }
                    foreach ($target in 'bootstrap','dev') {
                        $version = '2026-12-21T12:00:00.0000000Z'
                        $container = "$stateOrigin/tfstate-$target"
                        if ($Url -ceq "$container`?restype=container&comp=list&prefix=$target.tfstate&include=versions,deleted" -and $Method -ceq 'GET') {
                            $events.Add("$target-list")
                            return @{ Status = 200; Body = "<EnumerationResults><Blobs><Blob><Name>$target.tfstate</Name><VersionId>$version</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob></Blobs><NextMarker /></EnumerationResults>" }
                        }
                        if ($Url -cne "$container/$target.tfstate" -or $StateBytes -ne ($Method -ceq 'GET')) { continue }
                        $bytes = if ($target -ceq 'bootstrap') { $foundation } else { $devBytes }
                        $events.Add("$target-$Method")
                        if ($target -ceq 'bootstrap' -and $Method -ceq 'HEAD') { $runs.BootstrapHeads++ }
                        $etag = if ($target -ceq 'bootstrap' -and $Method -ceq 'HEAD' -and
                            ($runs.BlockFreshBootstrap -or ($mode -ceq 'stale bootstrap during comparison' -and $runs.BootstrapHeads -gt 3))) {
                            '"new"'
                        } else { '"stable"' }
                        return @{ Status = 200; ETag = $etag; 'x-ms-version-id' = $version; 'x-ms-lease-status' = 'unlocked'
                            'x-ms-lease-state' = 'available'; Bytes = [byte[]]$bytes; Length = [long]$bytes.Length }
                    }
                    throw 'Unexpected protected verification request.'
                }
                function Invoke-SnapshotTerraform {
                    param($Root,$Arguments,[switch]$CaptureOutput)
                    $devPlan = [IO.File]::Exists((Join-Path $Root 'dev.tfvars'))
                    $target = if ($devPlan) { 'dev' } else { 'bootstrap' }
                    $command = $Arguments[0]
                    $events.Add("$target-$command")
                    if (!$Root.StartsWith("$(Split-Path $journalPath -Parent)\snapshot-",[StringComparison]::Ordinal) -or
                        [IO.File]::ReadAllText((Join-Path $Root 'backend.tf')) -cne $bootstrapLocalOverride) { throw 'Terraform opened a non-isolated checkout.' }
                    $local = @{ type = 'local'; config = @{ path = $null; workspace_dir = $null } }
                    switch ($command) {
                        'version' { return @{ ExitCode = 0; Output = '{"terraform_version":"1.14.9"}' } }
                        'init' {
                            $null = [IO.Directory]::CreateDirectory((Join-Path $Root '.terraform'))
                            [IO.File]::WriteAllText((Join-Path $Root '.terraform/terraform.tfstate'),(ConvertTo-Json @{
                                backend = $local; version = 3; terraform_version = '1.14.9' } -Depth 6))
                        }
                        'workspace' { return @{ ExitCode = 0; Output = 'default' } }
                        'plan' {
                            $runs.Plans++
                            if ($devPlan) { $runs.DevPlans++ }
                            $inputs = @(Get-ChildItem -LiteralPath $Root -Filter '*.tf' | Where-Object Name -CNE 'backend.tf' | ForEach-Object Name)
                            $path = Join-Path $Root 'inspection.tfplan'
                            $expectedArguments = "plan|-input=false|-lock=false|-refresh=true|-detailed-exitcode|-out=$path"
                            if ($devPlan) { $expectedArguments += '|-var-file=dev.tfvars' }
                            if (($Arguments -join '|') -cne $expectedArguments) { throw 'Unexpected Protected plan arguments.' }
                            [IO.File]::Delete($path)
                            $body = if ($devPlan) { $stateJson } else { $foundationBody }
                            Write-FixtureSavedPlan @{ Root = $Root; PlanPath = $path } $local default $body `
                                ([DateTimeOffset]::UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'",[Globalization.CultureInfo]::InvariantCulture)) `
                                -Isolated -AdditionalFiles $inputs
                            $changed = if ($devPlan) { $runs.UncorrectedDevPlan -or ($runs.DevPlans -eq 2 -and $mode -cne 'no site correction') }
                            else { $mode -ceq 'bootstrap drift' }
                            return @{ ExitCode = $(if ($changed) { 2 } else { 0 }) }
                        }
                        'show' {
                            $path = Join-Path $Root 'inspection.tfplan'
                            if (($Arguments -join '|') -cne "show|-json|$path" -or ![IO.File]::Exists($path)) {
                                throw 'Unexpected Protected plan export.'
                            }
                            if (!$devPlan) {
                                $exportMode = switch ($mode) { 'bootstrap drift' { 'drift' } 'contradictory bootstrap output' { 'contradictory output' } default { 'no-op' } }
                                return @{ ExitCode = 0; Output = Get-FixtureSnapshotExport $exportMode }
                            }
                            $variant = 'reference'
                            if ($runs.DevPlans -eq 2) {
                                $variant = if ($mode -cin 'no site correction','unrelated correction','intent changed','incomplete correction') { $mode } else { 'valid correction' }
                            }
                            if ($runs.UncorrectedDevPlan) { $variant = 'valid correction' }
                            if ($mode -cin 'setting credential','serialized credential','Basic authorization','serialized Basic full value','serialized client certificate',
                                'benign auth-related names','incomplete reference export','malformed reference export') { $variant = $mode }
                            $export = Get-FixtureProtectedSnapshotExport $variant
                            if ($mode -ceq 'contradictory dev output') {
                                $plan = Read-OwnerJson $export
                                $plan.output_changes = @{ reviewed = @{ actions = @('no-op'); before = 'before'; after = 'after' } }
                                $export = ConvertTo-Json $plan -Compress -Depth 25
                            }
                            if ($mode -ceq 'review and fresh sign-off' -and $runs.DevPlans -eq 2 -and $variant -ceq 'valid correction') {
                                $runs.CorrectionExport = $export
                            }
                            return @{ ExitCode = 0; Output = $export }
                        }
                        default { throw 'Unexpected Terraform command.' }
                    }
                    return @{ ExitCode = 0 }
                }
                $code = -1
                $exportFailure = @{ Expected = switch ($mode) {
                    { $_ -cin 'setting credential','serialized credential','Basic authorization','serialized client certificate' } { 'Unexpected credential field.' }
                    'serialized Basic full value' { 'Unexpected credential material.' }
                    { $_ -cin 'incomplete reference export','malformed reference export' } { 'Owner plan policy failed.' }
                }; Actual = $null }
                if ($exportFailure.Expected) {
                    $realDevExport = ${function:Read-IsolatedDevPlan}
                    function Read-IsolatedDevPlan {
                        param([string]$Root,[string]$Path,[int]$PlanExit)
                        try { & $realDevExport $Root $Path $PlanExit }
                        catch { $exportFailure.Actual = $_.Exception.Message; throw }
                    }
                }
                $output = @(Invoke-OwnerProtectedVerification @check -ExitCode ([ref]$code) *>&1)
                $expected = switch ($mode) {
                    { $_ -cin 'clean','benign auth-related names' } { 0 }
                    { $_ -cin 'bootstrap drift','missing settings','changed settings','unexpected settings','duplicate settings','changed web configuration',
                        'degraded drift','stale health drift','review and fresh sign-off','stale health correction' } { 2 }
                    default { 1 }
                }
                $expectedPlans = switch ($mode) {
                    { $_ -cin 'unknown revision','wrong dev workspace','wrong bootstrap workspace','unsafe health','malformed stale SHA',
                        'local apply without migration','apply output failure','overlapping apply evidence' } { 0 }
                    'contradictory bootstrap output' { 1 }
                    { $_ -cin 'review and fresh sign-off','stale health correction','no site correction','unrelated correction','intent changed','incomplete correction',
                        'protected settings change during correction' } { 3 }
                    default { 2 }
                }
                if ($code -ne $expected -or $runs.Plans -ne $expectedPlans -or $runs.Gate -cne 'pending' -or "$output" -match 'fixture-private' -or
                    (Get-SnapshotFileDigest $journalPath) -cne $journalBefore) { throw "Protected verification used the wrong evidence or scope ($code; $($events -join ',')): $output" }
                if ($mode -ceq 'local apply without migration' -and $events.Count) { throw 'Local provenance alone reached Protected verification.' }
                if ($historyRefusal) {
                    $historySequence = 'history,history-runs,history-jobs-17'
                    if ($mode -ceq 'overlapping apply evidence') { $historySequence += ',history-jobs-18' }
                    if ($runs.HistoryFailure -cne $historyRefusal -or ($events -join ',') -cne $historySequence -or $runs.Settings) {
                        throw 'Unverified apply evidence did not stop at the expected history refusal.'
                    }
                }
                if ($mode -ceq 'malformed stale SHA' -and (($events -join ',') -cne 'history,health' -or $runs.Settings)) {
                    throw 'Malformed stale health reached planning or settings.'
                }
                if ($mode -ceq 'revision changes during recheck' -and $runs.HistoryFailure -cne 'A later apply superseded the reference.') {
                    throw 'The final history check did not refuse a superseded revision.'
                }
                $sequence = 'history,health,bootstrap-GET,bootstrap-list,bootstrap-version,bootstrap-init,bootstrap-workspace,bootstrap-HEAD,bootstrap-plan,bootstrap-HEAD,bootstrap-show,bootstrap-HEAD,dev-GET,dev-list,dev-version,dev-init,dev-workspace,dev-HEAD,dev-plan,dev-HEAD,dev-show,dev-HEAD,settings,web,health,history'
                if ($mode -clike 'contradictory * output') {
                    $lastShow = if ($mode -ceq 'contradictory bootstrap output') { 'bootstrap-show' } else { 'dev-show' }
                    if ($lastShow -cnotin $events -or $runs.Settings -or ($mode -ceq 'contradictory bootstrap output' -and $runs.DevPlans)) {
                        throw 'Contradictory output did not stop Protected comparison.'
                    }
                }
                elseif ($expectedPlans -ge 2 -and !$exportFailure.Expected -and $mode -cne 'inaccessible settings' -and ($events -join ',') -cnotlike "$sequence*") {
                    throw 'Applied evidence, plans and protected reads were not sequenced.'
                }
                $refusal = if ($exportFailure.Expected -clike 'Unexpected credential*') {
                    'Incomplete verification: Protected. Unexpected credential evidence; notify the owner privately.'
                } else { 'Incomplete verification: Protected. No approval or sign-off.' }
                if ($expected -eq 1 -and ($output.Count -ne 1 -or $output[0] -cne $refusal)) {
                    throw 'Incomplete protected verification reported a verdict.'
                }
                if ($exportFailure.Expected -and ($exportFailure.Actual -cne $exportFailure.Expected -or
                    ($events -join ',') -cne $sequence.Substring(0,$sequence.IndexOf(',dev-HEAD,settings')))) {
                    throw 'The isolated dev export denial did not stop before live settings or sign-off.'
                }
                if ($expected -eq 0 -and (($events -join ',') -cne "$sequence,dev-HEAD,bootstrap-HEAD" -or
                    $output -cne 'Clean: fresh plans and protected comparison passed.')) { throw 'Clean verification skipped fresh evidence.' }
                if ($mode -ceq 'bootstrap drift' -and ('Bootstrap plan changes.' -cnotin $output -or
                    $output[0] -cnotlike 'Confirmed drift: block ordinary approval;*' -or !$runs.Settings)) { throw 'Bootstrap drift was not reported with ordinary approval blocked.' }
                if ($mode -cin 'missing settings','changed settings','unexpected settings','duplicate settings','changed web configuration','degraded drift','stale health drift') {
                    $category = if ($mode -clike '* drift') { 'changed settings' } else { $mode }
                    if ($output.Count -ne 2 -or "Protected configuration: $category." -cnotin $output -or
                        $output[0] -cnotlike 'Confirmed drift: block ordinary approval;*') {
                        throw 'Protected drift was not reported as a fixed category.'
                    }
                }
                if ($mode -cin 'review and fresh sign-off','stale health correction' -and ($runs.History -ne 3 -or $runs.Settings -ne 2 -or
                    !$output[0].StartsWith('Correction plan limited to confirmed drift;', [StringComparison]::Ordinal) -or
                    ($events -join ',') -cne "$sequence,dev-version,dev-init,dev-workspace,dev-HEAD,dev-plan,dev-HEAD,dev-show,dev-HEAD,settings,web,health,history,dev-HEAD,bootstrap-HEAD")) {
                    throw 'Corrective review did not recheck settings and chronology.'
                }
                if ($mode -ceq 'review and fresh sign-off') {
                    $check.DevCheckout = $candidate; $check.Revision = $candidateSha; $check.RunId = '18'
                    $check.Remove('CorrectionCheckout'); $check.Remove('CorrectionRevision')
                    $events.Clear()
                    $pending = Invoke-OwnerProtectedVerification @check -ExitCode ([ref]$code)
                    if ($code -ne 1 -or $pending -cne $refusal -or ($events -join ',') -cne 'history' -or
                        $deploymentGate.Job -or $deploymentGate.Run.status -cne 'waiting') { throw 'A pending correction proceeded or was accepted as applied.' }
                    if (!$runs.CorrectionExport) { throw 'The corrective plan was not reviewed.' }
                    $reviewedExport = Join-Path $dir.FullName 'reviewed-correction.json'
                    [IO.File]::WriteAllText($reviewedExport,$runs.CorrectionExport)
                    Invoke-FixtureCorrectiveDeployment (Split-Path $infra -Parent) $deploymentGate.Run $sha $reviewedExport
                    $deploymentGate.Run.status = 'completed'
                    $deploymentGate.Job = Get-FixtureDeploymentJob $deploymentGate.Run 1 5
                    foreach ($blocked in 'BlockFreshBootstrap','UncorrectedDevPlan','BlockSettings') {
                        $runs[$blocked] = $true
                        $runs.DevPlans = 0
                        $events.Clear()
                        $attempt = @(Invoke-OwnerProtectedVerification @check -ExitCode ([ref]$code))
                        $expectedAttemptCode = if ($blocked -ceq 'UncorrectedDevPlan') { 2 } else { 1 }
                        if ($code -ne $expectedAttemptCode -or $attempt[0] -clike 'Clean:*' -or
                            'bootstrap-GET' -cnotin $events -or ($blocked -cne 'BlockFreshBootstrap' -and 'settings' -cnotin $events)) {
                            throw 'Owner approval substituted for fresh clean verification.'
                        }
                        $runs[$blocked] = $false
                    }
                    $runs.DevPlans = 0
                    $events.Clear()
                    $fresh = Invoke-OwnerProtectedVerification @check -ExitCode ([ref]$code)
                    if ($code -ne 0 -or $fresh -cne 'Clean: fresh plans and protected comparison passed.' -or
                        ($events -join ',') -cne "$sequence,dev-HEAD,bootstrap-HEAD" -or $runs.Gate -cne 'pending') {
                        throw 'Sign-off after the simulated deployment did not obtain fresh evidence for the new applied revision.'
                    }
                }
            }
            finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
        }
    }
}

foreach ($mode in 'healthy current','degraded current','healthy stale','malformed revision','unexpected field') {
    Test-Case "protected health evidence $mode" {
        $calls = [Collections.Generic.List[string]]::new()
        function Read-OwnerResource {
            param($Transport, $Path, $ApiVersion)
            if ($Transport.Owner -cne $owner -or $Path -cne $siteId -or $ApiVersion -cne '2025-03-01') { throw 'Unexpected site request.' }
            $calls.Add('site')
            @{ properties = @{ defaultHostName = 'func-denz-dev-swc.azurewebsites.net' } }
        }
        function Send-OwnerRequest {
            param($Transport, $Url, [switch]$Anonymous)
            if ($Transport.Owner -cne $owner -or !$Anonymous -or $Url -cne 'https://func-denz-dev-swc.azurewebsites.net/api/health') {
                throw 'Unexpected health request.'
            }
            $calls.Add('health')
            $status = if ($mode -ceq 'degraded current') { 503 } else { 200 }
            $health = if ($status -eq 503) { @{ status = 'degraded'; storage = 'unavailable' } } else { @{ status = 'ok'; storage = 'ok' } }
            $health.version = switch ($mode) { 'healthy stale' { 'b' * 64 } 'malformed revision' { 'fixture-private' } default { $revisionSha } }
            if ($mode -ceq 'unexpected field') { $health.detail = 'fixture-private' }
            @{ Status = $status; Body = (ConvertTo-Json $health -Compress) }
        }
        $verdict = $null
        $failure = ''
        try { $verdict = Read-RunningRevision @{ Owner = $owner } $revisionSha -AllowStale }
        catch { $failure = $_.Exception.Message }
        if (($calls -join ',') -cne 'site,health') { throw 'Health classification did not verify its exact origin.' }
        $expectedFailure = switch ($mode) {
            'malformed revision' { 'Applied revision health unverified.' }
            'unexpected field' { 'Inventory drift.' }
        }
        if ($expectedFailure) {
            if ($failure -cne $expectedFailure -or $verdict) { throw 'Malformed health evidence was not refused safely.' }
            return
        }
        if ($failure -or !$verdict -or $verdict.Healthy -ne ($mode -cne 'degraded current') -or $verdict.Current -ne ($mode -cne 'healthy stale')) {
            throw 'Health classification lost readiness or freshness evidence.'
        }
    }
}

foreach ($mode in 'clean','changed','inaccessible') {
    Test-Case "protected comparison helper $mode" {
        $calls = [Collections.Generic.List[string]]::new()
        function Read-OwnerResource {
            param($Transport, $Path)
            if ($Transport.Owner -cne $owner -or $Path -cne "$siteId/config/web") { throw 'Unexpected web configuration request.' }
            $calls.Add('web')
            @{ properties = @{ minTlsVersion = '1.2'; scmMinTlsVersion = '1.2'; http20Enabled = $true; cors = $null } }
        }
        function Send-OwnerRequest {
            param($Transport, $Url, $Method)
            if ($Transport.Owner -cne $owner -or $Method -cne 'POST' -or $Url -cne "$arm$siteId/config/appsettings/list?api-version=2025-03-01") {
                throw 'Unexpected protected settings request.'
            }
            $calls.Add('settings')
            if ($mode -ceq 'inaccessible') { return @{ Status = 403; Body = 'fixture-private' } }
            $setting = if ($mode -ceq 'changed') { 'fixture-private' } else { 'true' }
            $settings = @{ AzureWebJobsStorage__clientId = $backend; DenzStorage__clientId = $backend; OpenApi__HideDocument = $setting }
            @{ Status = 200; Body = (ConvertTo-Json @{ id = "$siteId/config/appsettings"; properties = $settings } -Compress) }
        }
        $reference = Get-FixtureProtectedPlan reference
        $expected = Get-ProtectedExpectation $reference @{ backendClient = $backend }
        if ($mode -ceq 'inaccessible') {
            try { Compare-ProtectedSetting @{ Owner = $owner } $expected }
            finally { if (($calls -join ',') -cne 'settings') { throw 'Inaccessible settings reached web comparison.' } }
            return
        }
        $drift = @(Compare-ProtectedSetting @{ Owner = $owner } $expected)
        $summary = @(Get-OwnerDisposition @() @(Get-PlanChangedResource $reference) $drift)
        if (($calls -join ',') -cne 'settings,web' -or ($mode -ceq 'clean' -and
            ($drift.Count -or $summary.Count -ne 1 -or $summary[0] -cne 'Clean: fresh plans and protected comparison passed.')) -or
            ($mode -ceq 'changed' -and ($drift.Count -ne 1 -or $drift[0] -cne 'changed settings' -or $summary.Count -ne 2 -or
                $summary[0] -cnotlike 'Confirmed drift: block ordinary approval;*' -or $summary[1] -cne 'Protected configuration: changed settings.'))) {
            throw 'Protected comparison did not produce the fixed disposition.'
        }
    } $(if ($mode -ceq 'inaccessible') { 'Protected configuration unavailable.' })
}

foreach ($mode in 'valid correction','no site correction','unrelated correction','intent changed') {
    Test-Case "protected correction helper $mode" {
        $reference = Get-FixtureProtectedPlan reference
        $candidate = Get-FixtureProtectedPlan $mode
        Assert-CorrectivePlan $reference $candidate @('changed settings') @{ backendClient = $backend } -Dev
    } $(switch ($mode) {
        'no site correction' { 'Inventory drift.' }
        'unrelated correction' { 'Correction changes unrelated resource values.' }
        'intent changed' { 'Correction changes reviewed protected intent.' }
    })
}

foreach ($mode in 'verified denial','same principal','unrelated denial','changed blob') {
    Test-Case "dispatcher NoStateRole $mode" {
        $root = [IO.Directory]::CreateTempSubdirectory('denz-roleless-')
        $previous = $env:AZURE_CONFIG_DIR
        $calls = @{ Owner = 0; Roleless = 0 }
        function Assert-OwnerShell {}
        function Connect-Owner {
            $id = if ($env:AZURE_CONFIG_DIR -eq $root.FullName -and $mode -ne 'same principal') { $reviewer } else { $owner }
            Get-FixtureOwnerTransport $id
        }
        function Send-OwnerRequest {
            param($Transport,$Url,$Method,$Headers)
            if ($Url -cne "$stateOrigin/tfstate-dev/dev.tfstate") { throw 'Wrong blob scope.' }
            if ($Transport.Owner -eq $owner -and $Method -eq 'HEAD') {
                $calls.Owner++
                $etag = if ($mode -eq 'changed blob' -and $calls.Owner -gt 1) { '"changed"' } else { '"fixture"' }
                return @{ Status = 200; ETag = $etag; Length = 10; Modified = $date }
            }
            if ($Transport.Owner -ne $reviewer -or $Method -or $Headers.Range -cne 'bytes=0-0') { throw 'Wrong roleless identity or method.' }
            $calls.Roleless++
            $errorCode = if ($mode -eq 'unrelated denial') { 'AuthorizationFailure' } else { 'AuthorizationPermissionMismatch' }
            @{ Status = 403; 'x-ms-error-code' = $errorCode; Body = "<Error><Code>$errorCode</Code><Message>Denied.</Message></Error>" }
        }
        try {
            $code = -1
            $output = @(Invoke-OwnerCheck NoStateRole @{ RolelessConfig = $root.FullName } ([ref]$code))
            if ($env:AZURE_CONFIG_DIR -ne $previous) { throw 'Owner authentication context was not restored.' }
            if ($mode -eq 'verified denial') {
                if ($code -ne 0 -or $output[-1] -cne 'Verified: NoStateRole.' -or $calls.Owner -ne 2 -or $calls.Roleless -ne 1) {
                    throw 'Expected separate roleless denial and authenticated controls.'
                }
            }
            elseif ($code -ne 1 -or $output[-1] -cne 'Incomplete verification: NoStateRole. No approval or sign-off.') {
                throw 'Invalid state denial signed off.'
            }
        }
        finally { $root.Delete($true) }
    }
}

foreach ($mode in 'verified','secret') {
    Test-Case "dispatcher GitHub BeforeIdentifiers $mode" {
        $calls = @{ Azure = 0 }
        function Assert-OwnerShell {}
        function Connect-Owner { $calls.Azure++; throw 'fixture-private' }
        function Read-GitHubEvidence {
            param($Endpoint,[switch]$Paginate)
            switch -Wildcard ($Endpoint) {
                'user' { return @{ id = 16116105; login = 'aronrohden' } }
                $repoApi { return @{ id = 1496371755; owner = @{ id = 16116105 }; full_name = 'aronrohden/Denz'; default_branch = 'main' } }
                '*/oidc/customization/sub' { return @{ use_default = $true; use_immutable_subject = $true } }
                '*/environments/dev' { return @{ name = 'dev'; can_admins_bypass = $false; deployment_branch_policy = @{
                    protected_branches = $false; custom_branch_policies = $true }; protection_rules = @(@{
                    type = 'required_reviewers'; prevent_self_review = $false; reviewers = @(@{ type = 'User'; reviewer = @{
                    login = 'aronrohden'; id = 16116105 } }) }) } }
            }
            if (!$Paginate) { throw 'Expected all inventory pages.' }
            switch -Wildcard ($Endpoint) {
                '*/deployment-branch-policies?*' { return @{ total_count = 1L; branch_policies = @(@{ type = 'branch'; name = 'main' }) } }
                '*/secrets?*' {
                    if ($mode -eq 'secret') { return @{ total_count = 1L; secrets = @(@{ name = 'fixture-private' }) } }
                    return @{ total_count = 0L; secrets = @() }
                }
                '*/variables?*' { return @{ total_count = 0L; variables = @() } }
                default { throw 'Unexpected GitHub request.' }
            }
        }
        $code = -1
        $output = @(Invoke-OwnerCheck GitHub @{ BeforeIdentifiers = $true } ([ref]$code))
        $status,$verdict = if ($mode -eq 'verified') { 0,'Verified: GitHub.' } else { 1,'Incomplete verification: GitHub. No approval or sign-off.' }
        if ($calls.Azure -or $code -ne $status -or $output.Count -ne 1 -or $output[0] -cne $verdict) {
            throw 'Initial GitHub check connected to Azure, leaked data, or gave the wrong verdict.'
        }
    }
}
