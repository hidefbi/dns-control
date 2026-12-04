#!/bin/sh
# Builds obfs4proxy (lyrebird) and the webtunnel client for arm64-v8a.
# Pure Go, no cgo, so no NDK. Sources are pinned in SOURCES.
# Output: $PT_OUT/libobfs4proxy.so and $PT_OUT/libwebtunnel.so
# PT_LYREBIRD_SRC and PT_WEBTUNNEL_SRC can point at existing checkouts (F-Droid srclibs).
set -eu

HERE=$(cd "$(dirname "$0")" && pwd)
. "$HERE/SOURCES"

WORK=${PT_WORK:-$HERE/build}
OUT=${PT_OUT:-$HERE/out/arm64-v8a}
GO=${GO:-go}

command -v "$GO" >/dev/null 2>&1 || { echo "go is not installed" >&2; exit 1; }
echo "using $("$GO" version)"

# fetch_src NAME URL TAG COMMIT [PREFETCHED_DIR]: prints the checked out source dir
fetch_src() {
    name=$1; url=$2; tag=$3; commit=$4; pre=${5:-}
    if [ -n "$pre" ]; then
        dir=$pre
    else
        dir=$WORK/src/$name
        if [ "$(git -C "$dir" rev-parse HEAD 2>/dev/null || true)" != "$commit" ]; then
            rm -rf "$dir"
            mkdir -p "$dir"
            git -C "$dir" init -q
            git -C "$dir" fetch -q --depth 1 "$url" tag "$tag"
            git -C "$dir" -c advice.detachedHead=false checkout -q FETCH_HEAD
        fi
    fi
    got=$(git -C "$dir" rev-parse HEAD)
    [ "$got" = "$commit" ] || { echo "$name: expected $commit, got $got" >&2; exit 1; }
    echo "$dir"
}

build_pt() {
    dir=$1; pkg=$2; bin=$3
    echo "building $bin"
    (
        cd "$dir"
        CGO_ENABLED=0 GOOS=android GOARCH=arm64 GOFLAGS=-mod=readonly \
            "$GO" build -trimpath -buildvcs=false -ldflags='-s -w -buildid=' \
            -o "$OUT/$bin" "$pkg"
    )
    chmod 755 "$OUT/$bin"
}

mkdir -p "$WORK/src" "$OUT"
ly=$(fetch_src lyrebird "$LYREBIRD_URL" "$LYREBIRD_TAG" "$LYREBIRD_COMMIT" "${PT_LYREBIRD_SRC:-}")
wt=$(fetch_src webtunnel "$WEBTUNNEL_URL" "$WEBTUNNEL_TAG" "$WEBTUNNEL_COMMIT" "${PT_WEBTUNNEL_SRC:-}")
build_pt "$ly" ./obfs4proxy libobfs4proxy.so
build_pt "$wt" ./main/client libwebtunnel.so
echo "built $OUT"
