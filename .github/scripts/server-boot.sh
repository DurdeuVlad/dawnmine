#!/usr/bin/env bash
# Starts a real dedicated server from the official installer with the release jar,
# begins a mine, and stops while the mine is being built. This runs the shipped file on
# Minecraft's obfuscated names, which the development runs do not. Then it removes Dawnmine
# and checks that the world still opens.
#
# Usage: server-boot.sh <forge|neoforge> <loader-version> <dawnmine-jar>
set -euo pipefail
LOADER="$1"; VERSION="$2"; JAR="$(realpath "$3")"
MC=1.20.1
WORK="build/boot-${LOADER}-${VERSION}"
rm -rf "$WORK"; mkdir -p "$WORK/mods"; cd "$WORK"

if [ "$LOADER" = forge ]; then
  URL="https://maven.minecraftforge.net/net/minecraftforge/forge/${MC}-${VERSION}/forge-${MC}-${VERSION}-installer.jar"
else
  URL="https://maven.neoforged.net/releases/net/neoforged/forge/${MC}-${VERSION}/forge-${MC}-${VERSION}-installer.jar"
fi
curl -fsSL --retry 4 --max-time 300 -o installer.jar "$URL"
timeout 600 java -jar installer.jar --installServer > installer.log 2>&1 || { tail -50 installer.log; exit 1; }
cp "$JAR" mods/
echo 'eula=true' > eula.txt
echo '-Xmx3G' > user_jvm_args.txt
printf 'online-mode=false\nlevel-seed=12345\nmax-tick-time=-1\n' > server.properties

mkfifo cmd
./run.sh nogui < cmd > server.out 2>&1 &
PID=$!
exec 3>cmd
trap '' PIPE # a crashed server must fail the checks below, not end this script silently
waitfor() { # text, seconds, text that means it will never come
  for _ in $(seq 1 "$2"); do
    grep -qF "$1" server.out && return 0
    if [ -n "${3:-}" ] && grep -qF "$3" server.out; then return 1; fi
    kill -0 $PID 2>/dev/null || return 1
    sleep 1
  done
  return 1
}
if waitfor 'Done (' 480; then
  echo 'dawnmine setup validate' >&3 || true
  echo 'dawnmine setup initialize' >&3 || true
  echo 'execute positioned 0 200 0 summon minecraft:pig run say BOOT_MOB_OK' >&3 || true
  waitfor 'Dawnmine: 10% of the new mine is built' 480 'Setup could not finish' || true
  echo 'dawnmine status' >&3 || true
  sleep 5
  echo 'stop' >&3 || true
fi
exec 3>&-
for _ in $(seq 1 120); do kill -0 $PID 2>/dev/null || break; sleep 1; done
STOPPED=1
if kill -0 $PID 2>/dev/null; then
  STOPPED=0
  pkill -9 -P $PID 2>/dev/null || true
  kill -9 $PID 2>/dev/null || true
fi
wait $PID 2>/dev/null || true

tail -60 server.out
need() { grep -qF "$1" server.out || { echo "FAIL: $2"; exit 1; }; }
need 'Done (' 'the server never finished starting'
need 'Dawnmine loaded' 'Dawnmine did not start'
need 'Dawnmine: 10% of the new mine is built' 'the mine is not being built'
need 'BOOT_MOB_OK' 'no mob could be spawned'
need '[dawnmine] Chunk work finished' 'the chunk work was not finished before stopping'
test $STOPPED = 1 || { echo 'FAIL: the server did not stop within two minutes'; exit 1; }
if grep -E '(ERROR|Exception).*dawnmine|dawnmine.*(ERROR|Exception)' logs/latest.log; then
  echo 'FAIL: errors that name dawnmine in the server log'; exit 1
fi

rm mods/dawnmine-*.jar
(sleep 5; echo stop) | timeout 480 ./run.sh nogui > without.out 2>&1 || true
grep -qF 'Done (' without.out || { tail -60 without.out; echo 'FAIL: the world does not open without Dawnmine'; exit 1; }
echo "PASS: ${LOADER} ${MC}-${VERSION}"
