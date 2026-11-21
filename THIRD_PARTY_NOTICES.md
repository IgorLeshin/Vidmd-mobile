# Third-party notices

Vidmd Mobile itself is licensed under the GNU General Public License v3.0 or later
(see [LICENSE](LICENSE)). It ships prebuilt native libraries and a few source files from
other projects, listed below with their licenses.

## Why the whole app is GPLv3

The bundled FFmpeg libraries were built with `--enable-gpl --enable-version3`, which makes
them **GPL-3.0-or-later**. An app that links against them and is distributed with them must
be distributed under GPL-3.0-or-later as well. All other components below are under licenses
compatible with that (MIT, ISC, BSD, zlib, Apache-2.0, LGPL-2.1+).

## Prebuilt native libraries (`app/src/main/jniLibs/`)

The `.so` files under `app/src/main/jniLibs/{arm64-v8a,armeabi-v7a}/` are unmodified binaries
from the **mpv-android** build, release tag `2026-08-11`
(<https://github.com/mpv-android/mpv-android/releases/tag/2026-08-11>), built by mpv-android's
own build scripts (<https://github.com/mpv-android/mpv-android/tree/2026-08-11/buildscripts>).
No source code for them is kept in this repository.

**Corresponding source.** The complete corresponding source for these binaries is the
mpv-android source tree at tag `2026-08-11`, together with the exact versions of the
dependencies its build scripts download (listed below). Versions identified in the
binaries themselves:

| File(s) | Project | Version | License | Source |
|---|---|---|---|---|
| `libmpv.so` | mpv | `v0.41.0-922-gf4d13e1c2` | GPL-2.0-or-later (built in GPL mode; parts LGPL-2.1+) | <https://github.com/mpv-player/mpv/commit/f4d13e1c2> |
| `libavcodec.so`, `libavdevice.so`, `libavfilter.so`, `libavformat.so`, `libavutil.so`, `libswresample.so`, `libswscale.so` | FFmpeg | `n9.0` | **GPL-3.0-or-later** (as configured, see below) | <https://git.ffmpeg.org/ffmpeg.git>, tag `n9.0` |
| `libplayer.so` | mpv-android JNI glue | tag `2026-08-11` | MIT | <https://github.com/mpv-android/mpv-android/tree/2026-08-11/app/src/main/jni> |
| `libc++_shared.so` | LLVM libc++ (Android NDK) | — | Apache-2.0 WITH LLVM-exception | <https://github.com/llvm/llvm-project> |

FFmpeg configure line (from `avcodec_configuration()` in the binary, arm64 build):

```
--target-os=android --enable-cross-compile --cross-prefix=aarch64-linux-android-
--cc=aarch64-linux-android23-clang --pkg-config=pkg-config --nm=llvm-nm --arch=aarch64
--cpu=armv8-a --enable-jni --enable-mediacodec --enable-mbedtls --enable-libdav1d
--enable-libxml2 --disable-vulkan --disable-static --enable-shared --enable-gpl
--enable-version3 --disable-stripping --disable-doc --disable-programs --disable-muxers
--disable-encoders --disable-devices --enable-encoder='mjpeg,png'
--enable-muxer='mov,matroska,mpegts'
```

Libraries statically linked into the binaries above (per mpv-android's build scripts):

| Library | License |
|---|---|
| libplacebo | LGPL-2.1-or-later |
| libass | ISC |
| FreeType | FreeType License (FTL) |
| HarfBuzz | MIT ("Old MIT") |
| FriBidi | LGPL-2.1-or-later |
| libunibreak | zlib |
| LuaJIT | MIT |
| dav1d | BSD-2-Clause |
| Mbed TLS | Apache-2.0 |
| libxml2 | MIT |

## Source files copied into this repository

| File | Origin | License |
|---|---|---|
| `app/src/main/kotlin/is/xyz/mpv/MPVLib.kt` | mpv-android, tag `2026-08-11` (verbatim) | MIT, full text below |
| `app/src/main/cpp/mpv/client.h`, `app/src/main/cpp/mpv/stream_cb.h` | mpv (`include/mpv/`) | ISC, full text in the files' headers |

### mpv-android: MIT License

```
Copyright (c) 2016 Ilya Zhuravlev
Copyright (c) 2016 sfan5 <sfan5@live.de>

Permission is hereby granted, free of charge, to any person obtaining a copy of this software
and associated documentation files (the "Software"), to deal in the Software without
restriction, including without limitation the rights to use, copy, modify, merge, publish,
distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the
Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or
substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING
BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM,
DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
```
