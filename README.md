<img src="assets/icon.svg" width="64" height="64" alt="">

# Pixel Status Icons

Choose which status bar icons your Pixel shows on Android 17, where System UI Tuner and similar apps stopped working.
No root. Works on the home screen, inside apps (including Settings), and on the lock screen — and reconnects
automatically after reboots once paired with Wireless Debugging.

## Will it work on my phone?

| Phone | |
| --- | --- |
| Pixel, Android 17 | Yes, this is what it's made for (developed against Android 17 QPR2) |
| Pixel, newer than Android 17 | Untested. It relies on how Android 17 draws the status bar, so an update could break it |
| Other brands, Android 17 or newer | Untested, and likely to look wrong: the row copies the Pixel's icons and layout |
| Anything older than Android 17 | No, it won't install. The older apps, such as System UI Tuner, usually work there |

This is a small personal project with no guarantees. It needs powerful access: an accessibility service (only to draw
above the lock screen) and a helper with the same rights as `adb shell`. If anything goes wrong, the stock icons come
back when the app stops.

## Why the old apps broke

They edit a setting called `icon_blacklist`. Android 17 rewrote the status bar in Compose
(`SystemStatusIconsViewModelImpl`), and it now reads that setting for only three icons: Wi-Fi, mobile and aeroplane
mode. The rest have no user setting (and fabricated overlays are blocked for the shell user), so Pixel Status Icons
handles them another way.

| Icon | How it's hidden | Persists after reboot |
| --- | --- | --- |
| Wi-Fi, mobile signal, aeroplane mode, mute, vibrate, clock seconds | Android's own settings (`WRITE_SECURE_SETTINGS`) | Natively |
| Alarm, headset, Data Saver, VPN, Bluetooth, Do Not Disturb, hotspot, battery | Replacement row (`TYPE_ACCESSIBILITY_OVERLAY`) | Auto-reconnects on trusted Wi-Fi |
| Clock, notification icons | `StatusBarManager.disable` | Auto-reconnects on trusted Wi-Fi |

**The replacement row:** Android lets a `shell`-level helper hide the whole group of system icons, but not a single
one. Pixel Status Icons hides the group and draws a matching row in the same place, minus the icons you switched off.
Because it uses a minimal accessibility overlay (`TYPE_ACCESSIBILITY_OVERLAY`, reading no screen content or input), it
works on the lock screen and inside Settings at full opacity while letting all touches pass through. It uses the
phone's own artwork and follows light/dark apps, lock screen wallpaper tint, full screen, rotation, the notification
shade, the PIN bouncer, and Always-On Display. It also makes way while Android shows its camera, microphone or
location indicator.

## Set up

### Auto-start after reboot (recommended — no Shizuku needed)
1. Download the APK from the [latest release](https://github.com/AustinAggiss/pixel-status-icons/releases/latest) (or
   [build it](#build)), install it and open Pixel Status Icons.
2. Tap **Pair Wireless Debugging** (allow notifications and local network when asked).
3. In Developer options, turn on **Wireless debugging** (keep "Always allow on this network" checked on your home
   Wi-Fi), tap **Pair device with pairing code**, and enter the 6-digit code into the Pixel Status Icons notification.
4. Pixel Status Icons connects, grants itself `WRITE_SECURE_SETTINGS`, and enables its lock-screen overlay service automatically.
5. Switch icons off. The first time you use the replacement row, allow the phone and nearby devices permissions so it
   can draw mobile signal and Bluetooth.

After every reboot (once unlocked on a trusted Wi-Fi network), Pixel Status Icons briefly enables Wireless Debugging,
spawns its shell helper, and turns Wireless Debugging back off automatically within a few seconds.

### Using Shizuku instead
Shizuku still works as an alternative: install the app as above, start Shizuku, open Pixel Status Icons, and tap
**Allow**.

## Limits

- Before the first unlock after a reboot (Direct Boot), or if you reboot away from any trusted Wi-Fi network, the stock
  icons show until you join a trusted Wi-Fi network (or start Shizuku).
- The pulled-down Quick Settings shade always shows the stock icons.
- While the row is on, it doesn't draw rarer icons: satellite, ethernet, cast or connected display, work profile, TTY.
- If the app or its helper stops, the stock icons come back by themselves. **Reset everything to stock** undoes it all.

## Build

```
./gradlew :app:testDebugUnitTest :app:assembleDebug
scripts/make-keystore.sh          # once: creates the signing key in ~/.config/bar-icons
./gradlew :app:assembleRelease    # app/build/outputs/apk/release/app-release.apk
```

Needs JDK 17 and Android SDK platform 37.2. Back up `~/.config/bar-icons`; updates must be signed with the same key.
Your own build has a different key from the released APK, so uninstall one before installing the other.

## Credits and licence

[Apache License 2.0](LICENSE), © 2026 Austin Aggiss. Free to use, change and share.

The status icons and battery shapes come from the Android Open Source Project. Wireless Debugging support is built on
[libadb-android](https://github.com/MuntashirAkon/libadb-android) and
[spake2-java](https://github.com/MuntashirAkon/spake2-java) (LGPL 3.0) by Muntashir Al-Islam, and Shizuku support on
the [Shizuku API](https://github.com/RikkaApps/Shizuku-API) by RikkaW. The full list is in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

Not affiliated with or endorsed by Google. Pixel and Android are trademarks of Google LLC.
