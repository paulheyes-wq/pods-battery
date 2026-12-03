# Pods Battery

A small Android app that shows the battery levels of your AirPods and their case,
the way Galaxy Wearable does for Galaxy Buds.

- **Ongoing notification** while your AirPods are connected:
  `L 99% · R 98% · Case 92%`, with ⚡ on anything charging.
- **Pop-down alert** when the AirPods connect (for example when you open the case),
  which clears itself after a few seconds.
- **App screen** with the three levels, plus a listening-mode switch
  (Off / Noise cancellation / Transparency) on AirPods that support it.

It's a personal project. If you want a polished app with many more features, look at
[CAPod](https://github.com/d4rken-org/capod) or [LibrePods](https://github.com/librepods-org/librepods).

## Requirements

- **Android 16 or newer.** Developed and tested on a Samsung Galaxy S23 running
  Android 17 (One UI 9) with 2nd-generation AirPods.
- AirPods paired with the phone in the usual way.

## How it works

Most AirPods apps for Android read the battery from the Bluetooth LE "proximity
pairing" broadcast that AirPods send. On the test phone those broadcasts barely
arrived (a couple in two minutes), so this app takes the other route: it connects
directly to the AirPods over Apple's accessory protocol (AAP), a classic Bluetooth
L2CAP channel on PSM `0x1001`, the same channel an iPhone uses. After a short
handshake the AirPods push battery, ear-detection and listening-mode updates.

Android's public API doesn't let apps open a *classic* L2CAP channel:
`BluetoothDevice.createUsingSocketSettings` rejects `TYPE_L2CAP` ("invalid
socketType - 3"). The framework's own `createInsecureL2capSocket(int)` works, but
it's on Android's blocked hidden-API list, so the app calls it through
[HiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass).

> ⚠️ This relies on an unofficial route into Android. A future Android update
> could close it, and the app would then stop showing levels.

Older Android versions also block AirPods from accepting this channel from
non-Apple devices (a Bluetooth stack bug fixed around Android 17), which is the
main reason for the Android 16+ requirement.

## Install

Download the APK from [Releases](../../releases), copy it to your phone and open
it (you'll need to allow installing apps from that source). Then in the app:

1. Tap **Allow** for Nearby devices and notifications.
2. Tap **Allow background use**, or Samsung's battery saver may stop the app.

## Build

Open the project in Android Studio, or from the command line:

```
./gradlew assembleDebug
```

The APK ends up in `app/build/outputs/apk/debug/`. Unit tests for the protocol
parser: `./gradlew testDebugUnitTest`.

## Project layout

| File | What it does |
|------|--------------|
| `Aap.kt` | AAP packet definitions and parser (battery, ear detection, listening mode) |
| `AapClient.kt` | Opens the L2CAP channel, does the handshake, reads packets |
| `BatteryService.kt` | Foreground service: watches for AirPods connecting and runs the client |
| `Notifications.kt` | Ongoing notification and pop-down alert |
| `MainActivity.kt` | The app screen (Jetpack Compose) |
| `docs/` | Design notes, including why the broadcast approach was dropped |

## Credits

- The AAP packet formats come from the [LibrePods](https://github.com/librepods-org/librepods)
  project's protocol documentation. No LibrePods code is used.
- [HiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass) by LSPosed (Apache 2.0).

## Disclaimer

Not affiliated with or endorsed by Apple or Samsung. AirPods is a trademark of
Apple Inc.

## Licence

[MIT](LICENSE)
