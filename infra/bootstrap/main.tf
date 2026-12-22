data "azurerm_client_config" "owner" {}

locals {
  region = "swc"
  tags = {
    project    = "denz"
    managed-by = "terraform"
  }
  shared_tags = merge(local.tags, { env = "shared" })
  dev_tags    = merge(local.tags, { env = "dev" })
}

resource "azurerm_resource_group" "shared" {
  name     = "rg-denz-shared-${local.region}"
  location = var.location
  tags     = local.shared_tags
}

resource "azurerm_resource_group" "dev" {
  name     = "rg-denz-dev-${local.region}"
  location = var.location
  tags     = local.dev_tags
}
