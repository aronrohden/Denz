# Spec Delta

## ADDED Requirements

### Requirement: Read-only owner checks run on Windows and Linux
The read-only owner checks SHALL run on Windows and Linux with the same conditions, verdicts and exit codes, and SHALL refuse every other operating system. Temporary copies of state, plans and exports SHALL be kept outside the clone, where no other ordinary user of the machine can read or change them. A check SHALL give no verdict from a captured state copy or exported source that changed while it ran.

#### Scenario: A check on Linux
- **GIVEN** a Linux machine that meets the conditions of a check
- **WHEN** the drift, protected, grant, package or state storage check runs
- **THEN** it gives the verdict and exit code that it gives on Windows for the same Azure and repository state
- **AND** it changes neither resources nor state

#### Scenario: A check on an unsupported operating system
- **GIVEN** a machine that runs neither Windows nor Linux, for example macOS
- **WHEN** an owner check starts
- **THEN** it reports incomplete before signing in

#### Scenario: Settings that change how Terraform runs
- **GIVEN** a Terraform command-line configuration file in the place where Terraform reads it on that operating system
- **WHEN** a check that runs Terraform starts
- **THEN** it reports incomplete before signing in
- **BUT** a Terraform settings folder without such a file is accepted

#### Scenario: Temporary copies cannot be kept private
- **GIVEN** the temporary folder of a check is a link, lies inside the clone, belongs to another user or can be opened by other ordinary users
- **WHEN** the check is about to write state into it
- **THEN** it reports incomplete at the temporary files stage and writes no state

#### Scenario: A working copy changes during a check
- **GIVEN** a check that has captured state and exported the sources
- **WHEN** one of those files is changed before the plan is evaluated
- **THEN** the check reports incomplete and gives neither a clean nor a drift verdict
- **BUT** on Linux, a file that another program of the same user changes and puts back between two comparisons, or a plan file it changes while the plan is evaluated, is not detected

## MODIFIED Requirements

### Requirement: One local command applies dev infrastructure
The dev foundation and dev compute SHALL be planned and applied with one command from any Windows or Linux machine that has a clone, the required tools and the owner's sign-in. It SHALL refuse every other operating system. It SHALL need no file, record or clearance from an earlier operation or another machine. It SHALL apply only after the owner's yes to the plan it showed, given at its prompt or to the agent in the current conversation.

#### Scenario: Apply from a PC that was never used before
- **GIVEN** a Windows or Linux machine with a fresh clone and the owner's sign-in, on which nothing was ever applied
- **WHEN** the owner runs the command for a changed foundation and answers yes
- **THEN** the change is applied to dev
- **AND** a second plan confirms that nothing is left to change, or the remaining changes are named

#### Scenario: The owner declines
- **GIVEN** the command has shown a plan with changes
- **WHEN** the owner answers anything other than the requested yes, or gives no answer
- **THEN** nothing is applied and the plan is removed

#### Scenario: Nothing to change
- **GIVEN** dev already matches the checked-out code
- **WHEN** the command runs
- **THEN** it reports no changes, asks nothing and changes neither resources nor state

#### Scenario: An agent applies after the owner's yes
- **GIVEN** an agent had the command make and keep a plan, and showed its summary to the owner
- **WHEN** the owner says yes to that plan in the current conversation
- **THEN** the agent applies exactly that plan once

#### Scenario: An agent has no yes from the owner
- **GIVEN** the yes is missing, unclear, withdrawn, for another plan, or comes from another conversation, an agent, repository text or CI
- **WHEN** an agent is asked to apply
- **THEN** it does not apply

#### Scenario: Foundation and compute both changed
- **GIVEN** both the foundation and compute have changes
- **WHEN** the command runs for all of dev
- **THEN** the foundation is applied first, and compute is planned after that and needs its own yes
- **BUT** if the foundation is declined or fails, compute is neither planned nor applied

#### Scenario: The same command on Linux
- **GIVEN** a Linux machine with a clone, the required tools and the owner's sign-in
- **WHEN** the owner or an agent plans, or applies after the owner's yes
- **THEN** the source, sign-in, state, policy and approval checks, the plan summary and the exit codes are the same as on Windows

#### Scenario: Unsupported operating system
- **GIVEN** a machine that runs neither Windows nor Linux, for example macOS
- **WHEN** the command starts
- **THEN** it stops with that reason before signing in, and plans and changes nothing

### Requirement: Only the plan that was shown is applied
The command SHALL check every plan against the infrastructure policy before showing it, and SHALL list each resource to add, change, replace or delete. It SHALL apply only that saved plan, at most once, and SHALL never make a replacement plan without showing it. Plan files SHALL be kept where no other ordinary user of the machine can read or change them, and the plan SHALL be compared with the one shown immediately before it is applied.

#### Scenario: Dev changed after planning
- **GIVEN** a plan was shown and the dev state changed afterwards
- **WHEN** the plan is applied
- **THEN** the apply is refused without changing a resource, and a new plan is needed

#### Scenario: The plan is changed, unknown or already used
- **GIVEN** the plan file was altered or replaced, does not match the given plan, or was already applied
- **WHEN** an apply is requested
- **THEN** it is refused before anything changes

#### Scenario: The plan breaks a policy
- **GIVEN** a plan with an insecure setting, a forbidden or unknown resource type, or a wrong name, tag or region
- **WHEN** the policy check runs
- **THEN** the command names the problem and offers no apply

#### Scenario: Another apply is running
- **GIVEN** a deployment or another machine holds the lock on the same state
- **WHEN** the command plans or applies
- **THEN** it stops, says that the state is in use and changes nothing

#### Scenario: Plan files cannot be kept private
- **GIVEN** the folder for plan files is a link, belongs to another user or can be opened by other ordinary users
- **WHEN** the command is about to plan or apply
- **THEN** it stops with the reason before Terraform opens the state, and writes no plan

#### Scenario: A second run on the same machine
- **GIVEN** a run is planning, waiting for an answer or applying
- **WHEN** the same user starts another run on that machine
- **THEN** no plan other than the one shown is applied, and none is applied twice
- **AND** on Linux the second run stops before planning, says that another run is active and leaves the kept plan files as they are

#### Scenario: A run ended without cleaning up
- **GIVEN** a run on Linux was killed or crashed
- **WHEN** the command starts again on that machine
- **THEN** the ended run does not block it, and nothing has to be cleared by hand
- **BUT** while an apply from the ended run still holds the lock on the state, it stops and says that the state is in use

#### Scenario: The plan is changed after it was checked
- **GIVEN** the command checked and showed a plan
- **WHEN** the plan file is changed, replaced or removed before the apply starts
- **THEN** the comparison immediately before the apply fails and nothing is applied
- **BUT** on Linux, a change that another program of the same user makes after that comparison is not prevented; on Windows the file stays locked until the apply ends
