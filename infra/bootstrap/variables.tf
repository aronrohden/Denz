variable "location" {
  description = "Azure region for the shared and dev resources."
  type        = string
  default     = "swedencentral"
  nullable    = false

  validation {
    condition     = var.location == "swedencentral"
    error_message = "The location must be swedencentral."
  }
}
