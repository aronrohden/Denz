variable "external_tenant_id" {
  description = "Entra External ID tenant that holds the app registrations."
  type        = string

  validation {
    condition = (
      can(regex("^[0-9a-fA-F]{8}-([0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}$", var.external_tenant_id)) &&
      var.external_tenant_id != "00000000-0000-0000-0000-000000000000"
    )
    error_message = "external_tenant_id must be the tenant's GUID."
  }
}

variable "android_signature_hashes" {
  description = "Base64 SHA-1 hashes of the certificates that sign the Denz Android app."
  type        = list(string)

  validation {
    condition = (
      length(var.android_signature_hashes) > 0 &&
      length(distinct(var.android_signature_hashes)) == length(var.android_signature_hashes) &&
      alltrue([for hash in var.android_signature_hashes : can(regex("^[A-Za-z0-9+/]{27}=$", hash))])
    )
    error_message = "Give one or more distinct 28-character base64 SHA-1 certificate hashes."
  }
}
