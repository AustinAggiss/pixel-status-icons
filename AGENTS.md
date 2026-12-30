# Notes for agents

What this is and how it works: [README.md](README.md). Things the code can't tell you:

- **Reference source is AOSP `android17-qpr2-release`**, SystemUI. The status icons are Compose
  (`SystemStatusIconsViewModelImpl`). The feature flags are read-only in release builds, so there's no switching back.
- **Fabricated overlays (RROs) are blocked for the shell user** on purpose in this release. Don't retry that route.
- **Every way out must give the stock icons back.** The disable flags hang off a binder in the shell helper, and the
  helper exits when the app dies. After touching `Shell`, `ShellService` or `RowService`, test killing the app, the
  helper and the Shizuku server.
- **The row's window must stay visible in full-screen apps.** Hidden windows stop getting insets, so the row would never
  come back.
- **`FLAG_NOT_TOUCHABLE` fades overlays to 80%**, so it's only set while nothing is drawn.
- **Shizuku 13.6 doesn't announce itself to running apps on Android 17.** `Shell.ask` works around it.
- **Settings hides app overlays.** The service detects that and hands back the stock icons. Don't try to bypass it.
- `app/src/debug` has a full-screen test activity:
  `adb shell am start -n app.baricons/.FullScreenActivity`. Tapping it toggles the status bar.
- In a test, check `adb shell dumpsys statusbar | grep mDisabled1` is `0x100000` first. Otherwise you're looking at the
  stock icons.
