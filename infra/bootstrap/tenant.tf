# The Entra External ID tenant for app users. Its name is permanent and becomes the sign-in subdomain,
# and it does not follow the naming or region convention. The policy exempts this one resource.
resource "azapi_resource" "external_tenant" {
  type      = "Microsoft.AzureActiveDirectory/ciamDirectories@2023-05-17-preview"
  name      = "ciamdenzdeveu"
  parent_id = azurerm_resource_group.shared.id
  location  = "Europe"
  tags      = local.dev_tags

  # createTenantProperties applies at creation only.
  body = {
<<<<<<< HEAD
    sku = { name = "Standard", tier = "A0" }
=======
    # Azure returns `Base` for the basic MAU SKU although its API definition lists `Standard`.
    sku = { name = "Base", tier = "A0" }
>>>>>>> origin/main
    properties = {
      createTenantProperties = {
        countryCode = "DK"
        displayName = "Denz (dev)"
      }
    }
  }

  timeouts {
    create = "45m"
  }

  lifecycle {
    prevent_destroy = true
  }
}
