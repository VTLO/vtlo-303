#!/usr/bin/env bash
# Builds the portable Windows zip for VTLoopz from Linux (or WSL): app jars + a Temurin 21 Windows JRE + a small native
# launcher, plus an installer (VTLoopz-Setup-windows-x64.exe) when NSIS is available. Needs curl, unzip, zip and
# mingw-w64 (and nsis for the installer).
#   loopz-desktop/packaging/build-portable.sh [output-dir]
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../.." && pwd)"
out="${1:-$root/loopz-desktop/build/portable}"
work="$out/work"
app="$work/VTLoopz"
rm -rf "$work" && mkdir -p "$app/app"

(cd "$root" && ./gradlew --no-daemon -q -PdesktopOnly :loopz-desktop:installDist)
cp "$root"/loopz-desktop/build/install/vtloopz/lib/*.jar "$app/app/"

jre_zip="$out/temurin-21-jre-windows-x64.zip"
if [ ! -f "$jre_zip" ]; then
  curl -fsSL -o "$jre_zip" "https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jre/hotspot/normal/eclipse"
fi
mkdir -p "$work/jre" && unzip -q "$jre_zip" -d "$work/jre"
mv "$work"/jre/*/ "$app/runtime"

(cd "$here" && x86_64-w64-mingw32-windres launcher.rc -O coff -o "$work/launcher.res")
x86_64-w64-mingw32-gcc -O2 -s -municode -mwindows -o "$app/VTLoopz.exe" "$here/launcher.c" "$work/launcher.res"
cp "$here/README-windows.txt" "$app/README.txt"
(cd "$work" && rm -f "$out/VTLoopz-windows-x64-portable.zip" && zip -qr "$out/VTLoopz-windows-x64-portable.zip" "VTLoopz")
echo "$out/VTLoopz-windows-x64-portable.zip"
if command -v makensis >/dev/null; then
  (cd "$here" && makensis -V2 -DSRC="$work" -DOUT="$out/VTLoopz-Setup-windows-x64.exe" installer.nsi)
  echo "$out/VTLoopz-Setup-windows-x64.exe"
fi
