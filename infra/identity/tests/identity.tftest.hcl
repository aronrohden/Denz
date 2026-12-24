mock_provider "azuread" {
  override_data {
    target = data.azuread_service_principal.msgraph
    values = {
      client_id = "00000003-0000-0000-c000-000000000000"
      object_id = "55555555-5555-4555-8555-555555555555"
      oauth2_permission_scope_ids = {
        openid         = "37f7f235-527c-4136-accd-4a02d197296e"
        offline_access = "7427e0e9-2fba-42fe-b0c0-848c9e6a8182"
      }
    }
  }
  override_resource {
    target = azuread_application.api
    values = {
      id        = "/applications/11111111-1111-4111-8111-111111111111"
      client_id = "22222222-2222-4222-8222-222222222222"
    }
  }
  override_resource {
    target = azuread_application.android
    values = {
      id        = "/applications/33333333-3333-4333-8333-333333333333"
      client_id = "44444444-4444-4444-8444-444444444444"
    }
  }
  override_resource {
    target = azuread_service_principal.api
    values = { object_id = "66666666-6666-4666-8666-666666666666" }
  }
  override_resource {
    target = azuread_service_principal.android
    values = { object_id = "77777777-7777-4777-8777-777777777777" }
  }
}

variables {
  external_tenant_id       = "88888888-8888-4888-8888-888888888888"
  android_signature_hashes = ["AAAAAAAAAAAAAAAAAAAAAAAAAAA=", "ab+/cdefghijklmnopqrstuvwxy="]
}

run "registrations" {
  command = apply

  assert {
    condition = (
      azuread_application.api.display_name == "Denz API (dev)" &&
      azuread_application.api.sign_in_audience == "AzureADMyOrg" &&
      azuread_application.api.api[0].requested_access_token_version == 2 &&
      length(azuread_application.api.api[0].oauth2_permission_scope) == 1
    )
    error_message = "The API registration serves only this tenant and issues v2 tokens with one scope."
  }

  assert {
    condition = alltrue([
      for scope in azuread_application.api.api[0].oauth2_permission_scope : (
        scope.value == "Data.ReadWrite" && scope.type == "Admin" && scope.enabled &&
        scope.admin_consent_display_name == "Read and write your Denz data" &&
        scope.admin_consent_description == "Read and write your Denz data" &&
        scope.user_consent_display_name == "Read and write your Denz data" &&
        scope.user_consent_description == "Read and write your Denz data"
      )
    ])
    error_message = "The single scope is Data.ReadWrite with admin consent."
  }

  assert {
    condition = (
      azuread_application_identifier_uri.api.application_id == azuread_application.api.id &&
      azuread_application_identifier_uri.api.identifier_uri == "api://22222222-2222-4222-8222-222222222222" &&
      azuread_service_principal.api.client_id == azuread_application.api.client_id &&
      azuread_service_principal.api.app_role_assignment_required == false
    )
    error_message = "The API is addressed by its client id and needs no role assignment."
  }

  assert {
    condition = (
      azuread_application.android.display_name == "Denz Android (dev)" &&
      azuread_application.android.sign_in_audience == "AzureADMyOrg" &&
      azuread_application.android.fallback_public_client_enabled == false &&
      azuread_application.android.api[0].requested_access_token_version == 2 &&
      length(azuread_application.android.api[0].oauth2_permission_scope) == 0 &&
      azuread_application.android.public_client[0].redirect_uris == toset([
        "msauth://dk.rohden.denz/AAAAAAAAAAAAAAAAAAAAAAAAAAA%3D",
        "msauth://dk.rohden.denz/ab%2B%2Fcdefghijklmnopqrstuvwxy%3D",
      ]) &&
      azuread_service_principal.android.client_id == azuread_application.android.client_id
    )
    error_message = "Only the Denz package with a listed signing certificate may complete sign-in."
  }

  assert {
    condition = (
      length(azuread_application.android.required_resource_access) == 2 &&
      {
        for access in azuread_application.android.required_resource_access :
        access.resource_app_id => toset([for item in access.resource_access : "${item.type}:${item.id}"])
        } == {
        "22222222-2222-4222-8222-222222222222" = toset(["Scope:7306ced4-f5ed-4445-b947-cf28a5d312e2"])
        "00000003-0000-0000-c000-000000000000" = toset([
          "Scope:37f7f235-527c-4136-accd-4a02d197296e",
          "Scope:7427e0e9-2fba-42fe-b0c0-848c9e6a8182",
        ])
      } &&
      one(azuread_application.api.api[0].oauth2_permission_scope).id == "7306ced4-f5ed-4445-b947-cf28a5d312e2"
    )
    error_message = "The Android app asks for the API scope, openid and offline_access only."
  }

  assert {
    condition = (
      azuread_application_pre_authorized.android.application_id == azuread_application.api.id &&
      azuread_application_pre_authorized.android.authorized_client_id == azuread_application.android.client_id &&
      azuread_application_pre_authorized.android.permission_ids == toset(["7306ced4-f5ed-4445-b947-cf28a5d312e2"])
    )
    error_message = "The API pre-authorises the Android app for its scope."
  }

  assert {
    condition = (
      azuread_service_principal_delegated_permission_grant.android_api.service_principal_object_id == "77777777-7777-4777-8777-777777777777" &&
      azuread_service_principal_delegated_permission_grant.android_api.resource_service_principal_object_id == "66666666-6666-4666-8666-666666666666" &&
      azuread_service_principal_delegated_permission_grant.android_api.claim_values == toset(["Data.ReadWrite"]) &&
      azuread_service_principal_delegated_permission_grant.android_graph.service_principal_object_id == "77777777-7777-4777-8777-777777777777" &&
      azuread_service_principal_delegated_permission_grant.android_graph.resource_service_principal_object_id == "55555555-5555-4555-8555-555555555555" &&
      azuread_service_principal_delegated_permission_grant.android_graph.claim_values == toset(["openid", "offline_access"]) &&
      azuread_service_principal_delegated_permission_grant.android_api.user_object_id == null &&
      azuread_service_principal_delegated_permission_grant.android_graph.user_object_id == null
    )
    error_message = "Admin consent for all users covers the API scope, openid and offline_access."
  }

  assert {
    condition = (
      length(azuread_application.api.password) == 0 && length(azuread_application.android.password) == 0 &&
      length(azuread_application.api.web) == 0 && length(azuread_application.api.public_client) == 0 &&
      length(azuread_application.api.single_page_application) == 0 && length(azuread_application.api.app_role) == 0 &&
      length(azuread_application.android.web) == 0 && length(azuread_application.android.single_page_application) == 0
    )
    error_message = "Neither registration has a credential or another way to receive sign-ins."
  }

  # Mock plans cannot show what the source declares beyond the addresses above.
  assert {
    condition = (
      toset([for match in regexall("(?m)^resource \"([^\"]+)\" \"([^\"]+)\"", join("\n", [for name in fileset(path.module, "*.tf") : file("${path.module}/${name}")])) : "${match[0]}.${match[1]}"]) == toset([
        "azuread_application.api",
        "azuread_application.android",
        "azuread_application_identifier_uri.api",
        "azuread_application_pre_authorized.android",
        "azuread_service_principal.api",
        "azuread_service_principal.android",
        "azuread_service_principal_delegated_permission_grant.android_api",
        "azuread_service_principal_delegated_permission_grant.android_graph",
      ]) &&
      length(regexall("(?m)^module |client_secret|client_certificate", join("\n", [for name in fileset(path.module, "*.tf") : file("${path.module}/${name}")]))) == 0 &&
      length(regexall("ignore_changes", file("${path.module}/main.tf"))) == 1 &&
      length(regexall("ignore_changes = \\[identifier_uris\\]", file("${path.module}/main.tf"))) == 1
    )
    error_message = "The root declares only the reviewed resources, no secret and one drift override."
  }

  assert {
    condition = (
      output.tenant_id == "88888888-8888-4888-8888-888888888888" &&
      output.api_client_id == "22222222-2222-4222-8222-222222222222" &&
      output.api_scope_uri == "api://22222222-2222-4222-8222-222222222222/Data.ReadWrite" &&
      output.android_client_id == "44444444-4444-4444-8444-444444444444"
    )
    error_message = "The outputs carry the identifiers that the app and API need."
  }
}

run "rejects_no_signature_hash" {
  command = plan
  variables {
    android_signature_hashes = []
  }
  expect_failures = [var.android_signature_hashes]
}

run "rejects_short_signature_hash" {
  command = plan
  variables {
    android_signature_hashes = ["AAAAAAAAAAAAAAAAAAAAAAAAAA="]
  }
  expect_failures = [var.android_signature_hashes]
}

run "rejects_hex_signature_hash" {
  command = plan
  variables {
    android_signature_hashes = ["00112233445566778899aabbccdd"]
  }
  expect_failures = [var.android_signature_hashes]
}

run "rejects_duplicate_signature_hash" {
  command = plan
  variables {
    android_signature_hashes = ["AAAAAAAAAAAAAAAAAAAAAAAAAAA=", "AAAAAAAAAAAAAAAAAAAAAAAAAAA="]
  }
  expect_failures = [var.android_signature_hashes]
}

run "rejects_missing_tenant" {
  command = plan
  variables {
    external_tenant_id = ""
  }
  expect_failures = [var.external_tenant_id]
}

run "rejects_zero_tenant" {
  command = plan
  variables {
    external_tenant_id = "00000000-0000-0000-0000-000000000000"
  }
  expect_failures = [var.external_tenant_id]
}
