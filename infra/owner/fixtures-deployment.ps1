#Requires -Version 7.4

$revisionSha = '0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef'
$artifactDir = [IO.Directory]::CreateTempSubdirectory()
try {
    $dllSource = "[assembly: System.Reflection.AssemblyInformationalVersion(`"$revisionSha`")] public class OwnerPackageFixture {}"
    Add-Type -TypeDefinition $dllSource -OutputAssembly (Join-Path $artifactDir.FullName 'Denz.Api.dll')
    $zipStream = [IO.MemoryStream]::new()
    try {
        $zip = [IO.Compression.ZipArchive]::new($zipStream, [IO.Compression.ZipArchiveMode]::Create, $true)
        try {
            $null = [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, (Join-Path $artifactDir.FullName 'Denz.Api.dll'), 'Denz.Api.dll')
        }
        finally { $zip.Dispose() }
        $artifact = $zipStream.ToArray()
    }
    finally { $zipStream.Dispose() }
}
finally { $artifactDir.Delete($true) }

foreach ($mode in 'private','missing','changed','ambiguous','readable','unrelated','unknown revision','unreadable','stale health') {
    Test-Case "package $mode" {
        $fixture = @{ Head = 0; Anonymous = 0 }
        function Read-OwnerResource {
            param($Transport,$Path)
            if ($Transport.Client -isnot [Net.Http.HttpClient]) { throw 'Wrong fixture client.' }
            if ($Path -eq $siteId) { return @{ properties = @{ defaultHostName = 'func-denz-dev-swc.azurewebsites.net'
                functionAppConfig = @{ deployment = @{ storage = @{ type = 'blobContainer'; value = $packageContainer
                    authentication = @{ type = 'UserAssignedIdentity'; userAssignedIdentityResourceId = $identityId } } } } } } }
            if ($Path -ne "$storageId/blobServices/default/containers/deploymentpackage") { throw 'Wrong package scope.' }
            @{ properties = @{ publicAccess = 'None' } }
        }
        function Send-OwnerRequest {
            param($Transport,$Url,$Method,[switch]$Anonymous,$Headers,[switch]$Package)
            if ($Transport.Client -isnot [Net.Http.HttpClient]) { throw 'Wrong fixture client.' }
            if ($Url -eq 'https://func-denz-dev-swc.azurewebsites.net/api/health' -and $Anonymous) {
                $running = if ($mode -eq 'stale health') { 'b' * 64 } else { $revisionSha }
                return @{ Status = 200; Body = ('{"status":"ok","storage":"ok","version":"' + $running + '"}') }
            }
            if ($Url.StartsWith("$packageContainer`?")) {
                $blobs = if ($mode -eq 'missing') { '' } else { '<Blob><Name>86be3e03-1fb4-431c-9219-80555c5cb6d8.zip</Name></Blob>' }
                if ($mode -eq 'ambiguous') { $blobs += '<Blob><Name>8d68e775-0bc1-4666-b393-1282db921707.zip</Name></Blob>' }
                return @{ Status = 200; Body = "<EnumerationResults><Blobs>$blobs</Blobs><NextMarker /></EnumerationResults>" }
            }
            if ($Url -cnotmatch ([regex]::Escape($packageContainer) + '/(?:86be3e03-1fb4-431c-9219-80555c5cb6d8|8d68e775-0bc1-4666-b393-1282db921707)\.zip\z')) { throw 'Unstable package target.' }
            if ($Method -eq 'HEAD' -and !$Anonymous) {
                $fixture.Head++
                if ($mode -eq 'unreadable') { return @{ Status = 403 } }
                $etag = if ($mode -eq 'changed' -and $fixture.Head -eq 2) { '"changed"' } else { '"same"' }
                return @{ Status = 200; Length = $artifact.Length; Modified = $date; ETag = $etag }
            }
            if ($Package -and !$Anonymous -and $Headers.'If-Match' -ceq '"same"') {
                $bytes = if ($mode -eq 'unknown revision') { [byte[]]::new(9) } else { $artifact }
                return @{ Status = 200; ETag = '"same"'; Bytes = $bytes }
            }
            if (!$Anonymous -or $Method -or $Headers.Range -cne 'bytes=0-0') { throw 'Wrong anonymous request.' }
            $fixture.Anonymous++
            if ($mode -eq 'readable') { return @{ Status = 206; Body = 'fixture-private'; ETag = '"same"' } }
            $code = if ($mode -eq 'unrelated') { 'AuthenticationFailed' } else { 'NoAuthenticationInformation' }
            @{ Status = 401; 'x-ms-error-code' = $code; Body = "<Error><Code>$code</Code><Message>denied</Message></Error>" }
        }
        $http = @{ Client = Get-PublishClient }
        try {
            Assert-PackagePrivacy $http $revisionSha @{ started_at = $date.AddMinutes(-1); completed_at = $date.AddMinutes(1) }
            if ($fixture.Head -ne 2 -or $fixture.Anonymous -ne 1) { throw 'Missing authenticated controls.' }
        }
        finally {
            $http.Client.Dispose()
            if ($mode -eq 'stale health' -and ($fixture.Head -or $fixture.Anonymous)) { throw 'Stale revision reached package probes.' }
        }
    } $(switch ($mode) {
        'private' { '' }
        { $_ -in 'missing','ambiguous' } { 'Missing or ambiguous release package.' }
        'changed' { 'Blob changed during verification.' }
        'unreadable' { 'Authenticated blob properties unavailable.' }
        'unknown revision' { 'Release package revision not verified.' }
        'stale health' { 'Applied revision not running.' }
        default { 'Specific anonymous denial not verified.' }
    })
}

foreach ($mode in 'configured','before identifiers','identifiers already set','before deployment','early URL','missing URL','stale URL',
    'extra branch','tag main','wildcard','reviewer missing','reviewer extra','owner cannot approve',
    'bypass enabled','bypass evidence missing','repo secret','environment secret','deploy exposed to repo','wrong deploy client','bad OIDC','incomplete list') {
    Test-Case "GitHub $mode" {
        $origin = 'https://func-denz-dev-swc-actual.swedencentral.azurewebsites.net'
        $beforeIds = $mode -in 'before identifiers','identifiers already set'
        $beforeDeploy = $mode -in 'before deployment','early URL'
        function Read-GitHubEvidence {
            param($Endpoint,[switch]$Paginate)
            if ($Paginate.IsPresent -ne $Endpoint.Contains('per_page=')) { throw 'Inventory must request all GitHub pages.' }
            switch -Wildcard ($Endpoint) {
                'user' { return @{ id = 16116105; login = 'aronrohden' } }
                $repoApi { return @{ id = 1496371755; owner = @{ id = 16116105 }; full_name = 'aronrohden/Denz'; default_branch = 'main' } }
                '*/oidc/customization/sub' { return @{ use_default = $true; use_immutable_subject = ($mode -ne 'bad OIDC') } }
                '*/environments/dev' {
                    $members = @(@{ type = 'User'; reviewer = @{ login = 'aronrohden'; id = 16116105 } })
                    if ($mode -eq 'reviewer missing') { $members = @() }
                    if ($mode -eq 'reviewer extra') { $members += @{ type = 'User'; reviewer = @{ login = 'synthetic'; id = 42 } } }
                    return @{ name = 'dev'; id = 12L; protection_rules = @(@{ type = 'required_reviewers'; prevent_self_review = ($mode -eq 'owner cannot approve')
                        reviewers = $members }); deployment_branch_policy = @{ protected_branches = $false; custom_branch_policies = $true } }
                }
                '*deployment-branch-policies?*' {
                    $policies = @(@{ type = 'branch'; name = 'main' })
                    if ($mode -eq 'extra branch') { $policies += @{ type = 'branch'; name = 'dev' } }
                    if ($mode -eq 'tag main') { $policies += @{ type = 'tag'; name = 'main' } }
                    if ($mode -eq 'wildcard') { $policies[0].name = '*' }
                    $count = if ($mode -eq 'incomplete list') { 2L } else { [long]$policies.Count }
                    return @{ total_count = $count; branch_policies = $policies }
                }
                '*/secrets?*' {
                    $secrets = if ($Endpoint -like '*/actions/*') { $mode -eq 'repo secret' } else { $mode -eq 'environment secret' }
                    if ($secrets) { return @{ total_count = 1L; secrets = @(@{ name = 'fixture-private' }) } }
                    return @{ total_count = 0L; secrets = @() }
                }
                '*/actions/variables?*' {
                    $repoVariables = @(@{ name = 'AZURE_TENANT_ID'; value = $tenant }, @{ name = 'AZURE_SUBSCRIPTION_ID'; value = $subscription },
                        @{ name = 'AZURE_CLIENT_ID_PLAN'; value = $principals.planClient })
                    if ($mode -eq 'deploy exposed to repo') { $repoVariables += @{ name = 'AZURE_CLIENT_ID_DEPLOY'; value = $principals.deployClient } }
                    if ($mode -eq 'before identifiers') { $repoVariables = @() }
                    if ((!$beforeIds -and !$beforeDeploy -and $mode -ne 'missing URL') -or $mode -eq 'early URL') {
                        $url = if ($mode -eq 'stale URL') { $origin.Replace('-actual','-old') } else { $origin }
                        $repoVariables += @{ name = 'DENZ_DEV_API_BASE_URL'; value = $url }
                    }
                    return @{ total_count = [long]$repoVariables.Count; variables = $repoVariables }
                }
                '*/environments/dev/variables?*' {
                    if ($beforeIds) { return @{ total_count = 0L; variables = @() } }
                    $client = if ($mode -eq 'wrong deploy client') { $principals.planClient } else { $principals.deployClient }
                    return @{ total_count = 1L; variables = @(@{ name = 'AZURE_CLIENT_ID_DEPLOY'; value = $client }) }
                }
                default { throw 'Unexpected GitHub request.' }
            }
        }
        $evidence = if ($mode -ne 'bypass evidence missing') {
            ConvertTo-Json @{ origin = 'https://github.com'; path = '/aronrohden/Denz/settings/environments/12'; type = 'checkbox'
                checked = ($mode -eq 'bypass enabled'); label = 'Allow administrators to bypass configured protection rules' }
        }
        Assert-DevGitHubConfiguration $principals $evidence -BeforeIdentifiers:$beforeIds -BeforeDeployment:$beforeDeploy -Origin $origin
    } $(switch ($mode) {
        { $_ -in 'configured','before identifiers','before deployment' } { '' }
        'identifiers already set' { 'Identifiers already configured.' }
        'missing URL' { 'Missing GitHub variable.' }
        { $_ -in 'extra branch','tag main','wildcard' } { 'Deployment branch or tag policy broadened.' }
        { $_ -like 'reviewer*' -or $_ -eq 'owner cannot approve' } { 'Owner-only reviewer policy unverified.' }
        'bypass enabled' { 'Administrator bypass UI evidence unverified.' }
        'bypass evidence missing' { 'Administrator bypass UI evidence unverified.' }
        'repo secret' { 'Repository secrets configured.' }
        'environment secret' { 'Environment secrets configured.' }
        { $_ -in 'deploy exposed to repo','wrong deploy client','early URL','stale URL' } { 'Unexpected GitHub variable.' }
        'bad OIDC' { 'GitHub identities or OIDC configuration unverified.' }
        'incomplete list' { 'Incomplete GitHub pagination.' }
    })
}

foreach ($mode in 'clean','missing','duplicate','unexpected','changed','inaccessible','web changed','web unavailable','case changed',
    'NUL value','soft hyphen value','soft hyphen name','CORS delimiter') {
    Test-Case "protected settings $mode" {
        $expected = @{ Settings = @{ expected = 'fixture-public' }; Web = @{ minTlsVersion = '1.2'; scmMinTlsVersion = '1.2'
            http20Enabled = $true; cors = @{ allowedOrigins = @() } } }
        if ($mode -eq 'soft hyphen name') {
            $expected.Settings = [Collections.Hashtable]::new([StringComparer]::OrdinalIgnoreCase)
            $expected.Settings.Add('expected','fixture-public')
        }
        if ($mode -eq 'CORS delimiter') { $expected.Web.cors.allowedOrigins = @('https://a|https://b') }
        function Send-OwnerRequest {
            param($Transport,$Url,$Method)
            if ($Transport.Owner -ne $owner) { throw 'Wrong fixture identity.' }
            if ($Url -cne "$arm$siteId/config/appsettings/list?api-version=2025-03-01" -or $Method -cne 'POST') { throw 'Wrong app settings action.' }
            if ($mode -eq 'inaccessible') { return @{ Status = 403; Body = 'fixture-private' } }
            $settings = switch ($mode) {
                'missing' { '{}' }
                'duplicate' { '{"expected":"fixture-public","EXPECTED":"fixture-private"}' }
                'unexpected' { '{"expected":"fixture-public","unknown":"fixture-private"}' }
                'changed' { '{"expected":"fixture-private"}' }
                'case changed' { '{"Expected":"fixture-public"}' }
                'NUL value' { '{"expected":"fixture-\u0000public"}' }
                'soft hyphen value' { '{"expected":"fixture-\u00adpublic"}' }
                'soft hyphen name' { '{"ex\u00adpected":"fixture-public"}' }
                default { '{"expected":"fixture-public"}' }
            }
            @{ Status = 200; Body = ('{"id":"' + $siteId + '/config/appsettings","properties":' + $settings + '}') }
        }
        function Read-OwnerResource {
            param($Transport,$Path)
            if ($Transport.Owner -ne $owner) { throw 'Wrong fixture identity.' }
            if ($Path -cne "$siteId/config/web") { throw 'Wrong Web settings action.' }
            $tls = if ($mode -eq 'web changed') { '1.1' } else { '1.2' }
            $web = @{ minTlsVersion = $tls; scmMinTlsVersion = '1.2'; http20Enabled = $true; cors = @{ allowedOrigins = @() } }
            if ($mode -eq 'web unavailable') { $web.Remove('cors') }
            if ($mode -eq 'CORS delimiter') { $web.cors.allowedOrigins = @('https://a','https://b') }
            @{ properties = $web }
        }
        $result = @(Compare-ProtectedSetting $transport $expected)
        $verdict = @(Get-OwnerDisposition @() @() $result)
        $category = switch ($mode) {
            { $_ -in 'missing','duplicate','unexpected','changed' } { "$mode settings" }
            { $_ -in 'web changed','CORS delimiter' } { 'changed web configuration' }
            { $_ -in 'case changed','NUL value','soft hyphen value' } { 'changed settings' }
            'soft hyphen name' { 'missing settings,unexpected settings' }
        }
        if (!$category -and ($result.Count -or $verdict[0] -cnotlike 'Clean: fresh plans*') -or
            $category -and (($result -join ',') -cne $category -or $verdict[0] -cnotlike 'Confirmed drift:*' -or
                $verdict[-1] -cne "Protected configuration: $(($category -split ',')[-1]).")) { throw 'Protected drift was not classified.' }
        $verdict
    } $(switch ($mode) { 'inaccessible' { 'Protected configuration unavailable.' } 'web unavailable' { 'Ordinary site configuration unverified.' } default { '' } })
}

function Get-FixtureDeploymentRun {
    param([long]$Id, [string]$Sha, [string]$Status = 'completed', [long]$Attempt = 1, [string]$Conclusion = 'success')
    @{ id = $Id; head_sha = $Sha; head_branch = 'main'; path = '.github/workflows/deploy-dev.yml'; status = $Status
        conclusion = $Conclusion; event = 'push'; head_repository = @{ id = 1496371755 }; run_attempt = $Attempt
        created_at = $date.AddHours(-1); updated_at = $date.AddHours(1) }
}

function Get-FixtureDeploymentJob {
    param($Run, [long]$Attempt, [int]$Offset, [string]$Conclusion = 'success')
    $start = $date.AddMinutes($Offset)
    $apply = @{ name = 'Plan and apply dev infrastructure'; number = 5; status = 'completed'; conclusion = $Conclusion
        started_at = $start; completed_at = $start.AddMinutes(1) }
    if ($Conclusion -ceq 'skipped') { $apply.started_at = $null; $apply.completed_at = $null }
    @{ id = ($Run.id * 10 + $Attempt); run_id = $Run.id; run_attempt = $Attempt; head_sha = $Run.head_sha; head_branch = 'main'
        name = 'deploy-dev'; status = 'completed'; conclusion = $Run.conclusion; started_at = $start.AddMinutes(-1)
        completed_at = $start.AddMinutes(3); steps = @($apply) }
}

foreach ($mode in 'verified run','verified despite smoke failure','verified with queued run','verified before skipped retry',
    'run from another branch','unknown SHA','deployment skipped','later apply publish failed','later same SHA','later partial apply',
    'later attempt missing','later retry apply','truncated history','package upload verified','package upload unavailable',
    'nested overlap','touching intervals','nonoverlap earlier apply','inverted interval','invalid clock','malformed skipped interval') {
    Test-Case "applied revision $mode" {
        function Read-GitHubEvidence {
            param($Endpoint, [switch]$Paginate)
            if (!$Paginate) { throw 'Wrong deployment evidence source.' }
            $reference = Get-FixtureDeploymentRun 17 $revisionSha
            if ($mode -in 'verified before skipped retry','malformed skipped interval') { $reference.run_attempt = 2L }
            if ($mode -eq 'run from another branch') { $reference.head_branch = 'topic' }
            if ($mode -eq 'unknown SHA') { $reference.head_sha = 'a' * 64 }
            if ($mode -eq 'verified despite smoke failure') { $reference.conclusion = 'failure' }
            $later = Get-FixtureDeploymentRun 18 ('b' * 64) -Conclusion 'failure'
            if ($mode -eq 'later same SHA') { $later.head_sha = $revisionSha }
            if ($mode -eq 'verified with queued run') { $later.status = 'waiting' }
            if ($mode -eq 'later retry apply') { $later.run_attempt = 2L }
            if ($Endpoint -ceq "$repoApi/actions/workflows/deploy-dev.yml/runs?branch=main&per_page=100") {
                $inventory = @($reference)
                if ($mode -like 'later*' -or $mode -in 'verified with queued run','nested overlap','touching intervals',
                    'nonoverlap earlier apply','inverted interval','invalid clock') { $inventory += $later }
                $count = if ($mode -eq 'truncated history') { 2L } else { [long]$inventory.Count }
                return @{ total_count = $count; workflow_runs = $inventory }
            }
            if ($Endpoint -ceq "$repoApi/actions/runs/17/attempts/1/jobs?per_page=100") {
                $job = Get-FixtureDeploymentJob $reference 1 0 $(if ($mode -eq 'deployment skipped') { 'skipped' } else { 'success' })
                if ($mode -eq 'package upload verified') {
                    $job.steps += @{ name = 'Publish the locked backend to Flex Consumption'; status = 'completed'; conclusion = 'success' }
                }
                if ($mode -eq 'nested overlap') {
                    $job.steps[0].completed_at = $date.AddMinutes(8)
                    $job.completed_at = $date.AddMinutes(9)
                }
                return @{ total_count = 1L; jobs = @($job) }
            }
            if ($mode -in 'verified before skipped retry','malformed skipped interval' -and $Endpoint -ceq "$repoApi/actions/runs/17/attempts/2/jobs?per_page=100") {
                $job = Get-FixtureDeploymentJob $reference 2 2 'skipped'
                if ($mode -eq 'malformed skipped interval') { $job.steps[0].started_at = $date }
                return @{ total_count = 1L; jobs = @($job) }
            }
            if ($Endpoint -cnotmatch '/runs/18/attempts/([12])/jobs\?per_page=100\z') { throw 'Wrong deployment evidence source.' }
            $attempt = [long]$Matches[1]
            if ($mode -in 'later attempt missing','verified with queued run') { return @{ total_count = 0L; jobs = @() } }
            $conclusion = if ($mode -eq 'later partial apply') { 'failure' }
            elseif ($mode -eq 'later retry apply' -and $attempt -eq 1) { 'skipped' } else { 'success' }
            $offset = switch ($mode) { 'nested overlap' { 2 } 'touching intervals' { 1 } 'nonoverlap earlier apply' { -4 } default { 5 } }
            $job = Get-FixtureDeploymentJob $later $attempt $offset $conclusion
            if ($mode -eq 'nested overlap') { $job.steps[0].completed_at = $date.AddMinutes(4) }
            if ($mode -eq 'inverted interval') { $job.steps[0].completed_at = $date.AddMinutes($offset - 1) }
            if ($mode -eq 'invalid clock') { $job.steps[0].started_at = '2026-13-21T12:02:00Z' }
            return @{ total_count = 1L; jobs = @($job) }
        }
        $completed = Assert-DeploymentRevision $revisionSha '17' -Package:($mode -like 'package upload*')
        if ($completed.run_id -ne 17 -or $completed.run_attempt -ne 1 -or $completed.head_sha -cne $revisionSha) { throw 'Wrong recorded deployment.' }
    } $(switch ($mode) {
        'run from another branch' { 'Incomplete deployment history.' }
        'unknown SHA' { 'Unknown applied revision.' }
        'deployment skipped' { 'Successful apply not verified.' }
        { $_ -in 'later apply publish failed','later same SHA','later retry apply' } { 'A later apply superseded the reference.' }
        'later partial apply' { 'A later apply may have changed dev.' }
        'later attempt missing' { 'Incomplete deployment job evidence.' }
        'truncated history' { 'Incomplete GitHub pagination.' }
        'package upload unavailable' { 'Successful package upload not verified.' }
        { $_ -in 'nested overlap','touching intervals' } { 'Protected apply intervals overlap or cannot be ordered.' }
        { $_ -in 'inverted interval','invalid clock','malformed skipped interval' } { 'Deployment chronology unavailable.' }
    })
}

foreach ($mode in 'current Terraform map','identity changed','unknown planned value') {
    Test-Case "protected expectation $mode" {
        $client = if ($mode -eq 'identity changed') { $owner } else { $backend }
        $setting = if ($mode -eq 'unknown planned value') { $null } else { 'true' }
        $config = @{ appSettings = @(@{ name = 'AzureWebJobsStorage__clientId'; value = $client },
            @{ name = 'DenzStorage__clientId'; value = $backend }, @{ name = 'OpenApi__HideDocument'; value = $setting }) }
        $planned = @{ planned_values = @{ root_module = @{ resources = @(
            @{ address = 'azapi_resource.backend'; values = @{ name = 'func-denz-dev-swc'; parent_id = $devGroup
                body = @{ properties = @{ siteConfig = $config } } } },
            @{ address = 'azapi_update_resource.web'; values = @{ name = 'web'; parent_id = $siteId
                body = @{ properties = @{ minTlsVersion = '1.2'; scmMinTlsVersion = '1.2'; http20Enabled = $true
                    cors = @{ allowedOrigins = @() } } } } }
            ) } } }
        $expectation = Get-ProtectedExpectation $planned @{ backendClient = $backend }
        if ($expectation.Settings.Count -ne 3 -or $expectation.Settings.OpenApi__HideDocument -cne $setting -or
            $expectation.Web.minTlsVersion -cne '1.2') { throw 'Desired configuration did not come from Terraform.' }
    } $(switch ($mode) { 'current Terraform map' { '' } 'identity changed' { 'Expected identity not verified.' } default { 'Unknown expected setting.' } })
}

Test-Case 'foundation drift and fresh clean sign-off' {
    $foundation = @{ resource_changes = @(@{ address = 'azapi_resource.state'; change = @{ actions = @('update') } }) }
    $clean = @{ resource_changes = @(@{ address = 'azapi_resource.state'; change = @{ actions = @('no-op') } }) }
    $first = Get-OwnerDisposition @(Get-PlanChangedResource $foundation) @(Get-PlanChangedResource $clean) @()
    $after = Get-OwnerDisposition @(Get-PlanChangedResource $clean) @(Get-PlanChangedResource $clean) @()
    if ($first[0] -cnotmatch 'only an owner-reviewed correction limited to the confirmed drift' -or
        $after -cne 'Clean: fresh plans and protected comparison passed.') { throw 'Sign-off did not require fresh plans.' }
}

function Assert-FixtureWorkflowSeparation {
    param([string]$InfraWorkflow,[string]$Deploy)
    $static = ($infraWorkflow -csplit '(?m)^  infra-plan-read:')[0]
    $planLine = '(?m)^.*(?:^|[ \t;&|!()])(?:terraform|''terraform''|"terraform")[ \t]+(?:\S+[ \t]+)*plan(?=[ \t]|$).*$'
    $prPlans = @([regex]::Matches($InfraWorkflow,$planLine) | ForEach-Object { $_.Value.Trim() })
    $deployPlans = @([regex]::Matches($Deploy,$planLine) | ForEach-Object { $_.Value.Trim() })
    $workdirs = @([regex]::Matches($Deploy,'(?m)^\s*working-directory:[^\n]+') | ForEach-Object { $_.Value.Trim() })
    $prStep = [regex]::Match($InfraWorkflow,'(?ms)^  infra-plan-read:\n(?:(?!^  \S).)*?^        id: plan\n(?:(?!^      - |^  \S).)*').Value
    $deployStep = [regex]::Match($Deploy,'(?ms)^  deploy-dev:\n    if: github\.ref == ''refs/heads/main''\n.*?^    environment: dev\n.*?^        id: terraform\n        shell: bash\n        working-directory: infra\n(?:(?!^      - |^  \S).)*').Value
    if ($static -notmatch '(?s)for root in infra infra/bootstrap infra/identity; do\s+terraform -chdir="\$root" init -backend=false -input=false -lockfile=readonly\s+terraform -chdir="\$root" validate\s+terraform -chdir="\$root" test' -or
        $static -match 'azure/login|id-token:\s*write|terraform[^\n]+\b(?:plan|apply)\b' -or
        $infraWorkflow -match 'terraform[^\n]+\bapply\b|apply-dev\.ps1' -or
        $InfraWorkflow -match '(?m)^\s*(?:working-directory:|defaults:|cd[ \t])' -or $Deploy -match '(?m)^\s*(?:defaults:|cd[ \t])' -or
        $prPlans.Count -ne 1 -or $prPlans[0] -cne 'terraform -chdir=infra plan -input=false -lock=false -var-file=env/dev.tfvars -out="$plan_file" >/dev/null 2>&1 \' -or
        $deployPlans.Count -ne 1 -or $deployPlans[0] -cne 'if ! terraform plan -input=false -var-file=env/dev.tfvars -out="$plan" >/dev/null 2>&1; then' -or
        !$prStep.Contains($prPlans[0],[StringComparison]::Ordinal) -or !$deployStep.Contains($deployPlans[0],[StringComparison]::Ordinal) -or
        $workdirs.Count -ne 1 -or $workdirs[0] -cne 'working-directory: infra' -or
        $deploy -match 'infra/bootstrap|apply-dev\.ps1|pending_deployments' -or
        $deployStep -cnotmatch 'terraform apply -json -input=false "\$plan"') {
        throw 'CI bootstrap or protected deployment boundary changed.'
    }
}

foreach ($workflowMode in 'current workflows','extra credentialed bootstrap plan','extra single-quoted bootstrap plan',
    'extra double-quoted bootstrap plan','moved dev workdir') {
    Test-Case "CI separation $workflowMode" {
        $repository = (Resolve-Path "$PSScriptRoot/../..").Path
        $infraWorkflow = [IO.File]::ReadAllText((Join-Path $repository '.github/workflows/infra.yml')) -creplace "`r`n","`n"
        $deploy = [IO.File]::ReadAllText((Join-Path $repository '.github/workflows/deploy-dev.yml')) -creplace "`r`n","`n"
        $executable = switch ($workflowMode) {
            'extra credentialed bootstrap plan' { 'terraform' }
            'extra single-quoted bootstrap plan' { "'terraform'" }
            'extra double-quoted bootstrap plan' { '"terraform"' }
        }
        if ($executable) {
            $infraWorkflow = $infraWorkflow.Replace('          terraform -chdir=infra plan',
                "          $executable -chdir=infra/bootstrap plan -input=false`n          terraform -chdir=infra plan")
        }
        if ($workflowMode -ceq 'moved dev workdir') { $deploy = $deploy.Replace('working-directory: infra','working-directory: backend') }
        Assert-FixtureWorkflowSeparation $infraWorkflow $deploy
    } $(if ($workflowMode -cne 'current workflows') { 'CI bootstrap or protected deployment boundary changed.' })
}
