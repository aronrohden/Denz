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
