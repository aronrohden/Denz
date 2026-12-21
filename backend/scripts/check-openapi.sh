#!/usr/bin/env bash
set -euo pipefail

generated=${1:?Pass the generated OpenAPI file.}
baseline_ref=${2:?Pass the Git revision of the main baseline.}
verdict=${3:?Pass the comparison verdict file.}
contract=backend/openapi/denz-api.json

if [[ ! -f "$contract" || ! -f "$generated" ]]; then
  echo "Missing the committed or generated OpenAPI file." >&2
  exit 1
fi
if ! cmp -s -- "$contract" "$generated"; then
  git --no-pager diff --no-index -- "$contract" "$generated" || true
  echo "OpenAPI is out of date. Run backend/scripts/update-openapi.ps1 and commit the result." >&2
  exit 1
fi
spectral lint --ruleset backend/.spectral.yaml --fail-severity warn "$contract"

baseline_tree=$(git rev-parse --verify --end-of-options "$baseline_ref^{commit}^{tree}")
baseline_entry=$(git ls-tree "$baseline_tree" -- "$contract")
if [[ -z "$baseline_entry" ]]; then
  echo "No OpenAPI file in the baseline tree; this is the first contract."
  printf 'false\n' > "$verdict"
  exit 0
fi
if [[ "$baseline_entry" != "100644 blob "* && "$baseline_entry" != "100755 blob "* ]]; then
  echo "The OpenAPI baseline is not a regular Git file." >&2
  exit 1
fi

comparison_dir=$(mktemp -d)
trap 'rm -rf -- "$comparison_dir"' EXIT
git cat-file blob "$baseline_tree:$contract" > "$comparison_dir/base.json"
cp -- "$generated" "$comparison_dir/revision.json"
if ! jq -es 'length == 1 and (.[0] | type == "object" and
  (.openapi | type == "string" and test("^3\\.[01]\\.[0-9]+$")) and
  (.info | type == "object" and (.title | type == "string") and (.version | type == "string")) and
  (.paths | type == "object"))' "$comparison_dir/base.json" > /dev/null; then
  echo 'The baseline is not an OpenAPI description.' >&2
  exit 1
fi

diff_status=0
# Run in a clean directory so the tool can't pick up an implicit repository config.
(
  cd "$comparison_dir" || exit 2
  unset OASDIFF_CONFIG
  oasdiff breaking --allow-external-refs=false --fail-on WARN --format json base.json revision.json
) > "$comparison_dir/report.json" || diff_status=$?
if [[ "$diff_status" == 0 || "$diff_status" == 1 ]]; then
  if ! jq -es --argjson status "$diff_status" 'length == 1 and (.[0] | type == "array" and
    all(.[]; type == "object" and (.id | type == "string") and (.text | type == "string")) and
    (if $status == 1 then length > 0 else length == 0 end))' "$comparison_dir/report.json" > /dev/null; then
    echo 'oasdiff returned an invalid comparison report.' >&2
    exit 1
  fi
  cat "$comparison_dir/report.json"
fi
case "$diff_status" in
  0) printf 'false\n' > "$verdict" ;;
  1) printf 'true\n' > "$verdict" ;;
  *)
    echo "oasdiff failed (exit $diff_status); the PR label cannot override a tooling failure." >&2
    exit "$diff_status"
    ;;
esac
