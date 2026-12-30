<img src="assets/icon.svg" width="64" height="64" alt="">

# Bar Icons

Hides status bar icons on a Pixel running Android 17, where System UI Tuner and similar apps stopped working. No root.
The first group needs `WRITE_SECURE_SETTINGS`, everything else needs [Shizuku](https://shizuku.rikka.app).

## Why the old apps broke

They edit a setting called `icon_blacklist`. Android 17 rewrote the status bar, and it now reads that setting for only
three icons: Wi-Fi, mobile and aeroplane mode. The rest have no setting, so Bar Icons handles them another way.

| Icon | How it's hidden | Needs |
| --- | --- | --- |
| Wi-Fi, mobile signal, aeroplane mode, mute, vibrate, clock seconds | Android's own settings | `WRITE_SECURE_SETTINGS` |
| Alarm, headset, Data Saver, VPN, Bluetooth, Do Not Disturb, hotspot, battery | Replacement row | Shizuku running |
| Clock, notification icons | Asks the system to hide them | Shizuku running |

**The replacement row:** Android lets a shell-level app hide the whole group of system icons, but not a single one. So
Bar Icons hides the group and draws a matching row in the same place, minus the icons you switched off. It uses the
phone's own artwork and follows light and dark apps, full screen, rotation and the notification shade.

## Set up

1. Start Shizuku, install the app and open it.
2. Tap **Allow**. The app then grants itself the other permissions it needs.
3. Switch icons off. The first time it needs the replacement row, Android asks for the phone and nearby devices
   permissions. The row uses them only to draw mobile signal and Bluetooth.

Without Shizuku, this unlocks the first group:

```
adb shell pm grant app.baricons android.permission.WRITE_SECURE_SETTINGS
```

## Limits

- After a reboot the stock icons show until Shizuku is started. The row then returns within about 20 seconds.
- The lock screen and the pulled-down shade always show the stock icons.
- So do apps that block overlays, such as Settings.
- While the row is on, it doesn't draw rarer icons: satellite, ethernet, cast or connected display, work profile, TTY.
- If the app or its helper stops, the stock icons come back by themselves. **Reset everything to stock** undoes it all.

## Build

```
./gradlew :app:testDebugUnitTest :app:assembleDebug
scripts/make-keystore.sh          # once: creates the signing key in ~/.config/bar-icons
./gradlew :app:assembleRelease    # app/build/outputs/apk/release/app-release.apk
```

Needs JDK 17 and Android SDK platform 37.2. Back up `~/.config/bar-icons`; updates must be signed with the same key.

## Credits

The bundled status icons and battery shapes come from the Android Open Source Project (`android17-qpr2-release`),
under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).
