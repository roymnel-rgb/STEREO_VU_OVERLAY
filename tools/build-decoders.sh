#!/usr/bin/env bash
set -euo pipefail

ndk=${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to Android NDK 28.2.13676358}
root=$(cd "$(dirname "$0")/.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
toolchain="$ndk/toolchains/llvm/prebuilt/linux-x86_64"

git clone --quiet --depth 1 --branch v2.15.0 --recurse-submodules --shallow-submodules \
    https://github.com/libsidplayfp/libsidplayfp.git "$work/sid"
git clone --quiet --depth 1 --branch libxmp-4.6.3 \
    https://github.com/libxmp/libxmp.git "$work/xmp"

(cd "$work/sid" && autoreconf -fi)

for abi in arm64-v8a x86_64; do
    case "$abi" in
        arm64-v8a) host=aarch64-linux-android ;;
        x86_64) host=x86_64-linux-android ;;
    esac
    prefix="$work/install-$abi"
    mkdir -p "$work/sid-$abi" "$root/app/src/main/jniLibs/$abi"
    (
        cd "$work/sid-$abi"
        CC="$toolchain/bin/${host}29-clang" CXX="$toolchain/bin/${host}29-clang++" \
        AR="$toolchain/bin/llvm-ar" RANLIB="$toolchain/bin/llvm-ranlib" \
        CFLAGS="-O2 -fPIC" CXXFLAGS="-O2 -fPIC" \
            "$work/sid/configure" --host="$host" --prefix="$prefix" \
                --disable-shared --enable-static --without-gcrypt --without-exsid
        make -j4
        make install
    )
    cmake -S "$work/xmp" -B "$work/xmp-$abi" \
        -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-29 \
        -DCMAKE_BUILD_TYPE=Release -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
        -DBUILD_SHARED=OFF -DBUILD_STATIC=ON -DLIBXMP_DISABLE_DEPACKERS=ON \
        -DCMAKE_INSTALL_PREFIX="$prefix"
    cmake --build "$work/xmp-$abi" --parallel 4
    cmake --install "$work/xmp-$abi"
    "$toolchain/bin/${host}29-clang++" -std=c++17 -O2 -shared -fPIC -static-libstdc++ \
        -I"$prefix/include" "$root/app/src/main/cpp/decoder.cpp" \
        "$prefix/lib/libsidplayfp.a" "$prefix/lib/libxmp.a" -lm \
        -Wl,-z,max-page-size=16384 -o "$root/app/src/main/jniLibs/$abi/libstudio_decoders.so"
done
