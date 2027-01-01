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
        Assert-CorrectivePlan $reference $candidate @('changed settings') @{ backendClient = $backend }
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

Test-Case 'owner verification script and dispatcher refuse before transport or Terraform' {
    $dir = [IO.Directory]::CreateTempSubdirectory('denz-verifier-')
    try {
        $entry = Join-Path $dir.FullName 'verify.ps1'
        [IO.File]::Copy("$PSScriptRoot/verify.ps1",$entry)
        foreach ($stub in 'check-common','bootstrap-state','storage-verification','grants','protected-settings','github-configuration','package-verification') {
            [IO.File]::WriteAllText((Join-Path $dir.FullName "$stub.ps1"),'')
        }
        [IO.File]::WriteAllText((Join-Path $dir.FullName 'requests.ps1'), @'
$infra = $PSScriptRoot
$script:unexpectedNetwork = Join-Path $PSScriptRoot 'transport-opened'
function Connect-Owner {
    [IO.File]::WriteAllText($script:unexpectedNetwork,'fixture-private')
    throw 'Unexpected transport.'
}
function terraform {
    [IO.File]::WriteAllText((Join-Path $infra 'terraform-started'),'fixture-private')
    throw 'Unexpected Terraform invocation.'
}
'@)
        $caller = Join-Path $dir.FullName 'invoke-dispatcher.ps1'
        [IO.File]::WriteAllText($caller, @'
param([string]$RetiredCheck)
. "$PSScriptRoot/verify.ps1" -Check Preflight
$code = -1
Invoke-OwnerCheck -Check $RetiredCheck -Options @{} -ExitCode ([ref]$code)
exit $code
'@)
        # Removed procedures. The script rejects them as parameters and the dispatcher refuses them.
        foreach ($procedure in 'PrepareLocal','Lock','PrepareMigration','VerifyMigration','CleanMigration','VerifyDevState','InitializeDevState') {
            foreach ($argument in $procedure,$procedure.ToLowerInvariant(),$procedure.ToUpperInvariant()) {
                foreach ($fixtureEntry in $entry,$caller) {
                    $result = @(pwsh -NoProfile -NonInteractive -File $fixtureEntry $argument *>&1)
                    $accepted = if ($fixtureEntry -ceq $entry) { "$result" -notlike '*does not belong to the set*' }
                    else { $result.Count -ne 1 -or $result[0] -cne 'Incomplete verification: operation-specific procedure required. No approval or sign-off.' }
                    if ($LASTEXITCODE -ne 1 -or $accepted -or
                        [IO.File]::Exists((Join-Path $dir.FullName 'transport-opened')) -or
                        [IO.File]::Exists((Join-Path $dir.FullName 'terraform-started'))) {
                        throw "Unsafe verification via $(Split-Path $fixtureEntry -Leaf) for $argument."
                    }
                }
            }
        }
    }
    finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
}

foreach ($name in '','TERRAFORM_CONFIG','TF_LOG','AZURE_CONFIG_DIR','GIT_SSL_NO_VERIFY','GIT_SSH','GIT_SSH_COMMAND','GIT_TRACE','GIT_TRACE2_EVENT',
    'GIT_CURL_VERBOSE','main CLI file','extra.tfrc','extra.tfrc.json' + @(if ($IsLinux) { 'unset HOME','empty HOME' })) {
    Test-Case "guarded shell $(if ($name) { "refuses $name" } else { 'accepts no overrides' })" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-shell-')
        $profileVariable = if ($IsWindows) { 'APPDATA' } else { 'HOME' }
        $variable = if ($name -cmatch '\A[A-Z0-9_]+\z') { $name } else { $profileVariable }
        $previous = [Environment]::GetEnvironmentVariable($variable)
        try {
            if ($name -clike '* HOME') {
                [Environment]::SetEnvironmentVariable($variable,$(if ($name -ceq 'empty HOME') { '' } else { [NullString]::Value }))
            }
            elseif ($variable -ceq $profileVariable) {
                $main,$settings = if ($IsWindows) { 'terraform.rc','terraform.d' } else { '.terraformrc','.terraform.d' }
                $null = [IO.Directory]::CreateDirectory((Join-Path $dir.FullName "$settings/plugins"))
                if ($name) {
                    $file = if ($name -ceq 'main CLI file') { $main } else { "$settings/$name" }
                    [IO.File]::WriteAllText((Join-Path $dir.FullName $file),'fixture-private')
                }
                [Environment]::SetEnvironmentVariable($variable,$dir.FullName)
            }
            else { [Environment]::SetEnvironmentVariable($variable,'fixture-private') }
            Assert-BootstrapApplyShell
        }
        finally {
            [Environment]::SetEnvironmentVariable($variable,$previous ?? [NullString]::Value)
            $dir.Delete($true)
        }
    } $(if ($name -clike '*.tfrc*' -or $name -ceq 'main CLI file') { 'Unverified Terraform CLI configuration.' } elseif ($name -ceq 'TF_LOG') { 'Unsafe authentication or tooling overrides.' } elseif ($name -clike '* HOME') { 'Unverified home folder.' } elseif ($name) { 'Unverified shell overrides.' })
}

Test-Case 'local path refuses a hard link' {
    $dir = [IO.Directory]::CreateTempSubdirectory('denz-link-')
    try {
        $original = Join-Path $dir.FullName 'original'
        [IO.File]::WriteAllText($original,'synthetic')
        $null = New-Item -ItemType HardLink -Path (Join-Path $dir.FullName 'link') -Target $original
        Get-BootstrapApplyItem (Join-Path $dir.FullName 'link')
    }
    finally { $dir.Delete($true) }
} 'Linked local path.'

Test-Case 'local path refuses a linked folder' {
    $dir = [IO.Directory]::CreateTempSubdirectory('denz-link-')
    $link = Join-Path $dir.FullName 'link'
    try {
        $target = [IO.Directory]::CreateDirectory((Join-Path $dir.FullName 'target')).FullName
        [IO.File]::WriteAllText((Join-Path $target 'file'),'synthetic')
        New-FixtureLink $link $target
        Get-BootstrapApplyItem (Join-Path $link 'file')
    }
    finally {
        [IO.Directory]::Delete($link)
        $dir.Delete($true)
    }
} 'Linked local path.'

foreach ($scenario in 'accepts a private folder and what lies below it','refuses an open folder','refuses the folder of another user',
    'refuses a file without a private folder above it') {
    Test-Case "private path $scenario" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-private-')
        try {
            $folder = [IO.Directory]::CreateDirectory((Join-Path $dir.FullName 'folder')).FullName
            $file = Join-Path $folder 'file'
            [IO.File]::WriteAllText($file,'synthetic')
            switch ($scenario) {
                'accepts a private folder and what lies below it' {
                    Assert-BootstrapApplyPrivatePath $dir.FullName -TopFolder
                    Assert-BootstrapApplyPrivatePath $folder
                    Assert-BootstrapApplyPrivatePath $file
                }
                'refuses an open folder' {
                    Open-FixtureAccess $folder
                    Assert-BootstrapApplyPrivatePath $folder -TopFolder
                }
                'refuses the folder of another user' {
                    Assert-BootstrapApplyPrivatePath $(if ($IsWindows) { $env:SystemRoot } else { '/root' }) -TopFolder
                }
                'refuses a file without a private folder above it' {
                    foreach ($path in $dir.FullName,$folder,$file) { Open-FixtureAccess $path }
                    Assert-BootstrapApplyPrivatePath $file
                }
            }
        }
        finally { $dir.Delete($true) }
    } $(if ($scenario -clike 'refuses *') { 'Unverified private access permissions.' })
}

foreach ($scenario in 'complete empty history','duplicate version field','missing continuation','oversized continuation','oversized history','redirected continuation') {
    Test-Case "state history $scenario" {
        function Send-OwnerRequest {
            param($Transport, $Url)
            if ($Url -cne "$stateOrigin/tfstate-dev`?restype=container&comp=list&prefix=dev.tfstate&include=versions,deleted") {
                throw 'Unexpected state history request.'
            }
            $blobs = ''
            $marker = '<NextMarker />'
            switch ($scenario) {
                'duplicate version field' { $blobs = '<Blob><Name>dev.tfstate</Name><VersionId>1</VersionId><VersionId>2</VersionId></Blob>' }
                'missing continuation' { $marker = '' }
                'oversized continuation' { $marker = '<NextMarker>' + ('m' * 4097) + '</NextMarker>' }
                'oversized history' { return @{ Status = 200; Body = 'x' * (16MB + 1) } }
                'redirected continuation' { $marker = '<NextMarker><Unexpected>fixture-private</Unexpected></NextMarker>' }
            }
            return @{ Status = 200; Body = "<EnumerationResults><Blobs>$blobs</Blobs>$marker</EnumerationResults>" }
        }
        if (@(Read-BlobListing $transport "$stateOrigin/tfstate-dev" 'dev.tfstate' -Versions -StrictHistory).Count) { throw 'Unexpected history.' }
    } $(switch ($scenario) {
        'complete empty history' { '' }
        'oversized continuation' { 'Invalid blob continuation.' }
        'oversized history' { 'Cannot list blobs.' }
        default { 'Invalid blob listing.' }
    })
}

foreach ($scenario in 'matching page','wrong continuation marker','wrong endpoint','wrong maximum','unexpected delimiter') {
    Test-Case "state history echo $scenario" {
        $container = "$stateOrigin/tfstate-dev"
        $firstUrl = "$container`?restype=container&comp=list&prefix=dev.tfstate&include=versions,deleted"
        function Send-OwnerRequest {
            param($Transport, $Url)
            if ($Url -ceq $firstUrl) {
                return @{ Status = 200; Body = '<EnumerationResults><Blobs/><NextMarker>a+b</NextMarker></EnumerationResults>' }
            }
            if ($Url -cne "$firstUrl&marker=a%2Bb") { throw 'Unexpected state history request.' }
            $endpoint = if ($scenario -ceq 'wrong endpoint') { 'https://other.example.invalid/' } else { "$stateOrigin/" }
            $marker = if ($scenario -ceq 'wrong continuation marker') { 'a b' } else { 'a+b' }
            $maximum = if ($scenario -ceq 'wrong maximum') { '1' } else { '5000' }
            $delimiter = if ($scenario -ceq 'unexpected delimiter') { '<Delimiter>/</Delimiter>' } else { '' }
            @{ Status = 200; Body = "<EnumerationResults ServiceEndpoint=`"$endpoint`" ContainerName=`"tfstate-dev`"><Prefix>dev.tfstate</Prefix><Marker>$marker</Marker><MaxResults>$maximum</MaxResults>$delimiter<Blobs/><NextMarker/></EnumerationResults>" }
        }
        if (@(Read-BlobListing $transport $container 'dev.tfstate' -Versions -StrictHistory).Count) { throw 'Unexpected history.' }
    } $(if ($scenario -cne 'matching page') { 'Blob listing does not match the request.' } else { '' })
}

# Each body could otherwise hide or forge a history entry.
$version = '2026-12-21T12:00:00.0000000Z'
$entry = "<Blob><Name>dev.tfstate</Name><VersionId>$version</VersionId></Blob>"
$badListings = [ordered]@{
    'wrong prefix echo' = "<Prefix>other</Prefix><Blobs/>"
    'entry outside blobs' = "<Blobs/>$entry"
    'stray text' = "<Blobs>fixture-private</Blobs>"
    'unknown blobs child' = "<Blobs><BlobPrefix/></Blobs>"
    'unexpected name' = "<Blobs><Blob><Name>other.tfstate</Name></Blob></Blobs>"
    'duplicate current field' = "<Blobs><Blob><Name>dev.tfstate</Name><VersionId>$version</VersionId><IsCurrentVersion>true</IsCurrentVersion><IsCurrentVersion>false</IsCurrentVersion></Blob></Blobs>"
    'duplicate deleted field' = "<Blobs><Blob><Name>dev.tfstate</Name><VersionId>$version</VersionId><Deleted>true</Deleted><Deleted>false</Deleted></Blob></Blobs>"
    'nested version field' = "<Blobs><Blob><Name>dev.tfstate</Name><VersionId><Value>$version</Value></VersionId></Blob></Blobs>"
    'invalid deleted value' = "<Blobs><Blob><Name>dev.tfstate</Name><VersionId>$version</VersionId><Deleted>yes</Deleted></Blob></Blobs>"
    'undated version' = "<Blobs><Blob><Name>dev.tfstate</Name><VersionId>1</VersionId></Blob></Blobs>"
    'deleted current version' = "<Blobs><Blob><Name>dev.tfstate</Name><VersionId>$version</VersionId><IsCurrentVersion>true</IsCurrentVersion><Deleted>true</Deleted></Blob></Blobs>"
    'repeated version' = "<Blobs>$entry$entry</Blobs>"
}
foreach ($scenario in @($badListings.Keys)) {
    Test-Case "state history rejects $scenario" {
        function Send-OwnerRequest { @{ Status = 200; Body = "<EnumerationResults>$($badListings[[string]$scenario])<NextMarker /></EnumerationResults>" } }
        $null = Read-BlobListing $transport "$stateOrigin/tfstate-dev" 'dev.tfstate' -Versions -StrictHistory
    } $(switch ($scenario) {
        'wrong prefix echo' { 'Blob listing does not match the request.' }
        'unexpected name' { 'Unexpected blob listing.' }
        { $_ -cin 'nested version field','duplicate deleted field','invalid deleted value','undated version','deleted current version','repeated version' } { 'Invalid blob version history.' }
        default { 'Invalid blob listing.' }
    })
}
