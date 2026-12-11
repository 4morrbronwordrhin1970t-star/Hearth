#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
java_home="${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}"
python3 - "$root/vendor" <<'PIN'
import hashlib,json,pathlib,sys
root=pathlib.Path(sys.argv[1])
for name,sha in json.loads((root/'UPSTREAM.json').read_text())['files'].items():
    assert hashlib.sha256((root/name).read_bytes()).hexdigest()==sha,name
PIN
"${CXX:-g++}" -std=c++17 -O2 -fPIC -shared -fvisibility=hidden   -I"$java_home/include" -I"$java_home/include/linux" -I"$root/vendor"   "$root/syntax_jni.cpp" "$root/vendor/udpipe.cpp"   -Wl,--version-script="$root/exports.map" -o "$work/libhearth_udpipe.so"
"$java_home/bin/javac" -d "$work" "$root/tests/UdpipeNative.java"
"$java_home/bin/java" -Djava.library.path="$work" -cp "$work" com.sal7one.common_jni.syntax.UdpipeNative "$@"
