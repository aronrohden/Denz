---
name: create-pr
description: Create or update concise, reviewer-friendly GitHub pull requests using the gh CLI. Use when asked to open, draft, or update a PR.
---

# Create GitHub Pull Request

Create pull requests that human reviewers can scan and verify in seconds. Never invent changes, tests, or impact not directly supported by the git diff.

## 1. Pre-Flight & Git Hygiene
1. Inspect the full diff against the base branch (`git diff origin/main...HEAD`) and review the commit history—do not rely solely on filenames.
2. Check if `.github/pull_request_template.md` (or `PULL_REQUEST_TEMPLATE.md`) exists. If it does, strictly follow its structure.
3. Ensure the current branch is pushed to the remote (`git status`). Only push or open the PR if the user explicitly requested it.

## 2. PR Title Rules
- **Format:** Use Conventional Commits (`<type>(<scope>): <description>`) if the repository history uses them; otherwise use a plain imperative summary.
- **Constraints:** Under 72 characters, imperative mood ("Add...", "Fix...", "Refactor..."), no trailing period.

## 3. PR Body Structure (When No Repo Template Exists)
Skip conversational preambles and walls of prose. Keep it brief and scannable:

### Summary
- **Why & What:** 1–2 sentences explaining the problem solved and the high-level approach.
- **Visual Shape (Optional):** For multi-file or architectural changes, include *one* compact visual (a file tree, call flow, or small Mermaid diagram) to orient the reviewer before they read the diff.
- **Key Changes:** A terse bullet list of logical changes (group mechanical churn like lockfiles or formatting into a single bullet).

### Evidence & Verification
- State exact commands run (`npm test`, `pytest`, etc.) and summarize actual results.
- Include screenshots, logs, or reproduction steps for UI or behavior changes.

### Merge Risk & Notes
- Call out breaking changes, database migrations, env vars, or edge cases.
- Link related issues using closing keywords (`Closes #123`) only if confirmed in commits or branch name.

## 4. Execution via `gh` CLI
- Always write the PR body to a temporary file (`/tmp/pr-body.md`) and pass `--body-file` to avoid shell escaping and newline issues.
- Run `gh pr create --base <base-branch> --title "<title>" --body-file /tmp/pr-body.md` (add `--draft` if requested).
- Clean up `/tmp/pr-body.md` and output the resulting PR URL.
