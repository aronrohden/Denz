#!/usr/bin/env bash
set -euo pipefail
command -v jq >/dev/null || { echo 'Workflow fixtures require jq on PATH.' >&2; exit 1; }

mode=${1-}
if [[ -n $mode && $mode != --corrective-approval ]]; then exit 1; fi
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
if grep -Eq 'continue-on-error:|always\(|failure\(|cancelled\(' "$workflow"; then exit 1; fi
[[ $(grep -c 'id-token:' "$workflow") == 1 && $(grep -Fc '      id-token: write' "$workflow") == 1 ]]
awk '/^permissions:$/ { top=1; next } top && /^[^ ]/ { top=0 } top && /id-token/ { exit 1 } /^    environment: dev$/ { env=NR } /^      id-token: write # OIDC sign-in to Azure for the deployment$/ { tok=NR } END { exit !(env && tok > env) }' "$workflow"
awk '/^jobs:$/ { in_jobs=1 } in_jobs && /^  [^ ]/ { jobs++ }
  in_jobs && /^      - / { steps++ } /^  deploy-dev:$/ { job=NR } /^    environment: dev$/ { environment=NR }
  /name: Require the main branch/ { ref=NR }
  /uses: actions\/checkout/ { checkout=NR; steps_before_checkout=steps-1 } /uses: azure\/login/ { login=NR }
  /id: terraform/ { terraform=NR } /name: Publish the locked backend/ { publish=NR }
  END { exit !(jobs == 1 && job && job < environment && environment < ref && steps_before_checkout == 1 && ref < checkout && checkout < login && login < terraform && terraform < publish) }' "$workflow"
sed -n '/name: Require the main branch/,/^      - uses: actions\/checkout/p' "$workflow" |
  sed -n '/^        run: |$/,$s/^          //p' > "$fixture/ref.sh"
if grep -Fq 'safeguard' "$workflow"; then exit 1; fi
for ref in refs/heads/topic refs/tags/main refs/pull/2/merge; do
  if GITHUB_REF=$ref bash "$fixture/ref.sh" > "$fixture/ref-log"; then exit 1; fi
  grep -Fq 'requires refs/heads/main' "$fixture/ref-log"
done
GITHUB_REF=refs/heads/main bash "$fixture/ref.sh"
if [[ -z $mode ]]; then echo 'Passed: exact main ref, trigger paths, protected environment and non-cancelling group.'; fi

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
         correction) cp -- "$CORRECTION_EXPORT" "$plan" ;;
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
      [[ $* == "apply -json -input=false $plan" ]]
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
       if [[ $scenario == correction ]]; then
         jq -e '[.resource_changes[] | select(.change.actions != ["no-op"])] as $changes |
           ($changes | length) == 1 and $changes[0].address == "azapi_resource.backend" and
           $changes[0].change.actions == ["update"] and
           any($changes[0].change.after.body.properties.siteConfig.appSettings[];
             .name == "OpenApi__HideDocument" and .value == "true")' "$plan" >/dev/null
         printf '%s %s\n' "$GITHUB_RUN_ID" "$GITHUB_SHA" >> "$WORKFLOW_FIXTURE/applied-correction"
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

run_deployment_steps() {
  local result=0 outcome=success allowed=0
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

run_job() {
  export GITHUB_REF=${2-refs/heads/main}
  bash "$fixture/ref.sh" || return
  run_deployment_steps "$1"
}

# Deterministic simulation: a run acquires the slot, waits for owner approval,
# and retains the slot until it finishes. Multiple later runs stay queued.
active='' gate='' waiting=() approval_scope=''
enqueue() { waiting+=("$1"); }
select_next() {
  if [[ -z $active && ${#waiting[@]} -gt 0 ]]; then
    active=${waiting[0]} waiting=("${waiting[@]:1}") gate=pending
  fi
}
resolve_gate() {
  [[ $active == "$1" && $gate == pending && ${3-} == "$approval_scope" ]] || return 1
  case $2 in
    rejected) active='' gate=''; select_next ;;
    approved) gate=approved ;;
    *) return 99 ;;
  esac
}
finish_active_in_deployment_simulation() {
  [[ $active == "$1" && $gate == approved ]] || return 1
  printf 'start:%s\n' "$active" >> "$fixture/calls"
  # Test the retained downstream steps with stand-ins; no production gate is opened.
  run_deployment_steps "${2-success}" || return
  printf 'finish:%s\n' "$active" >> "$fixture/calls"
  active='' gate=''
  select_next
}

if [[ $mode == --corrective-approval ]]; then
  [[ $# == 6 && $2 == 18 && $3 =~ ^([a-f0-9]{40}|[a-f0-9]{64})$ && $4 != "$3" &&
     $4 =~ ^([a-f0-9]{40}|[a-f0-9]{64})$ && -f $5 && $6 == 16116105 ]]
  export GITHUB_RUN_ID=$2 GITHUB_SHA=$3 CORRECTION_EXPORT=$5
  approval_scope="$6 $3 refs/heads/main dev"
  printf '%s\n' first-resource-created > "$fixture/remote-state"
  enqueue "$2"; select_next
  if finish_active_in_deployment_simulation "$2" correction ||
     resolve_gate 17 approved "$approval_scope" ||
     resolve_gate "$2" approved "1 $3 refs/heads/main dev" ||
     resolve_gate "$2" approved "$6 $4 refs/heads/main dev" ||
     resolve_gate "$2" approved "$6 $3 refs/tags/main dev" ||
     resolve_gate "$2" approved "$6 $3 refs/heads/main other"; then exit 1; fi
  [[ $gate == pending && ! -e $fixture/applied-correction && ! -e $fixture/calls ]]
  resolve_gate "$2" approved "$approval_scope"
  finish_active_in_deployment_simulation "$2" correction > "$fixture/log" 2>&1
  [[ $(cat "$fixture/applied-correction") == "$2 $3" &&
     $(cat "$fixture/calls") == $'start:18\nsign-in\nstate\ninit\nvalidate\nplan\nshow\napply\noutput\noutput\npublish\nfinish:18' ]]
  if grep -Eq 'fixture-private|<script>|::warning::' "$fixture/log" "$GITHUB_STEP_SUMMARY" "$GITHUB_OUTPUT"; then exit 1; fi
  cat "$fixture/applied-correction"
  exit 0
fi

printf '%s\n' first-resource-absent > "$fixture/remote-state"
: > "$fixture/calls"; : > "$GITHUB_OUTPUT"; : > "$GITHUB_STEP_SUMMARY"
enqueue approved; select_next
[[ $active == approved && $gate == pending && ! -s $fixture/calls ]]
resolve_gate approved approved
result=0
run_job approved > "$fixture/log" 2>&1 || result=$?
[[ $result == 0 && $(cat "$fixture/calls") == $'sign-in\nstate\ninit\nvalidate\nplan\nshow\napply\noutput\noutput\npublish' ]]
[[ $(cat "$fixture/remote-state") == first-resource-created ]]
active='' gate=''
echo 'Passed: approved main run plans, applies the checked saved plan and publishes.'

for ref in refs/heads/topic refs/tags/main refs/pull/2/merge; do
  : > "$fixture/calls"; : > "$GITHUB_OUTPUT"
  result=0
  run_job approved "$ref" > "$fixture/log" 2>&1 || result=$?
  [[ $result == 1 && ! -s $fixture/calls && ! -s $GITHUB_OUTPUT && -z $(ls -A "$RUNNER_TEMP") ]]
  grep -Fq 'requires refs/heads/main' "$fixture/log"
done
echo 'Passed: other refs refuse before sign-in.'

: > "$fixture/calls"
enqueue rejected; select_next
resolve_gate rejected rejected
[[ -z $active && -z $gate && ! -s $fixture/calls ]]
echo 'Passed: a rejected approval starts nothing.'
printf '%s\n' first-resource-created > "$fixture/remote-state"
: > "$fixture/calls"
enqueue first; select_next
[[ $active == first && $gate == pending && ${#waiting[@]} == 0 && ! -s $fixture/calls ]]
resolve_gate first approved
gate=running
printf '%s\n' start:first >> "$fixture/calls"
coproc DEPLOY_FIXTURE {
  exec 3>&1 4<&0
  run_deployment_steps hold-apply > "$fixture/log" 2>&1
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
finish_active_in_deployment_simulation third >> "$fixture/log" 2>&1
[[ -z $active && ${#waiting[@]} == 0 ]]
[[ $(grep -E '^(start|finish|sign-in|publish)(:|$)' "$fixture/calls") == $'start:first\nsign-in\npublish\nfinish:first\nstart:third\nsign-in\npublish\nfinish:third' ]]
echo 'Passed: merges during simulated apply wait without interruption; the next run reaches its own approval gate.'

for scenario in success missing-state unreadable-state init validate plan malformed policy partial recovery output; do
  : > "$GITHUB_OUTPUT"
  : > "$GITHUB_STEP_SUMMARY"
  : > "$fixture/calls"
  if [[ $scenario == partial ]]; then printf '%s\n' first-resource-absent > "$fixture/remote-state"; fi
  result=0
  run_deployment_steps "$scenario" > "$fixture/log" 2>&1 || result=$?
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

# The workflow's smoke step runs the real smoke script; only its network calls are replaced.
sed -n '/^      - name: Verify the deployed health endpoint$/,/^      - name: Verify dev storage and monitoring posture$/p' "$workflow" |
  sed -n '/^        run: |$/,$s/^          //p' > "$fixture/smoke.ps1"
[[ -s $fixture/smoke.ps1 ]]
# The failure message is printed as it is: PowerShell's error view wraps it at the console width, which varies.
cat > "$fixture/run-smoke.ps1" <<'WRAPPER'
try { & "$PSScriptRoot/smoke.ps1" } catch { [Console]::Out.WriteLine($_.Exception.Message); exit 1 }
WRAPPER
cat > "$fixture/publish-root/backend/scripts/smoke-health.ps1" <<'MOCK'
param($BaseUrl, $Expect, $Version, $ContactEmail)
. $env:REAL_SMOKE -BaseUrl $BaseUrl -Expect $Expect -Version $Version -ContactEmail $ContactEmail
function Assert-TransportPosture {}
function Wait-HealthBackoff {}
function Invoke-HealthRequest {
    param($Method, $Url)
    $path = ([uri] $Url).AbsolutePath
    if (([uri] $Url).Scheme -eq 'http') { return @{ Status = 301; Location = [uri] "$origin$path"; Body = '' } }
    if ($path -eq '/api/account/deletion') { return @{ Status = 401; Body = ''; Milliseconds = 20.0 } }
    if ($path -in '/api/account-deletion', '/api/privacy') {
        if ($Method -eq 'POST') { return @{ Status = 405 } }
        $address = if ($env:SMOKE_SCENARIO -eq 'wrong-email') { 'fixture-private@example.com' } else { 'GDPR@rohden.dk' }
        return @{
            Status = if ($env:SMOKE_SCENARIO -eq 'missing-page') { 404 } else { 200 }
            Body = ">$address</a>"; Milliseconds = 20.0; MediaType = 'text/html'; Cookie = ''
            CacheControl = 'public, max-age=3600'; ContentTypeOptions = 'nosniff'; ReferrerPolicy = 'no-referrer'
            SecurityPolicy = "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
        }
    }
    if ($path -eq '/api/me') {
        [IO.File]::AppendAllText((Join-Path $env:WORKFLOW_FIXTURE 'calls'), "me`n")
        return @{
            Status = if ($env:SMOKE_SCENARIO -eq 'wrong-status') { 200 } else { 401 }
            Body = if ($env:SMOKE_SCENARIO -eq 'body') { 'fixture-private' } else { '' }
            Milliseconds = if ($env:SMOKE_SCENARIO -eq 'slow') { 25000.0 } else { 20.0 }
        }
    }
    if ($path -like '/api/sync/*') { return @{ Status = 401; Body = ''; Milliseconds = 20.0 } }
    if ($path -ne '/api/health') { return @{ Status = 404; Body = '' } }
    return @{ Status = if ($Method -eq 'GET') { 200 } else { 405 }; MediaType = 'application/json'; NoStore = $true; Milliseconds = 20.0
        Body = "{`"status`":`"ok`",`"storage`":`"ok`",`"version`":`"$Version`"}" }
}
$source = [IO.File]::ReadAllText($env:REAL_SMOKE)
Invoke-Expression ($source -split [regex]::Escape("if (`$MyInvocation.InvocationName -eq '.') { return }"), 2)[1]
MOCK
export REAL_SMOKE="$PWD/backend/scripts/smoke-health.ps1"
mkdir -p "$fixture/publish-root/infra/env"
cp infra/env/dev.tfvars "$fixture/publish-root/infra/env/"
for scenario in success slow wrong-status body wrong-email missing-page; do
  : > "$GITHUB_STEP_SUMMARY"; : > "$fixture/calls"
  result=0
  (cd "$fixture/publish-root" && SMOKE_SCENARIO=$scenario GITHUB_SHA=$(printf 'a%.0s' {1..40}) \
    DEV_BASE_URL=https://health.invalid pwsh -NoProfile -File "$fixture/run-smoke.ps1") > "$fixture/log" 2>&1 || result=$?
  if grep -Fq 'fixture-private' "$fixture/log" "$GITHUB_STEP_SUMMARY"; then exit 1; fi
  if [[ $scenario == success || $scenario == slow ]]; then
    median=20.0; if [[ $scenario == slow ]]; then median=25000.0; fi
    [[ $result == 0 && $(grep -cx me "$fixture/calls") == 10 ]]
    grep -Fq "Who am I latency after deployment (10 anonymous calls, reported only): median $median ms." "$GITHUB_STEP_SUMMARY"
  elif [[ $scenario == wrong-email || $scenario == missing-page ]]; then
    [[ $result != 0 ]]
    grep -Fq '[public pages] GET /api/account-deletion must' "$fixture/log"
  else
    [[ $result != 0 && $(grep -cx me "$fixture/calls") == 1 ]]
    grep -Fq '[anonymous account calls] Anonymous GET /api/me call 1' "$fixture/log"
  fi
  echo "Passed: deployed anonymous account calls ($scenario)"
done
