#!/usr/bin/env bash
# Debug-only phone QA, generated media. Preserve logs/evidence even if either live test fails.
set -u
mkdir -p phone-frame-qa
adb install -r android/mobile/build/outputs/apk/debug/mobile-debug.apk || exit 1
adb install -r android/mobile/build/outputs/apk/androidTest/debug/mobile-debug-androidTest.apk || exit 1
adb logcat -c
runner=ru.qmods.anixq.mobile.test/androidx.test.runner.AndroidJUnitRunner
manual=ru.qmods.anixq.mobile.ui.qa.PhoneFrameTranslationManualTest
run_case() {
  local name="$1"; shift
  adb shell am instrument -w -r "$@" "$runner" > "phone-frame-qa/$name.txt" 2>&1
  local code=$?
  cat "phone-frame-qa/$name.txt"
  printf '%s\n' "$code" > "phone-frame-qa/$name.exit"
}
# Deterministic UI contract does not contact the OCR gateway.
run_case menu-offline -e class "${manual}#noResultDoesNotAdvertiseClearTranslation"
# Exactly one explicitly opted-in request; synthetic local media, no user frame.
cases=(menu-offline manual-local local-model)
run_case manual-local -e class "${manual}#optedInManualLocalOcrThenTextTranslation" -e anixqLivePhoneLocal true
if [ "${ANIXQ_QA_LIVE_CLOUD:-false}" = true ]; then
  cases+=(manual-live)
  run_case manual-live -e class "${manual}#optedInManualCloudTranslationIsVisibleAndReopenable" -e anixqLivePhoneOcr true
fi
for shot in phone-local-before.png phone-local-result.png phone-local-cleared.png phone-before.png phone-result.png phone-reopened.png phone-cleared.png; do
  adb exec-out run-as ru.qmods.anixq.mobile cat "files/phone-frame-qa/$shot" > "phone-frame-qa/$shot" 2>/dev/null || rm -f "phone-frame-qa/$shot"
  evidence="phone-frame-qa/$shot"
  if [ -f "$evidence" ]; then
    case "$shot" in
      *.png) magic=$(od -An -tx1 -N8 "$evidence" | tr -d '[:space:]'); [ "$magic" = "89504e470d0a1a0a" ] || rm -f "$evidence" ;;
      *.jpg) magic=$(od -An -tx1 -N2 "$evidence" | tr -d '[:space:]'); [ "$magic" = "ffd8" ] || rm -f "$evidence" ;;
    esac
  fi
done
# Separate model smoke invocation. Fresh GMS emulator normally downloads model; if
# preinstalled, report warm path. This test never uploads frames or sends translation text.
run_case local-model -e class ru.qmods.anixq.mobile.ocr.LocalOcrModelSmokeTest -e requireColdOcr false
adb logcat -d > phone-frame-qa/logcat.txt 2>&1 || true
# Evaluate every test after recording all evidence instead of aborting at first failure.
failed=0
for name in "${cases[@]}"; do
  if ! grep -q '^0$' "phone-frame-qa/$name.exit" ||
     ! grep -q 'OK (' "phone-frame-qa/$name.txt" ||
     grep -Eq 'FAILURES|INSTRUMENTATION_FAILED' "phone-frame-qa/$name.txt"; then
    echo "$name FAILED; inspect isolated logs."
    failed=1
  fi
done
exit "$failed"
