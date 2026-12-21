#!/usr/bin/env bash
set -euo pipefail
command -v jq >/dev/null || { echo 'Workflow fixtures require jq on PATH.' >&2; exit 1; }

workflow=.github/workflows/deploy-dev.yml
fixture=$(mktemp -d)
trap 'rm -rf -- "$fixture"' EXIT
export RUNNER_TEMP="$fixture/runner" GITHUB_OUTPUT="$fixture/output" GITHUB_STEP_SUMMARY="$fixture/summary"
export WORKFLOW_FIXTURE="$fixture" POLICY_FIXTURES="$PWD/infra/policy/fixtures"
export ARM_SUBSCRIPTION_ID=11111111-1111-4111-8111-111111111111
mkdir "$RUNNER_TEMP"
sed -n '/^        id: terraform$/,/^      - uses:/p' "$workflow" |
  sed -n '/^        run: |$/,$s/^          //p' > "$fixture/apply.sh"
grep -Fq 'terraform apply' "$fixture/apply.sh"
publish_if=$(sed -n '/^      - name: Publish the locked backend to Flex Consumption$/ { n; s/^        if: //p; }' "$workflow")
[[ $publish_if == "success() && steps.terraform.outcome == 'success'" ]]
sed -n '/^      - name: Publish the locked backend to Flex Consumption$/,/^      - name: Verify the deployed health endpoint$/p' "$workflow" |
  sed -n '/^        run: |$/,$s/^          //p' > "$fixture/publish.ps1"
[[ -s $fixture/publish.ps1 ]]
grep -Fxq "    if: github.ref == 'refs/heads/main'" "$workflow"
grep -Fxq '    environment: dev' "$workflow"
grep -Fxq '  group: deploy-dev' "$workflow"
grep -Fxq '  cancel-in-progress: false' "$workflow"
grep -Fxq '  queue: max' "$workflow"
[[ $(sed -n '/^on:$/,/^permissions:$/p' "$workflow" | grep -E '^    branches:|^  [a-z_]+:') == $'  push:\n    branches: [main]\n  workflow_dispatch:' ]]
[[ $(sed -n '/^    paths:$/,/^  workflow_dispatch:/p' "$workflow") == "$(printf '%s\n' '    paths:' "      - 'infra/**'" "      - 'backend/**'" "      - '.github/workflows/deploy-dev.yml'" '  workflow_dispatch:')" ]]
if grep -Eq '^  pull_request|upload-artifact' "$workflow"; then exit 1; fi
awk '/^  deploy-dev:$/ { job=NR } /^    environment: dev$/ { environment=NR }
  /name: Require the main branch/ { guard=NR } /uses: azure\/login/ { login=NR }
  /id: terraform/ { terraform=NR } /name: Publish the locked backend/ { publish=NR }
  END { exit !(job && job < environment && environment < guard && guard < login && login < terraform && terraform < publish) }' "$workflow"
sed -n '/name: Require the main branch/,/uses: actions\/checkout/p' "$workflow" |
  sed -n '/^        run: |$/,/^      - uses:/ { /^          /s/^          //p; }' > "$fixture/ref.sh"
for ref in refs/heads/topic refs/tags/main refs/pull/2/merge; do
  if GITHUB_REF=$ref bash "$fixture/ref.sh" > "$fixture/ref-log"; then exit 1; fi
  grep -Fq 'requires refs/heads/main' "$fixture/ref-log"
done
GITHUB_REF=refs/heads/main bash "$fixture/ref.sh"
echo 'Passed: exact main ref, trigger paths, protected environment and non-cancelling group.'

cat > "$fixture/az" <<'MOCK'
#!/usr/bin/env bash
set -eu
[[ $* == "storage blob exists --account-name stdenzsharedswc --container-name tfstate-dev --name dev.tfstate --auth-mode login --subscription $ARM_SUBSCRIPTION_ID --query exists -o json --only-show-errors" ]]
echo state >> "$WORKFLOW_FIXTURE/calls"
echo 'fixture-private-Azure-error' >&2
case $scenario in
  missing-state) echo false ;;
  unreadable-state) exit 5 ;;
  *) echo true ;;
esac
MOCK
cat > "$fixture/terraform" <<'MOCK'
#!/usr/bin/env bash
set -eu
  echo '::error::fixture-private-stderr' >&2
  echo "$1" >> "$WORKFLOW_FIXTURE/calls"
  [[ $scenario != "$1" ]]
  case "$1" in
    plan)
      [[ $* == 'plan -input=false -var-file=env/dev.tfvars -out='* && $(umask) == 0077 ]]
      plan=${@: -1}; plan=${plan#-out=}
      case $scenario in
        malformed) echo '<script>fixture-private</script>' > "$plan" ;;
        policy) cp "$POLICY_FIXTURES/missing-tag.json.fixture" "$plan" ;;
        *)
          if [[ $(cat "$WORKFLOW_FIXTURE/remote-state") == first-resource-created ]]; then
            cp "$POLICY_FIXTURES/arm-dev.json.fixture" "$plan"
          else
            jq 'del(.prior_state.values.root_module.resources[0]) |
              .resource_changes[0].change |= (.actions = ["create"] | .before = null)' "$POLICY_FIXTURES/arm-dev.json.fixture" > "$plan"
          fi ;;
      esac ;;
    show)
      [[ $2 == -json && -s $3 ]]
      cksum -- "$3" > "$WORKFLOW_FIXTURE/checked"
      cat "$3" ;;
    apply)
      plan=${@: -1}
      [[ $(cksum -- "$plan") == "$(cat "$WORKFLOW_FIXTURE/checked")" ]]
      if [[ $scenario == hold-apply ]]; then
        printf '%s\n' apply-started >&3
        IFS= read -r -t 30 release <&4
        [[ $release == finish-apply ]]
      fi
      if jq -e '.resource_changes[0].change.actions == ["create"]' "$plan" >/dev/null; then
        [[ $(cat "$WORKFLOW_FIXTURE/remote-state") == first-resource-absent ]]
        printf '%s\n' first-resource-created > "$WORKFLOW_FIXTURE/remote-state"
      else
        [[ $(cat "$WORKFLOW_FIXTURE/remote-state") == first-resource-created ]]
      fi
      if [[ $scenario == partial ]]; then
        exit 1
      fi ;;
    output)
      if [[ $scenario == output ]]; then
        echo 'fixture-private-output'
      elif [[ $3 == health_url ]]; then
        echo 'https://func-denz-dev-swc-ab123.swedencentral-01.azurewebsites.net/api/health'
      else
        echo 'stdenzdevswc'
      fi
      ;;
    *) echo 'fixture-private-stdout' ;;
  esac
MOCK
mkdir -p "$fixture/publish-root/backend/scripts"
cat > "$fixture/publish-root/backend/scripts/publish-dev.ps1" <<'MOCK'
function Invoke-DevPublish {
    if ($env:DEV_BASE_URL -cne 'https://func-denz-dev-swc-ab123.swedencentral-01.azurewebsites.net') { throw 'Missing verified apply output.' }
    [IO.File]::AppendAllText((Join-Path $env:WORKFLOW_FIXTURE 'calls'), "publish`n")
}
MOCK
chmod +x "$fixture/terraform" "$fixture/az"
export PATH="$fixture:$PATH"
for tool in az terraform; do [[ $(command -v "$tool") == "$fixture/$tool" ]]; done

run_job() {
  local result=0 outcome=success allowed=0
  GITHUB_REF=refs/heads/main bash "$fixture/ref.sh" || return 99
  printf '%s\n' sign-in >> "$fixture/calls" # Hosted Azure action is a sentinel only.
  (cd infra && scenario="$1" bash -eo pipefail "$fixture/apply.sh") || result=$?
  if ((result != 0)); then outcome=failure; fi
  local condition=${publish_if//success\(\)/\$ok}
  condition=${condition//steps.terraform.outcome/\$outcome}
  condition=${condition//&&/and}
  condition=${condition//\'/\"}
  jq -ne --argjson ok "$(if ((result == 0)); then echo true; else echo false; fi)" --arg outcome "$outcome" "$condition" >/dev/null || allowed=$?
  case $allowed in
    0) (cd "$fixture/publish-root" && DEV_BASE_URL=$(sed -n 's/^base_url=//p' "$GITHUB_OUTPUT") pwsh -NoProfile -File "$fixture/publish.ps1") || return 98 ;;
    1) ;;
    *) return 99 ;;
  esac
  return "$result"
}

# Deterministic simulation: a run acquires the slot, waits for owner approval,
# and retains the slot until it finishes. Multiple later runs stay queued.
active='' gate='' waiting=()
enqueue() { waiting+=("$1"); }
select_next() {
  if [[ -z $active && ${#waiting[@]} -gt 0 ]]; then
    active=${waiting[0]} waiting=("${waiting[@]:1}") gate=pending
  fi
}
resolve_gate() {
  [[ $active == "$1" && $gate == pending ]]
  case $2 in
    rejected) active='' gate=''; select_next ;;
    approved) gate=approved ;;
    *) return 99 ;;
  esac
}
finish_active() {
  [[ $active == "$1" && $gate == approved ]]
  printf 'start:%s\n' "$active" >> "$fixture/calls"
  run_job success
  printf 'finish:%s\n' "$active" >> "$fixture/calls"
  active='' gate=''
  select_next
}
printf '%s\n' first-resource-created > "$fixture/remote-state"
: > "$fixture/calls"
enqueue first; select_next
[[ $active == first && $gate == pending && ${#waiting[@]} == 0 && ! -s $fixture/calls ]]
resolve_gate first approved
gate=running
printf '%s\n' start:first >> "$fixture/calls"
coproc DEPLOY_FIXTURE {
  exec 3>&1 4<&0
  run_job hold-apply > "$fixture/log" 2>&1
}
first_pid=$DEPLOY_FIXTURE_PID
IFS= read -r -t 30 checkpoint <&"${DEPLOY_FIXTURE[0]}"
[[ $checkpoint == apply-started && $(tail -n 1 "$fixture/calls") == apply ]]
# Two matching main merges arrive while the extracted apply step is blocked.
enqueue second; enqueue third; select_next
[[ $active == first && $gate == running && ${waiting[*]} == 'second third' ]]
[[ $(cat "$fixture/calls") == $'start:first\nsign-in\nstate\ninit\nvalidate\nplan\nshow\napply' ]]
printf '%s\n' finish-apply >&"${DEPLOY_FIXTURE[1]}"
wait "$first_pid"
[[ $(tail -n 1 "$fixture/calls") == publish && $active == first && $gate == running ]]
printf '%s\n' finish:first >> "$fixture/calls"
active='' gate=''; select_next
[[ $active == second && $gate == pending && ${waiting[*]} == third ]]
resolve_gate second rejected
[[ $active == third && $gate == pending ]]
[[ $(grep -E '^(start|finish|sign-in|publish)(:|$)' "$fixture/calls") == $'start:first\nsign-in\npublish\nfinish:first' ]]
resolve_gate third approved; : > "$GITHUB_OUTPUT"
finish_active third >> "$fixture/log" 2>&1
[[ -z $active && ${#waiting[@]} == 0 ]]
[[ $(grep -E '^(start|finish|sign-in|publish)(:|$)' "$fixture/calls") == $'start:first\nsign-in\npublish\nfinish:first\nstart:third\nsign-in\npublish\nfinish:third' ]]
echo 'Passed: merges during simulated apply wait without interruption; the next run reaches its own approval gate.'

for scenario in success missing-state unreadable-state init validate plan malformed policy partial recovery output; do
  : > "$GITHUB_OUTPUT"
  : > "$GITHUB_STEP_SUMMARY"
  : > "$fixture/calls"
  if [[ $scenario == partial ]]; then printf '%s\n' first-resource-absent > "$fixture/remote-state"; fi
  result=0
  run_job "$scenario" > "$fixture/log" 2>&1 || result=$?
  if grep -Eq 'fixture-private|<script>|::warning::' "$fixture/log" "$GITHUB_STEP_SUMMARY" "$GITHUB_OUTPUT" ||
     [[ -n $(ls -A "$RUNNER_TEMP") ]]; then
    echo "Unsafe diagnostics or leftover private data: $scenario" >&2
    exit 1
  fi
  if [[ $scenario == success || $scenario == recovery ]]; then
    [[ $result == 0 ]]
    grep -Fq '0 to add, 1 to change, 0 to destroy' "$GITHUB_STEP_SUMMARY"
    grep -Fq 'base_url=https://func-denz-dev-swc-ab123.swedencentral-01.azurewebsites.net' "$GITHUB_OUTPUT"
    [[ $(tail -n 1 "$fixture/calls") == publish ]]
  else
    [[ $result != 0 && ! -s $GITHUB_OUTPUT ]]
    if grep -Fxq publish "$fixture/calls"; then exit 1; fi
    if [[ $scenario == missing-state || $scenario == unreadable-state ]]; then
      [[ $(cat "$fixture/calls") == $'sign-in\nstate' ]]
      grep -Fxq '::error::Dev state is missing or unreadable; owner verification is required.' "$fixture/log"
    elif [[ $scenario == partial ]]; then
      grep -Fq 'Backend deployment will not run.' "$fixture/log"
      [[ $(cat "$fixture/remote-state") == first-resource-created ]]
      grep -Fq '1 to add, 1 to change, 0 to destroy' "$GITHUB_STEP_SUMMARY"
      if grep -Fxq output "$fixture/calls"; then exit 1; fi
    elif [[ $scenario != output ]]; then
      grep -q '^::error::Dev infrastructure' "$fixture/log"
      if grep -Fxq apply "$fixture/calls"; then exit 1; fi
    else
      grep -q '^::error::Dev infrastructure output verification failed.' "$fixture/log"
    fi
  fi
  echo "Passed: private Terraform output ($scenario)"
done
