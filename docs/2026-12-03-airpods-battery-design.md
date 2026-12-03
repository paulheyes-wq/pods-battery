# AirPods battery monitor for Android: design

## Why
AirPods owners on Samsung Galaxy phones can't see their battery levels. They want what Galaxy Wearable gives Galaxy Buds owners: each bud's and the case's
charge at a glance.

## Goals
- An **ongoing notification** while the AirPods are connected:
  `L 80% · R 90% · Case 50%`, with a ⚡ on anything charging.
- A **pop-down alert** (heads-up notification) when the case lid is opened,
  showing the same levels, which goes away by itself after about 8 seconds.
- A simple **main screen**: the current levels shown large, plus setup steps
  (permissions, battery optimisation).

## Non-goals
- AirPods controls (noise modes, ear detection, renaming). On Samsung these need root
  until Android 17 / One UI 9 fixes the Bluetooth bug that blocks Apple's control
  channel. Revisit then as an add-on to this app.
- Home-screen widget, Wear OS, Play Store release.
- Battery history and charts.

## Anti-goals (a failure even if it works)
- Noticeably draining the phone's battery.
- Spamming alerts: at most one pop-down per lid opening.
- Showing someone else's AirPods' battery as yours.

## Constraints (from how AirPods work)
- Levels come from the AirPods' Bluetooth Low Energy "proximity pairing"
  advertisement (Apple company ID 0x004C, message type 0x07). They come in 10%
  steps. The case level is only reported while the lid is open or a bud is in it.
- AirPods rotate their Bluetooth address, so ads can't be tied to the paired
  device by address. Instead the app takes the strongest nearby AirPods signal,
  above a signal-strength threshold.
- One UI may put background apps to sleep, so setup asks for "Unrestricted"
  battery use.

## Approaches considered
- **Kotlin, foreground service + heads-up notification (chosen).** Native, with
  no extra permissions beyond Bluetooth and notifications.
- Kotlin with an overlay card popup: closer to the Galaxy look, but needs the
  "Display over other apps" permission. The pop-down alert was chosen instead.
- Flutter or React Native: ruled out, because the background Bluetooth work has
  to be native anyway.

## How it works
- Kotlin with Jetpack Compose for the main screen. Min SDK 31; target the
  latest SDK that's installed.
- A **foreground service** (type `connectedDevice`) runs while Bluetooth is on.
  It does a low-power BLE scan filtered on Apple's manufacturer data with
  prefix `07 19`.
- A **parser** turns the ad into left, right and case levels, charging flags,
  lid state and model.
- **Notification channels:**
  - "AirPods battery" (low importance, silent, ongoing). It shows the levels
    while the AirPods are connected. Connection is detected from Bluetooth
    events for a paired device whose name contains "AirPods". Otherwise it
    shows a minimal "Waiting for AirPods".
  - "Case opened" (high importance). Its heads-up alert fires when the lid
    goes from closed to open, then times out after 8 seconds.
- The service starts when the app is opened, on boot, and when Bluetooth turns
  on. It stops scanning when Bluetooth turns off.
- Delivered as a debug APK to sideload onto the S23.

## Revision (same day): direct connection instead of broadcasts
Testing on a Galaxy S23 (Android 17 / One UI 9) showed the test AirPods send the battery
broadcast very rarely: CAPod caught 2 in 2 minutes, and this app caught none. CAPod
gets live levels by connecting directly to the AirPods over Apple's control channel
(AAP, classic Bluetooth L2CAP PSM 0x1001). Android 17 lets ordinary apps open that
channel. The app switched to it:
- When AirPods connect, open the AAP channel, handshake, and subscribe to
  notifications. Battery packets give left/right/case levels and charging state.
- The "case opened" pop-down fires when the AirPods connect (opening the case
  triggers this) and the first battery packet arrives.
- The same channel can later carry noise-mode switching.
- How it actually opens: Android 17's public `createUsingSocketSettings` rejects
  classic L2CAP ("invalid socketType - 3"). The app calls the framework's hidden
  `createInsecureL2capSocket(0x1001)` through the HiddenApiBypass library
  (org.lsposed.hiddenapibypass). Verified on a Galaxy S23 with 2nd-gen AirPods (A2031).
- Risk: this hidden-API route is unofficial. A future Android update could close it.
- Needs Android 16+ (minSdk 36). The app no longer scans, so it doesn't need
  location or scan permission.

## Left to the builder (my calls)
- Signal threshold for "your AirPods": start at -65 dBm and tune it.
- Request `BLUETOOTH_SCAN` with `neverForLocation`. If Android filters out the
  ads, fall back to asking for location permission.
- Ad byte layout follows the community-documented format (as used by OpenPods
  and CAPod). Model names cover AirPods 2, 3 and 4, and AirPods Pro 1, 2 and 3.
