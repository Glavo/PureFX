# Phase 4b verification

Phase 4b adds `javafx.media` (`org.glavo.purefx:javafx-media`) with pure-Java
DSP and decoders, a deterministic `synthetic:` provider, and zero-bundle FFM
system backends (Windows Media Foundation, macOS AVFoundation, Linux/FreeBSD
GStreamer 1.0, optional FFmpeg probe, and thin WASAPI/`waveOut`, `AudioQueue`,
and PulseAudio/ALSA/OSS audio sinks). The module ships zero bundled native
binaries, zero JNI `native` methods, and zero dependency on `java.desktop`.
`javafx-web` dropped its temporary `mediaStub` source set and now compiles
against `:javafx-media`, bringing the published module count to 11.

All Windows checks below ran on a Windows x64 workstation with GraalVM
`25.6.5.1+4.1` (no bundled JavaFX).

## Verification matrix

| Area | Command / Tool | Result |
| --- | --- | --- |
| Public/protected API compatibility | `javap -protected` vs OpenJFX 25.0.4 `javafx.media.jar` | 16/16 types in `javafx.scene.media.*`, 100% match |
| Unit & Windows integration suite | `:javafx-media:test` (with real MP4/MP3/M4A/`jar:`/audio fixtures) | 22 passed, 0 failed, 0 skipped |
| JVM media smoke (synthetic & MF) | `:javafx-media:mediaSmoke` | 5 profiles passed: synthetic headless (`sw`, `null` audio) and MF + WAV `AudioClip` on `sw`, `d3d11`, `vk`, `gl` |
| Native Image (synthetic headless) | `:javafx-media:nativeMediaSmoke` | `media-smoke.exe` (52.44 MiB, 44.3s) passed |
| Native Image (MF + D3D11 + audio) | `media-smoke.exe` with `mf,wav`, `d3d11`, `auto` audio | Passed (`AudioClip`, video frames, seek, spectrum) |
| Full check & packaging | `check assembleLocal assembleSDK assembleJMODs :purefx-arch-checks:headlessSmoke :purefx-arch-checks:classpathSmoke --configuration-cache` | `BUILD SUCCESSFUL` in 1m 53s; 11 SDK JARs, 11 JMODs |
| Architecture & web checks | `:purefx-arch-checks:test`, `:javafx-web:test` | 7/7 and 5/5 passed (0 failed, 0 skipped) |

### Test suite breakdown (`:javafx-media:test`)

- `test.media.DspTest`: 6 passed (equalizer, FFT spectrum, resampler, master clock, YUV converter, polyphonic mixer).
- `test.media.WavAiffDecoderTest`: 5 passed (PCM/IEEE float, `WAVE_FORMAT_EXTENSIBLE`, AIFF/AIFC, metadata, seek).
- `test.media.MediaPlayerHeadlessTest`: 3 passed.
- `test.media.MediaSystemABITest`: 2 passed (registered FFM signatures and `javafx.scene.media.MediaView` reflection entry match `reachability-metadata.json` byte-for-byte; `objc_msgSend_stret` selection for `CMTime`/`CMTimeRange` on x86_64).
- `test.media.WindowsMediaIntegrationTest`: 6 passed (Media Foundation H.264/AAC MP4 + seek, MP3, M4A, zero-temp-file `jar:` MP4 stream via `SHCreateMemStream` + `MFCreateMFByteStreamOnStream`, `wav` backend rejection of MP4, real WASAPI and `waveOut` open/write/close).

### Smoke output details

- `:javafx-media:mediaSmoke` synthetic headless produced `Frame1=ffff0028`,
  `Frame2=ffff0035`, `spectrum=7`. Media Foundation + WAV `AudioClip` across
  `sw`, `d3d11`, `vk`, and `gl` reported `size=160x120`, `duration=1500.0 ms`,
  `tracks=2`, `Frame1=ffffff00`, `Frame2=ffffff00`, `spectrum=8`.
- GraalVM `25.6.5.1+4.1` built `media-smoke.exe` (52.44 MiB) in 44.3s:
  - Synthetic headless (`-Dglass.platform=headless -Dprism.order=sw -Dpurefx.media.backend=synthetic -Dpurefx.media.audio=null`):
    `READY ... duration=1500.0 ms size=160x120 tracks=2`,
    `Frame1 center=ffff0025 time=402.03929999999997 ms spectrum=7`,
    `Frame2 center=ffff0028 time=700.005 ms`, `Media smoke passed`.
  - Real Windows Media Foundation + D3D11 + WAV `AudioClip`:
    `AudioClip smoke OK`, `READY ... duration=1500.0 ms size=160x120 tracks=2`,
    `Frame1 center=ffffff00 time=421.9999333333334 ms spectrum=8`,
    `Frame2 center=ffffff00 time=700.0 ms`, `Media smoke passed`.
- `:purefx-arch-checks:headlessSmoke` passed for both the stripped `jlink`
  image (without `javafx.media`) and `headlessMediaSmoke` (with `javafx.media`
  and without `java.desktop`). In `headlessMediaSmoke`, `HeadlessSmoke`
  constructs `Media` before `Platform.startup(...)`, so the background
  `PureFX-MetadataParser` thread prints an `IllegalStateException: Toolkit not initialized`
  stack trace before the toolkit starts; the smoke probe itself exits 0.

## Reproduction

Use JDK 25 without bundled JavaFX (for example GraalVM 25 or Temurin 25). On
PowerShell, quote every `-D...` and `-P...` argument passed to `gradlew.bat`.

```pwsh
$env:JAVA_HOME = '<path-to-non-javafx-jdk-25>'
$env:GRAALVM_HOME = '<path-to-graalvm-25>'

# Unit tests + optional Windows integration fixtures
.\gradlew.bat :javafx-media:test `
  "-Dpurefx.media.test.mp4=<dir>\sample.mp4" `
  "-Dpurefx.media.test.mp3=<dir>\sample.mp3" `
  "-Dpurefx.media.test.m4a=<dir>\sample.m4a" `
  "-Dpurefx.media.test.jar=jar:<file-uri-to-bundle.jar>!/media/sample.mp4" `
  "-Dpurefx.media.test.audio=true" `
  --configuration-cache

# Synthetic headless smoke
.\gradlew.bat :javafx-media:mediaSmoke `
  "-Ppurefx.media.headless=true" "-Ppurefx.media.backend=synthetic" "-Ppurefx.media.audio=null" `
  --configuration-cache

# Windows Media Foundation + WAV AudioClip smoke (sw, d3d11, vk, or gl)
.\gradlew.bat :javafx-media:mediaSmoke `
  "-Ppurefx.gpu.backend=d3d11" "-Ppurefx.media.backend=mf,wav" "-Ppurefx.media.audio=auto" `
  "-Ppurefx.media.file=<file-uri-to-sample.mp4>" "-Ppurefx.media.wav=<file-uri-to-sample.wav>" `
  --configuration-cache

# GraalVM Native Image smoke
.\gradlew.bat :javafx-media:nativeMediaSmoke --configuration-cache

# Full verification and packaging
.\gradlew.bat check assembleLocal assembleSDK assembleJMODs `
  :purefx-arch-checks:headlessSmoke :purefx-arch-checks:classpathSmoke `
  --configuration-cache
```

## Limits and untested hosts

- **macOS (`AVFoundationBackend`, `MacOSAudioSink` / `AudioQueue`)**: Compiled
  and statically verified (`MediaSystemABITest` checks ABI registration and
  `objc_msgSend_stret` selection for `CMTime`/`CMTimeRange` on x86_64). Not
  executed locally because no macOS host was available.
- **Linux / FreeBSD (`GStreamerBackend`, `XDGAudioSink` PulseAudio/ALSA/OSS)**:
  Compiled and statically verified. The local WSL environment has
  `libgstreamer-1.0.so.0`, `libgstapp-1.0.so.0`, `libpulse-simple.so.0`, and
  `libasound.so.2`, but only a JavaFX-bundled BellSoft JDK 25 was installed
  there, so runtime execution on Linux/FreeBSD remains for CI or a host with a
  non-JavaFX JDK 25.
- **Windows x86 (32-bit) and legacy Windows**: 32-bit Windows stdcall linking
  requires an Encore JDK providing `jdk.encore.foreign.ExtendedLinkerOptions.stdcall`.
  On legacy systems without Media Foundation (such as Windows XP/Vista without
  platform updates), playback falls back to pure-Java WAV/AIFF and `winmm.dll`
  `waveOut` (not executed locally).
- **`FFmpegBackend`**: Probe-only placeholder that looks up system
  `libavformat`/`libavcodec` libraries; actual decoding is delegated to OS
  backends and pure-Java decoders.
- **Legacy and DRM formats**: FLV and FXM are rejected unconditionally. DRM,
  FairPlay, PlayReady, and encrypted HLS streams are not implemented.
