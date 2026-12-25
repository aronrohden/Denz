locals {
  app_settings = {
    AzureWebJobsStorage__accountName = data.azapi_resource.storage.name
    AzureWebJobsStorage__credential  = "managedidentity"
    AzureWebJobsStorage__clientId    = data.azurerm_user_assigned_identity.backend.client_id
    DenzStorage__tableServiceUri     = data.azapi_resource.storage.output.properties.primaryEndpoints.table
    DenzStorage__credential          = "managedidentity"
    DenzStorage__clientId            = data.azurerm_user_assigned_identity.backend.client_id
    OpenApi__HideSwaggerUI           = "true"
    OpenApi__HideDocument            = "true"
    AzureAd__Instance                = "https://${var.external_tenant_subdomain}.ciamlogin.com/"
    AzureAd__TenantId                = var.external_tenant_id
    AzureAd__ClientId                = var.api_client_id
    Privacy__ContactEmail            = var.privacy_contact_email
  }
}

resource "azurerm_service_plan" "backend" {
  name                = "asp-${local.name_suffix}"
  resource_group_name = data.azurerm_resource_group.environment.name
  location            = var.location
  os_type             = "Linux"
  sku_name            = "FC1"
  tags                = local.tags
}

resource "azapi_resource" "backend" {
  type      = "Microsoft.Web/sites@2025-03-01"
  name      = "func-${local.name_suffix}"
  parent_id = data.azurerm_resource_group.environment.id
  location  = var.location
  tags      = local.tags

  identity {
    type         = "UserAssigned"
    identity_ids = [data.azurerm_user_assigned_identity.backend.id]
  }

  body = {
    kind = "functionapp,linux"
    properties = {
      serverFarmId      = azurerm_service_plan.backend.id
      httpsOnly         = true
      clientCertEnabled = false
      functionAppConfig = {
        runtime = { name = "dotnet-isolated", version = "10.0" }
        scaleAndConcurrency = {
          maximumInstanceCount = 3
          instanceMemoryMB     = 2048
          alwaysReady          = []
        }
        deployment = {
          storage = {
            type  = "blobContainer"
            value = "${data.azapi_resource.storage.output.properties.primaryEndpoints.blob}deploymentpackage"
            authentication = {
              type                           = "UserAssignedIdentity"
              userAssignedIdentityResourceId = data.azurerm_user_assigned_identity.backend.id
            }
          }
        }
      }
      siteConfig = {
        appSettings = [for name, value in local.app_settings : { name = name, value = value }]
      }
    }
  }

  response_export_values = ["properties.defaultHostName"]

  # Azure returns serverFarmId as .../serverfarms/..., which would otherwise update the site on every plan.
  ignore_casing = true
}

# ARM creates these children with the site. Refresh the readable fields separately from appSettings.
resource "azapi_update_resource" "web" {
  type      = "Microsoft.Web/sites/config@2025-03-01"
  name      = "web"
  parent_id = azapi_resource.backend.id
  body = {
    properties = {
      minTlsVersion    = "1.2"
      scmMinTlsVersion = "1.2"
      http20Enabled    = true
      cors             = { allowedOrigins = [] }
    }
  }
}

resource "azapi_update_resource" "publishing" {
  for_each = toset(["ftp", "scm"])

  type      = "Microsoft.Web/sites/basicPublishingCredentialsPolicies@2025-03-01"
  name      = each.key
  parent_id = azapi_resource.backend.id
  body      = { properties = { allow = false } }
}
