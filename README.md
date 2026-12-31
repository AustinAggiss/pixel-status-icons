<img src="assets/icon.svg" width="64" height="64" alt="">

# Bar Icons

Hides status bar icons on a Pixel running Android 17, where System UI Tuner and similar apps stopped working. No root.
Works on the home screen, inside apps (including Settings), and on the lock screen — and reconnects automatically after
reboots once paired with Wireless Debugging.

## Why the old apps broke

They edit a setting called `icon_blacklist`. Android 17 rewrote the status bar in Compose
(`SystemStatusIconsViewModelImpl`), and it now reads that setting for only three icons: Wi-Fi, mobile and aeroplane
mode. The rest have no user setting (and fabricated overlays are blocked for the shell user), so Bar Icons handles them
another way.

| Icon | How it's hidden | Persists after reboot |
| --- | --- | --- |
| Wi-Fi, mobile signal, aeroplane mode, mute, vibrate, clock seconds | Android's own settings (`WRITE_SECURE_SETTINGS`) | Natively |
| Alarm, headset, Data Saver, VPN, Bluetooth, Do Not Disturb, hotspot, battery | Replacement row (`TYPE_ACCESSIBILITY_OVERLAY`) | Auto-reconnects on trusted Wi-Fi |
| Clock, notification icons | `StatusBarManager.disable` | Auto-reconnects on trusted Wi-Fi |

**The replacement row:** Android lets a `shell`-level helper hide the whole group of system icons, but not a single
one. Bar Icons hides the group and draws a matching row in the same place, minus the icons you switched off. Because it
uses a minimal accessibility overlay (`TYPE_ACCESSIBILITY_OVERLAY`, reading no screen content or input), it works on
the lock screen and inside Settings at full opacity while letting all touches pass through. It uses the phone's own
artwork and follows light/dark apps, lock screen wallpaper tint, full screen, rotation, the notification shade, the PIN
bouncer, and Always-On Display. It also makes way while Android shows its camera, microphone or location indicator.

## Set up

### Auto-start after reboot (recommended — no Shizuku needed)
1. Install and open Bar Icons.
2. Tap **Pair Wireless Debugging** (allow notifications and local network when asked).
3. In Developer options, turn on **Wireless debugging** (keep "Always allow on this network" checked on your home
   Wi-Fi), tap **Pair device with pairing code**, and enter the 6-digit code into the Bar Icons notification.
4. Bar Icons connects, grants itself `WRITE_SECURE_SETTINGS`, and enables its lock-screen overlay service automatically.
5. Switch icons off. The first time you use the replacement row, allow the phone and nearby devices permissions so it
   can draw mobile signal and Bluetooth.

After every reboot (once unlocked on a trusted Wi-Fi network), Bar Icons briefly enables Wireless Debugging, spawns its
shell helper, and turns Wireless Debugging back off automatically within a few seconds.

### Using Shizuku instead
Shizuku still works as an alternative: start Shizuku, open Bar Icons, and tap **Allow**.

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

## Credits

The bundled status icons and battery shapes come from the Android Open Source Project (`android17-qpr2-release`),
under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).
