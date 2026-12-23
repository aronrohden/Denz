#Requires -Version 7.4
# The Grants and Package modes of verify.ps1 from a disposable clone. Uses the grant fixtures and the clone builder.

$fixtureNames = @{ $owner = 'Synthetic Person One'; $reviewer = 'Synthetic Person Two'; $parentGroup = 'Synthetic Team' }
$grantLimitation = 'Management group and tenant root scopes were not read directly; inherited grants are those Azure lists at subscription scope'

function Get-FixtureBaselineBody {
    $entries = @(foreach ($id in $owner,$reviewer) { [ordered]@{ role = 'Owner'; principalType = 'User'; digest = Get-FixtureParentDigest $id } })
    return ConvertTo-Json ([ordered]@{ grants = $entries }) -Depth 3
}

function Publish-FixtureBaseline {
    param($Clone, [string]$Body)
    [IO.File]::WriteAllText((Join-Path $Clone.Origin 'infra/owner/parent-grants.json'),$Body)
    $null = Invoke-FixtureGit $Clone.Origin add --all
    $null = Invoke-FixtureGit $Clone.Origin commit --quiet -m 'Synthetic grant baseline'
    $null = Invoke-FixtureGit $Clone.Clone pull --quiet
}

function New-FixtureGrantClone {
    param([string]$Directory, [string]$Mode)
    $clone = New-FixtureCheckClone $Directory 'clean'
    $body = Get-FixtureBaselineBody
    $value = Read-OwnerJson $body
    $digest = Get-FixtureParentDigest $owner
    switch ($Mode) {
        'missing' { return $clone }
        'malformed' { $body = '{fixture-private' }
        'name field' { $value.grants[0].name = 'fixture-private' }
        'object ID field' { $value.grants[0].objectId = $owner }
        'object ID instead of digest' { $value.grants[0].digest = $owner }
        'uppercase digest' { $value.grants[0].digest = $digest.ToUpperInvariant() }
        'group entry' { $value.grants[0].principalType = 'Group' }
        'other role' { $value.grants[0].role = 'Contributor' }
        'missing field' { $value.grants[0].Remove('role') }
        'duplicate entry' { $value.grants += $value.grants[0] }
        'extra top-level field' { $value.groups = @{} }
        'grants not a list' { $value.grants = $value.grants[0] }
    }
    if ($Mode -cnotin 'malformed','valid','locally modified','uncommitted','unmerged checkout') { $body = ConvertTo-Json $value -Depth 5 }
    if ($Mode -ceq 'uncommitted') {
        [IO.File]::WriteAllText((Join-Path $clone.Clone 'infra/owner/parent-grants.json'),$body)
        return $clone
    }
    Publish-FixtureBaseline $clone $body
    if ($Mode -ceq 'locally modified') { [IO.File]::AppendAllText((Join-Path $clone.Clone 'infra/owner/parent-grants.json'),' ') }
    if ($Mode -ceq 'unmerged checkout') { $null = Invoke-FixtureGit $clone.Clone commit --quiet --allow-empty -m 'Local commit' }
    return $clone
}

function Get-FixtureNameReply {
    param([string]$Url, [string]$Mode)
    $id = ([uri]$Url).Segments[-1]
    if ($Mode -ceq 'name unavailable') { return @{ Status = 403; Body = 'fixture-private' } }
    $person = @{ '@odata.context' = 'synthetic'; id = $id; displayName = $fixtureNames[$id] }
    if ($id -in $owner,$reviewer) { $person.userPrincipalName = "$($id.Substring(0,4))@example.invalid" }
    @{ Status = 200; Body = (ConvertTo-Json $person) }
}

$unusableBaselines = 'missing','malformed','name field','object ID field','object ID instead of digest','uppercase digest','group entry','other role',
    'missing field','duplicate entry','extra top-level field','grants not a list','locally modified','uncommitted','unmerged checkout'

$grantChecks = @(
    foreach ($mode in 'matches','missing user','extra user','swapped user','inherited group','inherited service principal','inherited managed identity',
        'management group grant','tenant root grant','unrelated principal','missing page','insufficient visibility','federation mismatch') {
        @{ Check = 'Grants'; Mode = $mode; Baseline = 'valid' }
    }
    foreach ($baseline in $unusableBaselines) { @{ Check = 'Grants'; Mode = 'matches'; Baseline = $baseline } }
    foreach ($mode in 'matches','extra user','tenant root grant','insufficient visibility','release drift') { @{ Check = 'Package'; Mode = $mode; Baseline = 'valid' } }
    foreach ($baseline in 'missing','locally modified','unmerged checkout') { @{ Check = 'Package'; Mode = 'matches'; Baseline = $baseline } }
)

foreach ($grantCase in $grantChecks) {
    $name = if ($grantCase.Baseline -ceq 'valid') { $grantCase.Mode } else { "unusable baseline $($grantCase.Baseline)" }
    Test-Case "grant check $($grantCase.Check) $name" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-grant-check-')
        try {
            $clone = New-FixtureGrantClone $dir.FullName $grantCase.Baseline
            $ownerToolingRoot = $clone.Clone
            $fixture = New-GrantFixture $grantCase.Mode
            $calls = [Collections.Generic.List[string]]::new()
            function Connect-Owner { $calls.Add('sign-in'); Get-FixtureOwnerTransport $owner }
            function Get-DenzPrincipal { $principals }
            function Assert-DenzFederation { if ($grantCase.Mode -ceq 'federation mismatch') { throw 'Federated identity mismatch.' } }
            function Assert-DeploymentRevision { $calls.Add('revision'); @{} }
            function Assert-PackagePrivacy { $calls.Add('package'); if ($grantCase.Mode -ceq 'release drift') { throw 'Inventory drift.' } }
            function Send-OwnerRequest {
                param($Transport,$Url,$Method = 'GET',$Body)
                if ($Method -cne 'GET' -or $Body) { throw 'The check must only read.' }
                Get-GrantFixtureReply $fixture $Url
            }
            $code = -1
            $output = @(Invoke-OwnerCheck $grantCase.Check @{ Revision = 'a' * 40; RunId = '1' } ([ref]$code) *>&1)

            $incomplete = $grantCase.Baseline -cne 'valid' -or $grantCase.Mode -cin 'missing page','insufficient visibility','federation mismatch','release drift'
            $expectedCode = if ($incomplete) { 1 } elseif ($grantCase.Mode -ceq 'matches') { 0 } else { 2 }
            $verdict = switch ($expectedCode) {
                0 { "Verified: $($grantCase.Check)." }
                1 { "Incomplete verification: $($grantCase.Check). No approval or sign-off." }
                2 { 'Confirmed inventory discrepancy; block ordinary approval.' }
            }
            if ($code -ne $expectedCode -or ($output -join "`n") -cne "$verdict`n$grantLimitation" -or "$output" -match 'fixture-private') {
                throw "Wrong verdict: $code; $($output -join ' | ')"
            }
            # An unusable baseline refuses before sign-in, so live grants cannot stand in for it.
            if ($grantCase.Baseline -cne 'valid' -and ($calls.Count -or $fixture.Requests.Count)) { throw 'Refusal came after sign-in.' }
            if ($grantCase.Check -ceq 'Package') {
                $release = $expectedCode -eq 0 -or $grantCase.Mode -ceq 'release drift'
                if (($calls -ccontains 'package') -ne $release) { throw 'Release checks did not follow the grant verdict.' }
            }
        }
        finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
    }
}

foreach ($mode in 'owners','inadmissible grants','name unavailable','insufficient visibility') {
    Test-Case "grant preview $mode" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-grant-preview-')
        try {
            # No baseline and a local edit: the preview runs before the baseline is merged.
            $clone = New-FixtureCheckClone $dir.FullName 'clean'
            [IO.File]::WriteAllText((Join-Path $clone.Clone 'untracked.txt'),'synthetic')
            $ownerToolingRoot = $clone.Clone
            $fixture = New-GrantFixture $(switch ($mode) { 'inadmissible grants' { 'inherited group' } 'insufficient visibility' { $mode } default { 'matches' } })
            if ($mode -ceq 'inadmissible grants') {
                $fixture.Entries += (New-GrantFixture 'tenant root grant').Entries[-1]
                $fixture.Entries[-1].name = '88888888-8888-4888-8888-999999999999'
                $fixture.Entries[-1].id = "/providers/Microsoft.Authorization/roleAssignments/$($fixture.Entries[-1].name)"
            }
            function Connect-Owner { Get-FixtureOwnerTransport $owner }
            function Get-DenzPrincipal { throw 'The preview reads inherited grants only.' }
            function Send-OwnerRequest {
                param($Transport,$Url,$Method = 'GET',$Body)
                if ($Method -cne 'GET' -or $Body) { throw 'The preview must only read.' }
                if ($Url.StartsWith("$graph/v1.0/directoryObjects/")) { return Get-FixtureNameReply $Url $mode }
                if ($Url -cnotlike "$arm$subscriptionPath/providers/Microsoft.Authorization/roleAssignments?*atScope()*") { throw 'Unexpected preview read.' }
                Get-GrantFixtureReply $fixture $Url
            }
            $code = -1
            $output = @(Invoke-OwnerCheck Grants @{ Preview = $true } ([ref]$code) *>&1)
            if ($mode -cin 'name unavailable','insufficient visibility') {
                if ($code -ne 1 -or ($output -join "`n") -cne "Incomplete verification: Grants. No approval or sign-off.`n$grantLimitation") {
                    throw "Incomplete preview accepted: $($output -join ' | ')"
                }
                return
            }
            $expected = @(
                'Inherited grants. Private: this names people, so keep it out of the repository, pull requests and logs.'
                '- Synthetic Person One, 1111@example.invalid: Owner (User) at subscription'
                '- Synthetic Person Two, 5555@example.invalid: Owner (User) at subscription'
                if ($mode -ceq 'inadmissible grants') {
                    '- Synthetic Team: Owner (Group) at subscription - not admissible, the check reports it as a discrepancy'
                    '- Synthetic Person Two, 5555@example.invalid: Owner (User) at / - not admissible, the check reports it as a discrepancy'
                }
                'Proposed infra/owner/parent-grants.json:'
            )
            $body = $output[$expected.Count]
            if ($code -ne 0 -or (@($output[0..($expected.Count - 1)]) -join "`n") -cne ($expected -join "`n") -or
                $output.Count -ne $expected.Count + 2 -or $output[-1] -cne $grantLimitation) { throw "Wrong preview: $($output -join ' | ')" }

            $proposed = Read-OwnerJson $body
            $digests = @(foreach ($id in $owner,$reviewer) { Get-FixtureParentDigest $id }) | Sort-Object
            if (($proposed.psbase.Keys -join ',') -cne 'grants' -or ($proposed.grants.digest -join ',') -cne ($digests -join ',') -or
                @($proposed.grants | Where-Object { ($_.psbase.Keys -join ',') -cne 'role,principalType,digest' -or $_.role -cne 'Owner' -or $_.principalType -cne 'User' }).Count) {
                throw "Wrong baseline content: $body"
            }
            if ($body -match 'Synthetic|@|[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}') { throw 'Baseline content holds a name, address or object ID.' }

            # Committed as printed, the content is what the check accepts, and only inadmissible grants remain.
            [IO.File]::Delete((Join-Path $clone.Clone 'untracked.txt'))
            Publish-FixtureBaseline $clone $body
            function Get-DenzPrincipal { $principals }
            function Assert-DenzFederation { }
            function Send-OwnerRequest { param($Transport,$Url) Get-GrantFixtureReply $fixture $Url }
            $checked = @(Invoke-OwnerCheck Grants @{} ([ref]$code) *>&1)
            if ($code -ne $(if ($mode -ceq 'owners') { 0 } else { 2 })) { throw "Committed preview content: $($checked -join ' | ')" }
        }
        finally { Remove-Item -LiteralPath $dir.FullName -Recurse -Force }
    }
}

Test-Case 'grant baseline digest ignores identifier case' {
    $id = 'abcdefab-cdef-4abc-8def-abcdefabcdef'
    if ((Get-ParentGrantDigest $id.ToUpperInvariant()) -cne (Get-FixtureParentDigest $id)) { throw 'Digest is not of the lowercase text.' }
}

Test-Case 'grant baseline committed file has the required shape' -AllowSkip {
    $path = Join-Path $PSScriptRoot 'parent-grants.json'
    if (!(Test-Path -LiteralPath $path)) { return @{ SkipReason = 'no baseline is committed yet, task 8.8' } }
    function git {
        $global:LASTEXITCODE = 0
        [IO.File]::ReadAllText($path)
    }
    $null = Read-ParentGrantBaseline 'HEAD'
}

# The real script in its own process, with only the Azure CLI replaced. Reaching sign-in proves the baseline was read.
foreach ($grantCase in @(foreach ($check in 'Grants','Package') { foreach ($baseline in 'valid','missing','missing tooling') { @{ Check = $check; Baseline = $baseline } } })) {
    Test-Case "grant check script $($grantCase.Check) $($grantCase.Baseline) baseline" {
        $dir = [IO.Directory]::CreateTempSubdirectory('denz-grant-script-')
        $path = $env:PATH
        try {
            $clone = New-FixtureGrantClone $dir.FullName $(if ($grantCase.Baseline -ceq 'missing tooling') { 'valid' } else { $grantCase.Baseline })
            if ($grantCase.Baseline -ceq 'missing tooling') { [IO.File]::Delete((Join-Path $clone.Clone 'infra/policy/plan-check.ps1')) }
            $bin = (New-Item -ItemType Directory (Join-Path $dir.FullName 'bin')).FullName
            [IO.File]::WriteAllText((Join-Path $bin 'az.cmd'),"@echo called> `"%~dp0called`"`r`n@echo fixture-private 1>&2`r`n@exit /b 1`r`n")
            $env:PATH = "$bin;$path"
            $output = @(pwsh -NoProfile -NonInteractive -File (Join-Path $clone.Clone 'infra/owner/verify.ps1') $grantCase.Check *>&1)
            if ($LASTEXITCODE -ne 1 -or ($output -join "`n") -cne "Incomplete verification: $($grantCase.Check). No approval or sign-off.`n$grantLimitation" -or
                (Test-Path (Join-Path $bin 'called')) -ne ($grantCase.Baseline -ceq 'valid')) { throw "Unexpected script result: $LASTEXITCODE $($output -join ' | ')" }
        }
        finally {
            $env:PATH = $path
            Remove-Item -LiteralPath $dir.FullName -Recurse -Force
        }
    }
}
