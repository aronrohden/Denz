#!/usr/bin/env bash
set -euo pipefail

work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
mkdir -p "$work/bin" "$work/backend/scripts" "$work/backend/openapi"
cp backend/scripts/check-openapi.sh "$work/backend/scripts/"
cp backend/.spectral.yaml "$work/backend/"
cp backend/openapi/denz-api.json "$work/original.json"
workflow=.github/workflows/backend.yml
grep -Fq 'types: [opened, synchronize, reopened, labeled, unlabeled]' "$workflow"
if grep -Eq '^[[:space:]]*(continue-on-error|paths|paths-ignore):' "$workflow"; then
  echo 'The contract gate must run on every PR and propagate failures.' >&2
  exit 1
fi
sed -n '/^      - name: Check for contract drift, lint and breaking changes$/,/^      - name:/p' "$workflow" |
  sed -n '/^        run: |$/,$s/^          //p' > "$work/check.sh"
sed -n '/^  backend-contract:$/,$p' "$workflow" > "$work/gate.yml"
grep -Fxq '    needs: backend-contract-compare' "$work/gate.yml"
grep -Fxq '    if: always()' "$work/gate.yml"
grep -Fxq '      pull-requests: read # reads the current PR labels for the breaking-change gate' "$work/gate.yml"
grep -Fxq "        if: success() && needs.backend-contract-compare.outputs.breaking == 'true'" "$work/gate.yml"
grep -Fxq "          LABEL_TOKEN: \${{ github.token }}" "$work/gate.yml"
if grep -Eq '^[[:space:]]*(- )?uses:' "$work/gate.yml"; then
  echo 'The label-read job must not check out or run PR code.' >&2
  exit 1
fi
sed -n '/^      - name: Require a verified contract comparison$/,/^      - name:/p' "$work/gate.yml" |
  sed -n '/^        run: |$/,$s/^          //p' > "$work/guard.sh"
sed -n '/^      - name: Verify the current PR label for listed breaking changes$/,$p' "$work/gate.yml" |
  sed -n '/^        run: |$/,$s/^          //p' > "$work/label.sh"
# Simulate Git tree reads without creating any Git objects. Use real Git for the drift diff.
export REAL_GIT; REAL_GIT=$(command -v git)
export REAL_OASDIFF; REAL_OASDIFF=$(command -v oasdiff)
export TREE; TREE=$(printf '%064d' 1)
cat > "$work/bin/git" <<'MOCK'
#!/bin/bash
set -eu
case "$1" in
  rev-parse)
    : > "$RUNNER_TEMP/baseline-called"
    [[ $# == 4 && "$2" == --verify && "$3" == --end-of-options &&
       "$4" == "${EXPECTED_BASELINE}^{commit}^{tree}" ]] || exit 97
    [[ "$CASE" != bad-ref ]] || exit 128
    echo "$TREE" ;;
  ls-tree)
    [[ $# == 4 && "$2" == "$TREE" && "$3" == -- && "$4" == backend/openapi/denz-api.json ]] || exit 97
    case "$CASE" in
      missing*) exit 0 ;;
      tree-error) exit 128 ;;
      symlink) printf '120000 blob %s\tbackend/openapi/denz-api.json\n' "$TREE" ;;
      *) printf '100644 blob %s\tbackend/openapi/denz-api.json\n' "$TREE" ;;
    esac ;;
  cat-file)
    [[ $# == 3 && "$2" == blob && "$3" == "$TREE:backend/openapi/denz-api.json" ]] || exit 97
    [[ "$CASE" != blob-error ]] || exit 128
    cat "$RUNNER_TEMP/base.json" ;;
  --no-pager)
    [[ $# == 6 && "$2" == diff && "$3" == --no-index && "$4" == -- &&
       "$5" == backend/openapi/denz-api.json && "$6" == "$RUNNER_TEMP/denz-api.json" ]] || exit 97
    exec "$REAL_GIT" "$@" ;;
  *) exit 97 ;;
esac
MOCK
cat > "$work/bin/oasdiff" <<'MOCK'
#!/bin/bash
set -eu
: > "$RUNNER_TEMP/comparison-called"
case "$CASE" in
  missing*) echo 'Unexpected comparison invocation' >&2; exit 2 ;;
  comparison-error) echo 'Synthetic comparison error' >&2; exit 102 ;;
  invalid-report) echo '[]'; exit 1 ;;
  *) exec "$REAL_OASDIFF" "$@" ;;
esac
MOCK
cat > "$work/bin/curl" <<'MOCK'
#!/bin/bash
set -eu
: > "$RUNNER_TEMP/curl-called"
expected=(--disable --silent --noproxy '*' --proto '=https' --connect-timeout 5 --max-time 15
  --max-filesize 1048576 --header @- --header 'Accept: application/vnd.github+json'
  --header 'X-GitHub-Api-Version: 2022-11-28' --header 'Cache-Control: no-cache' --output)
for arg in "${expected[@]}"; do
  [[ "$1" == "$arg" ]] || exit 97
  shift
done
[[ $# == 4 && -f "$1" && "$2" == --write-out && "$3" == '%{http_code}' &&
   "$4" == 'https://api.github.com/repos/aronrohden/Denz/pulls/42' ]] || exit 97
[[ ! -v LABEL_TOKEN && ! -v label_token ]] || exit 97
IFS= read -r authorization
[[ "$authorization" == 'Authorization: Bearer fixture-label-token' ]] || exit 97
if IFS= read -r extra; then exit 97; fi
: > "$RUNNER_TEMP/curl-verified"
if [[ ${LOOKUP_ERROR:-} == transport ]]; then
  echo 'fixture-private-transport-error' >&2
  exit 28
fi
cat "$RUNNER_TEMP/label-response.json" > "$1"
printf '%s' "${LOOKUP_STATUS:-200}"
MOCK
chmod +x "$work/bin/"*
cd "$work"
export PATH="$PWD/bin:$PATH" RUNNER_TEMP="$PWD" GITHUB_EVENT_PATH="$PWD/event.json"
[[ $(command -v curl) == "$PWD/bin/curl" ]]
export PR_BASE_SHA GITHUB_SHA
PR_BASE_SHA=$(printf '%064d' 2)
GITHUB_SHA=$(printf '%064d' 3)
contract=backend/openapi/denz-api.json

run_case() {
  local name=$1 expected=$2 proof=$3 verdict=${4:-false} event=${5:-pull_request} base=${6:-main}
  local baseline="$PR_BASE_SHA" result=0
  if [[ "$base" != main ]]; then baseline=refs/remotes/origin/main; fi
  if [[ "$event" == push ]]; then baseline="$GITHUB_SHA"; fi
  : > comparison-output
  CASE="$name" EXPECTED_BASELINE="$baseline" GITHUB_EVENT_NAME="$event" GITHUB_BASE_REF="$base" GITHUB_OUTPUT="$PWD/comparison-output" \
    bash -eo pipefail check.sh > log 2>&1 || result=$?
  if [[ "$result" != "$expected" ]] || { [[ -n "$proof" ]] && ! grep -Fq "$proof" log; }; then
    cat log >&2
    echo "Unexpected contract verdict: $name (exit $result; expected $expected)." >&2
    exit 1
  fi
  if [[ "$expected" == 0 ]]; then
    [[ $(cat comparison-output) == "breaking=$verdict" ]]
    BREAKING="$verdict" COMPARISON_RESULT=success bash -eo pipefail guard.sh
  else
    [[ ! -s comparison-output ]]
    reject_comparison failure ''
  fi
  echo "Passed: $name (comparison exit $result)"
}

reject_comparison() {
  if COMPARISON_RESULT="$1" BREAKING="$2" bash -eo pipefail guard.sh > guard.log 2>&1; then
    echo 'Unverified comparison passed the contract gate.' >&2
    exit 1
  fi
  grep -Fq 'OpenAPI comparison did not produce a verified result.' guard.log
}

reject_comparison failure true
reject_comparison cancelled true
reject_comparison skipped false
reject_comparison success ''
reject_comparison success invalid
echo 'Passed: unsuccessful comparisons and missing or invalid verdicts block authorization'

cp original.json base.json
cp original.json "$contract"
cp original.json denz-api.json
run_case clean 0 '[]'
run_case clean-other-base 0 '[]' false pull_request topic
run_case clean-push 0 '[]' false push
run_case missing 0 'this is the first contract'
run_case bad-ref 128 ''
run_case tree-error 128 ''
run_case blob-error 128 ''
run_case symlink 1 'not a regular Git file'
echo '{}' > base.json
run_case bad-baseline 1 'not an OpenAPI description'
cp original.json base.json
run_case comparison-error 102 'label cannot override a tooling failure'
run_case invalid-report 1 'invalid comparison report'
jq '.paths["/api/health"].get.responses["200"].content["application/json"].schema["$ref"] = "#/components/schemas/absent"' \
  original.json > base.json
run_case unresolved-baseline 102 'label cannot override a tooling failure'
cp original.json base.json
rm denz-api.json
run_case generation-missing 1 'Missing the committed or generated OpenAPI file'
jq '.info.title = "Synthetic drift"' original.json > denz-api.json
run_case missing-with-drift 1 '+    "title": "Synthetic drift"'

# Simulate an endpoint change in the generated description only, with a valid main baseline.
rm -f baseline-called comparison-called
jq '.paths["/api/health-renamed"] = .paths["/api/health"] | del(.paths["/api/health"])' original.json > denz-api.json
run_case endpoint-drift 1 'OpenAPI is out of date.'
grep -Fxq -- '-    "/api/health": {' log
grep -Fxq -- '+    "/api/health-renamed": {' log
cmp -s original.json "$contract"
cmp -s original.json base.json
[[ ! -e baseline-called && ! -e comparison-called && ! -e curl-called ]]

jq 'del(.paths["/api/health"].get.responses["503"].description)' original.json > "$contract"
cp "$contract" denz-api.json
run_case missing-with-lint 1 'operation-response-description'
grep -Fq 'paths./api/health.get.responses[503]' log
jq '.paths["/api/replacement"] = .paths["/api/health"] | del(.paths["/api/health"])' original.json > "$contract"
cp "$contract" denz-api.json
run_case breaking-path 0 'api-path-removed-without-deprecation' true
jq '.components.schemas.healthResponse |= (del(.properties.storage) | .required -= ["storage"])' original.json > "$contract"
cp "$contract" denz-api.json
run_case breaking-field 0 'response-required-property-removed' true

# The authorization step is reached only after a successful, listed breaking comparison.
[[ $(cat comparison-output) == 'breaking=true' ]]
export GITHUB_EVENT_NAME=pull_request GITHUB_REPOSITORY=aronrohden/Denz GITHUB_REPOSITORY_ID=1496371755
export PR_NUMBER=42 LABEL_TOKEN=fixture-label-token
write_label_response() {
  jq -n --argjson labels "$1" '{number:42,base:{repo:{full_name:"aronrohden/Denz",id:1496371755}},labels:$labels,
    body:"fixture-private-response"}' > label-response.json
}

label_case() {
  local name=$1 expected=$2 proof=$3 expect_lookup=${4:-yes} result=0
  rm -f curl-called curl-verified
  bash -eo pipefail label.sh > label.log 2>&1 || result=$?
  if grep -Eq 'fixture-label-token|fixture-private-' label.log; then
    echo "Credential or private lookup data reached the log: $name." >&2
    exit 1
  fi
  if [[ "$result" != "$expected" ]] || ! grep -Fq "$proof" label.log; then
    cat label.log >&2
    echo "Unexpected label verdict: $name (exit $result; expected $expected)." >&2
    exit 1
  fi
  if [[ "$expect_lookup" == yes ]]; then
    [[ -f curl-called && -f curl-verified ]]
  else
    [[ ! -e curl-called ]]
  fi
  echo "Passed: $name (authorization exit $result)"
}

required='requires the current api-breaking-change PR label'
accepted='accepted by the current api-breaking-change PR label'
invalid='Invalid PR label evidence'
lookup_failed='PR label lookup failed'
identity='Unverified PR identity'
printf '%s\n' '{"action":"labeled","pull_request":{"number":42,"labels":[{"name":"api-breaking-change"}]}}' > "$GITHUB_EVENT_PATH"
write_label_response '[]'
label_case old-labeled-rerun-after-removal 1 "$required"
printf '%s\n' '{"action":"unlabeled","pull_request":{"number":42,"labels":[]}}' > "$GITHUB_EVENT_PATH"
write_label_response '[{"name":"api-breaking-change"}]'
label_case old-unlabeled-rerun-after-addition 0 "$accepted"
LOOKUP_ERROR=transport label_case lookup-transport-failure 1 "$lookup_failed"
LOOKUP_STATUS=403 label_case lookup-denied 1 "$lookup_failed"
LOOKUP_STATUS=404 label_case lookup-not-found 1 "$lookup_failed"
LOOKUP_STATUS=302 label_case lookup-redirect 1 "$lookup_failed"
GITHUB_REPOSITORY=other/Denz label_case unauthorized-repository 1 "$identity" no
GITHUB_REPOSITORY_ID=1496371756 label_case unauthorized-repository-id 1 "$identity" no
GITHUB_EVENT_NAME=push label_case push-cannot-authorize 1 "$identity" no
PR_NUMBER=0 label_case nonpositive-pr-number 1 "$identity" no
PR_NUMBER='42?other=1' label_case malformed-pr-number 1 "$identity" no
LABEL_TOKEN='' label_case missing-token 1 "$identity" no
write_label_response '[{"name":"api-breaking-change-extra"}]'
label_case similarly-named-label 1 "$required"
write_label_response null
label_case invalid-label-set 1 "$invalid"
write_label_response '[{"name":"api-breaking-change"},{"name":42}]'
label_case invalid-label-entry 1 "$invalid"
write_label_response '[{"name":"api-breaking-change"},{"name":""}]'
label_case empty-label-name 1 "$invalid"
write_label_response '[{"name":"api-breaking-change"}]'
jq '.number = 43' label-response.json > modified.json
mv modified.json label-response.json
label_case wrong-response-pr 1 "$invalid"
write_label_response '[{"name":"api-breaking-change"}]'
jq '.base.repo.full_name = "other/Denz"' label-response.json > modified.json
mv modified.json label-response.json
label_case wrong-response-repository 1 "$invalid"
write_label_response '[{"name":"api-breaking-change"}]'
jq '.base.repo.id = 1496371756' label-response.json > modified.json
mv modified.json label-response.json
label_case wrong-response-repository-id 1 "$invalid"
write_label_response '[{"name":"api-breaking-change"}]'
printf '%s\n' '{}' >> label-response.json
label_case multiple-response-objects 1 "$invalid"
printf '%s\n' '{"fixture-private-response":' > label-response.json
label_case malformed-response-json 1 "$invalid"
