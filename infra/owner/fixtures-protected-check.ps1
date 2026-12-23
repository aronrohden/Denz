#Requires -Version 7.4

function Add-FixtureOriginCommit {
    param([string]$Origin, [string[]]$Paths)
    foreach ($relative in $Paths) {
        $path = Join-Path $Origin $relative
        $null = [IO.Directory]::CreateDirectory((Split-Path $path -Parent))
        [IO.File]::AppendAllText($path,"`n# synthetic change`n")
    }
    $null = Invoke-FixtureGit $Origin add --all
    $null = Invoke-FixtureGit $Origin commit --quiet -m 'Synthetic change'
    return Invoke-FixtureGit $Origin rev-parse HEAD
}

$protectedStages = @{
    'checkout' = 'modified file','untracked file'
    'deployment' = 'unknown revision','malformed revision argument','revision off main','apply output failure','overlapping apply evidence',
        'newer apply started without success','newer apply succeeded','newer apply running','newer job without steps reporting success',
        'revision changes during recheck'
    'correction' = 'correction off main','stale correction','correction not descendant','backend in correction','workflow in correction',
        'bootstrap source in dev correction','environment input in correction','correction without deployed changes'
    'sign-in' = @('signed out')
    'health' = 'unsafe health','malformed stale SHA','degraded clean','stale health clean'
    'bootstrap initialization' = @('other bootstrap workspace')
    'bootstrap policy' = @('contradictory bootstrap output')
    'dev state capture' = 'dev state missing','dev state leased'
    'dev initialization' = @('other dev workspace')
    'dev planning' = @('dev refresh failure')
    'dev freshness' = 'dev pre version','dev pre ETag','dev post version','dev post ETag','dev policy version','dev policy ETag','dev post failed plan'
    'dev policy' = 'setting credential','serialized credential','Basic authorization','serialized Basic full value','serialized client certificate',
        'incomplete reference export','malformed reference export','contradictory dev output'
    'settings' = @('inaccessible settings')
    'correction drift' = @('correction without drift')
    'correction policy' = @('incomplete correction')
    'correction scope' = 'no site correction','unrelated correction','intent changed'
    'correction settings' = @('protected settings change during correction')
    'freshness' = 'bootstrap changes during comparison','dev changes during comparison'
}
$protectedClean = 'clean','benign auth-related names','newer run waiting','newer run rejected','newer run cancelled','newer run cancelled without jobs',
    'newer run expired','merged resource awaiting apply'
$protectedDrift = 'bootstrap drift','dev drift','missing settings','changed settings','unexpected settings','duplicate settings','changed web configuration',
    'degraded drift','stale health drift','review and fresh sign-off','stale health correction','unrelated merge before correction'
$protectedModes = $protectedClean + $protectedDrift + @($protectedStages.Values | ForEach-Object { $_ }) +
    'removal failure after clean','removal failure after drift'

foreach ($mode in $protectedModes) {
    Test-Case "protected verification $mode" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-protected-')
        $temporary = $env:TMP
        $held = @{}
        try {
            $testMode = $mode
            $fixture = New-FixtureCheckClone $dir.FullName 'clean'
            $clone = $fixture.Clone
            $origin = $fixture.Origin
            $devFiles = @(Get-ChildItem -LiteralPath $infra -Filter '*.tf' -File | ForEach-Object Name) + '.terraform.lock.hcl','env/dev.tfvars'
            $null = [IO.Directory]::CreateDirectory((Join-Path $origin 'infra/env'))
            foreach ($name in $devFiles) { [IO.File]::Copy((Join-Path $infra $name),(Join-Path $origin "infra/$name")) }
            $null = Invoke-FixtureGit $origin add --all
            $null = Invoke-FixtureGit $origin commit --quiet -m 'Synthetic applied dev'
            $sha = Invoke-FixtureGit $origin rev-parse HEAD
            $appliedSource = [IO.File]::ReadAllText((Join-Path $origin 'infra/function.tf'))

            if ($mode -cin 'revision off main','correction off main') {
                $null = Invoke-FixtureGit $origin checkout --quiet -b side
                # A different file, so the side commit cannot equal the candidate made in the same second.
                $sideSha = Add-FixtureOriginCommit $origin 'infra/locals.tf'
                $null = Invoke-FixtureGit $origin checkout --quiet main
                $null = Invoke-FixtureGit $clone fetch --quiet origin side
            }
            $extra = switch ($mode) {
                'unrelated merge before correction' { 'android/App.kt','docs/notes.md','infra/README.md','infra/owner/extra.ps1','backend/README.md' }
                'backend in correction' { 'backend/src/Extra.cs' }
                'workflow in correction' { '.github/workflows/deploy-dev.yml' }
                'bootstrap source in dev correction' { 'infra/bootstrap/backend.tf' }
                'environment input in correction' { 'infra/env/dev.tfvars' }
            }
            if ($extra) { $null = Add-FixtureOriginCommit $origin $extra }
            $candidateChange = if ($mode -ceq 'correction without deployed changes') { 'docs/notes.md' } else { 'infra/function.tf' }
            $candidateSha = Add-FixtureOriginCommit $origin $candidateChange
            $candidateSource = [IO.File]::ReadAllText((Join-Path $origin 'infra/function.tf'))

            switch ($mode) {
                'modified file' { [IO.File]::AppendAllText((Join-Path $clone 'infra/owner/requests.ps1'),"`n# local edit`n") }
                'untracked file' { [IO.File]::WriteAllText((Join-Path $clone 'infra/owner/local.ps1'),'fixture-private') }
            }
            $private = (New-Item -ItemType Directory (Join-Path $dir.FullName 'temporary')).FullName
            $env:TMP = $private
            $ownerToolingRoot = $clone
            function Get-BootstrapApplyJournalPath { throw 'fixture-private journal read' }

            $revision = switch ($mode) {
                'revision off main' { $sideSha }
                'unknown revision' { $candidateSha }
                'malformed revision argument' { 'fixture-private' }
                default { $sha }
            }
            $request = @{ Revision = $revision; RunId = '17' }
            $correction = $mode -cin 'review and fresh sign-off','stale health correction','unrelated merge before correction','correction off main',
                'stale correction','correction not descendant','backend in correction','workflow in correction','bootstrap source in dev correction',
                'environment input in correction','correction without deployed changes','correction without drift','incomplete correction',
                'no site correction','unrelated correction','intent changed','protected settings change during correction'
            if ($correction) {
                $request.CorrectionRevision = switch ($mode) {
                    'correction off main' { $sideSha }
                    'stale correction' { $sha }
                    'correction not descendant' { $fixture.Revision }
                    default { $candidateSha }
                }
            }

            $appliedRun = Get-FixtureDeploymentRun 17 $(if ($mode -ceq 'revision off main') { $sideSha } else { $sha })
            if ($mode -ceq 'apply output failure' -or $mode -clike 'stale health *') { $appliedRun.conclusion = 'failure' }
            $appliedJob = Get-FixtureDeploymentJob $appliedRun 1 0
            $deploymentGate = @{ Run = Get-FixtureDeploymentRun 18 $candidateSha waiting; Job = $null }
            function Complete-FixtureNewerRun {
                param([string]$Conclusion, [string]$StepConclusion)
                $deploymentGate.Run.status = 'completed'
                $deploymentGate.Run.conclusion = $Conclusion
                $deploymentGate.Job = Get-FixtureDeploymentJob $deploymentGate.Run 1 5 $(if ($StepConclusion) { $StepConclusion } else { 'success' })
                if (!$StepConclusion) { $deploymentGate.Job.steps = @() }
            }
            switch ($mode) {
                'apply output failure' { $appliedJob.steps[0].conclusion = 'failure' }
                'overlapping apply evidence' {
                    $appliedJob.steps[0].completed_at = $date.AddMinutes(8)
                    $appliedJob.completed_at = $date.AddMinutes(9)
                    Complete-FixtureNewerRun success success
                    $deploymentGate.Job = Get-FixtureDeploymentJob $deploymentGate.Run 1 2
                }
                'newer run rejected' { Complete-FixtureNewerRun failure }
                'newer run cancelled' { Complete-FixtureNewerRun cancelled }
                'newer run expired' { Complete-FixtureNewerRun failure; $deploymentGate.Job.conclusion = 'timed_out' }
                'newer run cancelled without jobs' { $deploymentGate.Run.status = 'completed'; $deploymentGate.Run.conclusion = 'cancelled' }
                'newer apply started without success' { Complete-FixtureNewerRun cancelled cancelled }
                'newer apply succeeded' { Complete-FixtureNewerRun success success }
                'newer apply running' {
                    $deploymentGate.Job = Get-FixtureDeploymentJob $deploymentGate.Run 1 5
                    $deploymentGate.Run.status = $deploymentGate.Job.status = 'in_progress'
                    $deploymentGate.Job.completed_at = $deploymentGate.Job.conclusion = $null
                    $deploymentGate.Job.steps[0].status = 'in_progress'
                    $deploymentGate.Job.steps[0].completed_at = $deploymentGate.Job.steps[0].conclusion = $null
                }
                'newer job without steps reporting success' { Complete-FixtureNewerRun success }
            }

            $foundationState = Get-BootstrapFixtureState
            if ($mode -ceq 'merged resource awaiting apply') { Remove-FixtureStateAddress $foundationState 'azapi_resource.health' }
            $foundationBody = ConvertTo-Json $foundationState -Depth 30 -Compress
            $foundation = [Text.Encoding]::UTF8.GetBytes($foundationBody)
            $devBytes = [Text.Encoding]::UTF8.GetBytes($stateJson)
            $events = [Collections.Generic.List[string]]::new()
            $runs = @{ History = 0; Settings = 0; Plans = 0; DevPlans = 0; SignIns = 0; CorrectionExport = $null; Roots = [Collections.Generic.List[string]]::new()
                Heads = @{ bootstrap = 0; dev = 0 } }

            function Read-GitHubEvidence {
                param([string]$Endpoint,[switch]$Paginate)
                if (!$Paginate) { throw 'Expected paginated GitHub evidence.' }
                switch -CaseSensitive ($Endpoint) {
                    "$repoApi/actions/workflows/deploy-dev.yml/runs?branch=main&per_page=100" {
                        return @{ total_count = 2L; workflow_runs = @($appliedRun,$deploymentGate.Run) }
                    }
                    "$repoApi/actions/runs/17/attempts/1/jobs?per_page=100" { return @{ total_count = 1L; jobs = @($appliedJob) } }
                    "$repoApi/actions/runs/18/attempts/1/jobs?per_page=100" {
                        if ($deploymentGate.Job) { return @{ total_count = 1L; jobs = @($deploymentGate.Job) } }
                        return @{ total_count = 0L; jobs = @() }
                    }
                    default { throw 'Unexpected GitHub evidence request.' }
                }
            }
            $realHistory = ${function:Assert-DeploymentRevision}
            function Assert-DeploymentRevision {
                param($Revision,$RunId)
                $events.Add('history')
                $runs.History++
                if ($testMode -ceq 'revision changes during recheck' -and $runs.History -gt 1) { Complete-FixtureNewerRun success success }
                & $realHistory $Revision $RunId
            }
            function Connect-Owner {
                $runs.SignIns++
                if ($testMode -ceq 'signed out') { throw 'fixture-private sign-in' }
                $transport = Get-FixtureOwnerTransport $owner
                $transport['https://storage.azure.com'] = 'fixture-token'
                return $transport
            }
            function Get-DenzPrincipal { @{ backendClient = $backend } }
            function gh { throw 'Unexpected deployment approval.' }
            function Read-OwnerResource {
                param($Transport,$Path)
                if ($Transport.Owner -cne $owner -or $Transport.ReadOnly) { throw 'Wrong fixture transport.' }
                if ($Path -ceq $siteId) { return @{ properties = @{ defaultHostName = 'func-denz-dev-swc.azurewebsites.net' } } }
                if ($Path -ceq "$siteId/config/web") {
                    $events.Add('web')
                    return @{ properties = @{ minTlsVersion = '1.2'; scmMinTlsVersion = '1.2'
                        http20Enabled = ($testMode -cne 'changed web configuration'); cors = $null } }
                }
                throw 'Unexpected ARM resource.'
            }
            function Send-OwnerRequest {
                param($Transport,$Url,$Method = 'GET',[switch]$Anonymous,[switch]$StateBytes,$Headers,$Body)
                if ($Transport.Owner -cne $owner -or $Body -or $Headers) { throw 'Wrong fixture request.' }
                if ($Url -ceq 'https://func-denz-dev-swc.azurewebsites.net/api/health' -and $Anonymous -and $Method -ceq 'GET') {
                    $events.Add('health')
                    $degraded = $testMode -clike 'degraded *'
                    $health = if ($degraded) { @{ status = 'degraded'; storage = 'unavailable' } } else { @{ status = 'ok'; storage = 'ok' } }
                    $health.version = if ($testMode -clike 'stale health*') { 'b' * 64 }
                    elseif ($deploymentGate.Job -and $deploymentGate.Job.steps.Count) { $deploymentGate.Job.head_sha }
                    else { $sha }
                    if ($testMode -ceq 'malformed stale SHA') { $health.version = 'fixture-private' }
                    if ($testMode -ceq 'unsafe health') { $health.detail = 'fixture-private' }
                    return @{ Status = $(if ($degraded) { 503 } else { 200 }); Body = ConvertTo-Json $health -Compress }
                }
                if ($Url -ceq "$arm$siteId/config/appsettings/list?api-version=2025-03-01" -and !$Anonymous -and $Method -ceq 'POST' -and
                    !$Transport.ReadOnly) {
                    $events.Add('settings'); $runs.Settings++
                    if ($testMode -ceq 'inaccessible settings' -or $runs.BlockSettings) { return @{ Status = 403; Body = 'fixture-private' } }
                    $settings = @{ AzureWebJobsStorage__clientId = $backend; DenzStorage__clientId = $backend; OpenApi__HideDocument = 'true' }
                    if (($correction -and $testMode -cne 'correction without drift' -or
                        $testMode -cin 'changed settings','degraded drift','stale health drift','removal failure after drift') -and !$deploymentGate.Job) {
                        $settings.OpenApi__HideDocument = 'fixture-private'
                    }
                    if ($testMode -ceq 'missing settings' -or ($testMode -ceq 'protected settings change during correction' -and $runs.Settings -gt 1)) {
                        $settings.Remove('OpenApi__HideDocument')
                    }
                    if ($testMode -ceq 'unexpected settings') { $settings.FixturePrivate = 'fixture-private' }
                    if ($testMode -ceq 'benign auth-related names') { $settings.AuthorizationPolicy = 'Basic tier' }
                    $response = ConvertTo-Json @{ id = "$siteId/config/appsettings"; properties = $settings } -Compress
                    if ($testMode -ceq 'duplicate settings') {
                        $response = $response.Replace('"OpenApi__HideDocument":"true"',
                            '"OpenApi__HideDocument":"true","openapi__hidedocument":"fixture-private"')
                    }
                    return @{ Status = 200; Body = $response }
                }
                # State is only ever read, through a transport limited to that one blob.
                if ($Anonymous -or $Method -cnotin 'GET','HEAD' -or !$Transport.ReadOnly) { throw 'Unexpected storage operation.' }
                $target = $Transport.InspectionKey
                $version = '2026-12-21T12:00:00.0000000Z'
                $container = "$stateOrigin/tfstate-$target"
                if ($Url -ceq "$container`?restype=container&comp=list&prefix=$target.tfstate&include=versions,deleted" -and $Method -ceq 'GET') {
                    $events.Add("$target-list")
                    return @{ Status = 200; Body = "<EnumerationResults><Blobs><Blob><Name>$target.tfstate</Name><VersionId>$version</VersionId><IsCurrentVersion>true</IsCurrentVersion></Blob></Blobs><NextMarker /></EnumerationResults>" }
                }
                if ($Url -cne "$container/$target.tfstate" -or $StateBytes -ne ($Method -ceq 'GET')) { throw 'Unexpected state target.' }
                $bytes = if ($target -ceq 'bootstrap') { $foundation } else { $devBytes }
                $events.Add("$target-$Method")
                if ($target -ceq 'dev' -and $testMode -ceq 'dev state missing') { return @{ Status = 404; 'x-ms-error-code' = 'BlobNotFound' } }
                $reply = @{ Status = 200; ETag = '"stable"'; 'x-ms-version-id' = $version; 'x-ms-lease-status' = 'unlocked'
                    'x-ms-lease-state' = 'available'; Bytes = [byte[]]$bytes; Length = [long]$bytes.Length }
                if ($target -ceq 'dev' -and $testMode -ceq 'dev state leased') { $reply.'x-ms-lease-status' = 'locked'; $reply.'x-ms-lease-state' = 'leased' }
                if ($Method -ceq 'HEAD') {
                    $head = ++$runs.Heads[$target]
                    # HEAD 1-3 bracket planning and policy; HEAD 4 follows the settings comparison.
                    $boundary = @('pre','post','policy','end')[$head - 1]
                    if ($target -ceq 'dev') {
                        if ($testMode -ceq "dev $boundary version" -or ($testMode -ceq 'dev post failed plan' -and $boundary -ceq 'post') -or
                            ($testMode -ceq 'dev changes during comparison' -and $boundary -ceq 'end')) {
                            $reply.'x-ms-version-id' = '2026-12-21T12:00:01.0000000Z'
                        }
                        if ($testMode -ceq "dev $boundary ETag") { $reply.ETag = '"other"' }
                    }
                    elseif ($runs.BlockFreshBootstrap -or ($testMode -ceq 'bootstrap changes during comparison' -and $boundary -ceq 'end')) {
                        $reply.ETag = '"new"'
                    }
                }
                return $reply
            }
            function Invoke-SnapshotTerraform {
                param($Root,$Arguments,[switch]$CaptureOutput)
                $kind = Split-Path $Root -Leaf
                $devPlan = $kind -cne 'bootstrap'
                $target = if ($devPlan) { 'dev' } else { 'bootstrap' }
                $command = $Arguments[0]
                $events.Add("$target-$command")
                if ($runs.Roots -cnotcontains $Root) { $runs.Roots.Add($Root) }
                if (!$Root.StartsWith("$private\denz-protected-check-",[StringComparison]::Ordinal) -or
                    [IO.File]::ReadAllText((Join-Path $Root 'backend.tf')) -cne $bootstrapLocalOverride) { throw 'Terraform opened a non-isolated root.' }
                $local = @{ type = 'local'; config = @{ path = $null; workspace_dir = $null } }
                switch ($command) {
                    'version' { return @{ ExitCode = 0; Output = '{"terraform_version":"1.14.9"}' } }
                    'init' {
                        $null = [IO.Directory]::CreateDirectory((Join-Path $Root '.terraform'))
                        [IO.File]::WriteAllText((Join-Path $Root '.terraform/terraform.tfstate'),(ConvertTo-Json @{
                            backend = $local; version = 3; terraform_version = '1.14.9' } -Depth 6))
                    }
                    'workspace' { return @{ ExitCode = 0; Output = $(if ($testMode -ceq "other $target workspace") { 'other' } else { 'default' }) } }
                    'plan' {
                        $runs.Plans++
                        if ($devPlan) {
                            $runs.DevPlans++
                            # The reference plan uses the applied revision's sources, the second dev plan the candidate's.
                            $source = if ($kind -ceq 'correction' -or $request.Revision -ceq $candidateSha) { $candidateSource } else { $appliedSource }
                            $present = @(Get-ChildItem -LiteralPath $Root -Filter '*.tf' | ForEach-Object Name)
                            Assert-SameInventory @($devFiles -like '*.tf') $present -Ordinal
                            if ([IO.File]::ReadAllText((Join-Path $Root 'function.tf')) -cne $source -or
                                [IO.File]::ReadAllText((Join-Path $Root 'dev.tfvars')) -cne [IO.File]::ReadAllText((Join-Path $infra 'env/dev.tfvars'))) {
                                throw 'Dev plan did not use the revision sources.'
                            }
                        }
                        $inputs = @(Get-ChildItem -LiteralPath $Root -Filter '*.tf' | Where-Object Name -CNE 'backend.tf' | ForEach-Object Name)
                        $path = Join-Path $Root 'inspection.tfplan'
                        $expectedArguments = "plan|-input=false|-lock=false|-refresh=true|-detailed-exitcode|-out=$path"
                        if ($devPlan) { $expectedArguments += '|-var-file=dev.tfvars' }
                        if (($Arguments -join '|') -cne $expectedArguments) { throw 'Unexpected Protected plan arguments.' }
                        if ($devPlan -and $testMode -cin 'dev refresh failure','dev post failed plan') { return @{ ExitCode = 1 } }
                        [IO.File]::Delete($path)
                        $body = if ($devPlan) { $stateJson } else { $foundationBody }
                        Write-FixtureSavedPlan @{ Root = $Root; PlanPath = $path } $local default $body `
                            ([DateTimeOffset]::UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'",[Globalization.CultureInfo]::InvariantCulture)) `
                            -Isolated -AdditionalFiles $inputs
                        $changed = if ($devPlan) {
                            $runs.UncorrectedDevPlan -or $testMode -ceq 'dev drift' -or
                                ($runs.DevPlans -eq 2 -and $testMode -cne 'no site correction')
                        }
                        else { $testMode -ceq 'bootstrap drift' }
                        return @{ ExitCode = $(if ($changed) { 2 } else { 0 }) }
                    }
                    'show' {
                        $path = Join-Path $Root 'inspection.tfplan'
                        if (($Arguments -join '|') -cne "show|-json|$path" -or ![IO.File]::Exists($path)) { throw 'Unexpected Protected plan export.' }
                        if (!$devPlan) {
                            $exportMode = switch ($testMode) {
                                'bootstrap drift' { 'drift' }
                                'contradictory bootstrap output' { 'contradictory output' }
                                'merged resource awaiting apply' { $testMode }
                                default { 'no-op' }
                            }
                            return @{ ExitCode = 0; Output = Get-FixtureSnapshotExport $exportMode }
                        }
                        if ($testMode -clike 'removal *') {
                            $held.Stream = [IO.File]::Open((Join-Path $Root '.terraform/held'),[IO.FileMode]::Create,[IO.FileAccess]::Write,[IO.FileShare]::None)
                        }
                        $variant = 'reference'
                        if ($runs.DevPlans -eq 2) {
                            $variant = if ($testMode -cin 'no site correction','unrelated correction','intent changed','incomplete correction') { $testMode }
                            else { 'valid correction' }
                        }
                        if ($runs.UncorrectedDevPlan -or $testMode -ceq 'dev drift') { $variant = 'valid correction' }
                        if ($testMode -cin 'setting credential','serialized credential','Basic authorization','serialized Basic full value','serialized client certificate',
                            'benign auth-related names','incomplete reference export','malformed reference export') { $variant = $testMode }
                        $export = Get-FixtureProtectedSnapshotExport $variant
                        if ($testMode -ceq 'contradictory dev output') {
                            $plan = Read-OwnerJson $export
                            $plan.output_changes = @{ reviewed = @{ actions = @('no-op'); before = 'before'; after = 'after' } }
                            $export = ConvertTo-Json $plan -Compress -Depth 25
                        }
                        if ($testMode -ceq 'review and fresh sign-off' -and $runs.DevPlans -eq 2) { $runs.CorrectionExport = $export }
                        return @{ ExitCode = 0; Output = $export }
                    }
                    default { throw 'Unexpected Terraform command.' }
                }
                return @{ ExitCode = 0 }
            }
            $exportFailure = @{ Expected = switch ($mode) {
                { $_ -cin 'setting credential','serialized credential','Basic authorization','serialized client certificate' } { 'Unexpected credential field.' }
                'serialized Basic full value' { 'Unexpected credential material.' }
                { $_ -cin 'incomplete reference export','malformed reference export' } { 'Owner plan policy failed.' }
            }; Actual = $null }
            if ($exportFailure.Expected) {
                $realDevExport = ${function:Read-IsolatedDevPlan}
                function Read-IsolatedDevPlan {
                    param([string]$Root,[string]$Path)
                    try { & $realDevExport $Root $Path }
                    catch { $exportFailure.Actual = $_.Exception.Message; throw }
                }
            }

            $code = -1
            $output = @(Invoke-OwnerCheck Protected $request ([ref]$code) *>&1)

            $expectedStage = @($protectedStages.Keys | Where-Object { $mode -cin $protectedStages[$_] })
            $expectedCode = if ($mode -cin $protectedClean -or $mode -ceq 'removal failure after clean') { 0 }
                elseif ($mode -cin $protectedDrift -or $mode -ceq 'removal failure after drift') { 2 } else { 1 }
            $confirmed = 'Confirmed drift: block ordinary approval; only an owner-reviewed correction limited to the confirmed drift can proceed.'
            $reviewed = 'Correction plan limited to confirmed drift; owner review and fresh post-apply verification still required.'
            $expected = switch ($mode) {
                { $_ -cin $protectedClean } { 'Clean: fresh plans and protected comparison passed.' }
                'bootstrap drift' {
                    $confirmed; 'Bootstrap plan changes.'; '- azurerm_resource_group.shared'
                    'Correct the bootstrap first with its own reviewed plan and approval; dev correction waits.'
                }
                'dev drift' { $confirmed; 'Dev plan changes.'; '- azapi_resource.backend' }
                { $_ -cin 'missing settings','unexpected settings','duplicate settings','changed web configuration','changed settings' } {
                    $confirmed; "Protected configuration: $mode."
                }
                { $_ -cin 'degraded drift','stale health drift' } { $confirmed; 'Protected configuration: changed settings.' }
                { $_ -cin 'review and fresh sign-off','stale health correction','unrelated merge before correction' } { $reviewed }
                { $_ -clike 'removal *' } {
                    "Protected verification: incomplete (temporary files). Remove this directory: $(Split-Path $runs.Roots[0] -Parent)"
                }
                { $_ -cin 'setting credential','serialized credential','Basic authorization','serialized Basic full value','serialized client certificate' } {
                    "Protected verification: incomplete ($expectedStage). Unexpected credential evidence; notify the owner privately."
                }
                default { "Protected verification: incomplete ($expectedStage). No sign-off." }
            }
            if ($mode -clike 'removal *') { $expectedCode = 1 }
            if ($code -ne $expectedCode -or ($output -join "`n") -cne (@($expected) -join "`n") -or "$output" -match 'fixture-private') {
                throw "Wrong protected verdict ($code; $($events -join ',')): $($output -join ' | ')"
            }
            $expectedPlans = switch ($mode) {
                { $expectedStage -cin 'checkout','correction','sign-in','health','bootstrap initialization' } { 0; break }
                'revision changes during recheck' { 2; break }
                { $expectedStage -ceq 'deployment' } { 0; break }
                { $_ -cin 'contradictory bootstrap output','dev state missing','dev state leased','other dev workspace','dev pre version','dev pre ETag' } { 1; break }
                { $_ -cin 'review and fresh sign-off','stale health correction','unrelated merge before correction','no site correction','unrelated correction',
                    'intent changed','incomplete correction','protected settings change during correction' } { 3; break }
                default { 2 }
            }
            # A healthy but not current app is refused only after a comparison that found no drift.
            if ($mode -cin 'degraded clean','stale health clean') { $expectedPlans = 2 }
            if ($runs.Plans -ne $expectedPlans) { throw "Wrong plan count: $($runs.Plans); $($events -join ',')" }
            if ($expectedStage -cin 'checkout','deployment','correction' -and $mode -cne 'revision changes during recheck' -and
                ($runs.SignIns -or @($events | Where-Object { $_ -cne 'history' }).Count)) { throw 'Refusal came after sign-in.' }
            if ($expectedStage -ceq 'sign-in' -and ($events -join ',') -cne 'history') { throw 'Signed-out check read Azure.' }

            $sequence = 'history,health,bootstrap-GET,bootstrap-list,bootstrap-version,bootstrap-init,bootstrap-workspace,bootstrap-HEAD,bootstrap-plan,bootstrap-HEAD,bootstrap-show,bootstrap-HEAD,dev-GET,dev-list,dev-version,dev-init,dev-workspace,dev-HEAD,dev-plan,dev-HEAD,dev-show,dev-HEAD,settings,web,health,history'
            if ($mode -cin 'clean','benign auth-related names','merged resource awaiting apply' -and ($events -join ',') -cne "$sequence,dev-HEAD,bootstrap-HEAD") {
                throw 'Clean verification skipped fresh evidence.'
            }
            if ($exportFailure.Expected -and ($exportFailure.Actual -cne $exportFailure.Expected -or
                ($events -join ',') -cne $sequence.Substring(0,$sequence.IndexOf(',dev-HEAD,settings')))) {
                throw 'The isolated dev export denial did not stop before live settings or sign-off.'
            }
            if ($mode -clike 'contradictory * output' -and $runs.Settings) { throw 'Contradictory output did not stop Protected comparison.' }
            if ($mode -clike 'dev pre *' -and 'dev-plan' -cin $events) { throw 'Stale dev state was planned.' }
            if ($mode -clike 'dev p*' -and $runs.Settings) { throw 'A discarded dev result reached the settings comparison.' }
            if ($mode -cin 'review and fresh sign-off','stale health correction','unrelated merge before correction' -and ($runs.History -ne 3 -or
                $runs.Settings -ne 2 -or ($events -join ',') -cne "$sequence,dev-version,dev-init,dev-workspace,dev-HEAD,dev-plan,dev-HEAD,dev-show,dev-HEAD,settings,web,health,history,dev-HEAD,bootstrap-HEAD")) {
                throw 'Corrective review did not recheck settings and chronology.'
            }
            if ($mode -clike 'removal *') {
                $left = Split-Path $runs.Roots[0] -Parent
                if (!(Test-Path -LiteralPath $left)) { throw 'The reported directory does not exist.' }
                $held.Stream.Dispose()
                Remove-Item -LiteralPath $left -Recurse -Force
            }
            if (@(Get-ChildItem -LiteralPath $private -Force).Count) { throw 'Temporary files remain.' }

            if ($mode -ceq 'review and fresh sign-off') {
                $request = @{ Revision = $candidateSha; RunId = '18' }
                $events.Clear()
                $pending = Invoke-OwnerCheck Protected $request ([ref]$code)
                if ($code -ne 1 -or $pending -cne 'Protected verification: incomplete (deployment). No sign-off.' -or ($events -join ',') -cne 'history' -or
                    $deploymentGate.Job -or $deploymentGate.Run.status -cne 'waiting') { throw 'A pending correction proceeded or was accepted as applied.' }
                if (!$runs.CorrectionExport) { throw 'The corrective plan was not reviewed.' }
                $reviewedExport = Join-Path $dir.FullName 'reviewed-correction.json'
                [IO.File]::WriteAllText($reviewedExport,$runs.CorrectionExport)
                Invoke-FixtureCorrectiveDeployment (Split-Path $infra -Parent) $deploymentGate.Run $sha $reviewedExport
                Complete-FixtureNewerRun success success
                $correction = $false
                foreach ($blocked in 'BlockFreshBootstrap','UncorrectedDevPlan','BlockSettings','') {
                    if ($blocked) { $runs[$blocked] = $true }
                    $runs.DevPlans = 0
                    $runs.Heads.bootstrap = $runs.Heads.dev = 0
                    $events.Clear()
                    $attempt = @(Invoke-OwnerCheck Protected $request ([ref]$code) *>&1)
                    if ($blocked) {
                        $expectedAttemptCode = if ($blocked -ceq 'UncorrectedDevPlan') { 2 } else { 1 }
                        if ($code -ne $expectedAttemptCode -or $attempt[0] -clike 'Clean:*' -or 'bootstrap-GET' -cnotin $events -or
                            ($blocked -cne 'BlockFreshBootstrap' -and 'settings' -cnotin $events)) {
                            throw 'Owner approval substituted for fresh clean verification.'
                        }
                        $runs[$blocked] = $false
                    }
                    elseif ($code -ne 0 -or ($attempt -join "`n") -cne 'Clean: fresh plans and protected comparison passed.' -or
                        ($events -join ',') -cne "$sequence,dev-HEAD,bootstrap-HEAD") {
                        throw "Sign-off after the simulated deployment did not obtain fresh evidence: $($attempt -join ' | ')"
                    }
                    if (@(Get-ChildItem -LiteralPath $private -Force).Count) { throw 'Temporary files remain.' }
                }
            }
        }
        finally {
            if ($held.Stream) { $held.Stream.Dispose() }
            $env:TMP = $temporary
            Remove-Item -LiteralPath $dir.FullName -Recurse -Force
        }
    }
}

Test-Case 'protected verification notes state newer than the applied record' {
    function Get-BootstrapCheckCommit { 'commit' }
    function Read-BootstrapAppliedRecord { @{ revision = 'applied'; lineage = $owner; minimumSerial = 0L } }
    function Assert-MergedRevision {}
    function Assert-DeploymentRevision { @{ id = 1 } }
    function Connect-Owner { Get-FixtureOwnerTransport $owner }
    function Get-StateReadTransport {}
    function Read-RunningRevision { @{ Healthy = $true; Current = $true } }
    function Read-BootstrapCheckState { @{ State = @{ serial = 1L } } }
    function Get-BootstrapCheckChanges {}
    function Read-CurrentStateSnapshot {}
    function Initialize-CheckRoot {}
    function Invoke-CheckPlan { @{ resource_changes = @() } }
    function Get-DenzPrincipal {}
    function Get-ProtectedExpectation {}
    function Compare-ProtectedSetting {}
    function Assert-CurrentStateSnapshot {}
    $code = -1
    $output = @(Invoke-OwnerCheck Protected @{ Revision = 'applied'; RunId = '1' } ([ref]$code))
    if ($code -ne 0 -or ($output -join "`n") -cne "Clean: fresh plans and protected comparison passed.`nNote: the state serial is above the recorded minimum; the applied record may be out of date.") {
        throw "Newer state was not noted: $($output -join ' | ')"
    }
}

# The real script in its own process, with only the Azure and GitHub CLIs replaced.
foreach ($mode in 'unclean clone','missing tooling','no deployment evidence') {
    Test-Case "protected verification script $mode" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-protected-script-')
        $path = $env:PATH
        try {
            $fixture = New-FixtureCheckClone $dir.FullName $mode
            $bin = (New-Item -ItemType Directory (Join-Path $dir.FullName 'bin')).FullName
            $called = Join-Path $dir.FullName 'gh-called'
            [IO.File]::WriteAllText((Join-Path $bin 'az.cmd'),"@echo fixture-private 1>&2`r`n@exit /b 1`r`n")
            [IO.File]::WriteAllText((Join-Path $bin 'gh.cmd'),"@echo x>`"$called`"`r`n@echo fixture-private 1>&2`r`n@exit /b 1`r`n")
            $env:PATH = "$bin;$path"
            if ($mode -ceq 'unclean clone') { [IO.File]::WriteAllText((Join-Path $fixture.Clone 'fixture-private.txt'),'private') }
            if ($mode -ceq 'missing tooling') { [IO.File]::Delete((Join-Path $fixture.Clone 'infra/policy/plan-check.ps1')) }
            $output = @(pwsh -NoProfile -NonInteractive -File (Join-Path $fixture.Clone 'infra/owner/verify.ps1') Protected `
                -Revision $fixture.Revision -RunId 17 *>&1)
            $stage = if ($mode -ceq 'no deployment evidence') { 'deployment' } else { 'checkout' }
            if ($LASTEXITCODE -ne 1 -or ($output -join "`n") -cne "Protected verification: incomplete ($stage). No sign-off." -or
                (Test-Path -LiteralPath $called) -ne ($stage -ceq 'deployment')) {
                throw "Unexpected script result: $LASTEXITCODE $($output -join ' | ')"
            }
        }
        finally {
            $env:PATH = $path
            Remove-Item -LiteralPath $dir.FullName -Recurse -Force
        }
    }
}
