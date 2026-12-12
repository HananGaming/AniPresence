#!/usr/bin/env bash
# Cross-compiles the Rust core for Android and copies the resulting shared
# libraries into the app's jniLibs directory so Gradle packages them in the APK.
#
# Requirements:
#   - Rust 1.85+ with the Android targets:
#       rustup target add aarch64-linux-android x86_64-linux-android
#   - Android NDK 28.2.13676358 (ANDROID_NDK_HOME, or the pinned NDK under
#     ANDROID_HOME/ndk)
#   - A committed Cargo.lock (cargo build --locked is intentional)
#
# Usage: rust/build-android.sh
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
JNI_LIBS_DIR="$REPO_ROOT/android/app/src/main/jniLibs"
API_LEVEL="${ANIPRESENCE_MIN_SDK:-26}"
NDK_VERSION="${ANIPRESENCE_NDK_VERSION:-28.2.13676358}"

if ! command -v cargo >/dev/null 2>&1; then
    echo "error: cargo was not found on PATH. Install Rust 1.85 or newer." >&2
    exit 1
fi

# ---- Locate the pinned NDK ----
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [[ -z "$NDK" ]]; then
    SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
    if [[ -n "$SDK" && -d "$SDK/ndk/$NDK_VERSION" ]]; then
        NDK="$SDK/ndk/$NDK_VERSION"
    fi
fi
if [[ -z "$NDK" || ! -d "$NDK" ]]; then
    echo "error: Android NDK $NDK_VERSION not found." >&2
    echo "       Set ANDROID_NDK_HOME or install it under ANDROID_HOME/ndk." >&2
    exit 1
fi

# ---- Locate the NDK toolchain for this host ----
case "$(uname -s)-$(uname -m)" in
    Linux-x86_64) HOST_TAG="linux-x86_64" ;;
    Darwin-x86_64) HOST_TAG="darwin-x86_64" ;;
    Darwin-arm64) HOST_TAG="darwin-x86_64" ;; # NDK ships a darwin-x86_64 toolchain
    *)
        echo "error: unsupported host $(uname -s)-$(uname -m)" >&2
        exit 1
        ;;
esac
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/$HOST_TAG"
if [[ ! -d "$TOOLCHAIN" ]]; then
    echo "error: NDK toolchain not found at $TOOLCHAIN" >&2
    exit 1
fi

# ---- Build each ABI into a staging directory ----
# ABI name : Rust target triple : clang target prefix
ABIS=(
    "arm64-v8a:aarch64-linux-android:aarch64-linux-android"
    "x86_64:x86_64-linux-android:x86_64-linux-android"
)
STAGING_DIR="$(mktemp -d "${TMPDIR:-/tmp}/anipresence-jni.XXXXXX")"
trap 'rm -rf "$STAGING_DIR"' EXIT

for entry in "${ABIS[@]}"; do
    IFS=':' read -r abi triple clang_prefix <<< "$entry"
    linker="$TOOLCHAIN/bin/${clang_prefix}${API_LEVEL}-clang"
    if [[ ! -x "$linker" ]]; then
        echo "error: NDK linker not found: $linker" >&2
        exit 1
    fi

    linker_var="CARGO_TARGET_$(echo "$triple" | tr 'a-z-' 'A-Z_')_LINKER"

    echo "==> building $triple ($abi)"
    # max-page-size=16384 keeps the .so compatible with 16 KB page devices
    # (required for apps targeting Android 15+).
    env "$linker_var=$linker" \
        RUSTFLAGS="${RUSTFLAGS:-} -C link-arg=-Wl,-z,max-page-size=16384" \
        cargo build \
            --manifest-path "$SCRIPT_DIR/Cargo.toml" \
            --locked \
            --release \
            --target "$triple"

    library="$SCRIPT_DIR/target/$triple/release/libanipresence_core.so"
    if [[ ! -f "$library" ]]; then
        echo "error: expected native library was not produced: $library" >&2
        exit 1
    fi
    mkdir -p "$STAGING_DIR/$abi"
    cp "$library" "$STAGING_DIR/$abi/"
done

# Copy only after both builds succeed, avoiding a half-built new native set.
for entry in "${ABIS[@]}"; do
    IFS=':' read -r abi _ _ <<< "$entry"
    mkdir -p "$JNI_LIBS_DIR/$abi"
    cp "$STAGING_DIR/$abi/libanipresence_core.so" "$JNI_LIBS_DIR/$abi/"
    echo "    -> $JNI_LIBS_DIR/$abi/libanipresence_core.so"
done

echo "Done. Native libraries are in $JNI_LIBS_DIR"
