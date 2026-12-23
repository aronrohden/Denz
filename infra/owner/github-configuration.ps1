#Requires -Version 7.4

$repoApi = 'repos/aronrohden/Denz'

function Read-GitHubEvidence {
    param([string]$Endpoint, [switch]$Paginate)
    $options = @('api','--hostname','github.com','--method','GET',"/$Endpoint",'-H','X-GitHub-Api-Version: 2022-11-28')
    if ($Paginate) { $options += '--paginate','--slurp' }
    $json = & gh @options 2>$null
    if ($LASTEXITCODE) { throw 'GitHub evidence unavailable.' }
    if (!$Paginate) { return Read-OwnerJson ($json -join "`n") }
    $pages = Read-PublishJson ($json -join "`n")
    foreach ($page in $pages.EnumerateArray()) { Read-OwnerJson $page.GetRawText() }
}

function Read-GitHubInventory {
    param([string]$Endpoint, [string]$Field)
    $separator = if ($Endpoint.Contains('?')) { '&' } else { '?' }
    $pages = @(Read-GitHubEvidence "$Endpoint${separator}per_page=100" -Paginate)
    if (!$pages.Count -or $pages[0].total_count -isnot [long] -or $pages[0].total_count -lt 0) { throw 'Missing GitHub inventory.' }
    $items = @(foreach ($page in $pages) {
        if ($page[$Field] -isnot [array] -or $page.total_count -ne $pages[0].total_count) { throw 'Incomplete GitHub inventory.' }
        $page[$Field]
    })
    if ($items.Count -ne $pages[0].total_count) { throw 'Incomplete GitHub pagination.' }
    $items
}

function Assert-DevGitHubConfiguration {
    param($Principals, [string]$BypassControl, [switch]$BeforeIdentifiers, [switch]$BeforeDeployment, [string]$Origin)
    if (($BeforeIdentifiers -and $BeforeDeployment) -or (!$BeforeIdentifiers -and !$BeforeDeployment -and !$Origin)) {
        throw 'GitHub verification phase or origin unavailable.'
    }
    $repo = Read-GitHubEvidence $repoApi
    $user = Read-GitHubEvidence 'user'
    $oidc = Read-GitHubEvidence "$repoApi/actions/oidc/customization/sub"
    if ($repo.id -ne 1496371755 -or $repo.owner.id -ne 16116105 -or $repo.full_name -cne 'aronrohden/Denz' -or
        $repo.default_branch -cne 'main' -or $user.id -ne 16116105 -or $user.login -cne 'aronrohden' -or
        $oidc.use_default -isnot [bool] -or !$oidc.use_default -or
        $oidc.use_immutable_subject -isnot [bool] -or !$oidc.use_immutable_subject) { throw 'GitHub identities or OIDC configuration unverified.' }
    $dev = Read-GitHubEvidence "$repoApi/environments/dev"
    if ($dev.name -cne 'dev' -or $dev.protection_rules -isnot [array] -or
        $dev.deployment_branch_policy.protected_branches -isnot [bool] -or $dev.deployment_branch_policy.protected_branches -or
        $dev.deployment_branch_policy.custom_branch_policies -isnot [bool] -or !$dev.deployment_branch_policy.custom_branch_policies) {
        throw 'Deployment environment policy unverified.'
    }
    $review = @($dev.protection_rules | Where-Object type -CEQ 'required_reviewers')
    if ($review.Count -ne 1 -or $review[0].prevent_self_review -isnot [bool] -or $review[0].prevent_self_review -or
        $review[0].reviewers -isnot [array] -or $review[0].reviewers.Count -ne 1 -or
        $review[0].reviewers[0].type -cne 'User' -or $review[0].reviewers[0].reviewer.id -ne 16116105 -or
        $review[0].reviewers[0].reviewer.login -cne 'aronrohden') { throw 'Owner-only reviewer policy unverified.' }
    if ($dev.Contains('can_admins_bypass')) {
        if ($dev.can_admins_bypass -isnot [bool] -or $dev.can_admins_bypass) { throw 'Administrator bypass is not disabled.' }
    }
    else { Assert-BypassControl $BypassControl $dev.id }
    $branches = @(Read-GitHubInventory "$repoApi/environments/dev/deployment-branch-policies" 'branch_policies')
    if ($branches.Count -ne 1 -or $branches[0].type -cne 'branch' -or $branches[0].name -cne 'main') {
        throw 'Deployment branch or tag policy broadened.'
    }
    $envScope = "$repoApi/environments/dev"
    if (@(Read-GitHubInventory "$envScope/secrets" 'secrets').Count) { throw 'Environment secrets configured.' }
    $repositorySecrets = @(Read-GitHubInventory "$repoApi/actions/secrets" 'secrets')
    if ($repositorySecrets.Count) { throw 'Repository secrets configured.' }
    $repoVariables = @(Read-GitHubInventory "$repoApi/actions/variables" 'variables')
    $deployVariables = @(Read-GitHubInventory "$envScope/variables" 'variables')
    if ($BeforeIdentifiers) {
        if ($repoVariables.Count -or $deployVariables.Count) { throw 'Identifiers already configured.' }
        return
    }
    $expected = @{ AZURE_TENANT_ID = $tenant; AZURE_SUBSCRIPTION_ID = $subscription; AZURE_CLIENT_ID_PLAN = $Principals.planClient }
    if (!$BeforeDeployment) { $expected.DENZ_DEV_API_BASE_URL = $Origin }
    Assert-DenzVariable $repoVariables $expected
    Assert-DenzVariable $deployVariables @{ AZURE_CLIENT_ID_DEPLOY = $Principals.deployClient }
}

function Assert-BypassControl {
    param([string]$Evidence, $EnvironmentId)
    if (!$Evidence -or $EnvironmentId -isnot [long] -or $EnvironmentId -le 0) { throw 'Administrator bypass UI evidence unverified.' }
    $control = Read-OwnerJson $Evidence
    if ($control.origin -cne 'https://github.com' -or $control.path -cne "/aronrohden/Denz/settings/environments/$EnvironmentId" -or
        $control.label -cne 'Allow administrators to bypass configured protection rules' -or
        $control.type -cne 'checkbox' -or $control.checked -isnot [bool] -or $control.checked) {
        throw 'Administrator bypass UI evidence unverified.'
    }
}

function Assert-DenzVariable {
    param($Variables, $Expected)
    $names = @($Variables | ForEach-Object name)
    if (@($names | Sort-Object -Unique).Count -ne $names.Count) { throw 'Duplicate GitHub variables.' }
    foreach ($variable in $Variables) {
        if ($variable.name -cnotin $Expected.Keys -or !$Expected[$variable.name] -or $variable.value -isnot [string] -or
            ![string]::Equals($variable.value,$Expected[$variable.name],[StringComparison]::Ordinal)) {
            throw 'Unexpected GitHub variable.'
        }
    }
    foreach ($key in $Expected.Keys) { if ($key -cnotin $names) { throw 'Missing GitHub variable.' } }
}

function Read-DeploymentTime {
    param($Timestamp)
    if ($Timestamp -isnot [DateTimeOffset] -and $Timestamp -isnot [datetime] -and
        ($Timestamp -isnot [string] -or $Timestamp -cnotmatch '^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?Z\z')) {
        throw 'Deployment chronology unavailable.'
    }
    try { $date = [DateTimeOffset]$Timestamp }
    catch { throw 'Deployment chronology unavailable.' }
    if ($date.Year -lt 2026) { throw 'Deployment chronology unavailable.' }
    return $date
}

function Read-ApplyAttempt {
    param($Run, [long]$Attempt)
    $jobs = @(Read-GitHubInventory "$repoApi/actions/runs/$($Run.id)/attempts/$Attempt/jobs" 'jobs')
    $waiting = @('waiting','requested','queued','pending')
    if (!$jobs.Count -and $Attempt -eq $Run.run_attempt -and $Run.status -cin $waiting) { return }
    if (!$jobs.Count -and $Attempt -eq $Run.run_attempt -and $Run.status -ceq 'completed' -and $Run.conclusion -ceq 'cancelled') { return }
    if ($jobs.Count -ne 1 -or $jobs[0].name -cne 'deploy-dev' -or $jobs[0].run_id -ne $Run.id -or
        $jobs[0].run_attempt -ne $Attempt -or $jobs[0].head_sha -cne $Run.head_sha -or $jobs[0].steps -isnot [array]) {
        throw 'Incomplete deployment job evidence.'
    }
    $job = $jobs[0]
    $completedAttempt = $Attempt -lt $Run.run_attempt -or $Run.status -ceq 'completed'
    if ($job.status -cnotin (@('in_progress','completed') + $waiting) -or ($completedAttempt -and $job.status -cne 'completed')) {
        throw 'Incomplete deployment job evidence.'
    }
    # A rejected, cancelled or expired run ends before any step, so it applied nothing.
    if (!$job.steps.Count -and $job.status -ceq 'completed' -and $job.conclusion -cin 'failure','cancelled','skipped','timed_out') { return }
    if (!$job.steps.Count -and $job.status -cin $waiting -and $Attempt -eq $Run.run_attempt -and $Run.status -cin $waiting) { return }
    $steps = @($job.steps | Where-Object name -CEQ 'Plan and apply dev infrastructure')
    if ($steps.Count -ne 1) { throw 'Incomplete protected apply step evidence.' }
    $step = $steps[0]
    if ($step.status -ceq 'completed' -and $step.conclusion -ceq 'skipped') {
        if ([bool]$step.started_at -ne [bool]$step.completed_at -or ($step.started_at -and
            (Read-DeploymentTime $step.started_at) -gt (Read-DeploymentTime $step.completed_at))) { throw 'Deployment chronology unavailable.' }
        return
    }
    if ($step.status -cin $waiting -and $Attempt -eq $Run.run_attempt -and $Run.status -ne 'completed' -and
        !$step.started_at -and !$step.completed_at -and !$step.conclusion) { return }
    if ($step.status -cnotin 'in_progress','completed' -or ($step.status -ceq 'completed' -and
        $step.conclusion -cnotin 'success','failure','cancelled','timed_out','action_required') -or
        ($step.status -ceq 'in_progress' -and ($step.completed_at -or $step.conclusion))) { throw 'Incomplete protected apply step evidence.' }
    $start = Read-DeploymentTime $step.started_at
    $finish = if ($step.status -ceq 'completed') { Read-DeploymentTime $step.completed_at }
    $jobStart = Read-DeploymentTime $job.started_at
    $jobFinish = if ($job.status -ceq 'completed') { Read-DeploymentTime $job.completed_at }
    if ($jobStart -lt (Read-DeploymentTime $Run.created_at) -or $start -lt $jobStart -or
        ($finish -and $finish -lt $start) -or ($jobFinish -and (!$finish -or $finish -gt $jobFinish)) -or
        ($completedAttempt -and (!$jobFinish -or $jobFinish -gt (Read-DeploymentTime $Run.updated_at)))) {
        throw 'Deployment chronology unavailable.'
    }
    return @{ Job = $job; Start = $start; Finish = $finish; Success = ($step.status -ceq 'completed' -and $step.conclusion -ceq 'success') }
}

function Assert-DeploymentRevision {
    param([string]$Revision, [string]$RunId, [switch]$Package)
    if ($Revision -cnotmatch '^(?:[a-f0-9]{40}|[a-f0-9]{64})\z' -or $RunId -cnotmatch '^[1-9][0-9]*\z') { throw 'Unknown applied revision.' }
    $runs = @(Read-GitHubInventory "$repoApi/actions/workflows/deploy-dev.yml/runs?branch=main" 'workflow_runs')
    $seen = [Collections.Generic.HashSet[long]]::new()
    foreach ($run in $runs) {
        if ($run.id -isnot [long] -or $run.id -le 0 -or !$seen.Add($run.id) -or $run.run_attempt -isnot [long] -or $run.run_attempt -notin (1..50) -or
            $run.head_branch -cne 'main' -or $run.path -cnotin '.github/workflows/deploy-dev.yml','.github/workflows/deploy-dev.yml@refs/heads/main' -or
            $run.event -cnotin 'push','workflow_dispatch' -or $run.head_repository.id -ne 1496371755 -or
            $run.head_sha -cnotmatch '^(?:[a-f0-9]{40}|[a-f0-9]{64})\z' -or
            $run.status -cnotin 'completed','waiting','requested','queued','pending','in_progress') { throw 'Incomplete deployment history.' }
        if ((Read-DeploymentTime $run.updated_at) -lt (Read-DeploymentTime $run.created_at)) { throw 'Deployment chronology unavailable.' }
    }
    $selected = @($runs | Where-Object { $_.id.ToString() -ceq $RunId })
    if ($selected.Count -ne 1 -or $selected[0].head_sha -cne $Revision -or $selected[0].status -cne 'completed') {
        throw 'Unknown applied revision.'
    }
    $selectedAttempts = @(foreach ($attempt in 1..$selected[0].run_attempt) { Read-ApplyAttempt $selected[0] $attempt })
    $reference = $selectedAttempts | Where-Object Success | Sort-Object Start -Descending | Select-Object -First 1
    if (!$reference) { throw 'Successful apply not verified.' }
    if ($reference.Finish -gt (Read-DeploymentTime $selected[0].updated_at)) { throw 'Deployment chronology unavailable.' }
    foreach ($run in $runs) {
        if ($run.status -ceq 'completed' -and (Read-DeploymentTime $run.updated_at) -lt $reference.Start) { continue }
        $attempts = if ($run.id -eq $selected[0].id) { $selectedAttempts }
        else { foreach ($attempt in 1..$run.run_attempt) { Read-ApplyAttempt $run $attempt } }
        foreach ($other in $attempts) {
            if ([object]::ReferenceEquals($other,$reference)) { continue }
            # GitHub timestamps can share a second; ambiguous boundaries cannot prove serialization.
            if ($other.Start -le $reference.Finish -and (!$other.Finish -or $other.Finish -ge $reference.Start)) {
                throw 'Protected apply intervals overlap or cannot be ordered.'
            }
            if (!$other.Finish -or $other.Start -gt $reference.Finish) {
                if ($other.Success) { throw 'A later apply superseded the reference.' }
                throw 'A later apply may have changed dev.'
            }
        }
    }
    if ($Package) {
        $upload = @($reference.Job.steps | Where-Object name -CEQ 'Publish the locked backend to Flex Consumption')
        if ($upload.Count -ne 1 -or $upload[0].status -cne 'completed' -or $upload[0].conclusion -cne 'success') {
            throw 'Successful package upload not verified.'
        }
    }
    return $reference.Job
}
