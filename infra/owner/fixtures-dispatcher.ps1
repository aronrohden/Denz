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

foreach ($mode in 'clean','wrong bootstrap workspace','wrong dev workspace','unknown revision','inaccessible settings',
    'degraded clean','degraded drift','unsafe health','malformed stale SHA','stale health clean after publish failure',
    'stale health drift after publish failure','stale health restricted correction','apply output failure','overlapping apply evidence',
    'revision changes during recheck','valid correction','no site correction',
    'unrelated correction','unrelated source','intent changed','incomplete correction','stale correction','corrected fresh checks') {
    Test-Case "dispatcher Protected $mode" {
        $root = [IO.Directory]::CreateTempSubdirectory('denz-dispatch-')
        $infra = Join-Path $root.FullName 'applied/infra'
        $candidate = Join-Path $root.FullName 'corrective'
        $newSha = 'a' * 64
        $appliedSha = if ($mode -eq 'corrected fresh checks') { $newSha } else { $revisionSha }
        $historySha = if ($mode -eq 'unknown revision') { $newSha } else { $appliedSha }
        $calls = @{ Plans = [Collections.Generic.List[string]]::new(); Health = 0; History = 0; Settings = 0 }
        $staleHealth = $mode -like 'stale health*'
        function Assert-OwnerShell {}
        function Connect-Owner { Get-FixtureOwnerTransport $owner }
        function Get-DenzPrincipal { @{ backendClient = $backend } }
        function git {
            $global:LASTEXITCODE = 0
            if ($args -contains 'rev-parse') {
                if ($args[1] -like '*corrective*') { return $newSha }
                return $appliedSha
            }
            if ($args -contains 'status' -or $args -contains 'merge-base') { return }
            if ($args -contains 'diff') {
                if ($mode -eq 'unrelated source') { return 'backend/fixture-private.cs' }
                return 'infra/function.tf'
            }
            throw 'Unexpected Git invocation.'
        }
        function terraform {
            $global:LASTEXITCODE = 0
            $path = $args[0].Substring(7)
            if ($args[1] -eq 'workspace' -and $args[2] -eq 'show') {
                $selection = Join-Path $path '.terraform/environment'
                if (Test-Path -LiteralPath $selection) { return [IO.File]::ReadAllText($selection) }
                return 'default'
            }
            if ($args[1] -eq 'plan' -and $args[3] -eq '-lock=false') {
                if (($args -contains '-var-file=env/dev.tfvars') -eq $path.EndsWith('bootstrap')) { throw 'Wrong input variables.' }
                $calls.Plans.Add($path)
                [IO.File]::WriteAllText($args[5].Substring(5), 'fixture-private')
                return 'fixture-private'
            }
            if ($args[1] -ne 'show' -or $args[2] -ne '-json' -or !(Test-Path -LiteralPath $args[3])) { throw 'Unexpected Terraform invocation.' }
            if ($path.EndsWith('bootstrap')) {
                return '{"format_version":"1.2","errored":false,"complete":true,"applyable":false,"planned_values":{"root_module":{}}}'
            }
            $planMode = if ($path -notlike '*corrective*') { 'reference' }
            elseif ($mode -eq 'stale health restricted correction') { 'valid correction' } else { $mode }
            ConvertTo-Json (Get-FixtureProtectedPlan $planMode) -Depth 25 -Compress
        }
        function Read-GitHubEvidence {
            param($Endpoint, [switch]$Paginate)
            if (!$Paginate) { throw 'Expected paginated GitHub evidence.' }
            $run = Get-FixtureDeploymentRun 17 $historySha
            if ($staleHealth -or $mode -eq 'apply output failure') { $run.conclusion = 'failure' }
            if ($Endpoint -ceq "$repoApi/actions/workflows/deploy-dev.yml/runs?branch=main&per_page=100") {
                $calls.History++
                if (($calls.History -ge 2 -and $mode -eq 'revision changes during recheck') -or $mode -eq 'overlapping apply evidence') {
                    return @{ total_count = 2L; workflow_runs = @($run,(Get-FixtureDeploymentRun 18 $newSha)) }
                }
                return @{ total_count = 1L; workflow_runs = @($run) }
            }
            if ($Endpoint -ceq "$repoApi/actions/runs/17/attempts/1/jobs?per_page=100") {
                $conclusion = if ($mode -eq 'apply output failure') { 'failure' } else { 'success' }
                $job = Get-FixtureDeploymentJob $run 1 0 $conclusion
                if ($mode -eq 'overlapping apply evidence') {
                    $job.steps[0].completed_at = $date.AddMinutes(8)
                    $job.completed_at = $date.AddMinutes(9)
                }
                return @{ total_count = 1L; jobs = @($job) }
            }
            if ($Endpoint -ceq "$repoApi/actions/runs/18/attempts/1/jobs?per_page=100") {
                $offset = if ($mode -eq 'overlapping apply evidence') { 2 } else { 5 }
                $job = Get-FixtureDeploymentJob (Get-FixtureDeploymentRun 18 $newSha) 1 $offset
                if ($mode -eq 'overlapping apply evidence') { $job.steps[0].completed_at = $date.AddMinutes(4) }
                return @{ total_count = 1L; jobs = @($job) }
            }
            throw 'Unexpected deployment evidence request.'
        }
        function Read-OwnerResource {
            param($Transport,$Path)
            if ($Transport.Owner -ne $owner) { throw 'Wrong fixture identity.' }
            if ($Path -eq $siteId) { return @{ properties = @{ defaultHostName = 'func-denz-dev-swc.azurewebsites.net' } } }
            if ($Path -eq "$siteId/config/web") { return @{ properties = @{ minTlsVersion = '1.2'; scmMinTlsVersion = '1.2'; http20Enabled = $true; cors = $null } } }
            throw 'Unexpected ARM resource.'
        }
        function Send-OwnerRequest {
            param($Transport,$Url,$Method,[switch]$Anonymous)
            if ($Transport.Owner -ne $owner) { throw 'Wrong fixture identity.' }
            if ($Url -ceq 'https://func-denz-dev-swc.azurewebsites.net/api/health' -and $Anonymous) {
                $calls.Health++
                $degraded = $mode -like 'degraded*'
                $health = if ($degraded) { @{ status = 'degraded'; storage = 'unavailable' } } else { @{ status = 'ok'; storage = 'ok' } }
                $health.version = if ($staleHealth) { 'b' * 64 } elseif ($mode -eq 'malformed stale SHA') { 'fixture-private' } else { $appliedSha }
                if ($mode -eq 'unsafe health') { $health.detail = 'fixture-private' }
                return @{ Status = $(if ($degraded) { 503 } else { 200 }); Body = (ConvertTo-Json $health -Compress) }
            }
            if ($Url -cin "$stateOrigin/tfstate-bootstrap/bootstrap.tfstate","$stateOrigin/tfstate-dev/dev.tfstate" -and !$Anonymous) {
                return @{ Status = 200; Body = $stateJson; 'x-ms-version-id' = 'fixture' }
            }
            if ($Url -ceq "$arm$siteId/config/appsettings/list?api-version=2025-03-01" -and $Method -ceq 'POST') {
                $calls.Settings++
                if ($mode -eq 'inaccessible settings') { return @{ Status = 403; Body = 'fixture-private' } }
                $settings = @{ AzureWebJobsStorage__clientId = $backend; DenzStorage__clientId = $backend; OpenApi__HideDocument = 'true' }
                if ($mode -in 'degraded drift','valid correction','no site correction','unrelated correction','unrelated source',
                    'intent changed','incomplete correction','stale correction','stale health drift after publish failure',
                    'stale health restricted correction') { $settings.OpenApi__HideDocument = 'fixture-private' }
                return @{ Status = 200; Body = (ConvertTo-Json @{ id = "$siteId/config/appsettings"; properties = $settings } -Compress) }
            }
            throw 'Unexpected owner request.'
        }
        try {
            foreach ($tree in $infra,(Join-Path $candidate 'infra')) {
                foreach ($target in 'dev','bootstrap') {
                    $dir = if ($target -eq 'bootstrap') { Join-Path $tree 'bootstrap' } else { $tree }
                    $null = [IO.Directory]::CreateDirectory((Join-Path $dir '.terraform'))
                    $metadata = Read-FixtureBackendConfig $target
                    [IO.File]::WriteAllText((Join-Path $dir '.terraform/terraform.tfstate'), (ConvertTo-Json $metadata -Depth 6))
                    if ($tree -eq $infra -and $mode -ceq "wrong $target workspace") {
                        [IO.File]::WriteAllText((Join-Path $dir '.terraform/environment'), 'sandbox')
                    }
                }
            }
            $options = @{ Revision = $appliedSha; RunId = '17' }
            if ($mode -like '*correction' -or $mode -in 'unrelated source','intent changed') {
                $options.CorrectionCheckout = $candidate
                $options.CorrectionRevision = if ($mode -eq 'stale correction') { $appliedSha } else { $newSha }
            }
            $code = -1
            $output = @(Invoke-OwnerCheck Protected $options ([ref]$code))
            if ($output -match 'fixture-private') { throw 'Unredacted protected verdict.' }
            $clean = @('clean','corrected fresh checks')
            if ($mode -in $clean) {
                if ($code -ne 0 -or $output.Count -ne 2 -or $output[0] -cne 'Clean: fresh plans and protected comparison passed.' -or
                    $output[1] -cne 'Verified: Protected.' -or $calls.Plans.Count -ne 2 -or $calls.Health -ne 2 -or
                    $calls.History -ne 2 -or $calls.Settings -ne 1) { throw 'Clean sign-off skipped required fresh evidence.' }
            }
            elseif ($mode -in 'degraded drift','stale health drift after publish failure') {
                if ($code -ne 2 -or $output[-1] -cne 'Protected configuration: changed settings.' -or $calls.Plans.Count -ne 2) {
                    throw 'Safe health evidence blocked drift diagnosis or allowed approval.'
                }
            }
            elseif ($mode -in 'valid correction','stale health restricted correction') {
                if ($code -ne 2 -or $output -cnotlike 'Correction plans limited to confirmed drift;*' -or $calls.Plans.Count -ne 4 -or
                    $calls.History -ne 3 -or $calls.Settings -ne 2 -or $calls.Health -ne 3) {
                    throw 'Correction was not checked against the confirmed drift.'
                }
            }
            else {
                if ($code -ne 1 -or $output.Count -ne 1 -or $output[0] -cne 'Incomplete verification: Protected. No approval or sign-off.') {
                    throw 'Incomplete evidence did not fail closed.'
                }
                $expectedPlans = if ($mode -like 'wrong*' -or $mode -in 'unknown revision','unsafe health','malformed stale SHA',
                    'apply output failure','overlapping apply evidence') { 0 }
                elseif ($mode -in 'no site correction','unrelated correction','intent changed','incomplete correction') { 4 } else { 2 }
                if ($calls.Plans.Count -ne $expectedPlans) { throw 'Incorrect stop point in protected verification.' }
                if ($mode -in 'apply output failure','overlapping apply evidence' -and ($calls.Health -or $calls.Settings)) {
                    throw 'Unverified apply evidence reached health or settings diagnosis.'
                }
            }
        }
        finally { $root.Delete($true) }
    }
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
