# SafeSteps for Android

**[Download SafeSteps for Android (.apk)](https://raw.githubusercontent.com/RorriMaesu/SafeSteps/main/downloads/SafeSteps-Android.apk)**

Android 8.0 or newer · Version 0.2.0. Open this page on each phone, tap the link, then open the downloaded APK to install it. Choose **Parent phone** on one device and **Child phone** on the other.

SafeSteps connects one parent phone and one child phone. The parent draws a walking boundary. On a walk, the child phone checks GPS locally, speaks up near the red line, and sends its latest position and alerts directly to the parent phone. The parent can see when the last reading arrived and when the connection has gone quiet.

## Set up the two phones

1. Install the same SafeSteps APK on both Android phones (Android 8.0 or newer). On a phone, open the downloaded APK and allow installation from that source if Android asks.
2. For neighborhood walks over cellular, install [Tailscale](https://tailscale.com/download/android) on both phones, join the same private network, and keep it connected. Note the parent phone’s Tailscale IPv4 address. For a home trial, the same ordinary Wi-Fi network also works if it allows devices to reach each other.
3. On the parent phone, choose **Parent phone**, allow notifications and start the receiver. Choose **Edit boundary**, then **My location** or **Coordinates**. Tap corners in order, drag to adjust them and save. **Snap corners to sidewalks** optionally looks up mapped sidewalks near the draft area and lets you review the match. Add a **Parent contact number** in **Family settings** if the child should also be able to call or text.
4. On the parent phone choose **Invite child phone**. Check that the address is the one you want to use. Share the private invitation directly with the child phone. On that phone choose **Child phone**, paste it and tap **Pair with parent**. Each invitation is valid for ten minutes.
5. Outdoors on the child phone, tap **Start walk** and allow precise location and notifications. A persistent walk notification appears. Give GPS time to settle. **End walk** stops the GPS service. The parent receiver must remain on to receive reports.

If you paired using a Wi-Fi address, open **Connection settings → Change parent address** on the child phone and enter the parent’s Tailscale address before a cellular walk. The child still checks the same pinned parent identity. No Google Maps key, Firebase account, or hosted database is required for this edition.

## Check it together

With both phones in hand, watch the parent’s last-position time advance. Lock the child screen and walk across a test boundary in an open area. Check the spoken warning and parent notification. Send a test **SOS** and wait for the child screen to show a receipt from the parent phone. Turn off the child’s Wi-Fi for a cellular trial. To test a network outage, disconnect the child from the private network for two minutes during a walk. The parent should show the connection loss. After reconnecting, a queued SOS should appear once in history.

Guidance uses neighborhood-scale polygons. Two consistent fixes confirm a near-boundary warning and three confirm an outside reading. An accuracy estimate over 35 meters, an old reading, or an unconfirmed transition displays a waiting state. GPS cannot reliably identify a particular sidewalk or determine whether crossing a street is safe.

## Data and delivery

The parent and child phones connect on TCP port 41873 with TLS and an invitation-pinned certificate. Device storage is private to the app and excluded from Android backups. The parent stores the latest fix and up to 100 walk events. **Family settings** lets the parent mute boundary alerts or revoke a pairing and erase records. The child explicitly starts and ends each walk.

The open street map requests visible map tiles from OpenStreetMap. Its server receives the requested tile area and the phone’s network address. GPS checks use the cached boundary even when the street map is unavailable. A pending SOS can be delivered while the walk is running or when the child reopens SafeSteps. The receipt confirms storage on the parent phone. It does not confirm a person read the alert. Force-stopping either app or rebooting ends that phone’s active service. Reopen it and restart the walk or receiver. Both phones must be reachable for timely remote updates. SOS contacts the parent in SafeSteps and does not call emergency services.

## Build and test

The Android application is in `android-family/`. Open that directory in Android Studio or use JDK 17, Android SDK Platform 35 and its Gradle wrapper.

```sh
cd android-family
./gradlew testDebugUnitTest assembleDebug
```

On Windows, use `gradlew.bat`. The signed debug APK is under `android-family/build/outputs/apk/debug/`. For USB development, `npm run android` in `mobile/` builds, installs and opens the Android family app. Keep the same signing key for in-place updates. CI builds an instrumentation APK and checks pairing, SOS delivery, retries and revocation. It also runs the parent receiver and the child GPS service, feeds the emulator an inside-to-outside route with the screen off, and checks the reports received by the peer.

The [original design](appPlanFiles/appPlan.md) includes additional product work. This family edition supports one parent receiver and one child. Sidewalk matching adjusts individual corners, and SMS fallback opens the child's messaging app for the child to send. Future work includes automatic SMS escalation, dynamic parent proximity, a web dashboard and account recovery. The earlier [Expo prototype](mobile/) remains available for cross-platform development.
