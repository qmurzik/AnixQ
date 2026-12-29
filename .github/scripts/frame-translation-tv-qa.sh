#!/usr/bin/env bash
# Synthetic video only; keep test evidence even on provider failure.
set -u
mkdir -p frame-qa
adb install -r android/app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
adb logcat -c
adb shell am instrument -w -r -e class ru.qmods.anixq.tv.upscale.FrameTranslationCaptureTest,ru.qmods.anixq.tv.ocr.CloudFrameJpegInstrumentationTest,ru.qmods.anixq.tv.ocr.FrameTranslationResultVisibilityTest,ru.qmods.anixq.tv.ocr.LocalOcrModelInstrumentationTest -e anixqLiveLocalOcr true -e anixqLiveCloudOcr "${ANIXQ_QA_LIVE_CLOUD:-false}" ru.qmods.anixq.tv.test/androidx.test.runner.AndroidJUnitRunner > frame-qa/instrumentation.txt 2>&1
code=$?
cat frame-qa/instrumentation.txt
for shot in overlay-before.png overlay-result.png overlay-cleared.png overlay-localized.png ocr-synthetic.jpg ocr-synthetic-wire.jpg; do
  adb exec-out run-as ru.qmods.anixq.tv cat "files/frame-qa/$shot" > "frame-qa/$shot" 2>/dev/null || rm -f "frame-qa/$shot"
  evidence="frame-qa/$shot"
  if [ -f "$evidence" ]; then
    case "$shot" in
      *.png) magic=$(od -An -tx1 -N8 "$evidence" | tr -d '[:space:]'); [ "$magic" = "89504e470d0a1a0a" ] || rm -f "$evidence" ;;
      *.jpg) magic=$(od -An -tx1 -N2 "$evidence" | tr -d '[:space:]'); [ "$magic" = "ffd8" ] || rm -f "$evidence" ;;
    esac
  fi
done
adb logcat -d > frame-qa/logcat.txt 2>&1 || true
if [ "$code" -ne 0 ] || ! grep -q 'OK (' frame-qa/instrumentation.txt || grep -Eq 'FAILURES|INSTRUMENTATION_FAILED' frame-qa/instrumentation.txt; then exit 1; fi
