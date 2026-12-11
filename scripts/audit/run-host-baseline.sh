#!/usr/bin/env bash
# Pure JVM policy suite, not Android instrumentation or native inference.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${JAVA_HOME:?set JAVA_HOME to the prepared JDK}"
: "${HEARTH_KOTLIN_TOOLS:?set HEARTH_KOTLIN_TOOLS to portable compiler directory}"
: "${HEARTH_GRADLE_HOME:?set HEARTH_GRADLE_HOME to unpacked Gradle}"
out="${1:?provide output directory outside the source tree}"
mkdir -p "$out"
t="$HEARTH_KOTLIN_TOOLS"; g="$HEARTH_GRADLE_HOME/lib"
cp="$t/stdlib.jar:$t/coroutines.jar:$g/junit-4.13.2.jar:$g/hamcrest-core-1.3.jar"
main=app/src/main/java/com/sal7one/transiber
test=app/src/test/java/com/sal7one/transiber
core=hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core
sources=("$main/ui/"{AppNavigation,SettingsSheetReturn,NavigationSurface}.kt "$main/ui/settings/"{SettingsDestination,SettingsStagePolicy,SettingsDirectory,SettingsRoutes}.kt hearth-core/src/jvmSharedMain/kotlin/com/sal7one/hearth/core/routing/TranslationLanguagePlan.kt "$core/"{PipelineContract,OfflineTranslationRoutes,TextChunks}.kt "$core/workspace/"{WorkspaceDirection,WorkspaceInput}.kt "$core/resources/ResourceBatch.kt" "$test/ui/"{AppNavigationTest,SettingsSheetReturnTest,NavigationSurfaceTest}.kt "$test/settings/"{SettingsDestinationTest,SettingsStagePolicyTest,SettingsDirectoryTest,SettingsRoutesTest}.kt "$test/translation/LanguagePlanCostTest.kt" "$test/translation/"{WorkspaceDirectionTest,WorkspaceInputTest,ResourceBatchTest}.kt)
"$JAVA_HOME/bin/java" -Xmx768m -cp "$t/compiler.jar:$t/stdlib.jar:$t/coroutines.jar:$t/reflect.jar:$t/daemon.jar:$t/script.jar:$t/annotations.jar" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath "$cp" -jvm-target 17 -d "$out/baseline.jar" "${sources[@]}" 2>&1 | tee "$out/compile.log"
"$JAVA_HOME/bin/java" -cp "$out/baseline.jar:$cp" org.junit.runner.JUnitCore \
 com.sal7one.transiber.ui.AppNavigationTest com.sal7one.transiber.ui.SettingsSheetReturnTest com.sal7one.transiber.ui.NavigationSurfaceTest \
 com.sal7one.transiber.settings.SettingsDestinationTest com.sal7one.transiber.settings.SettingsStagePolicyTest com.sal7one.transiber.settings.SettingsDirectoryTest com.sal7one.transiber.settings.SettingsRoutesTest com.sal7one.transiber.translation.LanguagePlanCostTest com.sal7one.transiber.translation.WorkspaceDirectionTest com.sal7one.transiber.translation.WorkspaceInputTest com.sal7one.transiber.translation.ResourceBatchTest 2>&1 | tee "$out/junit.log"
