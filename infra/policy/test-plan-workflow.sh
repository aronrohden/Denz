#!/usr/bin/env bash
set -euo pipefail
command -v jq >/dev/null || { echo 'Workflow fixtures require jq on PATH.' >&2; exit 1; }
workflow=.github/workflows/infra.yml
fixture=$(mktemp -d)
trap 'rm -rf -- "$fixture"' EXIT
export RUNNER_TEMP="$fixture/runner" GITHUB_OUTPUT="$fixture/output" GITHUB_STEP_SUMMARY="$fixture/summary"
export GITHUB_SERVER_URL=https://github.com GITHUB_REPOSITORY=fixture/denz GITHUB_RUN_ID=123 PR_NUMBER=6
export ARM_SUBSCRIPTION_ID=11111111-1111-4111-8111-111111111111
export ARM_CLIENT_ID=22222222-2222-4222-8222-222222222222 ARM_TENANT_ID=33333333-3333-4333-8333-333333333333
export WORKFLOW_FIXTURE="$fixture" POLICY_FIXTURES="$PWD/infra/policy/fixtures"
mkdir "$RUNNER_TEMP"

extract() {
  awk -v marker="$1" '$0 == "      - name: " marker { section=1; next }
    section && (/^      - / || /^  [a-z][a-z-]*:$/) { exit }
    section && /^        run: \|/ { body=1; next }
    body { sub(/^          /, ""); print }' "$workflow" > "$fixture/$2.sh"
  [[ -s $fixture/$2.sh ]]
}
extract 'Check plan identity configuration' configuration
extract 'Plan dev infrastructure and check policy' plan
extract 'Publish the dev plan result on the pull request' comment
extract 'Reject a cancelled workflow' cancelled
extract 'Require the dev plan and its PR comment' aggregate
job() {
  awk -v name="$1" '$0 == "  " name ":" { found=1; next } found && /^  [a-z][a-z-]*:$/ { exit } found' "$workflow"
}
job infra-plan-read > "$fixture/plan-job"
job infra-plan-comment > "$fixture/comment-job"
job infra-plan > "$fixture/aggregate-job"
grep -Fxq '    needs: infra-plan-read' "$fixture/comment-job"
grep -Fxq '    needs: [infra-plan-read, infra-plan-comment]' "$fixture/aggregate-job"
grep -Fxq '    permissions: {}' "$fixture/aggregate-job"
grep -Fxq '          READ_RESULT: ${{ needs.infra-plan-read.result }}' "$fixture/aggregate-job"
grep -Fxq '          COMMENT_RESULT: ${{ needs.infra-plan-comment.result }}' "$fixture/aggregate-job"
grep -Fq 'pull-requests: write' "$fixture/comment-job"
if grep -Eq 'pull-requests: write|GH_TOKEN:|continue-on-error:' "$fixture/plan-job" ||
   grep -Eq 'id-token:|contents:|uses:|terraform[[:space:]]+(init|plan|show)|ARM_CLIENT|GITHUB_WORKSPACE' "$fixture/comment-job" ||
   grep -Eq 'uses:|outputs\.|github\.token|id-token:|contents:|pull-requests:|GH_TOKEN|ARM_CLIENT|continue-on-error:' "$fixture/aggregate-job"; then exit 1; fi
[[ $(grep -Ec '^      - name:' "$fixture/comment-job") == 1 ]]
[[ $(grep -Ec '^      - name:' "$fixture/aggregate-job") == 2 ]]
grep -Fq "github.event.pull_request.head.repo.full_name == github.repository" "$workflow"
for actor in github.actor github.triggering_actor github.event.pull_request.user.login; do
  grep -Fq "$actor != 'dependabot[bot]'" "$workflow"
done
if grep -Eq '^    paths:|upload-artifact|ARM_CLIENT_SECRET|ARM_ACCESS_KEY' "$workflow"; then exit 1; fi
grep -Fq 'ARM_USE_CLI: "false"' "$workflow"
grep -Fq 'TF_VAR_subscription_id:' "$workflow"

cat > "$fixture/az" <<'MOCK'
#!/usr/bin/env bash
set -eu
[[ $* == "storage blob exists --account-name stdenzsharedswc --container-name tfstate-dev --name dev.tfstate --auth-mode login --subscription $ARM_SUBSCRIPTION_ID --query exists -o json --only-show-errors" ]]
echo state >> "$WORKFLOW_FIXTURE/calls"
echo 'fixture-private-az-error' >&2
case $scenario in
  missing-state) echo false ;;
  unreadable-state) exit 7 ;;
  *) echo true ;;
esac
MOCK
cat > "$fixture/terraform" <<'MOCK'
#!/usr/bin/env bash
set -eu
[[ $1 == -chdir=infra ]]
shift
echo "$1" >> "$WORKFLOW_FIXTURE/calls"
echo 'fixture-private-terraform-error' >&2
[[ $scenario != "$1" ]]
case $1 in
  init) [[ $* == 'init -input=false -lockfile=readonly -backend-config=env/dev.backend.hcl' ]];;
  plan)
    [[ $* == 'plan -input=false -lock=false -var-file=env/dev.tfvars -out='* ]]
    [[ $(umask) == 0077 ]]
    out=${@: -1}; out=${out#-out=}
    printf 'fixture-private-saved-plan\n' > "$out"
    echo 'fixture-private-terraform-output' ;;
  show)
    [[ $2 == -json && $(cat "$3") == fixture-private-saved-plan ]]
    case $scenario in
      drift|later-push|oversized-producer) cat "$POLICY_FIXTURES/arm-dev.json.fixture" ;;
      policy) cat "$POLICY_FIXTURES/missing-tag.json.fixture" ;;
      oversized-plan)
        jq -n '[range(10001) | {address: "terraform_data.fixture[\(.)]", mode: "managed", type: "terraform_data", values: {}}] as $resources |
          {format_version: "1.2", complete: true, errored: false, planned_values: {root_module: {resources: $resources}},
           resource_changes: [$resources[] | del(.values) | .change = {actions: ["create"], before: null, after: {}, after_unknown: {}}]}' ;;
      *) echo '{"format_version":"1.2","complete":true,"errored":false,"applyable":false,"planned_values":{"root_module":{}}}' ;;
    esac ;;
  *) exit 99 ;;
esac
MOCK
export FIXTURE_REAL_PWSH
FIXTURE_REAL_PWSH=$(command -v pwsh)
cat > "$fixture/pwsh" <<'MOCK'
#!/usr/bin/env bash
set -eu
case $scenario in
  oversized-plan)
    result=0
    "$FIXTURE_REAL_PWSH" "$@" > "$WORKFLOW_FIXTURE/oversized-policy" || result=$?
    cat "$WORKFLOW_FIXTURE/oversized-policy"
    exit "$result" ;;
  oversized-producer) ;;
  *) exec "$FIXTURE_REAL_PWSH" "$@" ;;
esac
# Exercise the producer's independent byte limit even though the real renderer is bounded.
[[ $# == 6 && $1 == -NoProfile && $2 == -File && $3 == ./infra/policy/plan-check.ps1 && $4 == -PlanPath && $6 == -Summary ]]
jq -e '.resource_changes[1].change.actions == ["update"]' "$5" >/dev/null
printf 'fixture-private-oversized-summary %02049d\n' 0
MOCK
cat > "$fixture/gh" <<'MOCK'
#!/usr/bin/env bash
set -eu
if [[ $* == *'--paginate'* ]]; then
  [[ $1 == api && $2 == --paginate && $3 == 'repos/fixture/denz/issues/6/comments?per_page=100' && $4 == --jq ]]
  echo list >> "$WORKFLOW_FIXTURE/calls"
  if [[ $scenario == list-error ]]; then echo 'fixture-private-api-error' >&2; exit 7; fi
  # Include a copied marker from a human, a bot's unrelated reply, and a
  # valid prior plan reply only on the subsequent run.
  jq -bnr --arg scenario "$scenario" '
    [
      {id: 9, user: {login: "contributor", type: "User"}, body: "<!-- denz-infra-plan -->\nCopied marker"},
      {id: 10, user: {login: "github-actions[bot]", type: "Bot"}, body: "Other automation\n<!-- denz-infra-plan -->\n"},
      {id: 11, user: {login: "another[bot]", type: "Bot"}, body: "<!-- denz-infra-plan -->\nDifferent bot"}
    ] + (if $scenario == "later-push" then
      [{id: 42, user: {login: "github-actions[bot]", type: "Bot"}, body: "<!-- denz-infra-plan -->\nPrevious plan"}]
    else [] end) | '"$5"
else
  echo "$4" >> "$WORKFLOW_FIXTURE/calls"
  if [[ $scenario == write-error ]]; then echo 'fixture-private-api-error' >&2; exit 7; fi
  if [[ $scenario == later-push ]]; then
    [[ $* == *'PATCH repos/fixture/denz/issues/comments/42'* ]]
  else
    [[ $* == *'POST repos/fixture/denz/issues/6/comments'* ]]
  fi
  file=${@: -1}; cp -- "${file#body=@}" "$WORKFLOW_FIXTURE/comment"
fi
MOCK
chmod +x "$fixture/az" "$fixture/terraform" "$fixture/gh" "$fixture/pwsh"
export PATH="$fixture:$PATH"
for tool in az terraform gh pwsh; do [[ $(command -v "$tool") == "$fixture/$tool" ]]; done

check_safe() {
  if grep -Eq 'fixture-private|<script>|@mention|ssl3' "$fixture/log" "$GITHUB_STEP_SUMMARY" "$GITHUB_OUTPUT" "$fixture/comment"; then exit 1; fi
  [[ -z $(ls -A "$RUNNER_TEMP") ]]
}
# Execute the actual gate expression with controlled event values. Its syntax is
# deliberately limited to field comparisons, which jq shares with Actions.
translate_gate() {
  tr '\n' ' ' | sed -e 's/.*${{//' -e 's/}}.*//' -e 's/!cancelled()/($cancelled | not)/' \
    -e 's/cancelled()/$cancelled/' -e 's/always()/true/' -e 's/github\./.github./g' -e 's/&&/and/g' -e "s/'/\"/g"
}
read_gate=$(sed -n '/^    if:/,/^    runs-on:/p' "$fixture/plan-job" | translate_gate)
comment_gate=$(sed -n '/^    if:/,/^    runs-on:/p' "$fixture/comment-job" | translate_gate)
aggregate_gate=$(grep '^    if:' "$fixture/aggregate-job" | translate_gate)
eligibility=$(sed -n '/^          ELIGIBLE: >-$/,/^          READ_RESULT:/p' "$fixture/aggregate-job" | sed '$d' | translate_gate)
cancel_gate=$(sed -n '/^      - name: Reject a cancelled workflow$/ { n; p; }' "$fixture/aggregate-job" | translate_gate)
verdict_gate=$(sed -n '/^      - name: Require the dev plan and its PR comment$/ { n; p; }' "$fixture/aggregate-job" | translate_gate)
eligible() {
  jq -ne --arg repo "$2" --arg author "$3" --arg actor "$4" --arg trigger "$5" --argjson cancelled "${6:-false}" \
    --arg event "${7:-pull_request}" \
    "{github: {event_name: \$event, repository: \"fixture/denz\", actor: \$actor, triggering_actor: \$trigger, event: {pull_request: {user: {login: \$author}, head: {repo: {full_name: \$repo}}}}}} | $1" >/dev/null
}
check_aggregate() {
  local result=0
  ELIGIBLE="$2" READ_RESULT="$3" COMMENT_RESULT="$4" \
    bash -eo pipefail "$fixture/aggregate.sh" > "$fixture/aggregate-log" 2>&1 || result=$?
  [[ $result == "$1" ]]
  if [[ $result == 1 ]]; then
    [[ $(cat "$fixture/aggregate-log") == '::error::The dev infrastructure plan or its PR comment did not complete successfully.' ]]
  fi
}
eligible "$eligibility" fixture/denz owner owner owner
eligible "$read_gate" fixture/denz owner owner owner
eligible "$comment_gate" fixture/denz owner owner owner
eligible "$aggregate_gate" fixture/denz owner owner owner true
eligible "$verdict_gate" fixture/denz owner owner owner false
eligible "$cancel_gate" fixture/denz owner owner owner true
for entry in 'cancel_gate:false' 'verdict_gate:true'; do
  gate=${entry%:*}
  result=0
  eligible "${!gate}" fixture/denz owner owner owner "${entry#*:}" || result=$?
  [[ $result == 1 ]]
done
for gate in "$read_gate" "$comment_gate" "$aggregate_gate"; do
  result=0
  eligible "$gate" fixture/denz owner owner owner false push || result=$?
  [[ $result == 1 ]]
done
result=0
eligible "$comment_gate" fixture/denz owner owner owner true || result=$?
[[ $result == 1 ]]
for scenario in fork dependabot-author dependabot-actor dependabot-trigger; do
  repo=fixture/denz author=owner actor=owner trigger=owner
  case $scenario in
    fork) repo=external/denz ;;
    dependabot-author) author='dependabot[bot]' ;;
    dependabot-actor) actor='dependabot[bot]' ;;
    dependabot-trigger) trigger='dependabot[bot]' ;;
  esac
  for gate in "$eligibility" "$read_gate" "$comment_gate"; do
    result=0
    eligible "$gate" "$repo" "$author" "$actor" "$trigger" || result=$?
    [[ $result == 1 ]]
  done
  eligible "$aggregate_gate" "$repo" "$author" "$actor" "$trigger"
  : > "$fixture/calls"; : > "$GITHUB_STEP_SUMMARY"
  check_aggregate 0 false skipped skipped
  grep -Fq 'skipped for fork and Dependabot' "$GITHUB_STEP_SUMMARY"
  [[ ! -s $fixture/calls ]]
  echo "Passed: $scenario receives a skip note without credentials or output."
done

export scenario
for scenario in drift later-push android-only missing-config login-error missing-state unreadable-state init plan show policy oversized-plan oversized-producer; do
  : > "$fixture/calls"; : > "$fixture/comment"; : > "$GITHUB_STEP_SUMMARY"; : > "$GITHUB_OUTPUT"; : > "$fixture/log"
  export JOB_RESULT=success CONFIGURATION_OUTCOME=success LOGIN_OUTCOME=success PLAN_OUTCOME=success FAILED_STAGE='' PLAN_SUMMARY=''
  if [[ $scenario == missing-config ]]; then
    if ARM_CLIENT_ID='' bash -e "$fixture/configuration.sh" > "$fixture/log" 2>&1; then exit 1; fi
    CONFIGURATION_OUTCOME=failure LOGIN_OUTCOME=skipped PLAN_OUTCOME=skipped
    [[ ! -s $fixture/calls ]]
  elif [[ $scenario == login-error ]]; then
    LOGIN_OUTCOME=failure PLAN_OUTCOME=skipped
  else
    bash -e "$fixture/configuration.sh"
    if ! bash -eo pipefail "$fixture/plan.sh" > "$fixture/log" 2>&1; then
      PLAN_OUTCOME=failure
      FAILED_STAGE=$(sed -n 's/^stage=//p' "$GITHUB_OUTPUT")
    else
      PLAN_SUMMARY=$(sed -n 's/^summary=//p' "$GITHUB_OUTPUT")
    fi
  fi
  if [[ $PLAN_OUTCOME != success ]]; then JOB_RESULT=failure; fi
  bash -eo pipefail "$fixture/comment.sh" >> "$fixture/log" 2>&1
  if [[ $JOB_RESULT == success ]]; then
    check_aggregate 0 true success success
    grep -Fq 'plan passed and its PR comment was published' "$GITHUB_STEP_SUMMARY"
  else
    check_aggregate 1 true failure success
  fi
  grep -Fq '<!-- denz-infra-plan -->' "$fixture/comment"
  grep -Fq 'Owner-managed bootstrap resources and protected live app settings' "$fixture/comment"
  case $scenario in
    drift|later-push) [[ $PLAN_OUTCOME == success ]]; grep -Fq 'change azapi_update_resource.web' "$fixture/comment" ;;
    android-only) [[ $PLAN_OUTCOME == success ]]; grep -Fq 'No infrastructure changes.' "$fixture/comment" ;;
    missing-config) grep -Fq 'missing or invalid' "$fixture/comment" ;;
    login-error) [[ $(cat "$fixture/calls") == $'list\nPOST' ]]; grep -Fq 'Azure OIDC sign-in as the plan identity failed.' "$fixture/comment" ;;
    missing-state|unreadable-state) [[ $FAILED_STAGE == state ]]; [[ $(cat "$fixture/calls") == $'state\nlist\nPOST' ]]; grep -Fq 'owner verification' "$fixture/comment" ;;
    show) [[ $FAILED_STAGE == render ]]; grep -Fq 'could not read or render' "$fixture/comment" ;;
    oversized-plan)
      [[ $(cat "$GITHUB_OUTPUT") == 'stage=policy' ]]
      grep -Fxq 'Cannot summarize Terraform plan actions.' "$fixture/oversized-policy"
      grep -Fxq '::error::The dev plan did not pass the infrastructure policy check.' "$fixture/log"
      grep -Fq 'did not pass the infrastructure policy check' "$fixture/comment" ;;
    oversized-producer)
      [[ $(cat "$GITHUB_OUTPUT") == 'stage=render' ]]
      grep -Fxq '::error::Terraform returned an invalid dev plan summary.' "$fixture/log"
      grep -Fq 'could not read or render' "$fixture/comment" ;;
    *) [[ $FAILED_STAGE == "$scenario" ]]; grep -Eq 'could not|did not pass' "$fixture/comment" ;;
  esac
  check_safe
  echo "Passed: plan workflow $scenario."
done

export JOB_RESULT=success CONFIGURATION_OUTCOME=success LOGIN_OUTCOME=success PLAN_OUTCOME=success FAILED_STAGE=''
safe_summary=$(printf 'No infrastructure changes.\nPlan: 0 to add, 0 to change, 0 to destroy.\n' | jq -aRs .)
scenario=bounded
: > "$fixture/calls"; : > "$fixture/comment"; : > "$GITHUB_STEP_SUMMARY"; : > "$GITHUB_OUTPUT"; : > "$fixture/log"
export PLAN_SUMMARY
PLAN_SUMMARY=$(printf -- '- move other managed resource (1)\n- replace azapi_resource.backend (9999)\nPlan: 9999 to add, 0 to change, 9999 to destroy.\n' | jq -aRs .)
bash -eo pipefail "$fixture/comment.sh" > "$fixture/log" 2>&1
grep -Fq 'Plan: 9999 to add, 0 to change, 9999 to destroy.' "$fixture/comment"
[[ $(cat "$fixture/calls") == $'list\nPOST' ]]
check_safe
echo 'Passed: bounded move and replacement counts survive transfer.'
for scenario in invalid-json multiple-json excessive-text excessive-count mismatched-totals hostile-row duplicate-row invalid-metadata forged-status list-error write-error; do
  : > "$fixture/calls"; : > "$fixture/comment"; : > "$GITHUB_STEP_SUMMARY"; : > "$GITHUB_OUTPUT"; : > "$fixture/log"
  export PLAN_SUMMARY="$safe_summary"
  pr=6 job=success
  case $scenario in
    invalid-json) PLAN_SUMMARY='{ "stage": "fixture-private" }' ;;
    multiple-json) PLAN_SUMMARY="$safe_summary $safe_summary" ;;
    excessive-text) PLAN_SUMMARY=$(printf '%05000d' 0 | jq -aRs .) ;;
    excessive-count) PLAN_SUMMARY=$(printf -- '- add azapi_resource.backend (10001)\nPlan: 10001 to add, 0 to change, 0 to destroy.\n' | jq -aRs .) ;;
    mismatched-totals) PLAN_SUMMARY=$(printf -- '- change azapi_resource.backend (1)\nPlan: 1 to add, 0 to change, 0 to destroy.\n' | jq -aRs .) ;;
    hostile-row) PLAN_SUMMARY=$(printf -- '- add <script>@mention (1)\nPlan: 1 to add, 0 to change, 0 to destroy.\n' | jq -aRs .) ;;
    duplicate-row) PLAN_SUMMARY=$(printf -- '- add azapi_resource.backend (1)\n- add azapi_resource.backend (1)\nPlan: 2 to add, 0 to change, 0 to destroy.\n' | jq -aRs .) ;;
    invalid-metadata) pr='6/path' ;;
    forged-status) job=failure ;;
  esac
  if PR_NUMBER="$pr" JOB_RESULT="$job" bash -eo pipefail "$fixture/comment.sh" > "$fixture/log" 2>&1; then exit 1; fi
  [[ ! -s $fixture/comment ]]
  case $scenario in
    list-error) grep -Fq 'Could not read existing plan comments.' "$fixture/log"; check_aggregate 1 true success failure ;;
    write-error) grep -Fq 'Could not publish the plan comment.' "$fixture/log"; check_aggregate 1 true success failure ;;
    *) [[ ! -s $fixture/calls && ! -s $GITHUB_STEP_SUMMARY ]]; grep -Fq 'Invalid dev plan comment input.' "$fixture/log" ;;
  esac
  check_safe
  echo "Passed: comment job $scenario."
done

: > "$GITHUB_STEP_SUMMARY"
for result in cancelled skipped ''; do
  check_aggregate 1 true "$result" success
  check_aggregate 1 true success "$result"
done
if bash -eo pipefail "$fixture/cancelled.sh" > "$fixture/aggregate-log" 2>&1; then exit 1; fi
grep -Fxq '::error::The infrastructure workflow was cancelled.' "$fixture/aggregate-log"
check_aggregate 1 false success skipped
check_aggregate 1 false skipped success
check_aggregate 1 true $'success\n::notice::fixture-private-injection' success
[[ ! -s $GITHUB_STEP_SUMMARY ]]
echo 'Passed: required aggregate rejects cancelled, skipped, absent, unexpected, and injected outcomes.'
