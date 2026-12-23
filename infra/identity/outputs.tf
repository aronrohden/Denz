output "tenant_id" {
  description = "External tenant that signs app users in."
  value       = var.external_tenant_id
}

output "api_client_id" {
  value = azuread_application.api.client_id
}

output "api_scope_uri" {
  value = "api://${azuread_application.api.client_id}/${local.api_scope}"
}

output "android_client_id" {
  value = azuread_application.android.client_id
}
