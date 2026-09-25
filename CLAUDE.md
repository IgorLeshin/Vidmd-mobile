# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

Vidmd Mobile — an Android MVP video player (frame-accurate review tool), built with Kotlin + Jetpack Compose on top of a vendored libmpv/mpv-android binding. It's a mobile port of a Windows desktop app (PyQt5 + libmpv) at `E:\Source\Vidmd` — many comments in this codebase reference "the desktop's X" (e.g. `player/video_widget.py`, `player/settings.py`); when a comment says so, the desktop file is the origin of that logic/behavior and its `CLAUDE.md` has the fuller history. Not distributed on Google Play (see `AndroidManifest.xml` comment), so it freely uses `MANAGE_EXTERNAL_STORAGE` for direct filesystem access instead of SAF/content URIs.

## Build / lint / test

Standard Gradle Android project (Gradle wrapper included).

```
./gradlew assembleDebug         # build debug APK
./gradlew installDebug          # build + install on a connected device/emulator
./gradlew test                  # run all JVM unit tests (app/src/test)
./gradlew test --tests "com.vidmd.mobile.player.ZoomPanMathTest"   # run a single test class
./gradlew lint                  # Android lint
```

On Windows use `gradlew.bat` instead of `./gradlew` from cmd/PowerShell (this repo's Bash tool accepts either).

Unit tests live under `app/src/test/kotlin/...` and cover only pure logic (no Android/mpv instance needed) — `FrameStepControllerTest`, `TapGestureClassifierTest`, `TapActionTest`, `TapZoneTest`, `ZoomPanMathTest`, `TimeFormatTest`, `AutoHideTimerTest`, `FileRepositoryTest`, `VideoSnifferTest`. Follow this same split for new logic: keep decision/math code free of Android and mpv types so it stays unit-testable, and put Android/mpv-touching code in thin wrapper classes.

Release signing reads `VIDMD_KEYSTORE_PATH` / `VIDMD_KEYSTORE_PASSWORD` / `VIDMD_KEY_ALIAS` / `VIDMD_KEY_PASSWORD` from the environment (see `app/build.gradle.kts`); unset, release builds are unsigned.

## Native mpv binding

`app/src/main/jniLibs/{arm64-v8a,armeabi-v7a}/` ships prebuilt `libmpv.so` + ffmpeg `.so`s (no native/C++ source in this repo — they're vendored binaries). `app/src/main/kotlin/is/xyz/mpv/MPVLib.kt` is vendored **verbatim** from mpv-android (JNI declarations the native `.so` is hard-linked to — don't reformat/refactor it away from upstream). Everything else under `com.vidmd.mobile.mpv` is self-written rather than copied from mpv-android, deliberately trimmed to only what this MVP needs:

- **`MpvBackend`** (interface) — the surface `MpvController` needs from mpv. Exists so the rest of the app (gestures, frame-step guard, ViewModel, UI) can be built/unit-tested without a real native binding.
- **`MpvJniBackend`** — the real implementation, wraps `MPVLib` + `VidmdMpvView`.
- **`NoOpMpvBackend`** — placeholder used before a `Surface` exists (mpv can't attach until one does); `PlayerViewModel` starts with this and swaps in `MpvJniBackend` via `attachBackend()` once `PlayerScreen`'s `AndroidView` creates the real `VidmdMpvView`.
- **`VidmdMpvView`** (`SurfaceView`) — trimmed port of mpv-android's `BaseMPVView`/`MPVView.initOptions()`, owns the mpv lifecycle tied to the `Surface` (create/init → attach/detach on surface callbacks → destroy).

### Critical threading constraint

Same rule as the desktop app: mpv property-observer callbacks (`MPVLib.EventObserver`) fire on **mpv's own event thread**, never the UI thread. `MpvJniBackend`'s observer methods only cache values (`positionMs`, `durationMs`, `paused`) — never call back into `MPVLib` or touch Compose state from there. Reads (`observePositionMs()`, `observeDurationMs()`, `isPaused()`) return the cached value instead of blocking on `mpv_get_property`, because a blocking get during an expensive backward frame-step can race mpv's render thread and deadlock — this is why `PlayerViewModel` polls `positionMs`/`durationMs` on a `~200ms` timer instead of reading synchronously on demand.

Key mpv options set in `VidmdMpvView.initialize()`: `hwdec=no` (hardware decoding broke backward frame-stepping on-device — see the comment there before re-enabling it), `vo=gpu`, `gpu-context=android`, software decode is the deliberate tradeoff for reliable frame-accurate stepping over smoother playback.

## Architecture

Single `:app` module, Compose UI, no DI framework (plain constructor wiring), `AndroidViewModel` for screen state. Package layout by feature:

| Package | Role |
|---|---|
| `browser/` | One-level directory listing (`FileRepository`, no recursive scan — no playlist concept here, unlike desktop). `BrowserViewModel.currentDir == null` means the virtual "storage picker" top level (one entry per mounted volume, via `FileRepository.listStorageRoots` — climbs up from `getExternalFilesDirs()` since there's no permission-free volume-root API). |
| `mediascan/` | `VideoSniffer` — port of desktop's `media_scan.py`: extension check first, then magic-byte sniffing fallback for unknown/renamed extensions. |
| `mpv/` | The native binding layer described above. |
| `player/` | Playback screen: `MpvController` (Android analogue of desktop's `VideoWidget` — owns zoom/pan state + issues mpv commands, ported from `video_widget.py`), `PlayerViewModel` (screen state: position/duration polling, controls/seek-bar auto-hide, tap dispatch), `FrameStepController` (single-step-in-flight guard, ported from desktop's `_frame_step`/`_step_in_flight`, watchdogs deliberately **not** ported for the MVP), `TapGestureClassifier` + `TapZone` + `TapAction` (tap-zone/tap-count → action decision table, replaces the desktop's keyboard shortcuts and button clicks with touch gestures), `ZoomPanMath` (pure port of desktop's `_apply_view`/`_clamp_pan`), `SeekBar`, `AutoHideTimer`, `TimeFormat`. |
| `settings/` | `AppSettings` — thin `SharedPreferences` wrapper, Android analogue of desktop's `settings.py`/`QSettings`. Currently just `jumpSeconds`. |
| `is.xyz.mpv/` | Vendored `MPVLib.kt` only — see above. |

`VidmdNavHost` wires three Compose destinations: `browser` → `player/{encodedPath}` → `settings` (path is URL-encoded in the nav route). Navigating from browser to player does **not** pop the browser screen — its `ViewModel` and current directory stay alive on the back stack, so returning to it lands back where the user was.

### Tap gesture model (mobile-only — no desktop equivalent)

The video surface is split into LEFT/CENTER/RIGHT thirds (`TapZone`/`zoneOf`). Raw taps are grouped by `TapGestureClassifier` (debounce-based single/double/triple-tap counting, since Compose's `detectTapGestures` fires per-tap with no built-in multi-tap grouping unless `onDoubleTap` is wired up too) and resolved to a `TapAction` by `interpretTap()` — see that function's doc comment for the full precedence table (multi-tap-center-zoomed → reset zoom; multi-tap-side → jump; multi-tap-center → play/pause; single-tap-center → show seek bar; single-tap-side → frame-step when paused, jump when playing). Changing tap behavior means editing `interpretTap()`'s table, not scattering conditionals through the UI.

### Zoom/pan

Linear zoom state `[1.0, 8.0]` (`ZoomPanState`, `ZoomPanMath` in `player/`) is pure/testable, ported from the desktop's wheel-zoom math. `MpvController.applyView()` converts to mpv's expected `video-zoom = log2(zoom)` and sets `video-pan-x`/`video-pan-y` directly. Pinch and drag gestures in `PlayerScreen` call `MpvController.onScale`/`onDrag`; panning is only meaningful once `zoom > 1.0`.
