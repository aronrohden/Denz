---
description: OpenSpec - implement the tasks of a change
agent: openspec-apply
---

Load the `openspec-apply-change` skill with the skill tool and follow its instructions.

Dispatch these agents wherever the skills say `general-purpose` or `@general`:

- Implementer and fix rounds: `openspec-implementer`
- Reviews, only once all of the change's code is written (never earlier, not per slice or PR): one `openspec-final-reviewer` for spec compliance and code quality, and a second one for the security review
- Plan amendments: `openspec-planner`, with the `openspec-update-change` skill
- Broad code searches: `explore`

Input: $ARGUMENTS
