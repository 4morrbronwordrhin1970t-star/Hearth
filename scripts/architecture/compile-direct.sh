#!/usr/bin/env bash
# Kotlin/Compose source compilation against Gradle's real Android classpath.
# This does not assemble/package, run Android, or verify native execution.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${JAVA_HOME:?Set JDK 17}"
: "${HEARTH_KOTLIN_TOOLS:?Set Kotlin 2.2.0 portable compiler directory}"
: "${HEARTH_COMPILE_INPUTS:?Run compile-inputs.gradle first}"
out=$(mkdir -p "${1:?output directory}" && cd "$1" && pwd)
t="$HEARTH_KOTLIN_TOOLS"
python3 - "$HEARTH_COMPILE_INPUTS" "$out" <<'PY'
from pathlib import Path
import sys
inputs,out=map(Path,sys.argv[1:])
libs=(inputs/'libraries.txt').read_text().splitlines()
# Gradle-generated BuildConfig class is part of the Java compilation outputs.
libs.extend((inputs/'java-outputs.txt').read_text().splitlines())
plugins=(inputs/'plugins.txt').read_text().splitlines()
assert all(Path(p).exists() for p in libs+plugins), "Prepare the Gradle dependencies and generated resources before compiling"
(out/'classes').mkdir()  # Reject stale class output; choose a new output directory.
args=['-no-stdlib','-no-reflect','-jvm-target','17','-Xallow-unstable-dependencies','-Xbackend-threads=1',
      '-module-name','app_fossQa','-classpath',':'.join(libs)]
args+=['-Xplugin='+p for p in plugins]
args+=['-d',str(out/'classes')]+[str(p.resolve()) for source in ['app/src/main','app/src/foss'] for p in sorted(Path(source).rglob('*.kt'))]
(out/'compiler.args').write_text('\n'.join(args)+'\n')
PY
"$JAVA_HOME/bin/java" -Xmx1750m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=192m -XX:ActiveProcessorCount=2 \
 -cp "$t/compiler.jar:$t/stdlib.jar:$t/coroutines.jar:$t/reflect.jar:$t/daemon.jar:$t/script.jar:$t/annotations.jar" \
 org.jetbrains.kotlin.cli.jvm.K2JVMCompiler @"$out/compiler.args" 2>&1 | tee "$out/compile.log"
