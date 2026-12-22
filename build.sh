#!/bin/sh
# For developers: compiles the mod against your own copy of the game.
# Usage: sh build.sh <wildermyth.jar> <folder with gdx 1.11.0, lwjgl 3.3.1 and asm 9.7 jars> <output folder>
set -e
cd "$(dirname "$0")"
GAME=$1 LIBS=$2 OUT=$3
CP=$(ls "$LIBS"/*.jar | tr '\n' ':')$GAME
mkdir -p "$OUT/stubs" "$OUT/classes" "$OUT/tests"
J="javac -nowarn -Xlint:-options -encoding UTF-8"
$J --release 8 -cp "$CP" -d "$OUT/stubs" $(find src/stubs -name '*.java')
$J --release 8 -cp "$OUT/stubs:$CP" -d "$OUT/classes" $(find src/main -name '*.java')
$J -source 8 -target 8 -cp "$OUT/classes:$OUT/stubs:$CP" -d "$OUT/tests" $(find src/test -name '*.java')
