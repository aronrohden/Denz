locals {
  account_body = {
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
}

resource "azapi_resource" "state" {
  type      = "Microsoft.Storage/storageAccounts@2025-06-01"
  name      = "stdenzshared${local.region}"
  parent_id = azurerm_resource_group.shared.id
  location  = azurerm_resource_group.shared.location
  tags      = local.shared_tags
  body      = local.account_body

  lifecycle {
    prevent_destroy = true
  }
}

resource "azapi_resource" "backend" {
  type      = "Microsoft.Storage/storageAccounts@2025-06-01"
  name      = "stdenzdev${local.region}"
  parent_id = azurerm_resource_group.dev.id
  location  = azurerm_resource_group.dev.location
  tags      = local.dev_tags
  body      = local.account_body
}

# ARM creates the default service with the account.
resource "azapi_update_resource" "blobs" {
  for_each = { state = azapi_resource.state.id, backend = azapi_resource.backend.id }

  type      = "Microsoft.Storage/storageAccounts/blobServices@2025-06-01"
  name      = "default"
  parent_id = each.value
  body = {
    properties = {
      isVersioningEnabled            = each.key == "state"
      deleteRetentionPolicy          = { enabled = true, days = 30 }
      containerDeleteRetentionPolicy = { enabled = true, days = 30 }
    }
  }
}

resource "azapi_resource" "state_container" {
  for_each = toset(["tfstate-bootstrap", "tfstate-dev"])

  type      = "Microsoft.Storage/storageAccounts/blobServices/containers@2025-06-01"
  name      = each.key
  parent_id = azapi_update_resource.blobs["state"].resource_id
  body      = { properties = { publicAccess = "None" } }

  lifecycle {
    prevent_destroy = true
  }
}

resource "azapi_resource" "deployment" {
  type      = "Microsoft.Storage/storageAccounts/blobServices/containers@2025-06-01"
  name      = "deploymentpackage"
  parent_id = azapi_update_resource.blobs["backend"].resource_id
  body      = { properties = { publicAccess = "None" } }
}

resource "azapi_resource" "health" {
  type      = "Microsoft.Storage/storageAccounts/tableServices/tables@2025-06-01"
  name      = "health"
  parent_id = "${azapi_resource.backend.id}/tableServices/default"
  body      = { properties = { signedIdentifiers = [] } }
}

resource "azapi_resource" "userdata" {
  type      = "Microsoft.Storage/storageAccounts/tableServices/tables@2025-06-01"
  name      = "userdata"
  parent_id = "${azapi_resource.backend.id}/tableServices/default"
  body      = { properties = { signedIdentifiers = [] } }
}

resource "azapi_resource" "accountdeletion" {
  type      = "Microsoft.Storage/storageAccounts/tableServices/tables@2025-06-01"
  name      = "accountdeletion"
  parent_id = "${azapi_resource.backend.id}/tableServices/default"
  body      = { properties = { signedIdentifiers = [] } }
}
