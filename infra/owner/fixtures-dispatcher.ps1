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
