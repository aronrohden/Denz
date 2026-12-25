#!/usr/bin/env bash
set -euo pipefail

work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT

test_coldstart() {
  local workflow=.github/workflows/backend-nightly.yml
  local fixture="$work/coldstart"
  local origin=https://fixture.invalid
  mkdir -p "$fixture/bin"

  grep -qx '  backend-coldstart:' "$workflow"
  grep -qx '  contents: read' "$workflow"
  # The probe job alone: the alert job of the property tests uses gh with the automatic token.
  sed -n '/^  backend-coldstart:$/,/^  [a-z]/p' "$workflow" > "$fixture/job"
  if grep -Eq '(^[[:space:]]*(uses|id-token):|secrets\.|(^|[^[:alnum:]_])(az|gh)[[:space:]])' "$fixture/job" ||
    grep -Eq '^[[:space:]]*permissions:' "$fixture/job" || grep -Eq '(^[[:space:]]*id-token:|secrets\.)' "$workflow"; then
    echo 'The nightly health probe must run without signing in.' >&2
    exit 1
  fi
  awk '
    /^      - name: Probe dev health reachability$/ { step = 1; next }
    step && /^      - / { exit }
    step && /^        run: \|$/ { body = 1; next }
    body { sub(/^          /, ""); print }
  ' "$workflow" > "$fixture/step.sh"
  [[ -s $fixture/step.sh ]]

  # Give the extracted step only its transport stand-in.
  cat > "$fixture/bin/curl" <<'MOCK'
#!/bin/bash
set -eu
expected=(--disable --silent --noproxy '*' --proto '=https' --max-time 60 --output /dev/null
  --write-out '%{http_code} %{time_total}' -- 'https://fixture.invalid/api/health')
[[ $# -eq ${#expected[@]} ]]
for argument in "${expected[@]}"; do
  [[ $1 == "$argument" ]]
  shift
done
printf '%s\n' curl >> "$COLDSTART_CALLS"
printf '%s\n' "$COLDSTART_REPLY"
exit "$COLDSTART_TRANSPORT_EXIT"
MOCK
  chmod +x "$fixture/bin/curl"

  check_coldstart_case() {
    local name=$1 url=$2 transport_exit=$3 status=$4 elapsed=$5 failure=$6
    local result=0 expected_calls='' expected_exit=0
    : > "$fixture/calls"
    : > "$fixture/summary"
    env -i PATH="$fixture/bin" DENZ_DEV_API_BASE_URL="$url" GITHUB_STEP_SUMMARY="$fixture/summary" \
      COLDSTART_CALLS="$fixture/calls" COLDSTART_REPLY="$status $elapsed" COLDSTART_TRANSPORT_EXIT="$transport_exit" \
      /bin/bash -eo pipefail "$fixture/step.sh" > "$fixture/log" 2>&1 || result=$?

    if [[ -n $url ]]; then
      expected_calls=curl
      grep -Fxq "GET /api/health total time (s): $elapsed (reachability deadline: 60 s)." "$fixture/summary"
    elif grep -Fq 'GET /api/health total time' "$fixture/summary"; then
      echo 'The missing URL case must not report a measurement.' >&2
      return 1
    fi
    if [[ -n $failure ]]; then
      expected_exit=1
      grep -Fxq "$failure" "$fixture/summary"
      grep -Fxq "::error::$failure" "$fixture/log"
    else
      [[ ! -s $fixture/log ]]
    fi
    if [[ $(cat "$fixture/calls") != "$expected_calls" || $result != "$expected_exit" ]]; then
      echo "Unexpected transport call or exit status for backend-coldstart $name (exit $result)." >&2
      cat "$fixture/log" >&2
      return 1
    fi
    echo "Passed: backend-coldstart $name (exit $result)"
  }

  check_coldstart_case missing-url '' 0 '' '' \
    'Set the repository variable DENZ_DEV_API_BASE_URL before running this probe.'
  check_coldstart_case timeout "$origin" 28 000 60.000001 'Health request timed out at the 60 s reachability deadline.'
  check_coldstart_case transport-error "$origin" 56 200 8.125000 \
    'Health is unreachable: request failed (curl exit 56).'
  check_coldstart_case non-200 "$origin" 0 503 0.250000 'Expected HTTP 200; received HTTP 503.'
  check_coldstart_case fast "$origin" 0 200 0.250000 ''
  check_coldstart_case slow-but-reachable "$origin/api/health" 0 200 45.500000 ''
  check_coldstart_case at-deadline "$origin" 0 200 60.000000 ''
}

test_coldstart
if [[ ${1:-} == --nightly-only ]]; then exit 0; fi

export DOTNET_CLI_TELEMETRY_OPTOUT=1 DOTNET_CLI_UI_LANGUAGE=en-US
unset VSTestTestCaseFilter

# Exercise exactly the commands used by backend-test, including the Bash exit code.
workflow=.github/workflows/backend.yml
sed -n '/^  backend-test:$/,/^  backend-contract:$/p' "$workflow" > "$work/job"
grep -q '^  pull_request:$' "$workflow"
if grep -Eq '^[[:space:]]*(continue-on-error|paths|paths-ignore):' "$workflow"; then
  echo 'The backend test gate must run on every PR and propagate failures.' >&2
  exit 1
fi
restore=$(sed -n 's/^        run: \(dotnet restore backend .*\)$/\1/p' "$work/job")
test_command=$(sed -n 's/^        run: \(dotnet test backend .*\)$/\1/p' "$work/job")
[[ "$restore" == 'dotnet restore backend --locked-mode --warnaserror' ]]
[[ "$test_command" == "dotnet test backend --no-restore --warnaserror --logger 'console;verbosity=normal' -- RunConfiguration.TreatNoTestsAsError=true" ]]
echo 'Passed: backend test command includes the no-tests guard on the same line'

# Simulate only container management. The test runs below use real Azurite.
sed -n '/^        id: azurite$/,/^      - name:/s/^          //p' "$work/job" > "$work/start.sh"
sed -n '/^      - name: Wait for the unsigned Azurite Table response$/,/^      - name:/s/^          //p' "$work/job" > "$work/ready.sh"
stop=$(sed -n 's/^        run: \(docker stop .*\)$/\1/p' "$work/job")
grep -Fq "if: always() && steps.azurite.outputs.container != ''" "$work/job"
grep -Fq "AZURITE_CONTAINER: \${{ steps.azurite.outputs.container }}" "$work/job"
mkdir "$work/bin"
cat > "$work/bin/docker" <<'MOCK'
#!/bin/bash
set -eu
case "$1" in
  run)
    image=mcr.microsoft.com/azure-storage/azurite:3.38.0@sha256:c26024d62bf4a5b88a40968afd217234c00e1fc9a4790dc6105d1ca7979f6eec
    [[ "$*" == "run --detach --rm --publish 127.0.0.1:10002:10002 $image azurite-table --tableHost 0.0.0.0 --inMemoryPersistence --disableTelemetry --silent" ]]
    echo fixture-container
    ;;
  stop)
    [[ "$*" == 'stop --timeout 5 fixture-container' ]]
    : > "$work/stopped"
    ;;
  *) exit 1 ;;
esac
MOCK
cat > "$work/bin/curl" <<'MOCK'
#!/bin/bash
set -eu
[[ "$*" == "--disable --silent --noproxy * --max-time 2 --output /dev/null --write-out %{http_code} %header{server} %header{x-ms-error-code} http://127.0.0.1:10002/devstoreaccount1/Tables" ]]
echo "$REPLY_FIXTURE"
MOCK
printf '#!/bin/bash\nexit 0\n' > "$work/bin/sleep"
chmod +x "$work/bin/"*
# No real Docker or HTTP executable is available to the extracted steps.
export work
mock_step() { PATH="$work/bin" /bin/bash -eo pipefail "$@"; }
GITHUB_OUTPUT="$work/output" mock_step "$work/start.sh"
grep -qx 'container=fixture-container' "$work/output"
REPLY_FIXTURE='403 Azurite-Table/3.38.0 AuthorizationFailure' mock_step "$work/ready.sh"
if REPLY_FIXTURE='403 Other AuthorizationFailure' mock_step "$work/ready.sh" > "$work/denial"; then
  echo 'An unrelated service was accepted as Azurite.' >&2
  exit 1
fi
grep -q 'did not become ready' "$work/denial"
AZURITE_CONTAINER=fixture-container mock_step -c "$stop"
[[ -f "$work/stopped" ]]
echo 'Passed: pinned, loopback-only, in-memory Table service, telemetry off, readiness and cleanup'

for scenario in passing assertion empty; do
  root="$work/$scenario"
  mkdir "$root"
  # Copy only build inputs. Never copy local settings, build output or Git metadata.
  find backend -type d \( -name bin -o -name obj \) -prune -o -type f \
    \( -name '*.cs' -o -name '*.csproj' -o -name '*.slnx' -o -name 'Directory.Build.*' \
       -o -name packages.lock.json -o -name host.json -o -name '*.html' -o -path 'backend/contracts/*' \) -exec cp --parents -t "$root" {} +
  # The user data table test reads the Terraform table definitions.
  cp --parents -t "$root" infra/bootstrap/*.tf
  (
    cd "$root"
    if [[ $scenario == assertion ]]; then
      # Break only the copied implementation. The real routing assertion must catch it.
      sed -i 's/Route = "health"/Route = "wrong-route"/' backend/src/Denz.Api/Health/HealthFunction.cs
    elif [[ $scenario == empty ]]; then
      export VSTestTestCaseFilter='FullyQualifiedName~DenzDeliberatelyAbsentTest'
    fi
    bash -e -c "$restore" > restore.log 2>&1 || { echo "Isolated restore failed: $scenario" >&2; exit 1; }
    result=0
    bash -e -c "$test_command" > test.log 2>&1 || result=$?
    case "$scenario" in
      passing)
        [[ $result == 0 ]]
        grep -Fq 'Passed Denz.Api.Tests.Health.HealthFunctionTests.TriggerIsAnonymousGetAtHealth' test.log
        grep -Fq 'Passed Denz.Api.Tests.Health.TableStorageProbeTests.MissingEntityIsAvailable' test.log
        ;;
      assertion)
        [[ $result != 0 ]]
        grep -Fq 'Failed Denz.Api.Tests.Health.HealthFunctionTests.TriggerIsAnonymousGetAtHealth' test.log
        grep -Fq 'Assert.Equal() Failure' test.log
        grep -Fq 'wrong-route' test.log
        ;;
      empty)
        [[ $result != 0 ]]
        grep -Fq 'No test matches' test.log
        grep -Fq 'DenzDeliberatelyAbsentTest' test.log
        ;;
    esac
    echo "Passed: backend-test $scenario (exit $result)"
  )
done
