#!/usr/bin/env bash
# Android ABI용 libphone_internet_core.so 를 빌드해 android/app/src/main/jniLibs 에 넣는다.
#
# 외부 크레이트가 없으므로 cargo 만 있으면 되고, 링커는 Rust에 들어 있는 rust-lld 를 쓴다.
# (NDK의 clang 대신 rust-lld + NDK sysroot 스텁 라이브러리를 사용)
#
# 사용법:
#   ANDROID_NDK_HOME=/path/to/ndk ./build-android.sh
set -euo pipefail

cd "$(dirname "$0")"

NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [[ -z "${NDK}" ]]; then
  for candidate in \
    "${ANDROID_HOME:-}/ndk" \
    "${ANDROID_SDK_ROOT:-}/ndk" \
    "$HOME/Android/Sdk/ndk"; do
    if [[ -d "${candidate}" ]]; then
      NDK="${candidate}/$(ls "${candidate}" | sort -V | tail -1)"
      break
    fi
  done
fi
if [[ -z "${NDK}" || ! -d "${NDK}" ]]; then
  echo "NDK를 찾을 수 없습니다. ANDROID_NDK_HOME 을 지정하세요." >&2
  exit 1
fi

TOOLCHAIN="${NDK}/toolchains/llvm/prebuilt/linux-x86_64"
SYSROOT="${TOOLCHAIN}/sysroot/usr/lib"
CLANG_LIB="${TOOLCHAIN}/lib/clang"
CLANG_VER="$(ls "${CLANG_LIB}" | sort -V | tail -1)"
API=26

OUT="$(cd .. && pwd)/android/app/src/main/jniLibs"
mkdir -p "${OUT}"

build_abi() {
  local target="$1" abi="$2" triple_dir="$3" clang_dir="$4"
  echo "==> ${abi} (${target})"
  RUSTFLAGS="-C linker=rust-lld \
    -C link-arg=-L${CLANG_LIB}/${CLANG_VER}/lib/linux/${clang_dir} \
    -C link-arg=-L${CLANG_LIB}/${CLANG_VER}/lib/linux \
    -C link-arg=-L${SYSROOT}/${triple_dir}/${API} \
    -C link-arg=-L${SYSROOT}/${triple_dir}" \
    cargo build --release --target "${target}"
  mkdir -p "${OUT}/${abi}"
  cp "target/${target}/release/libphone_internet_core.so" "${OUT}/${abi}/libphone_internet_core.so"
  ls -l "${OUT}/${abi}/libphone_internet_core.so"
}

build_abi aarch64-linux-android arm64-v8a aarch64-linux-android aarch64
build_abi armv7-linux-androideabi armeabi-v7a arm-linux-androideabi arm
build_abi x86_64-linux-android x86_64 x86_64-linux-android x86_64

echo "완료: ${OUT}"
