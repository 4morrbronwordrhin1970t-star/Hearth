#!/usr/bin/env bash
set -euo pipefail
mkdir -p acceptance
exec > >(tee acceptance/android-test.log) 2>&1
app=$(find app/build/outputs/apk/foss/debug -name '*x86_64*.apk' -print -quit)
test -n "$app"
test_apk=$(find app/build/outputs/apk/androidTest/foss/debug -name '*.apk' -print -quit)
test -n "$test_apk"
provider=$(find examples/offline-extension/android/build/outputs/apk/debug -name '*.apk' -print -quit)
test -n "$provider"
adb install -r "$app"
adb install -r -t "$test_apk"
adb install -r "$provider"
adb install -r acceptance/espeak-android.apk
adb shell settings put secure tts_default_synth com.reecedunn.espeak
adb shell run-as com.sal7one.transiber.debug mkdir -p files/acceptance
for f in opus-latin-en.zip ocr-detector.onnx ocr-latin.onnx ggml-tiny.en-q5_1.bin speech.pcm; do
 adb push "acceptance/$f" "/data/local/tmp/hearth-$f"
 adb shell "cat /data/local/tmp/hearth-$f | run-as com.sal7one.transiber.debug sh -c 'cat > files/acceptance/$f'"
done
# The emulator is disposable; the host runner and the VPS are not disconnected.
adb shell svc wifi disable
adb shell svc data disable
adb shell cmd connectivity airplane-mode enable
test "$(adb shell settings get global airplane_mode_on | tr -d '\r')" = 1
adb shell pm list instrumentation
# Run separately so a native crash cannot prevent the other engines from being tested.
failed=0
for method in realLatinPackageAndArchitectureSpecificInference separateProviderExecutesWithNoNetworkPermission installedOpenSourceVoiceProducesActualWav realPaddleOcrReadsLatinPrintedText realWhisperRecognizesSpeech; do
 adb logcat -c
 adb shell am instrument -w -r -e hearthAcceptance 1 -e class "com.sal7one.transiber.extensions.OfflineAcceptanceTest#$method" com.sal7one.transiber.debug.test/androidx.test.runner.AndroidJUnitRunner | tee "acceptance/$method.txt"
 if ! grep -E '^OK \(1 test\)' "acceptance/$method.txt"; then
   failed=1
   adb logcat -d -t 1500 | grep -E 'FATAL|Fatal signal|Abort message|backtrace|DEBUG|Whisper|GGML|TextToSpeech|eSpeak|espeak' | tail -160 || true
 fi
done
exit "$failed"
