# Vidmd Mobile

[![CI](https://github.com/IgorLeshin/Vidmd-mobile/actions/workflows/ci.yml/badge.svg)](https://github.com/IgorLeshin/Vidmd-mobile/actions/workflows/ci.yml)

A frame-accurate video review player for Android, built with Kotlin and Jetpack Compose on
top of [libmpv](https://mpv.io/) (via [mpv-android](https://github.com/mpv-android/mpv-android)).
It is a mobile port of the Vidmd desktop player.

## Features

- **Frame stepping** forwards and backwards, reliable on any file (software decoding on
  purpose: hardware decoding broke backward stepping).
- **Pinch zoom up to 16×** and pan: the picture follows the finger 1:1 and stops at the
  screen edges.
- **Tap gestures** instead of buttons. The screen is split into left, center and right
  thirds, and single, double and triple taps step frames, jump, play/pause, show the seek bar
  or reset the zoom.
- **File browser** over all mounted storage volumes, SD cards included. Videos with an
  unknown or wrong extension are recognized by their content.
- **Protected `.vmde` files**: AES-256-CTR encrypted videos made by the desktop app play
  directly after entering a PIN. Nothing decrypted is ever written to disk, and the session
  locks when you leave the app.
- **Languages**: English, Deutsch, Français, Español, Русский, Українська.
- **Diagnostic log** (opt-in, in Settings) that you can read without adb. File names are
  redacted.

## Requirements

- Android 15 (API 35) or newer, `arm64-v8a` or `armeabi-v7a`.
- The app asks for **All files access** (`MANAGE_EXTERNAL_STORAGE`) to browse the file
  system directly. That is why it is not meant for Google Play.

## Building

You need the Android SDK with **NDK `30.0.16248370`** installed (`ndk/30.0.16248370`). The NDK
compiles the small `vmde://` mpv plugin in `app/src/main/cpp/`. Everything else in
`app/src/main/jniLibs/` is prebuilt.

```sh
./gradlew assembleDebug     # debug APK → app/build/outputs/apk/debug/
./gradlew installDebug      # build and install on a connected device
./gradlew test              # JVM unit tests
./gradlew lint
```

On Windows use `gradlew.bat`.

### Release signing

Copy `keystore.properties.example` to `keystore.properties` (git-ignored) and fill in the
keystore path, alias and passwords. Alternatively, set the environment variables
`VIDMD_KEYSTORE_PATH`, `VIDMD_KEYSTORE_PASSWORD`, `VIDMD_KEY_ALIAS` and
`VIDMD_KEY_PASSWORD`. Without either, `assembleRelease` produces an unsigned APK.

### Releases (CI)

Every push to `main` and every pull request runs unit tests, lint and a debug build
([`ci.yml`](.github/workflows/ci.yml)); the debug APK is kept as a workflow artifact for 14 days.

Pushing a tag `vX.Y.Z` builds a signed release APK and publishes it as a GitHub Release
([`release.yml`](.github/workflows/release.yml)):

```sh
git tag v0.2.0
git push origin v0.2.0
```

The version comes from the tag: `versionName` 0.2.0, `versionCode` 200 (X·10000 + Y·100 + Z,
so each part is 0..99). Signing uses the repository secrets `VIDMD_KEYSTORE_BASE64` (the
`.jks`, base64-encoded), `VIDMD_KEYSTORE_PASSWORD`, `VIDMD_KEY_ALIAS` and `VIDMD_KEY_PASSWORD`.
Each release also carries the source archives of the bundled GPL libraries (mpv-android, mpv,
FFmpeg).

## Project layout

| Path | What |
|---|---|
| `app/src/main/kotlin/com/vidmd/mobile/` | The app: `browser/`, `player/`, `mpv/`, `vmde/`, `settings/`, `diag/`, `mediascan/` |
| `app/src/main/kotlin/is/xyz/mpv/MPVLib.kt` | JNI declarations, vendored verbatim from mpv-android |
| `app/src/main/cpp/` | `vmde://` stream plugin for mpv (C) |
| `app/src/main/jniLibs/` | Prebuilt libmpv, FFmpeg and mpv-android libraries |
| `app/src/test/` | Unit tests for the pure logic (gestures, zoom math, `.vmde` crypto, …) |

[CLAUDE.md](CLAUDE.md) has a detailed architecture description: threading rules, the player
lifecycle, zoom/pan math and the protected-file design.

## License

Vidmd Mobile is free software under the **GNU General Public License v3.0 or later**; see
[LICENSE](LICENSE). The bundled FFmpeg build is GPLv3, which requires this license.
Third-party components and their licenses are listed in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
