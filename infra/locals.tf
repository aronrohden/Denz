locals {
  region      = "swc"
  name_suffix = "denz-${var.env}-${local.region}"

  tags = {
    project    = "denz"
    env        = var.env
    managed-by = "terraform"
  }
}

data "azurerm_resource_group" "environment" {
  name = "rg-${local.name_suffix}"
}

data "azurerm_user_assigned_identity" "backend" {
  name                = "id-${local.name_suffix}"
  resource_group_name = data.azurerm_resource_group.environment.name
}

data "azapi_resource" "storage" {
  type      = "Microsoft.Storage/storageAccounts@2025-06-01"
  name      = "stdenz${var.env}${local.region}"
  parent_id = data.azurerm_resource_group.environment.id

  response_export_values = ["properties.primaryEndpoints.blob", "properties.primaryEndpoints.table"]

  lifecycle {
    postcondition {
      condition = (
        self.output.properties.primaryEndpoints.blob == "https://${self.name}.blob.core.windows.net/" &&
        self.output.properties.primaryEndpoints.table == "https://${self.name}.table.core.windows.net/"
      )
      error_message = "Expected the standard HTTPS endpoints for the backend storage account."
    }
  }
}
