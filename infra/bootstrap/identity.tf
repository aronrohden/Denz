locals {
  ci_subjects = {
    plan   = "repo:aronrohden@16116105/Denz@1496371755:pull_request"
    deploy = "repo:aronrohden@16116105/Denz@1496371755:environment:dev"
  }
}

resource "azurerm_user_assigned_identity" "ci" {
  for_each = local.ci_subjects

  name                = "id-denz-${each.key}-dev-${local.region}"
  location            = azurerm_resource_group.shared.location
  resource_group_name = azurerm_resource_group.shared.name
  tags                = local.dev_tags
}

resource "azurerm_federated_identity_credential" "ci" {
  for_each = local.ci_subjects

  name                      = "github-${each.key}"
  user_assigned_identity_id = azurerm_user_assigned_identity.ci[each.key].id
  issuer                    = "https://token.actions.githubusercontent.com"
  audience                  = ["api://AzureADTokenExchange"]
  subject                   = each.value
}

resource "azurerm_user_assigned_identity" "backend" {
  name                = "id-denz-dev-${local.region}"
  location            = azurerm_resource_group.dev.location
  resource_group_name = azurerm_resource_group.dev.name
  tags                = local.dev_tags
}
