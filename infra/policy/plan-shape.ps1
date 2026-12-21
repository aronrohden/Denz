#requires -Version 5.1

function Add-ManagedPlanResources {
    param($Module, [string]$ModuleAddress, $Resources, $Deposed)

    if ($Module -isnot [pscustomobject] -or
        ($Module.PSObject.Properties['resources'] -and $Module.resources -isnot [array]) -or
        ($Module.PSObject.Properties['child_modules'] -and $Module.child_modules -isnot [array])) {
        throw 'Invalid values module.'
    }
    foreach ($resource in $Module.resources) {
        if ($resource -isnot [pscustomobject] -or $resource.mode -cnotin 'managed', 'data' -or
            $resource.address -isnot [string] -or $resource.type -isnot [string]) { throw 'Invalid values resource.' }
        $match = $resourceAddress.Match($resource.address)
        if (!$match.Success -or $match.Groups['module'].Value -cne $ModuleAddress -or
            $match.Groups['type'].Value -cne $resource.type -or $match.Groups['data'].Success -ne ($resource.mode -ceq 'data')) {
            throw 'Invalid values resource address.'
        }
        if ($resource.mode -ceq 'data') { continue }
        if ($resource.values -isnot [pscustomobject]) { throw 'Invalid managed values resource.' }
        if ($resource.PSObject.Properties['deposed_key']) {
            if ($null -eq $Deposed -or $resource.deposed_key -isnot [string] -or $resource.deposed_key -cnotmatch '\A[0-9a-f]{8}\z') {
                throw 'Invalid deposed values resource.'
            }
            $Deposed.Add("$($resource.deposed_key):$($resource.address)", $resource)
        } else {
            $Resources.Add($resource.address, $resource)
        }
    }
    $children = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($child in $Module.child_modules) {
        $pattern = '\A' + [regex]::Escape($ModuleAddress) + "module\.$terraformIdentifier$instanceKey\z"
        if ($child.address -isnot [string] -or $child.address -cnotmatch $pattern -or !$children.Add($child.address)) {
            throw 'Invalid child module address.'
        }
        Add-ManagedPlanResources $child "$($child.address)." $Resources $Deposed
    }
}

function Test-PlanValueEqual {
    param($Left, $Right)

    if ($null -eq $Left -or $null -eq $Right) { return ($null -eq $Left -and $null -eq $Right) }
    if ($Left.GetType() -ne $Right.GetType()) { return $false }
    if ($Left -is [pscustomobject]) {
        $names = @($Left.PSObject.Properties | ForEach-Object Name)
        $rightNames = @($Right.PSObject.Properties | ForEach-Object Name)
        if ($names.Count -ne $rightNames.Count) { return $false }
        foreach ($name in $names) {
            if ($name -cnotin $rightNames -or !(Test-PlanValueEqual $Left.$name $Right.$name)) { return $false }
        }
        return $true
    }
    if ($Left -is [array]) {
        if ($Left.Count -ne $Right.Count) { return $false }
        for ($index = 0; $index -lt $Left.Count; $index++) {
            if (!(Test-PlanValueEqual $Left[$index] $Right[$index])) { return $false }
        }
        return $true
    }
    return ($Left -ceq $Right)
}

function Get-VerifiedManagedChanges {
    param($Plan, $Desired)

    Add-ManagedPlanResources $Plan.planned_values.root_module '' $Desired
    $prior = [Collections.Generic.Dictionary[string, object]]::new([StringComparer]::Ordinal)
    $priorDeposed = [Collections.Generic.Dictionary[string, object]]::new([StringComparer]::Ordinal)
    if ($Plan.PSObject.Properties['prior_state']) {
        if ($Plan.prior_state.values -isnot [pscustomobject]) { throw 'Invalid prior state.' }
        Add-ManagedPlanResources $Plan.prior_state.values.root_module '' $prior $priorDeposed
    }
    if (!$Plan.PSObject.Properties['resource_changes']) {
        # Terraform 1.14 omits the array for an empty plan. Never infer a
        # no-op for an existing managed resource or an applicable plan.
        if ($Plan.applyable -isnot [bool] -or $Plan.applyable -or $prior.Count -or $priorDeposed.Count -or $Desired.Count) {
            throw 'Missing resource changes.'
        }
        return
    }
    if ($Plan.resource_changes -isnot [array]) { throw 'Invalid resource changes.' }

    $seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $deposed = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $moveSources = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $beforeCount = $afterCount = 0
    foreach ($entry in $Plan.resource_changes) {
        $change = $entry.change
        if ($entry -isnot [pscustomobject] -or $entry.mode -cnotin 'managed', 'data' -or
            $entry.address -isnot [string] -or $change -isnot [pscustomobject] -or
            $change.actions -isnot [array] -or @($change.actions | Where-Object { $_ -isnot [string] -or $_ -notmatch '\A[a-z-]+\z' }).Count) {
            throw 'Invalid resource change.'
        }
        $actions = $change.actions -join ','
        $address = $entry.address
        $match = $resourceAddress.Match($address)
        if (!$match.Success -or $entry.type -cne $match.Groups['type'].Value -or
            $match.Groups['data'].Success -ne ($entry.mode -ceq 'data')) { throw 'Invalid change address.' }
        if ($entry.mode -ceq 'data') {
            if ($actions -cnotin 'read', 'no-op', 'delete') { throw 'Invalid data operation.' }
            continue
        }

        if ($actions -cnotin 'no-op', 'create', 'update', 'delete', 'delete,create', 'create,delete' -or
            !$change.PSObject.Properties['before'] -or !$change.PSObject.Properties['after'] -or
            ($change.after_unknown -isnot [bool] -and $change.after_unknown -isnot [pscustomobject])) {
            throw 'Invalid managed change.'
        }
        $hasBefore = $actions -cne 'create'
        $hasAfter = $actions -cne 'delete'
        if (($hasBefore -and $change.before -isnot [pscustomobject]) -or (!$hasBefore -and $null -ne $change.before) -or
            ($hasAfter -and $change.after -isnot [pscustomobject]) -or (!$hasAfter -and $null -ne $change.after)) {
            throw 'Operation disagrees with before or after values.'
        }
        $moved = $null -ne $entry.PSObject.Properties['previous_address']
        if ($moved) {
            if (!$hasBefore -or $entry.previous_address -isnot [string] -or $entry.previous_address -ceq $address) { throw 'Invalid moved address.' }
            $previous = $resourceAddress.Match($entry.previous_address)
            if (!$previous.Success -or $previous.Groups['data'].Success) { throw 'Invalid moved address.' }
        }
        if ($entry.PSObject.Properties['deposed']) {
            $deposedKey = "$($entry.deposed):$address"
            if ($hasAfter -or $entry.deposed -isnot [string] -or $entry.deposed -cnotmatch '\A[0-9a-f]{8}\z' -or
                !$deposed.Add($deposedKey) -or !$priorDeposed.ContainsKey($deposedKey) -or
                !(Test-PlanValueEqual $priorDeposed[$deposedKey].values $change.before)) { throw 'Invalid deposed operation.' }
        } else {
            # Terraform records moved prior-state instances under the NEW address.
            if (!$seen.Add($address) -or ($moved -and !$moveSources.Add($entry.previous_address)) -or
                $prior.ContainsKey($address) -ne $hasBefore -or
                $Desired.ContainsKey($address) -ne $hasAfter -or
                ($hasBefore -and !(Test-PlanValueEqual $prior[$address].values $change.before)) -or
                ($hasAfter -and !(Test-PlanValueEqual $Desired[$address].values $change.after)) -or
                ($actions -ceq 'no-op' -and !(Test-PlanValueEqual $change.before $change.after))) {
                throw 'Managed change disagrees with planned values or prior state.'
            }
            $beforeCount += [int]$hasBefore
            $afterCount += [int]$hasAfter
        }
        $entry
    }
    if ($beforeCount -ne $prior.Count -or $afterCount -ne $Desired.Count -or $deposed.Count -ne $priorDeposed.Count) {
        throw 'Managed resource lacks an operation.'
    }
}
