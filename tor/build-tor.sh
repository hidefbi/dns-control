#!/bin/sh
# Builds a static tor daemon for arm64-v8a from the pinned sources in SOURCES.
# Output: $TOR_OUT/libtor.so, packaged like libxray.so.
set -eu

HERE=$(cd "$(dirname "$0")" && pwd)
. "$HERE/SOURCES"

API=23
HOST=aarch64-linux-android
WORK=${TOR_WORK:-$HERE/build}
OUT=${TOR_OUT:-$HERE/out/arm64-v8a}
PREFIX=$WORK/prefix
JOBS=$(getconf _NPROCESSORS_ONLN 2>/dev/null || echo 4)

NDK=${ANDROID_NDK_HOME:-}
[ -n "$NDK" ] || { echo "ANDROID_NDK_HOME is not set" >&2; exit 1; }

case "$(uname -s)" in
    Darwin) HOSTTAG=darwin-x86_64 ;;
    Linux) HOSTTAG=linux-x86_64 ;;
    *) echo "unsupported host: $(uname -s)" >&2; exit 1 ;;
esac

TC=$NDK/toolchains/llvm/prebuilt/$HOSTTAG
[ -d "$TC" ] || { echo "no NDK toolchain at $TC" >&2; exit 1; }

TCC=$TC/bin/${HOST}${API}-clang
export PATH="$TC/bin:$PATH"
export ANDROID_NDK_ROOT="$NDK"
export CFLAGS="-O2 -fPIE -fPIC"
export CPPFLAGS="-I$PREFIX/include"
export LDFLAGS="-pie -L$PREFIX/lib"
export PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig"

sha256_of() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" | cut -d' ' -f1
    else
        shasum -a 256 "$1" | cut -d' ' -f1
    fi
}

fetch_tar() {
    name=$1; url=$2; want=$3
    tarball=$WORK/dl/$(basename "$url")
    dir=$WORK/src/$name
    mkdir -p "$WORK/dl"
    [ -f "$tarball" ] || curl -fsSL -o "$tarball" "$url"
    if [ "$(sha256_of "$tarball")" != "$want" ]; then
        rm -f "$tarball"
        echo "$name: sha256 mismatch" >&2
        exit 1
    fi
    rm -rf "$dir"
    mkdir -p "$dir"
    tar -xzf "$tarball" -C "$dir" --strip-components=1
}

fetch_git() {
    name=$1; url=$2; commit=$3
    dir=$WORK/src/$name
    if [ ! -d "$dir/.git" ]; then
        rm -rf "$dir"
        git clone -q "$url" "$dir"
    fi
    git -C "$dir" reset -q --hard "$commit"
    git -C "$dir" clean -fdxq
    [ "$(git -C "$dir" rev-parse HEAD)" = "$commit" ] || { echo "$name: commit mismatch" >&2; exit 1; }
}

fixlib() {
    if [ -d "$PREFIX/lib64" ] && [ ! -e "$PREFIX/lib" ]; then
        ln -s lib64 "$PREFIX/lib"
    fi
    return 0
}

build_zlib() {
    fetch_tar zlib "$ZLIB_URL" "$ZLIB_SHA256"
    cd "$WORK/src/zlib"
    CHOST=$HOST CC="$TCC" AR="$TC/bin/llvm-ar" RANLIB="$TC/bin/llvm-ranlib" \
        ./configure --prefix="$PREFIX" --static
    make -j"$JOBS" libz.a
    make install
    fixlib
}

build_openssl() {
    fetch_tar openssl "$OPENSSL_URL" "$OPENSSL_SHA256"
    cd "$WORK/src/openssl"
    ./Configure android-arm64 -D__ANDROID_API__=$API no-shared no-tests no-ssl3 no-dtls \
        --prefix="$PREFIX" --openssldir="$PREFIX/ssl" --libdir=lib
    make -j"$JOBS" build_libs
    make install_dev
    fixlib
}

build_libevent() {
    fetch_tar libevent "$LIBEVENT_URL" "$LIBEVENT_SHA256"
    cd "$WORK/src/libevent"
    ./configure --host=$HOST --prefix="$PREFIX" --disable-shared --enable-static \
        --with-pic --disable-samples --disable-libevent-regress --disable-debug-mode \
        --enable-openssl CC="$TCC" AR="$TC/bin/llvm-ar" RANLIB="$TC/bin/llvm-ranlib"
    make -j"$JOBS"
    make install
    fixlib
}

build_tor() {
    fetch_git tor "$TOR_REPO" "$TOR_COMMIT"
    cd "$WORK/src/tor"
    sh autogen.sh
    ./configure --host=$HOST --prefix="$PREFIX" --enable-static-tor \
        --with-libevent-dir="$PREFIX" --with-openssl-dir="$PREFIX" --with-zlib-dir="$PREFIX" \
        --disable-asciidoc --disable-manpage --disable-html-manual --disable-unittests \
        --disable-system-torrc --disable-tool-name-check --disable-module-dirauth \
        --disable-seccomp --disable-systemd --disable-lzma --disable-zstd --disable-libscrypt \
        CC="$TCC" AR="$TC/bin/llvm-ar" RANLIB="$TC/bin/llvm-ranlib" LIBS="-ldl"
    make -j"$JOBS" src/app/tor
    mkdir -p "$OUT"
    cp src/app/tor "$OUT/libtor.so"
    "$TC/bin/llvm-strip" "$OUT/libtor.so"
    chmod 755 "$OUT/libtor.so"
    "$TC/bin/llvm-readelf" -h "$OUT/libtor.so" | grep -q AArch64 || {
        echo "libtor.so is not an arm64 binary" >&2
        exit 1
    }
}

stage() {
    marker=$WORK/.$1-$3.done
    if [ -f "$marker" ]; then
        echo "$1: cached"
        return 0
    fi
    "$2"
    touch "$marker"
}

mkdir -p "$WORK/src" "$PREFIX"
stage zlib build_zlib "$ZLIB_SHA256"
stage openssl build_openssl "$OPENSSL_SHA256"
stage libevent build_libevent "$LIBEVENT_SHA256"
stage tor build_tor "$TOR_COMMIT"
echo "built $OUT/libtor.so"
