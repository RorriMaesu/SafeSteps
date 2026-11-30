#!/usr/bin/env bash
set -euo pipefail
adb install -r android-family/build/outputs/apk/debug/*.apk
adb install -r android-family/build/outputs/apk/androidTest/debug/*.apk
adb shell pm grant com.safesteps.app android.permission.ACCESS_COARSE_LOCATION
adb shell pm grant com.safesteps.app android.permission.ACCESS_FINE_LOCATION
adb shell pm grant com.safesteps.app android.permission.POST_NOTIFICATIONS
adb shell appops set com.safesteps.app android:mock_location allow
result=$(adb shell am instrument -w com.safesteps.app.test/com.safesteps.app.PhoneSmoke)
echo "$result"
if ! grep -q SAFESTEPS_OK <<< "$result"; then adb logcat -d -s SafeStepsTest AndroidRuntime Conscrypt; fi
grep -q SAFESTEPS_OK <<< "$result"
if [[ "${LIVE_FIREBASE:-false}" == "true" ]] || { [[ "${TRUSTED_REVIEW:-false}" == "true" ]] && git log -1 --format=%B HEAD^2 | grep -Fq '[test Firebase]'; }; then
  adb shell svc data enable
  adb shell svc wifi disable
  cloud=$(adb shell am instrument -w -e liveCloud true com.safesteps.app.test/com.safesteps.app.PhoneSmoke)
  echo "$cloud"
  grep -q SAFESTEPS_LTE_OK <<< "$cloud"
fi
