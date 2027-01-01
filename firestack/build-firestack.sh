#!/bin/sh
# Copyright 2026 hidefbi
# Builds the firestack AAR from the pinned commit in SOURCES.
# Output: $FS_OUT/firestack.aar
set -eu

HERE=$(cd "$(dirname "$0")" && pwd)
. "$HERE/SOURCES"

WORK=${FS_WORK:-$HERE/build}
OUT=${FS_OUT:-$HERE/out}

[ -n "${ANDROID_NDK_HOME:-}" ] || { echo "ANDROID_NDK_HOME is not set" >&2; exit 1; }
[ -n "${ANDROID_HOME:-}" ] || { echo "ANDROID_HOME is not set" >&2; exit 1; }
NDK_HAVE=$(sed -n 's/^Pkg.Revision = //p' "$ANDROID_NDK_HOME/source.properties" 2>/dev/null || true)
[ "$NDK_HAVE" = "$NDK_VERSION" ] || { echo "need ndk $NDK_VERSION, found ${NDK_HAVE:-none}" >&2; exit 1; }

export GOTOOLCHAIN=local
command -v go >/dev/null 2>&1 || { echo "go is not on PATH, need go$GO_VERSION" >&2; exit 1; }
HAVE=$(cd "$HERE" && go env GOVERSION)
case "$HAVE" in
    "go$GO_VERSION"|go1.27.[5-9]) ;;
    *) echo "need go$GO_VERSION or a later 1.27 patch release, found $HAVE" >&2; exit 1 ;;
esac

sha256_of() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" | cut -d' ' -f1
    else
        shasum -a 256 "$1" | cut -d' ' -f1
    fi
}

marker=$WORK/.firestack-$FIRESTACK_SHA256.done
if [ -f "$marker" ] && [ -f "$OUT/firestack.aar" ]; then
    echo "firestack: cached"
    exit 0
fi

tarball=$WORK/dl/firestack-$FIRESTACK_COMMIT.tar.gz
src=$WORK/src
mkdir -p "$WORK/dl" "$OUT"
[ -f "$tarball" ] || curl -fsSL -o "$tarball" "$FIRESTACK_URL"
if [ "$(sha256_of "$tarball")" != "$FIRESTACK_SHA256" ]; then
    rm -f "$tarball"
    echo "firestack: sha256 mismatch" >&2
    exit 1
fi
rm -rf "$src"
mkdir -p "$src"
tar -xzf "$tarball" -C "$src" --strip-components=1

cd "$src"
export GOBIN="$src/bin"
mkdir -p "$GOBIN"
# the tarball has no .git, so the commit id is passed in for the Makefile
make COMMIT_ID="$(echo "$FIRESTACK_COMMIT" | cut -c1-7)" intra
cp build/intra/tun2socks.aar "$OUT/firestack.aar"
touch "$marker"
echo "built $OUT/firestack.aar"
