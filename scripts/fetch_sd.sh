#!/usr/bin/env sh
# stable-diffusion.cpp'yi (sabit bir surumde) ve ggml alt modulunu indirir.
# Proje kokunden calistir:  sh scripts/fetch_sd.sh
set -eu

SD_REPO="https://github.com/leejet/stable-diffusion.cpp"
SD_COMMIT="af25402b365a0445580db7efb289c9408ddffba3"
DEST="app/src/main/cpp/stable-diffusion.cpp"

if [ -f "$DEST/CMakeLists.txt" ] && [ -f "$DEST/ggml/CMakeLists.txt" ]; then
    echo "stable-diffusion.cpp zaten var, atlaniyor."
    exit 0
fi

rm -rf "$DEST"
mkdir -p "$DEST"
git -C "$DEST" init -q
git -C "$DEST" remote add origin "$SD_REPO"
git -C "$DEST" fetch --depth 1 origin "$SD_COMMIT"
git -C "$DEST" checkout -q FETCH_HEAD
# Yalnizca ggml gerekli; webp/webm/cutlass derlemede kapali.
git -C "$DEST" submodule update --init --depth 1 ggml

echo "Tamam: $DEST"
