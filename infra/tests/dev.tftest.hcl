variables {
  subscription_id = "6a803e98-cebf-4e80-abac-1dc32db85b80"
  env             = "dev"
  location        = "swedencentral"

  external_tenant_id        = "f541e620-a16f-45ac-a1eb-a391a6bcd962"
  external_tenant_subdomain = "ciamdenzdeveu"
  api_client_id             = "ef132a1b-b0a2-478f-93f8-0a6ab0965c49"
  privacy_contact_email     = "GDPR@rohden.dk"
}

mock_provider "azurerm" {
  override_during = plan

  override_data {
    target = data.azurerm_resource_group.environment
    values = {
      id       = "/subscriptions/6a803e98-cebf-4e80-abac-1dc32db85b80/resourceGroups/rg-denz-dev-swc"
      location = "swedencentral"
    }
  }

  override_data {
    target = data.azurerm_user_assigned_identity.backend
    values = {
      id           = "/subscriptions/6a803e98-cebf-4e80-abac-1dc32db85b80/resourceGroups/rg-denz-dev-swc/providers/Microsoft.ManagedIdentity/userAssignedIdentities/id-denz-dev-swc"
      client_id    = "00000000-0000-4000-8000-000000000002"
      principal_id = "00000000-0000-4000-8000-000000000003"
    }
  }

  override_resource {
    target = azurerm_service_plan.backend
    values = {
      id = "/subscriptions/6a803e98-cebf-4e80-abac-1dc32db85b80/resourceGroups/rg-denz-dev-swc/providers/Microsoft.Web/serverFarms/asp-denz-dev-swc"
    }
  }
}

mock_provider "azapi" {
  override_during = plan

  override_data {
    target = data.azapi_resource.storage
    values = {
      id = "/subscriptions/6a803e98-cebf-4e80-abac-1dc32db85b80/resourceGroups/rg-denz-dev-swc/providers/Microsoft.Storage/storageAccounts/stdenzdevswc"
      output = {
        properties = {
          primaryEndpoints = {
            blob  = "https://stdenzdevswc.blob.core.windows.net/"
            table = "https://stdenzdevswc.table.core.windows.net/"
          }
        }
      }
    }
  }

  override_resource {
    target = azapi_resource.backend
    values = {
      id     = "/subscriptions/6a803e98-cebf-4e80-abac-1dc32db85b80/resourceGroups/rg-denz-dev-swc/providers/Microsoft.Web/sites/func-denz-dev-swc"
      output = { properties = { defaultHostName = "func-denz-dev-swc-fixture.swedencentral-01.azurewebsites.net" } }
    }
  }
}

run "dev_resource_plan" {
  command = plan

  assert {
    condition = (
      { for pair in regexall("(?m)^([a-z_]+)\\s*=\\s*\"([^\"]+)\"\\s*$", file("${path.module}/env/dev.tfvars")) : pair[0] => pair[1] } == {
        subscription_id    = var.subscription_id, env = var.env, location = var.location
        external_tenant_id = var.external_tenant_id, external_tenant_subdomain = var.external_tenant_subdomain
        api_client_id      = var.api_client_id, privacy_contact_email = var.privacy_contact_email
      } &&
      replace(file("${path.module}/env/dev.backend.hcl"), "/\\s+/", "") == "storage_account_name=\"stdenzsharedswc\"container_name=\"tfstate-dev\"key=\"dev.tfstate\"" &&
      replace(file("${path.module}/backend.tf"), "/\\s+/", "") == "terraform{backend\"azurerm\"{use_azuread_auth=true}}"
    )
    error_message = "Use the reviewed dev inputs and Entra-only dev state."
  }

  assert {
    condition = (
      data.azurerm_resource_group.environment.name == "rg-denz-dev-swc" &&
      data.azurerm_user_assigned_identity.backend.name == "id-denz-dev-swc" &&
      data.azurerm_user_assigned_identity.backend.resource_group_name == "rg-denz-dev-swc" &&
      data.azapi_resource.storage.type == "Microsoft.Storage/storageAccounts@2025-06-01" &&
      data.azapi_resource.storage.name == "stdenzdevswc" &&
      data.azapi_resource.storage.parent_id == data.azurerm_resource_group.environment.id &&
      data.azapi_resource.storage.response_export_values == ["properties.primaryEndpoints.blob", "properties.primaryEndpoints.table"]
    )
    error_message = "Read only the designated dev foundation metadata."
  }

  assert {
    condition = (
      azurerm_service_plan.backend.name == "asp-denz-dev-swc" &&
      azurerm_service_plan.backend.resource_group_name == "rg-denz-dev-swc" &&
      azapi_resource.backend.name == "func-denz-dev-swc" &&
      azapi_resource.backend.ignore_casing == true &&
      azapi_resource.backend.type == "Microsoft.Web/sites@2025-03-01" &&
      azapi_resource.backend.parent_id == data.azurerm_resource_group.environment.id &&
      alltrue([for r in [azurerm_service_plan.backend, azapi_resource.backend] :
        r.location == "swedencentral" && r.tags == tomap({ project = "denz", env = "dev", managed-by = "terraform" })
      ])
    )
    error_message = "Compute must use dev names, group, tags and region."
  }

  assert {
    condition = (
      azurerm_service_plan.backend.sku_name == "FC1" &&
      azurerm_service_plan.backend.os_type == "Linux" &&
      azapi_resource.backend.body.kind == "functionapp,linux" &&
      azapi_resource.backend.body.properties.serverFarmId == azurerm_service_plan.backend.id &&
      azapi_resource.backend.body.properties.functionAppConfig.runtime == { name = "dotnet-isolated", version = "10.0" } &&
      azapi_resource.backend.body.properties.functionAppConfig.scaleAndConcurrency == {
        maximumInstanceCount = 3, instanceMemoryMB = 2048, alwaysReady = []
      }
    )
    error_message = "Linux FC1 must run .NET 10 isolated at 2048 MB with a cap of three on-demand instances and no always-ready instances."
  }

  assert {
    condition = (
      one(azapi_resource.backend.identity).type == "UserAssigned" &&
      one(azapi_resource.backend.identity).identity_ids == tolist([data.azurerm_user_assigned_identity.backend.id]) &&
      azapi_resource.backend.body.properties.functionAppConfig.deployment == {
        storage = {
          type  = "blobContainer"
          value = "https://stdenzdevswc.blob.core.windows.net/deploymentpackage"
          authentication = {
            type                           = "UserAssignedIdentity"
            userAssignedIdentityResourceId = data.azurerm_user_assigned_identity.backend.id
          }
        }
      }
    )
    error_message = "Only the backend identity may run the site and fetch the private dev package."
  }

  assert {
    condition = (
      azapi_resource.backend.body.properties.httpsOnly == true &&
      azapi_resource.backend.body.properties.clientCertEnabled == false &&
      azapi_update_resource.web.type == "Microsoft.Web/sites/config@2025-03-01" &&
      azapi_update_resource.web.name == "web" &&
      azapi_update_resource.web.read_override == null &&
      azapi_update_resource.web.response_export_values == null &&
      azapi_update_resource.web.parent_id == azapi_resource.backend.id &&
      azapi_update_resource.web.body == {
        properties = {
          http20Enabled    = true
          minTlsVersion    = "1.2"
          scmMinTlsVersion = "1.2"
          cors             = { allowedOrigins = [] }
        }
      }
    )
    error_message = "Require HTTPS, TLS 1.2 on site and SCM, HTTP/2, no client certificates or CORS origins."
  }

  assert {
    condition = toset(keys(azapi_update_resource.publishing)) == toset(["scm", "ftp"]) && alltrue([
      for protocol, policy in azapi_update_resource.publishing :
      policy.type == "Microsoft.Web/sites/basicPublishingCredentialsPolicies@2025-03-01" &&
      policy.read_override == null && policy.response_export_values == null &&
      policy.name == protocol && policy.parent_id == azapi_resource.backend.id &&
      policy.body == { properties = { allow = false } }
    ])
    error_message = "Both FTP and SCM basic publishing policies must be disabled."
  }

  assert {
    condition = (
      keys(azapi_resource.backend.body) == ["kind", "properties"] &&
      keys(azapi_resource.backend.body.properties) == ["clientCertEnabled", "functionAppConfig", "httpsOnly", "serverFarmId", "siteConfig"] &&
      keys(azapi_resource.backend.body.properties.functionAppConfig) == ["deployment", "runtime", "scaleAndConcurrency"] &&
      keys(azapi_resource.backend.body.properties.siteConfig) == ["appSettings"] &&
      alltrue([for item in azapi_resource.backend.body.properties.siteConfig.appSettings : keys(item) == ["name", "value"]]) &&
      try({ for item in azapi_resource.backend.body.properties.siteConfig.appSettings : item.name => item.value }, null) == {
        AzureWebJobsStorage__accountName = "stdenzdevswc"
        AzureWebJobsStorage__credential  = "managedidentity"
        AzureWebJobsStorage__clientId    = data.azurerm_user_assigned_identity.backend.client_id
        DenzStorage__tableServiceUri     = "https://stdenzdevswc.table.core.windows.net/"
        DenzStorage__credential          = "managedidentity"
        DenzStorage__clientId            = data.azurerm_user_assigned_identity.backend.client_id
        OpenApi__HideSwaggerUI           = "true"
        OpenApi__HideDocument            = "true"
        AzureAd__Instance                = "https://ciamdenzdeveu.ciamlogin.com/"
        AzureAd__TenantId                = "f541e620-a16f-45ac-a1eb-a391a6bcd962"
        AzureAd__ClientId                = "ef132a1b-b0a2-478f-93f8-0a6ab0965c49"
        Privacy__ContactEmail            = "GDPR@rohden.dk"
      }
    )
    error_message = "Require the exact identity-only settings once each, hidden OpenAPI and no extra site fields."
  }

  assert {
    condition = (
      azapi_resource.backend.response_export_values == ["properties.defaultHostName"] &&
      output.function_app_default_hostname == "func-denz-dev-swc-fixture.swedencentral-01.azurewebsites.net" &&
      output.health_url == "https://func-denz-dev-swc-fixture.swedencentral-01.azurewebsites.net/api/health" &&
      output.storage_account_name == "stdenzdevswc" &&
      output.backend_identity_client_id == data.azurerm_user_assigned_identity.backend.client_id
    )
    error_message = "Expose the assigned hostname, health URL, storage account name and backend client ID."
  }
}

run "reject_untrusted_storage_origin" {
  command = plan

  override_data {
    target = data.azapi_resource.storage
    values = {
      output = {
        properties = {
          primaryEndpoints = {
            blob  = "https://stdenzdevswc.blob.core.windows.net.example.invalid/"
            table = "https://stdenzdevswc.table.core.windows.net/"
          }
        }
      }
    }
  }

  expect_failures = [data.azapi_resource.storage]
}

run "reject_non_swedencentral_location" {
  command = plan

  variables {
    location = "westeurope"
  }

  expect_failures = [var.location]
}

run "reject_non_dev_environment" {
  command = plan

  variables {
    env = "prod"
  }

  expect_failures = [var.env]
}

run "reject_malformed_external_tenant_id" {
  command = plan

  variables {
    external_tenant_id = "not-a-guid"
  }

  expect_failures = [var.external_tenant_id]
}

run "reject_all_zero_external_tenant_id" {
  command = plan

  variables {
    external_tenant_id = "00000000-0000-0000-0000-000000000000"
  }

  expect_failures = [var.external_tenant_id]
}

run "reject_malformed_api_client_id" {
  command = plan

  variables {
    api_client_id = "not-a-guid"
  }

  expect_failures = [var.api_client_id]
}

run "reject_all_zero_api_client_id" {
  command = plan

  variables {
    api_client_id = "00000000-0000-0000-0000-000000000000"
  }

  expect_failures = [var.api_client_id]
}

# The deployed setting follows the variable, not a literal.
run "contact_email_setting_comes_from_the_variable" {
  command = plan

  variables {
    privacy_contact_email = "other@example.org"
  }

  assert {
    # The exact-settings assertion above proves that the setting exists.
    condition = alltrue([
      for item in azapi_resource.backend.body.properties.siteConfig.appSettings :
      item.value == "other@example.org" if item.name == "Privacy__ContactEmail"
    ])
    error_message = "Privacy__ContactEmail must come from privacy_contact_email."
  }

  # Without a default, a plan without the address fails and names the variable.
  assert {
    condition     = !strcontains(regex("(?s)variable \"privacy_contact_email\" \\{.*?\n\\}", file("${path.module}/variables.tf")), "default")
    error_message = "privacy_contact_email must have no default."
  }
}

run "reject_empty_privacy_contact_email" {
  command = plan

  variables {
    privacy_contact_email = ""
  }

  expect_failures = [var.privacy_contact_email]
}

run "reject_malformed_privacy_contact_email" {
  command = plan

  variables {
    privacy_contact_email = "gdpr.rohden.dk"
  }

  expect_failures = [var.privacy_contact_email]
}

run "reject_privacy_contact_email_with_display_name" {
  command = plan

  variables {
    privacy_contact_email = "Denz <GDPR@rohden.dk>"
  }

  expect_failures = [var.privacy_contact_email]
}
