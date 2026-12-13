#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CORE_REPO="https://github.com/xiaobei206/beixiaoguo-core-rust.git"
CORE_REF="fix/catalog-rank-groups-tree-budget-20261212"
CORE_SHA="d620fa71552f673dfcc761b68631672db0c4652f"
CORE_PR_URL="https://github.com/xiaobei206/beixiaoguo-core-rust/pull/17"
CORE_RUN_URL="https://github.com/xiaobei206/beixiaoguo-core-rust/actions/runs/48987795583"
NDK_VERSION="27.2.12479018"
AAR_NAME="beixiaoguo-core-android.aar"

SDK_ROOT="$ANDROID_SDK_ROOT"
if [[ -z "$SDK_ROOT" ]]; then
  SDK_ROOT="$ANDROID_HOME"
fi
if [[ -z "$SDK_ROOT" ]]; then
  echo "ANDROID_SDK_ROOT or ANDROID_HOME is required." >&2
  exit 2
fi
if [[ ! -d "$SDK_ROOT/ndk/$NDK_VERSION" ]]; then
  echo "Pinned Android NDK $NDK_VERSION is missing from $SDK_ROOT." >&2
  exit 2
fi

BUILD_ROOT="$ROOT/.build"
CORE_SOURCE_DIR="$BUILD_ROOT/core-pr17-source"
CORE_PACKAGE_DIR="$BUILD_ROOT/core-pr17-sdk-package"
AAR_DEST="$ROOT/core-ffi/libs/$AAR_NAME"
NOTICE_DEST="$BUILD_ROOT/core-notices/THIRD_PARTY_LICENSES_AND_NOTICES.md"
PROVENANCE="$BUILD_ROOT/core-build-provenance.txt"

mkdir -p "$BUILD_ROOT" "$ROOT/core-ffi/libs" "$BUILD_ROOT/core-notices"
rm -rf -- "$CORE_SOURCE_DIR" "$CORE_PACKAGE_DIR"

echo "Fetching Core PR #17 source at the fixed branch, then verifying its immutable SHA..."
git clone --quiet --depth 1 --branch "$CORE_REF" "$CORE_REPO" "$CORE_SOURCE_DIR"
ACTUAL_CORE_SHA="$(git -C "$CORE_SOURCE_DIR" rev-parse HEAD)"
if [[ "$ACTUAL_CORE_SHA" != "$CORE_SHA" ]]; then
  echo "Core PR branch moved: expected $CORE_SHA, got $ACTUAL_CORE_SHA." >&2
  exit 1
fi

export ANDROID_HOME="$SDK_ROOT"
export ANDROID_SDK_ROOT="$SDK_ROOT"
export ANDROID_NDK_VERSION="$NDK_VERSION"

echo "Building the Android AAR from Core source $CORE_SHA..."
bash "$CORE_SOURCE_DIR/bindings/android/build-aar.sh"

AAR_SOURCE="$CORE_SOURCE_DIR/bindings/android/beixiaoguo-core/build/outputs/aar/beixiaoguo-core-release.aar"
if [[ ! -s "$AAR_SOURCE" ]]; then
  echo "Core Android AAR was not produced." >&2
  exit 1
fi
cp "$AAR_SOURCE" "$AAR_DEST"

# Fail closed if either supported ABI or either JNI/native library is absent.
AAR_ENTRIES="$(jar tf "$AAR_DEST")"
for ABI in arm64-v8a x86_64; do
  for LIB in libcore_ffi.so libbxg_jni.so; do
    if ! grep -Fxq "jni/$ABI/$LIB" <<< "$AAR_ENTRIES"; then
      echo "Core AAR is missing jni/$ABI/$LIB." >&2
      exit 1
    fi
  done
done
grep -Fxq "classes.jar" <<< "$AAR_ENTRIES"

echo "Installing the Core-pinned SPDX 2.3 validator for license/NOTICE generation..."
python3 -m pip install --disable-pip-version-check --no-input \
  --requirement "$CORE_SOURCE_DIR/bindings/scripts/requirements-spdx-validation.txt"

echo "Generating Core license/NOTICE inventory from the same exact source commit..."
(
  cd "$CORE_SOURCE_DIR"
  BXG_PACKAGE_OUTPUT_ROOT="$BUILD_ROOT" \
    bash bindings/scripts/package-headers-docs.sh \
      "candidate-$CORE_SHA" "$CORE_PACKAGE_DIR"
)

python3 - "$CORE_PACKAGE_DIR/release-package-metadata.json" "$CORE_SHA" <<'PY'
import json
import sys
from pathlib import Path

metadata = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
if metadata.get("source_sha") != sys.argv[2]:
    raise SystemExit("Core license/NOTICE metadata is not bound to the pinned source SHA.")
PY

cp "$CORE_PACKAGE_DIR/THIRD_PARTY_LICENSES_AND_NOTICES.md" "$NOTICE_DEST"
NOTICE_SHA256="$(sha256sum "$NOTICE_DEST" | awk '{print $1}')"
AAR_SHA256="$(sha256sum "$AAR_DEST" | awk '{print $1}')"

{
  echo "purpose=ANDROID_DEBUG_TEST_BUILD_ONLY"
  echo "core_repository=$CORE_REPO"
  echo "core_pull_request=17"
  echo "core_pr_url=$CORE_PR_URL"
  echo "core_source_ref=$CORE_REF"
  echo "core_source_sha=$CORE_SHA"
  echo "core_sdk_ci_run=$CORE_RUN_URL"
  echo "core_android_aar_sha256=$AAR_SHA256"
  echo "core_third_party_notice_sha256=$NOTICE_SHA256"
  echo "android_ndk_version=$NDK_VERSION"
  echo "android_abis=arm64-v8a,x86_64"
  echo "core_aar_build_command=bindings/android/build-aar.sh"
  echo "release_workflow_unchanged=true"
  echo "official_android_release_core_pin=v1.0.0"
  echo
  echo "[rustc]"
  rustc --version --verbose
  echo
  echo "[cargo]"
  cargo --version
  echo
  echo "[java]"
  java -version 2>&1
  echo
  echo "[gradle]"
  gradle --version
} > "$PROVENANCE"

for APP in app-mobile app-tv; do
  mkdir -p "$ROOT/$APP/src/main/assets/licenses"
  cp "$NOTICE_DEST" \
    "$ROOT/$APP/src/main/assets/licenses/CORE_THIRD_PARTY_LICENSES_AND_NOTICES.md"
  cp "$PROVENANCE" "$ROOT/$APP/src/main/assets/CORE_BUILD_PROVENANCE.txt"
done

echo "Core PR #17 AAR built and verified."
echo "Core source SHA: $CORE_SHA"
echo "AAR SHA-256: $AAR_SHA256"
echo "NOTICE SHA-256: $NOTICE_SHA256"
echo "Provenance: $PROVENANCE"
