# State lives in the workforce tenant, so a sign-in to the external tenant cannot redirect it.
storage_account_name = "stdenzsharedswc"
container_name       = "tfstate-bootstrap"
key                  = "identity-dev.tfstate"
tenant_id            = "0b79d738-0b74-4be7-b81d-6f8667f3bce5"
subscription_id      = "6a803e98-cebf-4e80-abac-1dc32db85b80"
