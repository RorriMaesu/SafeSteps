#!/usr/bin/env bash
set -euo pipefail
# Exercise the exact phone download and its signing continuity before installing the CI test build.
if git cat-file -e HEAD^1:downloads/SafeSteps-Android.apk 2>/dev/null; then
  previous=$(mktemp --suffix=.apk)
  git show HEAD^1:downloads/SafeSteps-Android.apk > "$previous"
  adb install "$previous"
  adb shell am start -W -n com.safesteps.app/.MainActivity >/dev/null
  mkdir -p android-family/build/screen-review
  adb exec-out screencap -p > android-family/build/screen-review/previous-setup.png
  rm -f "$previous"
fi
mkdir -p android-family/build/screen-review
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

# Exercise larger text on a narrow display as well as the regular handset layout.
preview=false
if [[ "${TRUSTED_REVIEW:-false}" == true ]] && git log -1 --format=%B HEAD^2 | grep -Fq '[screen preview]'; then preview=true; fi
for layout in regular compact; do
  prefix=""
  if [[ "$layout" == compact ]]; then
    adb shell wm size 720x1280
    adb shell wm density 360
    adb shell settings put system font_scale 1.35
    prefix="compact-"
  else
    adb shell wm size 1080x2340
    adb shell wm density 430
    adb shell settings put system font_scale 1.0
  fi
  view_result=$(adb shell am instrument -w -e layoutMode "$layout" com.safesteps.app.test/com.safesteps.app.PhoneSmoke)
  echo "$view_result"
  grep -q SAFESTEPS_LAYOUT_OK <<< "$view_result"
  for screen in welcome pair parent history settings boundary child receipt; do
    file="${prefix}${screen}"
    adb exec-out run-as com.safesteps.app cat "cache/$file.png" > "android-family/build/screen-review/$file.png"
    adb exec-out run-as com.safesteps.app cat "cache/$file.jpg" > "android-family/build/screen-review/$file.jpg"
    if [[ "$preview" == true && ( "$layout" == regular || "$screen" == child || "$screen" == boundary ) ]]; then
      base64 -w 3000 "android-family/build/screen-review/$file.jpg" | sed "s|^|SS_PHONE_PREVIEW $file |"
    fi
  done
done
