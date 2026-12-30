#!/usr/bin/env bash
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/android-scope.sh"
repo=$(mktemp -d)
trap 'rm -rf "$repo"' EXIT
git init -q -b main "$repo"
cd "$repo"
git config user.name "CI fixture"
git config user.email "ci@example.invalid"
git config core.autocrlf false
git config commit.gpgsign false

commit_files() {
  for file in "$@"; do
    mkdir -p "$(dirname "$file")"
    echo change >> "$file"
  done
  git add -A
  git commit -qm fixture
}

check() {
  local label=$1 event=$2 base=$3 head=$4 skip=$5 specs=$6 actual
  actual=$(bash "$script" "$event" "$base" "$head")
  if [[ "$actual" != "skip_android=$skip"$'\n'"openspec=$specs" ]]; then
    echo "Failed: $label (expected skip_android=$skip, openspec=$specs; got $actual)" >&2
    exit 1
  fi
  echo "Passed: $label"
}

commit_files android/App.kt
start=$(git rev-parse HEAD)
commit_files README.md AGENTS.md 'docs/foundation/a file.md' .agents/skills/example/SKILL.md \
  .opencode/commands/example.md opencode.json android/AGENTS.md
check "docs and agent instructions" pull_request "$start" HEAD true false
check "docs push" push "$start" HEAD true false

commit_files openspec/changes/example/.openspec.yaml openspec/changes/example/tasks.md
check "OpenSpec and docs" pull_request "$start" HEAD true true
mkdir -p openspec/changes/archive
git mv openspec/changes/example openspec/changes/archive/2026-12-21-example
commit_files openspec/specs/example/spec.md
check "archive push" push HEAD~1 HEAD true true

git mv android/App.kt docs/renamed.md
git commit -qm rename
check "rename out of Android" pull_request HEAD~1 HEAD false false
commit_files openspec/config.yaml
check "mixed multi-commit push" push HEAD~2 HEAD false true

commit_files .github/workflows/android.yml
check "validator workflow" pull_request HEAD~1 HEAD false true

cloud_base=$(git rev-parse HEAD)
commit_files backend/src/Denz.Api/HealthFunction.cs
check "backend-only PR" pull_request "$cloud_base" HEAD true false
commit_files infra/bootstrap/storage.tf
check "infra-only PR" pull_request HEAD~1 HEAD true false
commit_files .github/workflows/backend.yml .github/workflows/backend-nightly.yml \
  .github/workflows/infra.yml .github/workflows/deploy-dev.yml .github/workflows/security.yml \
  .github/scripts/security.test.sh .github/dependabot.yml .github/actionlint.yaml trivy.yaml \
  backend/contract-tools/package-lock.json \
  .github/scripts/android-scope.sh .github/scripts/android-scope.test.sh
check "backend and infra CI only" pull_request HEAD~1 HEAD true false
commit_files openspec/changes/cloud/tasks.md
check "cloud and OpenSpec PR" pull_request "$cloud_base" HEAD true true
check "cloud and OpenSpec push" push "$cloud_base" HEAD true true
commit_files android/gradle/libs.versions.toml
check "cloud and Android PR" pull_request "$cloud_base" HEAD false true
git mv infra/bootstrap/storage.tf android/storage.tf
git commit -qm rename
check "rename into Android" pull_request HEAD~1 HEAD false false

for file in .github/workflows/android-nightly.yml .github/workflows/android-performance.yml .github/workflows/unknown.yml \
  .github/scripts/unknown.sh .agents/skills/example/script.py backend-tools/script.sh \
  android/third-party/icons/README.md android/app/gradle.lockfile android/Main.kt unknown/file \
  backend/openapi/denz-api.json; do
  commit_files "$file"
  check "$file" pull_request HEAD~1 HEAD false false
done

commit_files backend/openapi/denz-api.json
check "API description push" push HEAD~1 HEAD false false
commit_files backend/contracts/sync-types.json
check "sync contract push" push HEAD~1 HEAD false false
commit_files backend/contracts/fixtures/sync/pull-response.json
check "sync fixture PR" pull_request HEAD~1 HEAD false false

git switch -qc docs "$start"
commit_files docs/guide.md
check "changes only on the base branch" pull_request main HEAD true false
check "empty diff" push HEAD HEAD false false
check "unavailable base" push 0000000000000000000000000000000000000000 HEAD false true 2> "$repo/expected-error.log"
grep -q 'Cannot determine changed paths' "$repo/expected-error.log"
