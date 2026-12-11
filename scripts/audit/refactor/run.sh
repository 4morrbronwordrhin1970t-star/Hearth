#!/usr/bin/env bash
# Host evidence only: uses real archive/weights, production Kotlin source, Python CT2.
# Android JNI, Android runtime and actual UI are deliberately not claimed.
set -euo pipefail
cd "$(dirname "$0")/../../.."
: "${JAVA_HOME:?Set prepared JDK}"
: "${HEARTH_KOTLIN_TOOLS:?Set portable Kotlin compiler directory}"
: "${HEARTH_GRADLE_HOME:?Set unpacked Gradle directory}"
: "${HEARTH_MODEL_PACKAGES:?Set directory with both pinned Latin archive filenames}"
out=$(mkdir -p "${1:?Provide output directory}" && cd "$1" && pwd)
work=$(mktemp -d "$out/archive-work.XXXXXX")
trap 'rm -rf -- "$work"' EXIT
t="$HEARTH_KOTLIN_TOOLS"; g="$HEARTH_GRADLE_HOME/lib"
cp="$t/stdlib.jar:$t/coroutines.jar:$t/serialization-core.jar:$t/serialization-json.jar:$g/junit-4.13.2.jar:$g/hamcrest-core-1.3.jar"
compiler="$t/compiler.jar:$t/stdlib.jar:$t/coroutines.jar:$t/reflect.jar:$t/daemon.jar:$t/script.jar:$t/annotations.jar"
C=common-jni/src/main/java/com/sal7one/common_jni
core=hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core
test=common-jni/src/test/java/com/sal7one/common_jni/translation
a=scripts/audit/refactor
"$JAVA_HOME/bin/java" -Xmx640m -cp "$compiler" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath "$cp" -jvm-target 17 -d "$out/archive-runtime.jar" "$a/ArchiveRuntimeAudit.kt" "$a/PairPlanningAudit.kt" hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/routing/TranslationLanguagePlan.kt "$C/speech/"{SpeechModels,SpeechTranslation}.kt "$C/translation/"{Ct2Catalog,Ct2RuntimeInput,Ct2TranslationSession,TranslationCatalog,IndexTranslationLanguages,LocalTranslationSession,TranslationAcceleration,JisrDialects,TextTranslationChunks,TranslationTaskSession,EmptyTranslationOutputException}.kt "$C/model/ModelIntegrity.kt" "$core/"{OfflineTranslationRoutes,PipelineContract,Ct2TextTranslation,TextChunks}.kt hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/modules/LocalModuleArchive.kt "$test/Ct2SessionTest.kt" "$test/TranslationTaskSessionTest.kt" 2>&1 | tee "$out/compile.log"
"$JAVA_HOME/bin/java" -Xmx384m -cp "$out/archive-runtime.jar:$cp" com.sal7one.common_jni.translation.ArchiveRuntimeAuditKt "$work" "$HEARTH_MODEL_PACKAGES" | tee "$out/archive-runtime.log"
"$JAVA_HOME/bin/java" -Xmx384m -cp "$out/archive-runtime.jar:$cp" org.junit.runner.JUnitCore com.sal7one.common_jni.translation.Ct2SessionTest com.sal7one.common_jni.translation.TranslationTaskSessionTest | tee "$out/ct2-junit.log"
python3 scripts/translation/ct2/verify-latin-adapter.py "$work/ct2-local-opus-en-latin-int8/src.spm.model" "$work/derived-source.spm" | tee "$out/tokenizer-regression.json"
python3 "$a/verify-installed-latin.py" "$work" "$out/installed-latin-inference.json" | tee "$out/inference.log"
"$JAVA_HOME/bin/java" -cp "$out/archive-runtime.jar:$cp" com.sal7one.transiber.translation.PairPlanningAuditKt | tee "$out/pair-plan-reproduction.log"
sha256sum "$HEARTH_MODEL_PACKAGES/opus-latin-en.zip" "$HEARTH_MODEL_PACKAGES/opus-english-latin.zip" | tee "$out/archive-sha256.log"
