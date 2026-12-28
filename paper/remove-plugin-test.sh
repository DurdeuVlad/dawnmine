#!/bin/bash
# remove-plugin-test.sh <Paper version> <plugin jar> [folder]
# Starts a real Paper server with the plugin, then without it, then with it again. An owner must be able to take
# the plugin away: 1.1.0 left the mine in level.dat, and Paper 1.21.11 refused to start without the plugin.
set -euo pipefail
version=$1
jar=$(realpath "$2")
folder=${3:-$(mktemp -d)}
mkdir -p "$folder/plugins"
cd "$folder"

if [ ! -e paper.jar ]; then
  build=$(curl -fsSL --retry 5 "https://fill.papermc.io/v3/projects/paper/versions/$version/builds/latest")
  curl -fsSL --retry 5 -o paper.jar "$(jq -r '.downloads["server:default"].url' <<< "$build")"
  jq -r '.downloads["server:default"].checksums.sha256 + "  paper.jar"' <<< "$build" | sha256sum -c -
fi
# By running this test you agree to Minecraft's EULA: https://aka.ms/MinecraftEULA
echo eula=true > eula.txt
[ -e server.properties ] || printf 'online-mode=false\nserver-port=%s\nview-distance=4\n' "${PORT:-25565}" > server.properties

start() { # <step>
  local log=$1.log server up=
  mkfifo "$1.in"
  "${JAVA:-java}" -Xmx2G -jar paper.jar --nogui < "$1.in" > "$log" 2>&1 &
  server=$!
  exec 3> "$1.in"
  for _ in $(seq 180); do
    if grep -q 'Done (' "$log"; then up=yes; break; fi
    kill -0 "$server" 2>/dev/null || break
    sleep 1
  done
  echo stop >&3 2>/dev/null || true
  exec 3>&-
  wait "$server" || true
  if [ -z "$up" ]; then
    echo "FAILED: Paper $version did not start, step '$1'"
    tail -40 "$log"
    exit 1
  fi
  echo "ok: Paper $version, $1"
}
trap '' PIPE

cp "$jar" plugins/dawnmine.jar
start with-the-plugin
grep -q 'Enabling DawnmineLite' with-the-plugin.log
mv plugins/dawnmine.jar dawnmine.jar.away
start without-the-plugin
if grep -q 'Enabling DawnmineLite' without-the-plugin.log; then echo "FAILED: the plugin was still there"; exit 1; fi
mv dawnmine.jar.away plugins/dawnmine.jar
start with-the-plugin-again
if grep -E "world is missing|could not be left out" ./*.log; then exit 1; fi
