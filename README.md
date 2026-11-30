# SafeSteps for Android

**[Download SafeSteps for Android (.apk)](https://raw.githubusercontent.com/RorriMaesu/SafeSteps/main/downloads/SafeSteps-Android.apk)**

Android 8.0 or newer · Version 0.5.0. Open this page on each phone, tap the link, then open the downloaded APK to install it. Choose **Parent phone** on one device and **Child phone** on the other.

SafeSteps connects one parent phone and one child phone. The parent draws a walking boundary. On a walk, the child phone checks GPS locally, speaks up near the red line, and sends its latest position and alerts through Firebase to the parent phone. The parent can see when the last reading arrived and when the connection has gone quiet.

![SafeSteps setup, the parent’s live walk map, and the child’s SOS controls on Android. The walk shown uses sample data.](docs/screens/android-overview.jpg)

## Set up the two phones

1. Install or update SafeSteps on both phones using the download above. Each phone needs mobile data or Wi-Fi. The phones can be on different carriers or networks.
2. On the parent phone, choose **Parent phone**, allow notifications and leave the receiver on. In **Boundary**, tap **My location** or **Coordinates**, draw the corners in order, and tap **Save boundary**.
3. Tap **Invite child phone**. On the child phone, choose **Child phone**, enter or paste the six groups from the parent’s screen, and tap **Pair with parent**. Share the code privately. It can pair one child and is valid for ten minutes. Requesting a new code replaces the previous unused one.
4. On the parent phone, add a **Parent contact number** for the child's call and text buttons. Leave the receiver on until the boundary reads **Active on both phones**. On the child phone, tap **Hear a sample** and **Send practice alert**. On the parent phone, tap **I saw this**, then check the response on the child phone.
5. On the child phone, tap **Start walk** outdoors and allow precise location and notifications. The phone uses its own GPS, including with the screen locked. The receiver shows the last reported position and the time it arrived.

**Already paired on version 0.2?** Install the update over the old app on both phones. End the old walk, choose **Switch to mobile data** on the parent phone, then use **Connection settings → Switch to mobile data** on the child phone to enter the new code. The parent keeps the saved boundary. Finish sending any pending SOS before changing the child’s pairing.

## Check it together

Turn off Wi-Fi on the child phone and leave mobile data and GPS on. For a carrier-only test, disconnect a previously installed VPN too. With both phones in hand, start a walk, lock the child screen, and cross a test boundary in an open area. Check for the spoken warning, the new position time and the parent notification. Use **Send practice alert** to rehearse. An actual SOS stays on the parent dashboard until acknowledged. The child can see when it is waiting to send, when the parent phone has received it, and when the parent has tapped **I saw this** for that request.

If cellular coverage drops, the child still checks the saved boundary locally and queues alerts. The parent marks an active walk stale after 90 seconds without a new report. When mobile data returns, Android can retry queued events after the walk ends, even with the child app closed. Android controls the timing. Reopen the child app to retry right away. Delayed notifications show when the event happened.

After a boundary edit, the parent map shows the pending area with a dashed outline. A solid green outline, when available, marks the last confirmed area. The child's next report confirms the revision in use. Under **Boundary**, the parent can edit corners by coordinates or add an optional **Stop and check** reminder. With a sufficiently accurate GPS reading, the child phone can speak when it approaches a marked place.

Guidance uses neighborhood-scale polygons. Two consistent fixes confirm a near-boundary warning and three confirm an outside reading. An accuracy estimate over 35 meters, an old reading, or an unconfirmed transition displays a waiting state. GPS cannot reliably identify a particular sidewalk or determine whether crossing a street is safe.

## Data and delivery

The devices sign in automatically with separate Firebase identities. A one-time invitation authorizes one child to join. The boundary, parent contact number, latest GPS fix and pending walk events are encrypted on the phones before upload. Firebase stores the latest encrypted report and settings, device identifiers, timestamps and the parent’s numeric receipt. The parent keeps its event history locally. History groups events by walk and shows occurrence and receipt times for delayed alerts. Boundary alerts can be muted for 30 minutes or until an active walk ends, with a 12-hour maximum. SOS remains available while boundary alerts are muted. **Unpair child and clear history** deletes the family’s cloud room and revokes the child’s access.

Leave the parent receiver running for alerts. A receipt means the parent phone processed an SOS. The separate **I saw this** acknowledgment requires a tap on the parent phone. Update both phones for practice alerts, human acknowledgments and check reminders. Over an existing 0.4 installation, your pairing and saved boundary are retained. If the parent has unpaired the child phone, the child can continue local boundary guidance. End the walk and use **Connection settings → Enter new family code** to pair again. Pairing with a new family code clears old undelivered requests. Force-stopping either app or rebooting ends that phone’s service. Reopen SafeSteps to restart it. For a call or ordinary text, add a **Parent contact number** in **Settings**. SOS contacts the paired parent. Map tiles are requested from OpenStreetMap, which receives the visible map area and network address.

## Build and test

The Android application is in `android-family/`. Open that directory in Android Studio or use JDK 17, Android SDK Platform 35 and its Gradle wrapper.

```sh
cd android-family
./gradlew testDebugUnitTest assembleDebug
```

On Windows, use `gradlew.bat`. The signed debug APK is under `android-family/build/outputs/apk/debug/`. For USB development, `npm run android` in `mobile/` builds, installs and opens the Android family app. Keep the same signing key for in-place updates. CI builds an instrumentation APK and checks pairing, SOS delivery, retries and revocation. It also runs the parent receiver and the child GPS service, feeds the emulator an inside-to-outside route with the screen off, and checks the reports received by the peer.

To run the live cellular integration check, enable **live_firebase** when running the Android workflow manually. It uses disposable identities, synthetic coordinates and the deployed database rules, then removes its test room and accounts. The deployed rules are versioned in [database.rules.json](firebase/database.rules.json). From the repo root, a project maintainer can deploy them with `firebase deploy --only database --project safesteps-35cf6`.

The [original design](appPlanFiles/appPlan.md) includes additional product work. This family edition supports one parent receiver and one child. Sidewalk matching adjusts individual corners, and SMS fallback opens the child's messaging app for the child to send. Future work includes automatic SMS escalation, dynamic parent proximity, a web dashboard and account recovery. The earlier [Expo prototype](mobile/) remains available for cross-platform development.
