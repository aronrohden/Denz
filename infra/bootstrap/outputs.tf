output "plan_client_id" {
  description = "Client ID for the GitHub pull-request plan identity."
  value       = azurerm_user_assigned_identity.ci["plan"].client_id
}

output "deploy_client_id" {
  description = "Client ID for the GitHub dev deployment identity."
  value       = azurerm_user_assigned_identity.ci["deploy"].client_id
}
