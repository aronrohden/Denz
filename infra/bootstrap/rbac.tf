locals {
  ci_roles = {
    read = {
      group = azurerm_resource_group.dev.id
      actions = [
        "Microsoft.Resources/subscriptions/resourceGroups/read",
        "Microsoft.Web/serverfarms/read",
        "Microsoft.Web/sites/read",
        "Microsoft.Web/sites/config/read",
        "Microsoft.Web/sites/basicPublishingCredentialsPolicies/read",
        "Microsoft.ManagedIdentity/userAssignedIdentities/read",
        "Microsoft.Storage/storageAccounts/read",
        "Microsoft.Storage/storageAccounts/blobServices/containers/read",
      ]
    }
    inventory = {
      group = azurerm_resource_group.dev.id
      actions = [
        "Microsoft.Resources/subscriptions/resourceGroups/resources/read",
        "Microsoft.Insights/diagnosticSettings/read",
      ]
    }
    compute = {
      group = azurerm_resource_group.dev.id
      actions = [
        "Microsoft.Web/serverfarms/write",
        "Microsoft.Web/serverfarms/join/action",
        "Microsoft.Web/sites/write",
        "Microsoft.Web/sites/config/write",
        "Microsoft.Web/sites/basicPublishingCredentialsPolicies/write",
        "Microsoft.Web/sites/publish/action",
        "Microsoft.Web/sites/deployments/read",
      ]
    }
    attach = {
      group   = azurerm_resource_group.dev.id
      actions = ["Microsoft.ManagedIdentity/userAssignedIdentities/assign/action"]
    }
    state = {
      group   = azurerm_resource_group.shared.id
      actions = ["Microsoft.Storage/storageAccounts/blobServices/containers/read"]
      data_actions = [
        "Microsoft.Storage/storageAccounts/blobServices/containers/blobs/read",
        "Microsoft.Storage/storageAccounts/blobServices/containers/blobs/write",
      ]
    }
  }
}

resource "azurerm_role_definition" "ci" {
  for_each = local.ci_roles

  name              = "denz-dev-${each.key}"
  scope             = each.value.group
  assignable_scopes = [each.value.group]

  permissions {
    actions      = each.value.actions
    data_actions = try(each.value.data_actions, [])
  }
}

locals {
  definitions       = "/subscriptions/${data.azurerm_client_config.owner.subscription_id}/providers/Microsoft.Authorization/roleDefinitions"
  blob_reader       = "${local.definitions}/2a2b9908-6ea1-4ae2-8e65-a410df84e7d1"
  blob_contributor  = "${local.definitions}/ba92f5b4-2d11-453d-a403-e96b0029c9fe"
  blob_owner        = "${local.definitions}/b7e6dc6d-f1e8-4753-8033-0f276bb0955b"
  table_contributor = "${local.definitions}/0a9a7e1f-b9d0-4cc4-a60d-0319b160aaa3"

  grants = {
    owner_state = {
      principal = data.azurerm_client_config.owner.object_id
      role      = local.blob_contributor
      scope     = azapi_resource.state.id
    }
    owner_package = {
      principal = data.azurerm_client_config.owner.object_id
      role      = local.blob_reader
      scope     = azapi_resource.deployment.id
    }
    owner_tables = {
      principal = data.azurerm_client_config.owner.object_id
      role      = local.table_contributor
      scope     = azapi_resource.backend.id
    }
    plan_dev = {
      principal = azurerm_user_assigned_identity.ci["plan"].principal_id
      role      = azurerm_role_definition.ci["read"].role_definition_resource_id
      scope     = azurerm_resource_group.dev.id
    }
    plan_state = {
      principal = azurerm_user_assigned_identity.ci["plan"].principal_id
      role      = local.blob_reader
      scope     = azapi_resource.state_container["tfstate-dev"].id
    }
    deploy_dev = {
      principal = azurerm_user_assigned_identity.ci["deploy"].principal_id
      role      = azurerm_role_definition.ci["read"].role_definition_resource_id
      scope     = azurerm_resource_group.dev.id
    }
    deploy_inventory = {
      principal = azurerm_user_assigned_identity.ci["deploy"].principal_id
      role      = azurerm_role_definition.ci["inventory"].role_definition_resource_id
      scope     = azurerm_resource_group.dev.id
    }
    deploy_compute = {
      principal = azurerm_user_assigned_identity.ci["deploy"].principal_id
      role      = azurerm_role_definition.ci["compute"].role_definition_resource_id
      scope     = azurerm_resource_group.dev.id
    }
    deploy_attach = {
      principal = azurerm_user_assigned_identity.ci["deploy"].principal_id
      role      = azurerm_role_definition.ci["attach"].role_definition_resource_id
      scope     = azurerm_user_assigned_identity.backend.id
    }
    deploy_state = {
      principal = azurerm_user_assigned_identity.ci["deploy"].principal_id
      role      = azurerm_role_definition.ci["state"].role_definition_resource_id
      scope     = azapi_resource.state_container["tfstate-dev"].id
    }
    backend_blobs = {
      principal = azurerm_user_assigned_identity.backend.principal_id
      role      = local.blob_owner
      scope     = azapi_resource.backend.id
    }
    backend_tables = {
      principal = azurerm_user_assigned_identity.backend.principal_id
      role      = local.table_contributor
      scope     = azapi_resource.backend.id
    }
  }
}

resource "azurerm_role_assignment" "bootstrap" {
  for_each = local.grants

  scope              = each.value.scope
  role_definition_id = each.value.role
  principal_id       = each.value.principal
  principal_type     = startswith(each.key, "owner_") ? "User" : "ServicePrincipal"
}
