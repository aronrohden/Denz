variable "subscription_id" {
  description = "Azure subscription containing the bootstrapped environment resource group."
  type        = string
}

variable "env" {
  description = "Environment whose resources this root manages."
  type        = string

  validation {
    condition     = var.env == "dev"
    error_message = "Only the dev environment is supported."
  }
}

variable "location" {
  description = "Azure region for environment resources."
  type        = string

  validation {
    condition     = var.location == "swedencentral"
    error_message = "Resources must be located in swedencentral."
  }
}

variable "external_tenant_id" {
  description = "Customer tenant that issues the tokens the API accepts."
  type        = string

  validation {
    condition = (
      can(regex("^[0-9a-fA-F]{8}-([0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}$", var.external_tenant_id)) &&
      var.external_tenant_id != "00000000-0000-0000-0000-000000000000"
    )
    error_message = "external_tenant_id must be the tenant's GUID."
  }
}

variable "external_tenant_subdomain" {
  description = "Customer tenant's ciamlogin.com subdomain."
  type        = string
}

variable "api_client_id" {
  description = "Client ID of the API app registration in the customer tenant."
  type        = string

  validation {
    condition = (
      can(regex("^[0-9a-fA-F]{8}-([0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}$", var.api_client_id)) &&
      var.api_client_id != "00000000-0000-0000-0000-000000000000"
    )
    error_message = "api_client_id must be the API app registration's GUID."
  }
}

variable "privacy_contact_email" {
  description = "Contact address shown on the public account deletion and privacy policy pages."
  type        = string

  validation {
    condition     = can(regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$", var.privacy_contact_email))
    error_message = "privacy_contact_email must be an email address."
  }
}
