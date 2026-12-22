locals {
  subscription_id = "6a803e98-cebf-4e80-abac-1dc32db85b80"
  tenant_id       = "0b79d738-0b74-4be7-b81d-6f8667f3bce5"
}

provider "azurerm" {
  subscription_id = local.subscription_id
  tenant_id       = local.tenant_id
  use_cli         = true

  resource_provider_registrations = "none"
  storage_use_azuread             = true

  features {}
}

provider "azapi" {
  subscription_id            = local.subscription_id
  tenant_id                  = local.tenant_id
  use_cli                    = true
  skip_provider_registration = true
  enable_preflight           = false
  disable_default_output     = true
}
