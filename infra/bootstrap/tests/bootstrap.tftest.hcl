mock_provider "azurerm" {
  override_during = plan

  mock_resource "azurerm_role_assignment" {
    override_during = plan
    defaults        = { condition_version = "", role_definition_name = "" }
  }

  override_resource {
    target = azurerm_role_definition.ci["read"]
    values = { role_definition_resource_id = "/subscriptions/00000000-0000-4000-8000-000000000000/providers/Microsoft.Authorization/roleDefinitions/00000000-0000-4000-8000-000000000001" }
  }

  override_resource {
    target = azurerm_role_definition.ci["inventory"]
    values = { role_definition_resource_id = "/subscriptions/00000000-0000-4000-8000-000000000000/providers/Microsoft.Authorization/roleDefinitions/00000000-0000-4000-8000-000000000002" }
  }

  override_resource {
    target = azurerm_role_definition.ci["compute"]
    values = { role_definition_resource_id = "/subscriptions/00000000-0000-4000-8000-000000000000/providers/Microsoft.Authorization/roleDefinitions/00000000-0000-4000-8000-000000000003" }
  }

  override_resource {
    target = azurerm_role_definition.ci["attach"]
    values = { role_definition_resource_id = "/subscriptions/00000000-0000-4000-8000-000000000000/providers/Microsoft.Authorization/roleDefinitions/00000000-0000-4000-8000-000000000004" }
  }

  override_resource {
    target = azurerm_role_definition.ci["state"]
    values = { role_definition_resource_id = "/subscriptions/00000000-0000-4000-8000-000000000000/providers/Microsoft.Authorization/roleDefinitions/00000000-0000-4000-8000-000000000005" }
  }

  override_data {
    target = data.azurerm_client_config.owner
    values = {
      object_id       = "11111111-1111-4111-8111-111111111111"
      subscription_id = "00000000-0000-4000-8000-000000000000"
    }
  }

  override_resource {
    target = azurerm_resource_group.shared
    values = { id = "/subscriptions/00000000-0000-4000-8000-000000000000/resourceGroups/rg-denz-shared-swc" }
  }

  override_resource {
    target = azurerm_resource_group.dev
    values = { id = "/subscriptions/00000000-0000-4000-8000-000000000000/resourceGroups/rg-denz-dev-swc" }
  }

  override_resource {
    target = azurerm_user_assigned_identity.ci["plan"]
    values = {
      id           = "/subscriptions/00000000-0000-4000-8000-000000000000/resourceGroups/rg-denz-shared-swc/providers/Microsoft.ManagedIdentity/userAssignedIdentities/id-denz-plan-dev-swc"
      principal_id = "22222222-2222-4222-8222-222222222222"
    }
  }

  override_resource {
    target = azurerm_user_assigned_identity.ci["deploy"]
    values = {
      id           = "/subscriptions/00000000-0000-4000-8000-000000000000/resourceGroups/rg-denz-shared-swc/providers/Microsoft.ManagedIdentity/userAssignedIdentities/id-denz-deploy-dev-swc"
      principal_id = "33333333-3333-4333-8333-333333333333"
    }
  }

  override_resource {
    target = azurerm_user_assigned_identity.backend
    values = {
      id           = "/subscriptions/00000000-0000-4000-8000-000000000000/resourceGroups/rg-denz-dev-swc/providers/Microsoft.ManagedIdentity/userAssignedIdentities/id-denz-dev-swc"
      principal_id = "44444444-4444-4444-8444-444444444444"
    }
  }
}

mock_provider "azapi" {
  override_during = plan

  override_resource {
    target = azapi_resource.state
    values = { id = "/subscriptions/00000000-0000-4000-8000-000000000000/resourceGroups/rg-denz-shared-swc/providers/Microsoft.Storage/storageAccounts/stdenzsharedswc" }
  }

  override_resource {
    target = azapi_resource.backend
    values = { id = "/subscriptions/00000000-0000-4000-8000-000000000000/resourceGroups/rg-denz-dev-swc/providers/Microsoft.Storage/storageAccounts/stdenzdevswc" }
  }

  override_resource {
    target = azapi_update_resource.blobs["state"]
    values = { resource_id = "/subscriptions/00000000-0000-4000-8000-000000000000/resourceGroups/rg-denz-shared-swc/providers/Microsoft.Storage/storageAccounts/stdenzsharedswc/blobServices/default" }
  }

  override_resource {
    target = azapi_update_resource.blobs["backend"]
    values = { resource_id = "/subscriptions/00000000-0000-4000-8000-000000000000/resourceGroups/rg-denz-dev-swc/providers/Microsoft.Storage/storageAccounts/stdenzdevswc/blobServices/default" }
  }

  override_resource {
    target = azapi_resource.state_container["tfstate-bootstrap"]
    values = { id = "/subscriptions/00000000-0000-4000-8000-000000000000/resourceGroups/rg-denz-shared-swc/providers/Microsoft.Storage/storageAccounts/stdenzsharedswc/blobServices/default/containers/tfstate-bootstrap" }
  }

  override_resource {
    target = azapi_resource.state_container["tfstate-dev"]
    values = { id = "/subscriptions/00000000-0000-4000-8000-000000000000/resourceGroups/rg-denz-shared-swc/providers/Microsoft.Storage/storageAccounts/stdenzsharedswc/blobServices/default/containers/tfstate-dev" }
  }

  override_resource {
    target = azapi_resource.deployment
    values = { id = "/subscriptions/00000000-0000-4000-8000-000000000000/resourceGroups/rg-denz-dev-swc/providers/Microsoft.Storage/storageAccounts/stdenzdevswc/blobServices/default/containers/deploymentpackage" }
  }
}

run "customer_tenant" {
  command = plan

  assert {
    condition = (
      azapi_resource.external_tenant.type == "Microsoft.AzureActiveDirectory/ciamDirectories@2023-05-17-preview" &&
      azapi_resource.external_tenant.name == "ciamdenzdeveu" &&
      azapi_resource.external_tenant.parent_id == azurerm_resource_group.shared.id &&
      azapi_resource.external_tenant.location == "Europe" &&
      azapi_resource.external_tenant.tags == tomap({ project = "denz", env = "dev", managed-by = "terraform" })
    )
    error_message = "The customer tenant keeps its reviewed name, shared group, data location and tags."
  }

  assert {
    condition = azapi_resource.external_tenant.body == {
      sku = { name = "Base", tier = "A0" }
      properties = {
        createTenantProperties = {
          countryCode = "DK"
          displayName = "Denz (dev)"
        }
      }
    }
    error_message = "Create the tenant in Denmark as Denz (dev) with the Base A0 SKU and nothing else."
  }

  assert {
    condition     = azapi_resource.external_tenant.timeouts.create == "45m"
    error_message = "Tenant creation can take 30 minutes; allow 45."
  }

  # Terraform omits lifecycle metadata from planned provider attributes.
  assert {
    condition = (
      can(regex("(?m)^  lifecycle \\{\\s*prevent_destroy\\s*=\\s*true\\s*\\n  \\}", replace(file("${path.module}/tenant.tf"), "/(?s)/\\*.*?\\*//", ""))) &&
      length(regexall("ignore_changes|ignore_body_changes", file("${path.module}/tenant.tf"))) == 0
    )
    error_message = "Protect the customer tenant against destruction and keep no drift override."
  }

  assert {
    condition = (
      length(regexall("(?m)^output ", file("${path.module}/tenant.tf"))) == 0 &&
      toset(flatten(regexall("(?m)^output \"([^\"]+)\"", file("${path.module}/outputs.tf")))) == toset(["plan_client_id", "deploy_client_id"])
    )
    error_message = "The tenant adds no bootstrap output."
  }
}

run "names_tags_and_region" {
  command = plan

  assert {
    condition = (
      azurerm_resource_group.shared.name == "rg-denz-shared-swc" &&
      azapi_resource.state.name == "stdenzsharedswc" &&
      azapi_resource.state.parent_id == azurerm_resource_group.shared.id &&
      alltrue([for r in [azurerm_resource_group.shared, azapi_resource.state] :
        r.location == "swedencentral" && r.tags == tomap({ project = "denz", env = "shared", managed-by = "terraform" })
      ])
    )
    error_message = "Only state storage and its group use shared names and tags in Sweden Central."
  }

  assert {
    condition = (
      azurerm_resource_group.dev.name == "rg-denz-dev-swc" &&
      azapi_resource.backend.name == "stdenzdevswc" &&
      azapi_resource.backend.parent_id == azurerm_resource_group.dev.id &&
      azurerm_user_assigned_identity.backend.name == "id-denz-dev-swc" &&
      azurerm_user_assigned_identity.backend.resource_group_name == azurerm_resource_group.dev.name &&
      alltrue([for r in [azurerm_resource_group.dev, azapi_resource.backend, azurerm_user_assigned_identity.backend] :
        r.location == "swedencentral" && r.tags == tomap({ project = "denz", env = "dev", managed-by = "terraform" })
      ])
    )
    error_message = "Place the dev account and backend identity in the dev group with dev names, region and tags."
  }

  assert {
    condition = toset(keys(azurerm_user_assigned_identity.ci)) == toset(["plan", "deploy"]) && alltrue([
      for purpose, identity in azurerm_user_assigned_identity.ci :
      identity.name == "id-denz-${purpose}-dev-swc" &&
      identity.resource_group_name == azurerm_resource_group.shared.name &&
      identity.location == "swedencentral" &&
      identity.tags == tomap({ project = "denz", env = "dev", managed-by = "terraform" })
    ])
    error_message = "The two CI identities must use dev names and tags in the shared group in Sweden Central."
  }
}

run "storage_posture" {
  command = plan

  assert {
    condition = (
      azapi_resource.state.type == "Microsoft.Storage/storageAccounts@2025-06-01" &&
      azapi_resource.state.response_export_values == null && length(azapi_resource.state.identity) == 0 &&
      azapi_resource.state.body == {
        kind = "StorageV2"
        sku  = { name = "Standard_LRS" }
        properties = {
          accessTier                   = "Hot"
          allowSharedKeyAccess         = false
          defaultToOAuthAuthentication = true
          allowBlobPublicAccess        = false
          supportsHttpsTrafficOnly     = true
          minimumTlsVersion            = "TLS1_2"
          publicNetworkAccess          = "Enabled"
          networkAcls                  = { defaultAction = "Allow" }
        }
      }
    )
    error_message = "Standard LRS account stdenzsharedswc: require Entra, HTTPS and TLS 1.2 with no public blob access."
  }

  assert {
    condition = (
      azapi_resource.backend.type == "Microsoft.Storage/storageAccounts@2025-06-01" &&
      azapi_resource.backend.response_export_values == null && length(azapi_resource.backend.identity) == 0 &&
      azapi_resource.backend.body == {
        kind = "StorageV2"
        sku  = { name = "Standard_LRS" }
        properties = {
          accessTier                   = "Hot"
          allowSharedKeyAccess         = false
          defaultToOAuthAuthentication = true
          allowBlobPublicAccess        = false
          supportsHttpsTrafficOnly     = true
          minimumTlsVersion            = "TLS1_2"
          publicNetworkAccess          = "Enabled"
          networkAcls                  = { defaultAction = "Allow" }
        }
      }
    )
    error_message = "Standard LRS account stdenzdevswc: require Entra, HTTPS and TLS 1.2 with no public blob access."
  }

  assert {
    condition = toset(keys(azapi_update_resource.blobs)) == toset(["state", "backend"]) && alltrue([
      for key, service in azapi_update_resource.blobs :
      service.type == "Microsoft.Storage/storageAccounts/blobServices@2025-06-01" &&
      service.read_override == null && service.response_export_values == null &&
      service.name == "default" &&
      service.parent_id == (key == "state" ? azapi_resource.state.id : azapi_resource.backend.id) &&
      service.body == {
        properties = {
          isVersioningEnabled            = key == "state"
          deleteRetentionPolicy          = { enabled = true, days = 30 }
          containerDeleteRetentionPolicy = { enabled = true, days = 30 }
        }
      }
    ])
    error_message = "Retain blobs and containers for 30 days in both accounts and version only state."
  }

  assert {
    condition = toset(keys(azapi_resource.state_container)) == toset(["tfstate-bootstrap", "tfstate-dev"]) && alltrue([
      for name, container in azapi_resource.state_container :
      container.type == "Microsoft.Storage/storageAccounts/blobServices/containers@2025-06-01" &&
      container.name == name && container.parent_id == "${azapi_resource.state.id}/blobServices/default" &&
      container.body == { properties = { publicAccess = "None" } }
    ])
    error_message = "Require separate private bootstrap and dev containers on state storage."
  }

  assert {
    condition = (
      azapi_resource.deployment.type == "Microsoft.Storage/storageAccounts/blobServices/containers@2025-06-01" &&
      azapi_resource.deployment.name == "deploymentpackage" &&
      azapi_resource.deployment.parent_id == "${azapi_resource.backend.id}/blobServices/default" &&
      azapi_resource.deployment.body == { properties = { publicAccess = "None" } } &&
      azapi_resource.health.type == "Microsoft.Storage/storageAccounts/tableServices/tables@2025-06-01" &&
      azapi_resource.health.name == "health" &&
      azapi_resource.health.parent_id == "${azapi_resource.backend.id}/tableServices/default" &&
      azapi_resource.health.body == { properties = { signedIdentifiers = [] } } &&
      azapi_resource.userdata.type == "Microsoft.Storage/storageAccounts/tableServices/tables@2025-06-01" &&
      azapi_resource.userdata.name == "userdata" &&
      azapi_resource.userdata.parent_id == "${azapi_resource.backend.id}/tableServices/default" &&
      azapi_resource.userdata.body == { properties = { signedIdentifiers = [] } } &&
      azapi_resource.accountdeletion.type == "Microsoft.Storage/storageAccounts/tableServices/tables@2025-06-01" &&
      azapi_resource.accountdeletion.name == "accountdeletion" &&
      azapi_resource.accountdeletion.parent_id == "${azapi_resource.backend.id}/tableServices/default" &&
      azapi_resource.accountdeletion.body == { properties = { signedIdentifiers = [] } }
    )
    error_message = "The private package container and the health, userdata and accountdeletion tables belong to the backend account."
  }

  # Terraform omits lifecycle metadata from planned provider attributes.
  assert {
    condition = alltrue([for name in ["state", "state_container"] : can(regex(
      "(?m)^  lifecycle \\{\\s*prevent_destroy\\s*=\\s*true\\s*\\n  \\}",
      regex("(?ms)^resource \"azapi_resource\" \"${name}\" \\{\\r?\\n(.*?)^\\}",
        replace(file("${path.module}/storage.tf"), "/(?s)/\\*.*?\\*//", "")
      )[0]
    ))])
    error_message = "Protect the state account and both state containers against destruction."
  }
}

run "owner_backend_configuration" {
  command = plan

  assert {
    condition = replace(file("${path.module}/backend.tf"), "/\\s+/", "") == replace(<<-CONFIG
      terraform {
        backend "azurerm" {
          storage_account_name = "stdenzsharedswc"
          container_name       = "tfstate-bootstrap"
          key                  = "bootstrap.tfstate"
          use_azuread_auth     = true
          use_cli              = true
        }
      }
    CONFIG
    , "/\\s+/", "")
    error_message = "Use only owner CLI Entra authentication and the dedicated bootstrap state."
  }
}

run "github_federation" {
  command = plan

  assert {
    condition = (
      { for purpose, credential in azurerm_federated_identity_credential.ci : purpose => credential.subject } == {
        plan   = "repo:aronrohden@16116105/Denz@1496371755:pull_request"
        deploy = "repo:aronrohden@16116105/Denz@1496371755:environment:dev"
      } &&
      alltrue([for purpose, credential in azurerm_federated_identity_credential.ci :
        credential.issuer == "https://token.actions.githubusercontent.com" &&
        one(credential.audience) == "api://AzureADTokenExchange" &&
        credential.user_assigned_identity_id == azurerm_user_assigned_identity.ci[purpose].id
      ])
    )
    error_message = "Trust only GitHub's immutable owner and repo subject in the correct context, issuer and audience per identity."
  }
}

run "least_privilege_roles" {
  command = plan

  assert {
    condition = alltrue([for key, role in azurerm_role_definition.ci :
      role.name == "denz-dev-${key}" &&
      role.scope == (key == "state" ? azurerm_resource_group.shared.id : azurerm_resource_group.dev.id) &&
      one(role.assignable_scopes) == role.scope &&
      length(coalesce(one(role.permissions).not_actions, [])) == 0 &&
      length(coalesce(one(role.permissions).not_data_actions, [])) == 0
    ])
    error_message = "Each custom role must be assignable only in its group, with one permission set and no exclusions."
  }

  assert {
    condition = { for key, role in azurerm_role_definition.ci : key => toset(one(role.permissions).actions) } == {
      read = toset([
        "Microsoft.Resources/subscriptions/resourceGroups/read",
        "Microsoft.Web/serverfarms/read",
        "Microsoft.Web/sites/read",
        "Microsoft.Web/sites/config/read",
        "Microsoft.Web/sites/basicPublishingCredentialsPolicies/read",
        "Microsoft.ManagedIdentity/userAssignedIdentities/read",
        "Microsoft.Storage/storageAccounts/read",
        "Microsoft.Storage/storageAccounts/blobServices/containers/read",
      ])
      inventory = toset([
        "Microsoft.Resources/subscriptions/resourceGroups/resources/read",
        "Microsoft.Insights/diagnosticSettings/read",
      ])
      compute = toset([
        "Microsoft.Web/serverfarms/write",
        "Microsoft.Web/serverfarms/join/action",
        "Microsoft.Web/sites/write",
        "Microsoft.Web/sites/config/write",
        "Microsoft.Web/sites/basicPublishingCredentialsPolicies/write",
        "Microsoft.Web/sites/publish/action",
        "Microsoft.Web/sites/deployments/read",
      ])
      attach = toset(["Microsoft.ManagedIdentity/userAssignedIdentities/assign/action"])
      state  = toset(["Microsoft.Storage/storageAccounts/blobServices/containers/read"])
    }
    error_message = "Require exact CI management actions without wildcards, credential retrieval, delegation or deletes."
  }

  assert {
    condition = alltrue([for key, role in azurerm_role_definition.ci :
      key == "state" ? toset(one(role.permissions).data_actions) == toset([
        "Microsoft.Storage/storageAccounts/blobServices/containers/blobs/read",
        "Microsoft.Storage/storageAccounts/blobServices/containers/blobs/write",
      ]) : length(one(role.permissions).data_actions) == 0
    ])
    error_message = "The only custom data actions are state blob read and write (including lease)."
  }

  assert {
    condition = { for key, grant in azurerm_role_assignment.bootstrap : key => [
      grant.principal_id, grant.scope, grant.role_definition_id
      ] } == {
      owner_state      = [data.azurerm_client_config.owner.object_id, azapi_resource.state.id, "/subscriptions/00000000-0000-4000-8000-000000000000/providers/Microsoft.Authorization/roleDefinitions/ba92f5b4-2d11-453d-a403-e96b0029c9fe"]
      owner_package    = [data.azurerm_client_config.owner.object_id, azapi_resource.deployment.id, "/subscriptions/00000000-0000-4000-8000-000000000000/providers/Microsoft.Authorization/roleDefinitions/2a2b9908-6ea1-4ae2-8e65-a410df84e7d1"]
      owner_tables     = [data.azurerm_client_config.owner.object_id, azapi_resource.backend.id, "/subscriptions/00000000-0000-4000-8000-000000000000/providers/Microsoft.Authorization/roleDefinitions/0a9a7e1f-b9d0-4cc4-a60d-0319b160aaa3"]
      plan_dev         = [azurerm_user_assigned_identity.ci["plan"].principal_id, azurerm_resource_group.dev.id, azurerm_role_definition.ci["read"].role_definition_resource_id]
      plan_state       = [azurerm_user_assigned_identity.ci["plan"].principal_id, azapi_resource.state_container["tfstate-dev"].id, "/subscriptions/00000000-0000-4000-8000-000000000000/providers/Microsoft.Authorization/roleDefinitions/2a2b9908-6ea1-4ae2-8e65-a410df84e7d1"]
      deploy_dev       = [azurerm_user_assigned_identity.ci["deploy"].principal_id, azurerm_resource_group.dev.id, azurerm_role_definition.ci["read"].role_definition_resource_id]
      deploy_inventory = [azurerm_user_assigned_identity.ci["deploy"].principal_id, azurerm_resource_group.dev.id, azurerm_role_definition.ci["inventory"].role_definition_resource_id]
      deploy_compute   = [azurerm_user_assigned_identity.ci["deploy"].principal_id, azurerm_resource_group.dev.id, azurerm_role_definition.ci["compute"].role_definition_resource_id]
      deploy_attach    = [azurerm_user_assigned_identity.ci["deploy"].principal_id, azurerm_user_assigned_identity.backend.id, azurerm_role_definition.ci["attach"].role_definition_resource_id]
      deploy_state     = [azurerm_user_assigned_identity.ci["deploy"].principal_id, azapi_resource.state_container["tfstate-dev"].id, azurerm_role_definition.ci["state"].role_definition_resource_id]
      backend_blobs    = [azurerm_user_assigned_identity.backend.principal_id, azapi_resource.backend.id, "/subscriptions/00000000-0000-4000-8000-000000000000/providers/Microsoft.Authorization/roleDefinitions/b7e6dc6d-f1e8-4753-8033-0f276bb0955b"]
      backend_tables   = [azurerm_user_assigned_identity.backend.principal_id, azapi_resource.backend.id, "/subscriptions/00000000-0000-4000-8000-000000000000/providers/Microsoft.Authorization/roleDefinitions/0a9a7e1f-b9d0-4cc4-a60d-0319b160aaa3"]
    }
    error_message = "Require exactly the designated owner, plan, deploy and backend principal, scope and role triples."
  }

  assert {
    condition = alltrue([for key, grant in azurerm_role_assignment.bootstrap :
      grant.principal_type == (startswith(key, "owner_") ? "User" : "ServicePrincipal") &&
      grant.condition == null && grant.condition_version == "" &&
      grant.delegated_managed_identity_resource_id == null && grant.role_definition_name == ""
    ])
    error_message = "Only the owner is a user; no conditional delegation is permitted."
  }
}

run "reject_other_regions" {
  command = plan

  variables {
    location = "westeurope"
  }

  expect_failures = [var.location]
}
