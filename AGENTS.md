# Notes for agents

What this is and how it works: [README.md](README.md). Things the code can't tell you:

- **The app was called Bar Icons.** The application ID `app.baricons`, `~/.config/bar-icons` and the signing key keep the
  old name, because changing them would stop updates from installing over existing copies.
- **When a dependency changes, update `THIRD_PARTY_NOTICES.md`.** The app is Apache 2.0, so nothing GPL-only.
- **Reference source is AOSP `android17-qpr2-release`**, SystemUI. The status icons are Compose
  (`SystemStatusIconsViewModelImpl`). The feature flags are read-only in release builds, so there's no switching back.
- **Fabricated overlays (RROs) are blocked for the shell user** on purpose in this release (`OverlayManagerService`
  explicitly rejects `SHELL_UID`). Don't retry that route.
- **Every way out must give the stock icons back.** The disable flags hang off a binder in the shell helper, and the
  helper exits when the app dies (`client.linkToDeath`). After touching `Shell`, `ShellMain`, `ShellService` or
  `RowService`, test killing the app, the helper, and the Shizuku server.
- **Lock screen & Settings use `TYPE_ACCESSIBILITY_OVERLAY` (`BarOverlayService`).** It sits at layer 31 (above
  `TYPE_NOTIFICATION_SHADE` layer 17), is exempt from `HIDE_NON_SYSTEM_OVERLAY_WINDOWS` (Settings), and is a trusted
  overlay (`InputMonitor.isTrustedOverlay`), so `FLAG_NOT_TOUCHABLE` does NOT fade it to 80%.
- **Layer-31 windows do not receive status bar `WindowInsets`.** For `TYPE_ACCESSIBILITY_OVERLAY`, full-screen
  status-bar visibility comes from `dumpsys window displays` (`InsetsSource ... type=statusBars ... visible=`), NOT
  `OnApplyWindowInsetsListener`. For fallback `TYPE_APPLICATION_OVERLAY`, the window must stay visible in full-screen
  apps and `FLAG_NOT_TOUCHABLE` is only set while nothing is drawn.
- **Always hide the accessibility overlay when the shade, PIN bouncer, AOD, or light-reveal scrim is active**
  (`NotificationShadeWindowControllerImpl`: `shadeOrQsExpanded`, `qsExpanded`, `bouncerShowing`, `dozing`, `dreaming`,
  `lightRevealScrimOpaque`, `isAnimatingGoneToAod`). Release `DISABLE_SYSTEM_INFO` while the shade is expanded so its
  header draws normally.
- **SystemUI's event chip (camera, microphone, location, charging) is drawn below layer 31**, so `ChipWatcher` hides the
  row while it's wide. The state only exists in the `SystemStatusAnimationSchedulerImpl` dump. App-op callbacks are the
  early cue, because the chip appears about 0.2 s after the sensor starts and screen sampling notices too late.
- **Android 17 Local Network Protection requires `ACCESS_LOCAL_NETWORK`** for background mDNS (`NsdManager`) discovery
  of `_adb-tls-pairing._tcp` and `_adb-tls-connect._tcp`; without it, Android intercepts discovery with
  `NsdPickerActivity`.
- **Android 15+/17 restricts `startForegroundService(specialUse)` from `BOOT_COMPLETED`.** `BarOverlayService`
  (`AccessibilityService`) is bound automatically by Android on boot and calls `RowService.sync(this)` in
  `onServiceConnected()`.
- **Shizuku 13.6 doesn't announce itself to running apps on Android 17.** `Shell.ask` works around it.
- `app/src/debug` has a full-screen test activity:
  `adb shell am start -n app.baricons/.FullScreenActivity`. Tapping it toggles the status bar.
- In a test, check `adb shell dumpsys statusbar | grep mDisabled1` has `0x100000` set first (on lock screen it's
  `0x1100000`). Otherwise you're looking at the stock icons.
