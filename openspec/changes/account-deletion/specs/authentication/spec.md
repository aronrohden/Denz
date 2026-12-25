# Spec Delta

## MODIFIED Requirements

### Requirement: The Denz API accepts only valid Denz tokens
Every Denz API endpoint except the health endpoint and the public account deletion and privacy policy pages SHALL require a bearer access token issued by the Denz customer tenant for the Denz API with the Denz data permission, signed by that tenant and not expired. A missing, malformed, expired, wrongly signed or other-tenant token, or one for another audience, SHALL get 401. A valid token without the permission SHALL get 403. Errors SHALL reveal no detail.

#### Scenario: Valid token
- **GIVEN** a token issued by the Denz tenant for the Denz API with the data permission
- **AND** the account's deletion was not requested
- **WHEN** a client calls a protected endpoint with it
- **THEN** the request is processed

#### Scenario: Valid token of a deleted account
- **GIVEN** a valid Denz API token for an account whose deletion was requested
- **WHEN** a client calls any protected endpoint except the deletion request with it
- **THEN** the response is 410 with an empty body and the request does no work
- **BUT** the deletion request itself is processed, so that it can be repeated

#### Scenario: Deletion record cannot be checked
- **GIVEN** a valid Denz API token
- **AND** the lookup of the account's deletion record fails
- **WHEN** a client calls any protected endpoint except the deletion request with it
- **THEN** the response is 503 with an empty body and the request does no work

#### Scenario: No token
- **WHEN** a client calls a protected endpoint without a token
- **THEN** the response is 401 and the request does no work

#### Scenario: Expired token
- **GIVEN** a token from the Denz tenant that has expired
- **WHEN** a client calls a protected endpoint with it
- **THEN** the response is 401

#### Scenario: Token from another tenant
- **GIVEN** a valid token issued by the workforce tenant or any other tenant
- **WHEN** a client calls a protected endpoint with it
- **THEN** the response is 401

#### Scenario: Token for another audience
- **GIVEN** a Denz tenant token issued for a different application
- **WHEN** a client calls a protected endpoint with it
- **THEN** the response is 401

#### Scenario: Tampered token
- **GIVEN** a Denz tenant token whose content was changed after signing
- **WHEN** a client calls a protected endpoint with it
- **THEN** the response is 401

#### Scenario: Missing permission
- **GIVEN** a valid Denz API token that lacks the data permission
- **WHEN** a client calls a protected endpoint with it
- **THEN** the response is 403

#### Scenario: Health stays public
- **WHEN** a client calls `GET /api/health` without a token
- **THEN** the health endpoint behaves exactly as before this change

#### Scenario: Account deletion and privacy policy pages are public
- **GIVEN** a valid privacy contact email address is configured
- **WHEN** a client requests the account deletion page or the privacy policy page without a token
- **THEN** the page is returned
- **BUT** a request without a token to any other endpoint except health still gets 401

#### Scenario: Sign-in settings missing
- **GIVEN** the API runs without valid sign-in settings, as on a local machine or before the customer tenant is set up
- **WHEN** a client calls a protected endpoint with or without a token
- **THEN** the response is 401 with an empty body
- **AND** the health endpoint works as usual

### Requirement: The API tells the signed-in user who they are and whether cloud data exists
The API SHALL provide an authenticated "who am I" endpoint that returns the caller's account identifier taken from the token and whether any cloud data exists for that account. It SHALL take no input and SHALL NOT be cached. Until cloud data storage exists (a later change), it SHALL report that no cloud data exists (assumed).

#### Scenario: Signed-in user asks who they are
- **GIVEN** a valid Denz API token for account A
- **AND** account A's deletion was not requested
- **WHEN** the client calls the "who am I" endpoint
- **THEN** the response is 200 with account A's identifier and whether cloud data exists for A
- **AND** the response forbids caching

#### Scenario: Deleted account asks who they are
- **GIVEN** a valid Denz API token for account A, whose deletion was requested
- **WHEN** the client calls the "who am I" endpoint
- **THEN** the response is 410 with an empty body

#### Scenario: No cloud data storage yet
- **GIVEN** no cloud data storage exists yet
- **WHEN** any signed-in user calls the "who am I" endpoint
- **THEN** the response says that no cloud data exists

#### Scenario: Described in the API contract
- **WHEN** the committed API description is read
- **THEN** it describes the "who am I" endpoint with its 200, 401, 403, 410 and 503 responses and requires a bearer token for it
