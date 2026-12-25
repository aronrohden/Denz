# Spec Delta

## ADDED Requirements

### Requirement: The owner deletion procedure works in one named environment
Each run of the owner deletion procedure SHALL work in exactly one environment, dev or production, which the owner names. There SHALL be no default. The deletion records, cloud data and sign-in identities SHALL all be those fixed for the named environment, and the person running it SHALL NOT be able to point it anywhere else. Each run SHALL state its environment.

#### Scenario: Deletion in production
- **GIVEN** an account's deletion was requested in production
- **WHEN** the owner completes pending deletions for production
- **THEN** the run states that it works in production
- **AND** the account's remaining production data and then its production sign-in identity are removed
- **AND** nothing in dev is read or changed

#### Scenario: No environment named
- **WHEN** the owner starts the procedure without naming an environment
- **THEN** it explains how to name one and ends as failed
- **AND** nothing is read or changed in either environment

#### Scenario: Unknown environment or own target
- **WHEN** the owner names an unknown environment, or adds a directory, storage or address of their own choice
- **THEN** the run is refused before any sign-in is used
- **AND** nothing is read or changed

#### Scenario: Production does not exist yet
- **GIVEN** the production customer tenant has not been created
- **WHEN** the owner names production
- **THEN** the run says that production is not set up and ends as failed
- **AND** nothing is read or changed in dev or production

#### Scenario: Signed in to the other environment only
- **GIVEN** a deletion is pending in production
- **AND** the owner's sign-in covers dev's customer tenant but not production's
- **WHEN** the owner completes pending deletions for production
- **THEN** the run stops with a sign-in error
- **AND** the deletion stays pending and is not recorded as removed

#### Scenario: No connection
- **GIVEN** a deletion is pending in production
- **WHEN** the owner completes pending deletions while the production services cannot be reached
- **THEN** the run stops and ends as failed
- **AND** the deletion stays pending

### Requirement: The owner deletion procedure only deletes customers
In every environment, the owner deletion procedure SHALL delete an account only if it is a customer of that environment's customer tenant. It SHALL refuse the signed-in operator, anyone who holds a directory role and any user without a customer sign-in issued by that tenant. A refusal SHALL delete nothing and SHALL leave the deletion pending.

#### Scenario: Customer account
- **GIVEN** a pending deletion of an account that signed up with an email one-time passcode
- **WHEN** the owner completes pending deletions for that environment
- **THEN** the account is accepted and removed

#### Scenario: Operator or administrator
- **GIVEN** a pending deletion that names the signed-in operator or a user who holds a directory role
- **WHEN** the owner completes pending deletions
- **THEN** it is refused with the reason
- **AND** nothing of that user is deleted and the deletion stays pending

#### Scenario: Sign-in issued by another tenant
- **GIVEN** a pending production deletion of a user whose only customer sign-in was issued by another tenant, including dev's
- **WHEN** the owner completes pending deletions for production
- **THEN** it is refused with the reason
- **AND** nothing of that user is deleted and the deletion stays pending
