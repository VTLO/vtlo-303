#!/usr/bin/env bash
# Builds the Linux packages for VTLoopz: a portable tar.gz (app + trimmed Java runtime) and a .deb with a menu entry.
# Needs a JDK 17+ with jpackage, plus fakeroot and dpkg-deb for the .deb.
#   loopz-desktop/packaging/build-linux.sh [output-dir]
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../.." && pwd)"
out="${1:-$root/loopz-desktop/build/linux}"
work="$out/work"
rm -rf "$work" && mkdir -p "$work"

(cd "$root" && ./gradlew --no-daemon -q -PdesktopOnly :loopz-desktop:installDist)
common=(--name VTLoopz --app-version 1.0.0 --vendor VTLO
  --description "VTLoopz: a virtual DJ booth with two decks, vinyl feel, auto sync, effects and a mastering suite"
  --icon "$here/vtloopz.png"
  --input "$root/loopz-desktop/build/install/vtloopz/lib" --main-jar loopz-desktop.jar
  --main-class com.vtlo.loopz.desktop.MainKt --java-options -Xmx2g --add-modules java.base,java.desktop,java.logging,java.prefs,java.management,jdk.unsupported)

jpackage --type app-image "${common[@]}" --dest "$work"
cp "$here/README-linux.txt" "$work/VTLoopz/README.txt"
(cd "$work" && tar -czf "$out/VTLoopz-linux-x64.tar.gz" "VTLoopz")
echo "$out/VTLoopz-linux-x64.tar.gz"

if command -v fakeroot >/dev/null && command -v dpkg-deb >/dev/null; then
  jpackage --type deb "${common[@]}" --dest "$out" \
    --linux-package-name vtloopz --linux-app-category sound --linux-menu-group "AudioVideo;Audio" \
    --linux-shortcut --linux-deb-maintainer "VTLO <noreply@vtlo.invalid>"
  ls "$out"/vtloopz_*.deb
fi
