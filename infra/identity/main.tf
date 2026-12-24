locals {
  api_scope         = "Data.ReadWrite"
  api_scope_id      = "7306ced4-f5ed-4445-b947-cf28a5d312e2"
  graph_delegations = ["openid", "offline_access"]
}

data "azuread_service_principal" "msgraph" {
  client_id = "00000003-0000-0000-c000-000000000000"
}

resource "azuread_application" "api" {
  display_name     = "Denz API (dev)"
  sign_in_audience = "AzureADMyOrg"

  api {
    requested_access_token_version = 2

    oauth2_permission_scope {
      id                         = local.api_scope_id
      value                      = local.api_scope
      type                       = "Admin"
      enabled                    = true
      admin_consent_display_name = "Read and write your Denz data"
      admin_consent_description  = "Read and write your Denz data"
      user_consent_display_name  = "Read and write your Denz data"
      user_consent_description   = "Read and write your Denz data"
    }
  }

  # The URI contains the client id, so azuread_application_identifier_uri owns it.
  lifecycle {
    ignore_changes = [identifier_uris]
  }
}

resource "azuread_application_identifier_uri" "api" {
  application_id = azuread_application.api.id
  identifier_uri = "api://${azuread_application.api.client_id}"
}

# Any user of the tenant may get a token. Authorization is the scope and per-user partitioning.
resource "azuread_service_principal" "api" {
  client_id                    = azuread_application.api.client_id
  app_role_assignment_required = false
}

# A public client: it holds no secret and no certificate.
resource "azuread_application" "android" {
  display_name                   = "Denz Android (dev)"
  sign_in_audience               = "AzureADMyOrg"
  fallback_public_client_enabled = false

  # The tenant rejects a registration whose token version is 1 or unset.
  api {
    requested_access_token_version = 2
  }

  public_client {
    redirect_uris = [for hash in var.android_signature_hashes : "msauth://dk.rohden.denz/${urlencode(hash)}"]
  }

  required_resource_access {
    resource_app_id = azuread_application.api.client_id

    resource_access {
      id   = local.api_scope_id
      type = "Scope"
    }
  }

  required_resource_access {
    resource_app_id = data.azuread_service_principal.msgraph.client_id

    dynamic "resource_access" {
      for_each = local.graph_delegations
      content {
        id   = data.azuread_service_principal.msgraph.oauth2_permission_scope_ids[resource_access.value]
        type = "Scope"
      }
    }
  }
}

resource "azuread_service_principal" "android" {
  client_id = azuread_application.android.client_id
}

resource "azuread_application_pre_authorized" "android" {
  application_id       = azuread_application.api.id
  authorized_client_id = azuread_application.android.client_id
  permission_ids       = [local.api_scope_id]
}

# Admin consent for all users, so sign-in never asks for consent.
resource "azuread_service_principal_delegated_permission_grant" "android_api" {
  service_principal_object_id          = azuread_service_principal.android.object_id
  resource_service_principal_object_id = azuread_service_principal.api.object_id
  claim_values                         = [local.api_scope]
}

resource "azuread_service_principal_delegated_permission_grant" "android_graph" {
  service_principal_object_id          = azuread_service_principal.android.object_id
  resource_service_principal_object_id = data.azuread_service_principal.msgraph.object_id
  claim_values                         = local.graph_delegations
}
