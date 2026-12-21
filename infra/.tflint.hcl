tflint {
  required_version = "= 0.66.0"
}

plugin "azurerm" {
  enabled = true
  version = "0.33.0"
  source  = "github.com/terraform-linters/tflint-ruleset-azurerm"
}

rule "azurerm_resource_missing_tags" {
  enabled   = true
  ignorable = false
  tags      = ["project", "env", "managed-by"]
}
