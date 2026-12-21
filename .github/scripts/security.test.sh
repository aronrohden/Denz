#!/usr/bin/env bash
set -euo pipefail

work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
workflow=.github/workflows/security.yml

dependabot=.github/dependabot.yml
nuget=$(sed -n '/^  - package-ecosystem: nuget$/,/^  - package-ecosystem: /p' "$dependabot")
terraform=$(sed -n '/^  - package-ecosystem: terraform$/,/^  - package-ecosystem: /p' "$dependabot")
terraform_roots=$(sed -n '/^    directories:$/,/^    [a-z]/{ /^      - /p; }' <<< "$terraform")
terraform_allow=$(sed -n '/^    allow:$/,/^    [a-z]/{ /^      /p; }' <<< "$terraform")
if ! grep -Fxq '    directory: /backend' <<< "$nuget" ||
    [[ "$terraform_roots" != $'      - /infra\n      - /infra/bootstrap' ]] ||
    [[ "$terraform_allow" != $'      - dependency-name: "*"\n        update-types: ["version-update:semver-patch"]' ]]; then
  echo 'Dependabot must cover backend NuGet and allow patch version updates for all dependencies in both Terraform roots.' >&2
  exit 1
fi
echo 'Passed: Dependabot covers NuGet and both Terraform roots with patch-only Terraform version updates'

codeql=$(sed -n '/^  codeql:$/,/^  [a-z][a-z-]*:$/p' "$workflow")
init=$(sed -n '/^      - uses: github\/codeql-action\/init@/,/^      - /p' <<< "$codeql")
build=$(sed -n '/^      - name: Restore locked dependencies and build backend$/,/^      - /p' <<< "$codeql")
if ! grep -Fxq '        language: [actions, csharp]' <<< "$codeql" ||
    ! grep -Fxq "          languages: \${{ matrix.language }}" <<< "$init" ||
    ! grep -Fxq "          build-mode: \${{ matrix.language == 'csharp' && 'manual' || 'none' }}" <<< "$init" ||
    ! grep -Fxq "        if: matrix.language == 'csharp'" <<< "$build"; then
  echo 'CodeQL must use a manual locked build for C# and no build for Actions.' >&2
  exit 1
fi
echo 'Passed: CodeQL selects the manual locked build only for C#'

sed -n 's/^          //p' <<< "$build" > "$work/build.sh"
mkdir "$work/bin"
cat > "$work/bin/dotnet" <<'STUB'
#!/bin/bash
set -eu
case "$*" in
  'restore backend --locked-mode --warnaserror') step=restore ;;
  'build backend --no-restore --warnaserror') step=build ;;
  *) exit 66 ;;
esac
echo "$step" >> "$TRACE"
[[ "$step" != "$FAIL_STEP" ]] || exit 65
STUB
chmod +x "$work/bin/dotnet"

for fail_step in none restore build; do
  trace="$work/trace-$fail_step"
  status=0
  PATH="$work/bin:$PATH" TRACE="$trace" FAIL_STEP="$fail_step" bash -eo pipefail "$work/build.sh" || status=$?
  case "$fail_step" in
    none)
      [[ $status == 0 && $(cat "$trace") == $'restore\nbuild' ]]
      echo 'Passed: CodeQL build runs after locked restore'
      ;;
    restore)
      [[ $status == 65 && $(cat "$trace") == restore ]]
      echo 'Passed: failed restore prevents the CodeQL build'
      ;;
    build)
      [[ $status == 65 && $(cat "$trace") == $'restore\nbuild' ]]
      echo 'Passed: failed build propagates from the CodeQL build step'
      ;;
  esac
done

scan=$(sed -n '/^      - name: Scan the repository$/{n;s/^        run: //p;}' "$workflow")
[[ -n "$scan" ]]
mkdir -p "$work/repo/infra/env" "$work/repo/infra/bootstrap"
cp trivy.yaml "$work/repo/"
cp infra/env/dev.tfvars "$work/repo/infra/env/"
(
  cd "$work/repo"
  fixture=infra/bootstrap/extra-storage.tf
  cat > "$fixture" <<'HCL'
resource "azurerm_storage_account" "extra" {
  name                            = "stdenzextraswc"
  resource_group_name             = "rg-denz-dev-swc"
  location                        = "swedencentral"
  account_tier                    = "Standard"
  account_replication_type        = "LRS"
  public_network_access_enabled   = true
  shared_access_key_enabled       = false
  allow_nested_items_to_be_public = false
  default_to_oauth_authentication = true
  https_traffic_only_enabled      = true
  min_tls_version                 = "TLS1_2"

  network_rules {
    default_action = "Deny"
    bypass         = ["AzureServices"]
  }
}
HCL
  bash -eo pipefail -c "$scan" > "$work/clean-scan.log" 2>&1 || { cat "$work/clean-scan.log"; exit 1; }
  echo 'Passed: repository scanner accepts the clean fixture'

  assert_finding() {
    local finding=$1 status=0
    bash -eo pipefail -c "$scan" > "$work/failed-scan.log" 2>&1 || status=$?
    if [[ $status != 1 ]] || ! grep -Fq "$finding" "$work/failed-scan.log" ||
        ! grep -Fq 'azurerm_storage_account.extra' "$work/failed-scan.log"; then
      cat "$work/failed-scan.log"
      exit 1
    fi
  }

  sed -i '/https_traffic_only_enabled/s/true/false/' "$fixture"
  assert_finding 'AZU-0008 (HIGH)'
  echo 'Passed: repository scanner blocks and identifies a high HTTPS misconfiguration'

  sed -i '/https_traffic_only_enabled/s/false/true/; /default_action/s/Deny/Allow/' "$fixture"
  assert_finding 'AZU-0012 (CRITICAL)'
  echo 'Passed: repository scanner blocks and identifies another account with public network access'
)
