#!/usr/bin/env bash
# Renders the VTLoopz animations (three.js in headless Chromium, software WebGL) and encodes them to assets/loopz/.
#   tools/loopz-render/make.sh [work-dir]
# Needs node, playwright (PLAYWRIGHT=<path to the playwright module>) and ffmpeg (libx264, libvpx-vp9, libwebp).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
out="$here/../../assets/loopz"
work="${1:-$(mktemp -d)}"
mkdir -p "$out" "$work"
declare -A SIZE=( [banner]="1920 600" [anatomy]="1600 900" [scratch]="1600 900" [bpmsync]="1600 900" [detect]="1600 900" [mixer]="1600 900" [signal]="1600 900" )
declare -A NAME=( [banner]=banner [anatomy]=anatomy [scratch]=scratch [bpmsync]=bpm-sync [detect]=bpm-detect [mixer]=mixer [signal]=signal-path )
for scene in banner anatomy scratch bpmsync detect mixer signal; do
  read -r w h <<<"${SIZE[$scene]}"
  if [ ! -f "$work/$scene/.done" ]; then
    rm -rf "$work/$scene"; node "$here/render.js" "$scene" "$work/$scene" "$w" "$h" | tail -1
    touch "$work/$scene/.done"
  fi
  fps=30; n="${NAME[$scene]}"
  ffmpeg -y -loglevel error -framerate $fps -i "$work/$scene/f%05d.png" -c:v libx264 -preset slow -crf 20 -pix_fmt yuv420p -movflags +faststart "$out/$n.mp4"
  ffmpeg -y -loglevel error -framerate $fps -i "$work/$scene/f%05d.png" -c:v libvpx-vp9 -b:v 0 -crf 33 -deadline good -cpu-used 2 -row-mt 1 -pix_fmt yuv420p "$out/$n.webm"
  pw=960; [ "$scene" = banner ] && pw=1280
  ffmpeg -y -loglevel error -framerate $fps -i "$work/$scene/f%05d.png" -vf "fps=15,scale=$pw:-1:flags=lanczos" -c:v libwebp_anim -lossless 0 -q:v 62 -compression_level 5 -loop 0 "$out/$n.webp"
  ffmpeg -y -loglevel error -ss 3 -i "$out/$n.mp4" -frames:v 1 -vf "scale=1280:-1" "$out/$n-poster.jpg"
  echo "$n done"
done
