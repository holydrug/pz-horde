#!/bin/bash
# Build pz-horde.jar from source (requires JDK 25+ and your local Project Zomboid jar).
# Usage:
#   PZ_JAR="/path/to/ProjectZomboid/projectzomboid.jar" ./build.sh full sched,render,anim,perf
#   PZ_JAR="/path/to/ProjectZomboid/projectzomboid.jar" ./build.sh safe sched,anim,perf
set -e
H="$(cd "$(dirname "$0")" && pwd)"
J="${JAVA_HOME:+$JAVA_HOME/bin/}"
PZ="${PZ_JAR:?Set PZ_JAR=/path/to/projectzomboid.jar (or packed pz.jar from your PZ install)}"
[ $# -ge 1 ] || { echo "Usage: $0 <outdir> <modules: sched,render,anim,perf>"; exit 1; }
cd "$H"
D="build/$1"
M="${2:-sched,render,anim,perf}"
M="$(echo "$M" | tr ',' '\n' | grep -v '^core$' | paste -sd, || true)"
ALL="core${M:+,$M}"
T="build/stub/tool"
mkdir -p "$T" "$D"
exec 9>build/stub/.lock; flock 9
if [ ! -f "$T/ok" ] || [ -n "$(find src/core/tool src/core/java -newer "$T/ok" -name '*.java' | head -1)" ] || [ ! -f build/stub/pz-open.jar ]; then
  rm -rf "$T/c"; mkdir -p "$T/c"; S="src/core"
  "${J}javac" -nowarn -proc:none -Xlint:none -d "$T/c" "$S"/java/pzhorde/core/{Patcher,Patches,Module,Agent,Log,Switch,Err,Flag}.java "$S/tool/Tool.java"
  if [ ! -f build/stub/pz-open.jar ]; then
    cp -f "$PZ" build/stub/pz.jar
    "${J}java" -Xmx1g -cp "$T/c" pzhorde.core.Tool stub build/stub/pz.jar build/stub/tmp.jar
    mv build/stub/tmp.jar build/stub/pz-open.jar
  fi
  touch "$T/ok"
fi
flock -u 9
rm -rf "$D/classes"; mkdir -p "$D/classes"
F=()
for m in ${ALL//,/ }; do
  [ -d "src/$m/java" ] || { echo "Unknown module: $m"; exit 1; }
  while read -r f; do F+=("$f"); done < <(find "src/$m/java" -name '*.java')
done
"${J}javac" -g -nowarn -proc:none -Xlint:none -Xmaxerrs 40 --add-modules jdk.incubator.vector -cp build/stub/pz-open.jar -d "$D/classes" "${F[@]}" 2> >(grep -v 'incubator' >&2)
for m in ${ALL//,/ }; do [ -d "src/$m/res" ] && cp -r "src/$m/res/." "$D/classes/"; done; true
"${J}java" -Xmx1g -cp "$T/c:$D/classes:build/stub/pz-open.jar" pzhorde.core.Tool finish "$D/classes" build/stub/pz.jar "$ALL"
printf '%s-%s\n' "$1" "$(date +%Y%m%d-%H%M)" > "$D/classes/horde/version"
printf 'Premain-Class: pzhorde.core.Agent\nAgent-Class: pzhorde.core.Agent\nCan-Redefine-Classes: true\nCan-Retransform-Classes: true\n' > "$D/mf"
"${J}jar" cfm "$D/tmp.jar" "$D/mf" -C "$D/classes" .
mv "$D/tmp.jar" "$D/pz-horde.jar"
echo "Built: $H/$D/pz-horde.jar"
