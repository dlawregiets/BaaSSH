#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

./gradlew cyclonedxBom
report="$ROOT/build/reports/cyclonedx/bom.json"
if [[ ! -s "$report" ]]; then
  echo "sbom: $report is missing or empty" >&2
  exit 1
fi
cp "$report" "$ROOT/build/reports/baassh-sbom.json"
echo "sbom: wrote build/reports/baassh-sbom.json"
