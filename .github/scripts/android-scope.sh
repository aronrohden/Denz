#!/usr/bin/env bash
set -euo pipefail

# Compare the entire PR from its merge base, or the whole push to main.
event=$1
base=$2
head=$3
case "$event" in
  pull_request) range="$base...$head" ;;
  push) range="$base..$head" ;;
  *) echo "Unexpected event: $event" >&2; exit 1 ;;
esac

paths=$(mktemp)
trap 'rm -f "$paths"' EXIT
# Treat renames as a deletion and an addition so both paths must qualify.
if [[ -z "$base" || -z "$head" ]] ||
   ! git diff --no-renames --name-only -z "$range" -- > "$paths"; then
  echo "Cannot determine changed paths; running all checks." >&2
  echo "skip_android=false"
  echo "openspec=true"
  exit 0
fi

skip_android=true
openspec=false
if [[ ! -s "$paths" ]]; then skip_android=false; fi
while IFS= read -r -d '' path; do
  # Exercise the pinned validator when its workflow changes, too.
  case "$path" in
    openspec/*|.github/workflows/android.yml) openspec=true ;;
  esac
  case "$path" in
    docs/*.md|docs/*.png|docs/*.jpg|docs/*.webp|docs/*.svg) ;;
    .agents/*.md|.agents/skills/.openspec-target|.opencode/*.md|opencode.json) ;;
    openspec/*.md|openspec/changes/*/.openspec.yaml|openspec/config.yaml|openspec/.plus/config.yaml|openspec/.plus/VERSION|openspec/*/.gitkeep) ;;
    # The app's API client is generated from the description, and its sync tests read the contracts.
    backend/openapi/*|backend/contracts/*) skip_android=false ;;
    backend/*|infra/*) ;;
    .github/workflows/backend.yml|.github/workflows/backend-nightly.yml|.github/workflows/infra.yml|.github/workflows/deploy-dev.yml) ;;
    .github/workflows/security.yml|.github/scripts/security.test.sh|.github/dependabot.yml|.github/actionlint.yaml|trivy.yaml) ;;
    # The changes job always exercises the classifier fixture, even when Android is skipped.
    .github/scripts/android-scope.sh|.github/scripts/android-scope.test.sh) ;;
    # Agent instructions, not a build input.
    android/AGENTS.md) ;;
    # Nested Markdown can be a build input, e.g. android/third-party/icons/README.md.
    */*) skip_android=false ;;
    *.md) ;;
    *) skip_android=false ;;
  esac
done < "$paths"

echo "skip_android=$skip_android"
echo "openspec=$openspec"
