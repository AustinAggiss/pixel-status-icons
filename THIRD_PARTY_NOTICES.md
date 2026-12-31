# Third-party notices

Pixel Status Icons is under the [Apache License 2.0](LICENSE). It includes the work of others, under these licences.

## Artwork and code from Android

Most of the status icons in `app/src/main/res/drawable`, the battery shapes in `BatteryGlyphs.kt`, and the sizes and
timings in `RowView.kt` come from the [Android Open Source Project](https://source.android.com) (SystemUI,
`android17-qpr2-release`).
Copyright The Android Open Source Project, [Apache License 2.0](LICENSE).

## Libraries in the app

| Library | Used for | Licence |
| --- | --- | --- |
| [spake2-java](https://github.com/MuntashirAkon/spake2-java) 2.2.1, © 2021 Muntashir Al-Islam | Pairing with Wireless Debugging | [LGPL 3.0](licenses/LGPL-3.0.txt), which builds on the [GPL 3.0](licenses/GPL-3.0.txt) |
| [libadb-android](https://github.com/MuntashirAkon/libadb-android) 3.1.1, © 2021 Muntashir Al-Islam | Wireless Debugging connection | GPL 3.0 or later, or [Apache 2.0](LICENSE). Used here under Apache 2.0 |
| [Shizuku API](https://github.com/RikkaApps/Shizuku-API) 13.1.5, © 2021 RikkaW | Optional Shizuku support | [MIT](licenses/Shizuku-API-MIT.txt) |
| [Conscrypt](https://github.com/google/conscrypt) 2.5.3 | TLS | [Apache 2.0](LICENSE), with its [notice](licenses/Conscrypt-NOTICE.txt) |
| [Bouncy Castle](https://www.bouncycastle.org) 1.81 | Cryptography | [MIT-style](licenses/BouncyCastle.txt) |
| [AndroidX and Jetpack Compose](https://developer.android.com/jetpack), [Kotlin and kotlinx.coroutines](https://kotlinlang.org), [Guava ListenableFuture](https://github.com/google/guava), [JSpecify](https://jspecify.dev) | App framework | [Apache 2.0](LICENSE) |

spake2-java's Ed25519 code is based on [EdDSA-Java](https://github.com/str4d/ed25519-java) (CC0).

**Replacing the LGPL library:** spake2-java is used unmodified. To run the app with your own version, change the
dependency in `gradle/libs.versions.toml` or `app/build.gradle.kts` and build it as described in the
[README](README.md#build).
