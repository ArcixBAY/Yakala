#!/usr/bin/env bash
# Windows paketine girecek yt-dlp ve ffmpeg dosyalarını indirir.
set -euo pipefail
cd "$(dirname "$0")/.."
bin=resources/bin
rm -rf "$bin"; mkdir -p "$bin"
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
curl -fsSL -o "$bin/yt-dlp.exe" https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp.exe
curl -fsSL -o "$tmp/sums" https://github.com/yt-dlp/yt-dlp/releases/latest/download/SHA2-256SUMS
(cd "$bin" && grep ' yt-dlp.exe$' "$tmp/sums" | sha256sum -c -)
curl -fsSL -o "$tmp/ff.zip" https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-win64-lgpl-shared.zip
unzip -q -j "$tmp/ff.zip" '*/bin/*' -x '*/ffplay.exe' -d "$bin"
ls -l "$bin"
