#requires -Version 5.1
param(
    [string]$InfraPath = (Split-Path -Parent $PSScriptRoot)
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/monitoring-rules.ps1"

. "$PSScriptRoot/hcl-source.ps1"
$identifierPattern = "\A$terraformIdentifier\z"
$identityCredentialType = '\Aazuread_(?:application|service_principal)_(?:password|certificate)\z'

# A string that names a URI, other than the sign-in redirect of the Denz Android app.
function Test-ForeignUri {
    param([string]$Value)

    ($Value -match '\A[A-Za-z][A-Za-z0-9+.-]*:' -or $Value.Contains('://')) -and
        !$Value.StartsWith('msauth://dk.rohden.denz/', [StringComparison]::Ordinal)
}

function Test-HclForeignRedirect {
    param([string[]]$Tokens, [int]$Start)

    # Every literal in the value, up to the next attribute, block or closing bracket.
    $depth = 0
    for ($index = $Start; $index -lt $Tokens.Count; $index++) {
        $part = $Tokens[$index]
        if ($depth -eq 0 -and ($part -cin '}', ']', ')' -or ($index -gt $Start -and $part -cmatch $identifierPattern -and
                    ($Tokens[$index + 1] -ceq '{' -or ($Tokens[$index + 1] -ceq '=' -and $Tokens[$index + 2] -cne '='))))) { break }
        if ($part.StartsWith('"') -and (Test-ForeignUri $part.Substring(1))) { return $true }
        if ($part -cin '(', '[', '{') { $depth++ }
        if ($part -cin ')', ']', '}') { $depth-- }
    }
    return $false
}

function Test-JsonForeignRedirect {
    param($Value, [switch]$Redirect)

    if ($Value -is [string]) { return $Redirect -and (Test-ForeignUri $Value) }
    if ($Value -is [array]) {
        foreach ($item in $Value) { if (Test-JsonForeignRedirect $item -Redirect:$Redirect) { return $true } }
    } elseif ($Value -is [pscustomobject]) {
        foreach ($property in $Value.PSObject.Properties) {
            if (Test-JsonForeignRedirect $property.Value -Redirect:($Redirect -or $property.Name -ceq 'redirect_uris')) { return $true }
        }
    }
    return $false
}

function Test-HclSettingName {
    param([string[]]$Tokens, [int]$NameIndex, [Collections.Generic.List[int]]$Containers, [string]$ResourceType)

    # Only ARM lists use name/value entries. AzureRM app_settings is a map.
    if ($ResourceType -cnotin 'azapi_resource', 'azapi_update_resource' -or $Containers.Count -lt 3) { return $false }
    $settingContainer = $Containers.Count - 2
    $entryStart = $Containers[$settingContainer + 1]
    if ($Tokens[$Containers[$settingContainer]] -cne '[' -or $Tokens[$entryStart] -cne '{' -or
        $Tokens[$entryStart - 1] -cnotin '[', ',') { return $false }

    # Follow literal object assignments from the resource block. Indirect and
    # computed expressions are checked from their evaluated plan values.
    $path = @(for ($index = 1; $index -le $settingContainer; $index++) {
        $start = $Containers[$index]
        if ($Tokens[$start - 1] -cnotin '=', ':') { return $false }
        $Tokens[$start - 2].Trim('"')
    }) -join '.'
    if ($path -cnotin 'body.properties.siteConfig.appSettings', 'body.properties.appSettings') { return $false }

    # The value attribute must be a sibling, not in a child or parent object.
    # Check both directions since the attributes have no required order.
    foreach ($direction in -1, 1) {
        $nested = 0
        $open = if ($direction -eq 1) { '{', '[', '(' } else { '}', ']', ')' }
        $close = if ($direction -eq 1) { '}', ']', ')' } else { '{', '[', '(' }
        for ($index = $NameIndex; $index -ge 0 -and $index -lt $Tokens.Count; $index += $direction) {
            $part = $Tokens[$index]
            if ($nested -eq 0 -and $part.Trim('"') -ceq 'value' -and $Tokens[$index + 1] -in '=', ':') { return $true }
            if ($part -in $open) { $nested++ }
            if ($part -in $close) {
                if ($nested -eq 0) { break }
                $nested--
            }
        }
    }
    return $false
}

function Test-ZipmapKeys {
    param([string[]]$Tokens, [int]$Start)

    # Inspect literal key lists and direct lists passed to concat. Other expressions are
    # evaluated by plan policy; their string arguments may be unrelated values.
    $concat = $Tokens[$Start] -ceq 'concat' -and $Tokens[$Start + 1] -ceq '('
    if (!$concat -and $Tokens[$Start] -cne '[') { return $false }
    if ($concat) { $Start++ }
    $depth = 1
    for ($index = $Start + 1; $index -lt $Tokens.Count; $index++) {
        $part = $Tokens[$index]
        $keyDepth = 1 + [int]$concat
        if ($depth -eq $keyDepth -and $part.StartsWith('"') -and $part.Trim('"') -match $forbiddenSetting -and
            $Tokens[$index - 1] -in '[', ',' -and $Tokens[$index + 1] -in ',', ']') {
            return $true
        }
        if ($part -in '(', '[', '{') { $depth++ }
        if ($part -in ')', ']', '}') { $depth-- }
        if (!$depth) { break }
    }
    return $false
}

function Test-JsonSettingKey {
    param($Value)

    if ($Value -is [array]) {
        foreach ($item in $Value) { if (Test-JsonSettingKey $item) { return $true } }
    } elseif ($Value -is [pscustomobject]) {
        if ($Value.PSObject.Properties.Name -match $forbiddenSetting) { return $true }
        foreach ($property in $Value.PSObject.Properties) {
            if (Test-JsonSettingKey $property.Value) { return $true }
        }
    }
    return $false
}

function Find-JsonMonitoringViolation {
    param($Configuration, [string]$Path)

    foreach ($declaration in $Configuration.resource) {
        foreach ($type in $declaration.PSObject.Properties) {
            foreach ($instances in $type.Value) {
                foreach ($resource in $instances.PSObject.Properties) {
                    $address = '<invalid resource address>'
                    if ($type.Name -cmatch $identifierPattern -and $resource.Name -cmatch $identifierPattern) {
                        $address = "$($type.Name).$($resource.Name)"
                    }
                    $isAzApi = $type.Name -cin 'azapi_resource', 'azapi_update_resource'
                    if ($type.Name -cmatch $identityCredentialType -or ($type.Name -ceq 'azuread_application' -and
                            @($resource.Value | Where-Object { $_.PSObject.Properties['password'] -or $_.dynamic.password }).Count)) {
                        "Forbidden identity credential in ${Path}: $address"
                    }
                    if ($type.Name -match $forbiddenAzureRmType -or ($isAzApi -and $resource.Value.type -match $forbiddenArmType)) {
                        "Forbidden monitoring resource in ${Path}: $address"
                    }
                    if ($isAzApi) {
                        $properties = $resource.Value.body.properties
                        foreach ($settings in $properties.siteConfig.appSettings, $properties.appSettings) {
                            if ($settings -is [array] -and ($settings | Where-Object { $_ -is [pscustomobject] -and
                                    $_.PSObject.Properties['value'] -and $_.name -is [string] -and
                                    $_.name -match $forbiddenSetting -and $_.name -notmatch '\$\{|%\{' })) {
                                "Forbidden APPLICATIONINSIGHTS_ setting in ${Path}: $address"
                                break
                            }
                        }
                    }
                }
            }
        }
    }
}

$root = Get-Item -LiteralPath $InfraPath
if (-not $root.PSIsContainer) {
    Write-Output 'The infrastructure scan requires a directory.'
    exit 1
}

$failed = $false
$files = Get-ChildItem -LiteralPath $root.FullName -Recurse -File |
    Where-Object { $_.Name -match '\.tf(?:\.json)?$' -and $_.FullName -notmatch '[\\/]\.terraform[\\/]' } |
    Sort-Object FullName

foreach ($file in $files) {
    $relativePath = $file.FullName.Substring($root.FullName.Length).TrimStart('\', '/') -replace '\\', '/'
    $relativePath = $relativePath -replace '\p{C}', '?'
    try {
        $content = Get-Content -LiteralPath $file.FullName -Raw -Encoding UTF8
        if ($file.Name.EndsWith('.json', [StringComparison]::OrdinalIgnoreCase)) {
            $json = ConvertFrom-Json -InputObject $content
            foreach ($violation in Find-JsonMonitoringViolation $json $relativePath) {
                Write-Output $violation
                $failed = $true
            }
            if (Test-JsonSettingKey $json) {
                Write-Output "Forbidden APPLICATIONINSIGHTS_ setting in $relativePath"
                $failed = $true
            }
            if (Test-JsonForeignRedirect $json) {
                Write-Output "Foreign redirect URI in $relativePath"
                $failed = $true
            }
            continue
        }
        $tokens = @(Get-HclSourceToken $content | ForEach-Object { $_.Value })
    } catch {
        Write-Output "Cannot read Terraform source: $relativePath"
        $failed = $true
        continue
    }
    $depth = 0
    $containers = [Collections.Generic.List[int]]::new()
    $resourceType = $resourceAddress = $null
    for ($i = 0; $i -lt $tokens.Count; $i++) {
        $token = $tokens[$i]
        if ($depth -eq 0 -and $token -ceq 'resource' -and $tokens[$i + 3] -ceq '{') {
            $resourceType = $tokens[$i + 1].Trim('"')
            $resourceLabel = $tokens[$i + 2].Trim('"')
            if ($resourceType -cmatch $identifierPattern -and $resourceLabel -cmatch $identifierPattern) {
                $resourceAddress = "$resourceType.$resourceLabel"
            }
            if ($resourceType -match $forbiddenAzureRmType) {
                Write-Output "Forbidden monitoring resource in ${relativePath}: $resourceAddress"
                $failed = $true
            }
            if ($resourceType -cmatch $identityCredentialType) {
                Write-Output "Forbidden identity credential in ${relativePath}: $resourceAddress"
                $failed = $true
            }
        }

        if ($resourceType -ceq 'azuread_application' -and (($token -ceq 'password' -and $tokens[$i + 1] -cin '{', '=') -or
                ($token -ceq 'dynamic' -and $tokens[$i + 1] -ceq '"password"'))) {
            Write-Output "Forbidden identity credential in ${relativePath}: $resourceAddress"
            $failed = $true
        }

        if ($token.Trim('"') -ceq 'redirect_uris' -and $tokens[$i + 1] -cin '=', ':' -and (Test-HclForeignRedirect $tokens ($i + 2))) {
            $redirectSource = $relativePath
            if ($resourceAddress) { $redirectSource += ": $resourceAddress" }
            Write-Output "Foreign redirect URI in $redirectSource"
            $failed = $true
        }

        if ($depth -eq 1 -and $resourceType -cin 'azapi_resource', 'azapi_update_resource' -and $token -ceq 'type' -and
            $tokens[$i + 1] -ceq '=' -and ([string]$tokens[$i + 2]).Trim('"') -match $forbiddenArmType) {
            Write-Output "Forbidden monitoring resource in ${relativePath}: $resourceAddress"
            $failed = $true
        }

        $literalSetting = $token.Trim('"') -match $forbiddenSetting -and
            ($tokens[$i + 1] -in '=', ':' -or
                ($i -ge 2 -and $token.StartsWith('"') -and $token -notmatch '\$\{|%\{' -and
                    $tokens[$i - 1] -in '=', ':' -and $tokens[$i - 2].Trim('"') -ceq 'name' -and
                    ($tokens[$i + 1] -cin ',', '}' -or
                        ($tokens[$i + 2] -cin '=', ':' -and ([string]$tokens[$i + 1]).Trim('"') -cmatch $identifierPattern)) -and
                    (Test-HclSettingName $tokens ($i - 2) $containers $resourceType)))
        $zipmapSetting = $token -ceq 'zipmap' -and $tokens[$i + 1] -ceq '(' -and (Test-ZipmapKeys $tokens ($i + 2))
        if ($literalSetting -or $zipmapSetting) {
            $settingSource = $relativePath
            if ($resourceAddress) { $settingSource += ": $resourceAddress" }
            Write-Output "Forbidden APPLICATIONINSIGHTS_ setting in $settingSource"
            $failed = $true
        }

        if ($token -cin '{', '[', '(') {
            $containers.Add($i)
        } elseif ($token -cin '}', ']', ')' -and $containers.Count) {
            $containers.RemoveAt($containers.Count - 1)
        }
        if ($token -ceq '{') {
            $depth++
        } elseif ($token -ceq '}') {
            $depth--
            if ($depth -eq 0) {
                $resourceType = $resourceAddress = $null
            }
        }
    }
}

if ($failed) { exit 1 }
Write-Output 'No forbidden monitoring resources or settings found.'
exit 0
