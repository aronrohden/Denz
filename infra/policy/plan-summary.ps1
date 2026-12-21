#requires -Version 5.1

function Write-PlanSummary {
    param($Changes)

    $approvedAddresses = @('azurerm_service_plan.backend', 'azapi_resource.backend',
        'azapi_update_resource.web', 'azapi_update_resource.publishing')
    $counts = [ordered]@{ add = 0; change = 0; destroy = 0 }
    $rows = @{}
    if ($Changes.Count -gt 10000) { throw 'Plan exceeds the summary limit.' }
    foreach ($entry in $Changes) {
        $operation = switch -CaseSensitive ($entry.change.actions -join ',') {
            'no-op' { if ($entry.previous_address) { 'move' } }
            'create' { $counts.add++; 'add' }
            'update' { $counts.change++; 'change' }
            'delete' { $counts.destroy++; 'destroy' }
            { $_ -cin 'create,delete', 'delete,create' } { $counts.add++; $counts.destroy++; 'replace' }
            default { throw 'Unsupported plan operation.' }
        }
        if (!$operation) { continue }
        $address = $entry.address -creplace $instanceKey.TrimEnd('?'), ''
        if ($address -cnotin $approvedAddresses) { $address = 'other managed resource' }
        $row = "$operation $address"
        $rows[$row]++
    }
    if (!$rows.Count) { Write-Output 'No infrastructure changes.' }
    else {
        foreach ($row in ($rows.Keys | Sort-Object)) { Write-Output "- $row ($($rows[$row]))" }
    }
    Write-Output "Plan: $($counts.add) to add, $($counts.change) to change, $($counts.destroy) to destroy."
}
