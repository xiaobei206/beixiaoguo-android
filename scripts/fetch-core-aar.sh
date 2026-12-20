#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CORE_VERSION="v1.0.1"
AAR_NAME="beixiaoguo-core-android.aar"
NOTICE_NAME="THIRD_PARTY_LICENSES_AND_NOTICES.md"
BASE_URL="https://github.com/xiaobei206/beixiaoguo-core-rust/releases/download/$CORE_VERSION"
CHECKSUMS_PATH="$ROOT/.build/core-notices/SHA256SUMS.txt"

mkdir -p "$ROOT/core-ffi/libs"
mkdir -p "$ROOT/.build/core-notices"
mkdir -p "$ROOT/app-mobile/src/main/assets/licenses"
mkdir -p "$ROOT/app-tv/src/main/assets/licenses"

curl --fail --location --retry 3 --retry-delay 1 \
  "$BASE_URL/SHA256SUMS.txt" \
  --output "$CHECKSUMS_PATH"

get_sha256() {
  local asset="$1"
  local digest
  digest="$(awk -v asset="$asset" '$2 == asset { print $1 }' "$CHECKSUMS_PATH")"
  if [[ ! "$digest" =~ ^[0-9a-f]{64}$ ]]; then
    echo "Missing or invalid SHA-256 for $asset in Core $CORE_VERSION SHA256SUMS.txt." >&2
    exit 1
  fi
  printf '%s\n' "$digest"
}

AAR_SHA256="$(get_sha256 "$AAR_NAME")"
NOTICE_SHA256="$(get_sha256 "$NOTICE_NAME")"

curl --fail --location --retry 3 --retry-delay 1 \
  "$BASE_URL/$AAR_NAME" \
  --output "$ROOT/core-ffi/libs/$AAR_NAME"
printf '%s  %s\n' "$AAR_SHA256" "$ROOT/core-ffi/libs/$AAR_NAME" | sha256sum --check --status || {
  echo "Core AAR SHA-256 mismatch; refusing to build." >&2
  rm -f "$ROOT/core-ffi/libs/$AAR_NAME"
  exit 1
}

curl --fail --location --retry 3 --retry-delay 1 \
  "$BASE_URL/$NOTICE_NAME" \
  --output "$ROOT/.build/core-notices/$NOTICE_NAME"
printf '%s  %s\n' "$NOTICE_SHA256" "$ROOT/.build/core-notices/$NOTICE_NAME" | sha256sum --check --status || {
  echo "Core notice SHA-256 mismatch; refusing to build." >&2
  rm -f "$ROOT/.build/core-notices/$NOTICE_NAME"
  exit 1
}

PROVENANCE="$ROOT/.build/core-build-provenance.txt"
{
  echo "purpose=OFFICIAL_ANDROID_RELEASE"
  echo "core_version=$CORE_VERSION"
  echo "core_source_sha=release-$CORE_VERSION"
  echo "core_android_aar_sha256=$AAR_SHA256"
  echo "core_third_party_notice_sha256=$NOTICE_SHA256"
} > "$PROVENANCE"

for app in app-mobile app-tv; do
  cp "$ROOT/.build/core-notices/$NOTICE_NAME" \
     "$ROOT/$app/src/main/assets/licenses/CORE_THIRD_PARTY_LICENSES_AND_NOTICES.md"
  cp "$PROVENANCE" "$ROOT/$app/src/main/assets/CORE_BUILD_PROVENANCE.txt"
done

echo "Core $CORE_VERSION AAR and notices verified against the release SHA256SUMS.txt."
