output "function_app_default_hostname" {
  description = "Default hostname assigned by Azure to the Flex Consumption app."
  value       = azapi_resource.backend.output.properties.defaultHostName
}

output "health_url" {
  description = "Public URL of the backend health probe."
  value       = "https://${azapi_resource.backend.output.properties.defaultHostName}/api/health"
}

output "storage_account_name" {
  description = "Account hosting backend data, host storage and the deployment package."
  value       = data.azapi_resource.storage.name
}

output "backend_identity_client_id" {
  description = "Client ID of the backend's user-assigned managed identity."
  value       = data.azurerm_user_assigned_identity.backend.client_id
}
