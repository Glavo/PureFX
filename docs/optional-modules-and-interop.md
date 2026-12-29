# Optional Modules and Ecosystem Interop

This document covers PureFX's behavior for `javafx.swing`, `javafx.swt`, `javafx.print`, `javafx.web`, and `javafx.media`.

## `javafx.swing`

Upstream `javafx.swing` is pure Java except for a small JNI helper in `javafx.graphics` (`SwingInterop.c`) used by `SwingNode` to call package-private `jdk.swing.interop.LightweightFrameWrapper.overrideNativeWindowHandle`. PureFX removes that JNI helper:

- **`JFXPanel`**: Works out of the box with no extra JVM flags.
- **`SwingNode`**: Uses a cached `MethodHandle` when `jdk.unsupported.desktop/jdk.swing.interop` is opened (`--add-opens jdk.unsupported.desktop/jdk.swing.interop=javafx.swing`). Otherwise it degrades gracefully to a no-op with a one-time warning (rendering and input continue to work; only native Z-order parenting of heavyweight Swing popups benefits from `--add-opens`).

## `javafx.swt`

PureFX publishes `javafx.swt` as a pure-Java module. Supply your host Eclipse SWT JAR on the class path and add `--add-reads=javafx.swt=ALL-UNNAMED` when running on the module path.

## `javafx.print`

Because `javafx.graphics` declares `requires static java.desktop;`, printing remains available whenever `java.desktop` is present. PureFX removes the Windows `PrismPrint.c` JNI helper and falls back to the public `DialogOwner()` constructor unless `java.desktop/javax.print.attribute.standard` is opened. When `java.desktop` is absent (for example in a stripped `jlink` or `native-image` build), printing APIs fail gracefully with `UnsupportedOperationException` or report no printers.

## `javafx.web`

Add `org.glavo.purefx:javafx-web` (which brings in `jdk-jsobject`). On JDK 25, use the JDK's `jdk.jsobject` or put the PureFX JAR on `--upgrade-module-path`; on JDK 26+, resolve it on the regular module path. For `jlink`, place `build/jmods` before `$JAVA_HOME/jmods`. Neither `java.desktop` nor `javafx.media` is required for system browser engines.

```sh
java --module-path build/sdk/lib --add-modules javafx.web \
    --enable-native-access=javafx.graphics,javafx.web -cp out example.Browser
```

No browser binaries are bundled. `-Dpurefx.web.backend=auto` selects the first available engine below; passing a specific ID restricts selection to that engine.

| ID | Runtime requirement | Presentation |
| --- | --- | --- |
| `jcef` | JBR or compatible JCEF runtime (`--add-modules=jcef` if needed), `java.desktop`, display | Offscreen BGRA |
| `webview2-osr` | Windows x64/ARM64, Evergreen WebView2, Windows Graphics Capture | D3D11 shared textures (BGRA fallback) |
| `webview2` | Windows x64/ARM64, WebView2 | Child HWND |
| `wkwebview` | macOS with WebKit | Child NSView |
| `webkitgtk` | X11 on Linux/FreeBSD with WebKitGTK 4.1 or 6.0 (use `-Dpurefx.xdg.backend=x11` on Wayland) | Child X11 window |

If no engine is available, creating a `WebView` throws `UnsupportedOperationException` while other JavaFX controls keep working. PureFX never initializes GTK on the Wayland backend.

- **Presentation**: Offscreen backends (`jcef`, `webview2-osr`) support scene transforms, opacity, clips, effects, overlays, and `Node.snapshot`. Native child backends draw above scene content, use rectangular clipping, cannot be snapshotted, and reload when hidden/detached and reattached.
- **Scripting & `HTMLEditor`**: `getDocument()` returns `null`; use `executeScript` (5000 ms default timeout, configurable via `-Dpurefx.web.scriptTimeoutMillis`). Supported return types are primitives, strings, `null`, `"undefined"`, and page-scoped `JSObject` handles; assigning a `Consumer<String>` exposes a one-way JS callback. Arbitrary Java object reflection and a live mutable W3C DOM are not supported. `HTMLEditor` delegates editing commands to the active browser engine.

## `javafx.media`

Add `org.glavo.purefx:javafx-media`. It requires neither `java.desktop` nor bundled native libraries.

```sh
java --module-path build/sdk/lib --add-modules javafx.media,javafx.controls \
    --enable-native-access=javafx.graphics,javafx.media -cp out example.Player
```

`-Dpurefx.media.backend` selects decoding backends (`auto`, `none`, a single ID, or a comma-separated list). Defaults are `mf,wav,ffmpeg` on Windows, `avfoundation,wav,ffmpeg` on macOS, and `gstreamer,wav,ffmpeg` on Linux/FreeBSD.

| Backend ID | Runtime requirement | Notes |
| --- | --- | --- |
| `mf` | Windows Vista+ Media Foundation | H.264/AAC MP4, M4A, M4V, MP3, WAV; supports `file:`, `http(s):`, and in-memory `jar:`/`jrt:`/`resource:` streams |
| `avfoundation` | macOS 10.9+ (`AVFoundation` / `CoreMedia` / `CoreVideo`) | Native macOS audio/video decoding |
| `gstreamer` | Linux/FreeBSD system GStreamer 1.0 | Pull-based `appsink` pipeline without a GLib/GTK main loop |
| `wav` | Built-in pure Java | PCM / IEEE Float WAV, `WAVE_FORMAT_EXTENSIBLE`, AIFF/AIFC, ID3v2 tags |
| `ffmpeg` | Optional system FFmpeg libraries | Probe-only entry; playback falls through to later backends |
| `synthetic` | Built-in pure Java (`synthetic://`) | Deterministic generator for headless CI and smoke tests |

`-Dpurefx.media.audio` selects audio output (`auto`, `null`, `wasapi`, `waveout`, `audioqueue`, `pulse`, `alsa`, `oss`), falling back to a silent sink when no audio device is available.

Equalization (`AudioEqualizer`), FFT spectrum analysis (`AudioSpectrumListener`), playback-rate resampling, volume/balance/mute, polyphonic `AudioClip` mixing, and NV12/I420 YUV conversion are implemented in pure Java. Unsupported or unavailable codecs throw standard `MediaException` values rather than `UnsatisfiedLinkError`.
