# The owner's own Azure CLI session in the external tenant. No credential is stored anywhere.
provider "azuread" {
  tenant_id = var.external_tenant_id
  use_cli   = true
}
