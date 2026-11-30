#!/usr/bin/env bash
set -euo pipefail
# Exercise the exact phone download and its signing continuity before installing the CI test build.
if git cat-file -e HEAD^1:downloads/SafeSteps-Android.apk 2>/dev/null; then
  previous=$(mktemp --suffix=.apk)
  git show HEAD^1:downloads/SafeSteps-Android.apk > "$previous"
  adb install "$previous"
  rm -f "$previous"
fi
adb install -r downloads/SafeSteps-Android.apk
launcher=$(adb shell am start -W -n com.safesteps.app/.MainActivity)
grep -q 'Status: ok' <<< "$launcher"
package=$(adb shell dumpsys package com.safesteps.app)
version=$(sed -n "s/^[[:space:]]*versionName '\([^']*\)'.*/\1/p" android-family/build.gradle)
test -n "$version"
grep -Fq "versionName=$version" <<< "$package"
echo "SAFESTEPS_DOWNLOAD_OK $version"
adb uninstall com.safesteps.app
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
