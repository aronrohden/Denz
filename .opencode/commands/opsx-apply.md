---
description: OpenSpec - implement the tasks of a change
agent: openspec-apply
---

Load the `openspec-apply-change` skill with the skill tool and follow its instructions.

Dispatch these agents wherever the skills say `general-purpose` or `@general`:

- Implementer and fix rounds: `openspec-implementer`
- Spec-compliance and code-quality reviews: `openspec-reviewer`
- Whole-change final review and security review: `openspec-final-reviewer`
- Plan amendments: `openspec-planner`, with the `openspec-update-change` skill
- Broad code searches: `explore`

Input: $ARGUMENTS
