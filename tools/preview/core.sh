#!/usr/bin/env bash
# Core tests and effect preview without Android SDK or network: uses the Kotlin compiler bundled with Gradle.
#   tools/preview/core.sh test
#   tools/preview/core.sh look <photo.png> [low|mid|high]   -> build/preview/sheet.png (9:16 photo; needs playwright)
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"; unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS || true
L=$(dirname "$(readlink -f "$(command -v gradle)")")/../lib; O=build/preview; P=tools/preview; mkdir -p $O/cls $O/j
STD=$(ls $L/kotlin-stdlib-[0-9]*.jar); CP=$(ls $L/kotlin-*.jar $L/kotlinx-coroutines*.jar $L/annotations*.jar $L/trove4j*.jar 2>/dev/null | tr '\n' ':')
javac -d $O/j $P/stubj/org/junit/Assert.java
java -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -nowarn -no-stdlib -no-reflect -cp "$STD:$O/j" -d $O/cls app/src/main/java/com/trackin/app/core app/src/test/java $P/stub
RUN="java -cp $O/cls:$STD:$O/j"
case "${1:-test}" in
  test) $RUN RunKt ;;
  look) $RUN DumpKt $O/shots.json; python3 $P/render.py "$2" $O/shots 540 "${3:-high}"; python3 tools/contact_sheet.py $O/shots/*.png --cols 6 --out $O/sheet.png ;;
esac
