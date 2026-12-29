# Optional Modules and Ecosystem Interop

This document describes PureFX's compatibility strategy for `javafx.swing`, `javafx.swt`, `javafx.print` and `javafx.web`, and the proposed architecture for `javafx.media`.

---

## 1. `javafx.swing` Compatibility (Included in Initial Scope)

Upstream `javafx.swing` contains **zero native code of its own** and communicates with AWT/Swing through JDK's `jdk.unsupported.desktop` module (`jdk.swing.interop.*`).

### Eliminating the Single Hidden JNI Dependency (`SwingInterop.c`)

In upstream OpenJFX, `SwingNodeInteropN.overrideNativeWindowHandle(...)` delegates to a 50-line JNI helper in `javafx.graphics` (`SwingInterop.c`) solely because `jdk.swing.interop.LightweightFrameWrapper.overrideNativeWindowHandle(long, Runnable)` is package-private in `jdk.unsupported.desktop`.

PureFX removes `SwingInterop.c` completely and handles this in pure Java:

- **`JFXPanel` (JavaFX inside Swing)**: Does not call `overrideNativeWindowHandle` at all; works out of the box with zero extra JVM flags by rendering JavaFX frames into a shared offscreen pixel buffer / `BufferedImage`.
- **`SwingNode` (Swing inside JavaFX)**:
  - Attempts a cached `MethodHandle` lookup to `LightweightFrameWrapper.overrideNativeWindowHandle(long, Runnable)` when `jdk.unsupported.desktop/jdk.swing.interop` is opened to `javafx.swing`.
  - If the package is not opened (default strict JPMS without `--add-opens`), degrades gracefully to a no-op with a single diagnostic warning (rendering and input still work; only native OS Z-order parenting of heavyweight Swing popups on macOS/Windows benefits from optional `--add-opens jdk.unsupported.desktop/jdk.swing.interop=javafx.swing`).

---

## 2. `javafx.swt` Compatibility (Included in Initial Scope)

Upstream `javafx.swt` consists of 6 pure-Java files (`FXCanvas`, `SWTFXUtils`, `SWTEvents`, `SWTCursors`, `CustomTransfer`, `package-info`) with zero native methods.

- PureFX ships a `javafx.swt` module. Supply the host Eclipse SWT JAR on the class path and add `--add-reads=javafx.swt=ALL-UNNAMED` when using the module path. The SWT implementation and its platform libraries are supplied by the application.
- Ensure `FXCanvas` interacts cleanly with PureFX's `SWPipeline` / GPU readback path when uploading rendered JavaFX frames to SWT `ImageData`.

---

## 3. `javafx.print` Without `PrismPrint.c`

Upstream `J2DPrinterJob` bridges `javafx.print` to `java.awt.print` / `javax.print` and uses a 48-line JNI helper (`PrismPrint.c`) solely to invoke the package-private constructor `javax.print.attribute.standard.DialogOwner(long)` on Windows.

- Because `javafx.graphics` declares `requires static java.desktop;`, printing remains available whenever `java.desktop` is present in the runtime.
- PureFX removes `PrismPrint.c`: `J2DPrinterJob.getAlwaysOnTop(long)` first checks reflective access if `java.desktop/javax.print.attribute.standard` is opened, and otherwise falls back cleanly to the public no-arg `new DialogOwner()` constructor (which upstream already uses on non-Windows platforms).
- When `java.desktop` is absent (e.g., stripped `jlink` or `native-image` builds), calling `Printer.getAllPrinters()` / `PrinterJob.createPrinterJob()` fails gracefully with an informative `UnsupportedOperationException` or returns no printers rather than breaking unrelated `javafx.graphics` startup.

---

## 4. `javafx.web`

Use `org.glavo.purefx:javafx-web` on the module path. It brings in `jdk-jsobject`.
JDK 25 can use its system `jdk.jsobject` or the PureFX JAR on `--upgrade-module-path`.
JDK 26 and later resolve the PureFX JAR on the ordinary module path. For `jlink`,
place `build/jmods` before `$JAVA_HOME/jmods`. Neither `java.desktop` nor
`javafx.media` is required for the system engines.

```sh
java --module-path build/sdk/lib --add-modules javafx.web \
    --enable-native-access=javafx.graphics,javafx.web -cp out example.Browser
```

On the class path use `--enable-native-access=ALL-UNNAMED`. No browser binaries
are packaged. `-Dpurefx.web.backend=auto` uses the first available option in
the following table. A specific ID restricts selection to that engine.

| ID | Runtime requirement | Presentation |
| --- | --- | --- |
| `jcef` | JBR with JCEF or a compatible JCEF runtime providing `CefRenderingWithHandler`, `java.desktop` and a display | Offscreen BGRA |
| `webview2-osr` | Windows x64/ARM64, Evergreen WebView2 and Windows Graphics Capture | D3D11 shared textures, BGRA fallback |
| `webview2` | Windows x64/ARM64 and WebView2 | Child HWND |
| `wkwebview` | macOS with WebKit | Child NSView |
| `webkitgtk` | X11 on Linux or FreeBSD with WebKitGTK 4.1 or 6.0 | Child X11 window |

Resolve `jcef` with `--add-modules=jcef` if needed. PureFX uses the JBR launch
configuration or an existing CefApp. The application owns any pre-existing
CefApp. JCEF requires its own compatible native runtime and may require
XWayland for its AWT component even when Glass uses Wayland. PureFX never
starts GTK on the Wayland backend. Use `-Dpurefx.xdg.backend=x11` with
XWayland for WebKitGTK. Creating a browser without an available engine
throws `UnsupportedOperationException` and leaves other JavaFX controls usable.

Automatic selection uses WebView2 OSR with D3D11. Forcing it on another
pipeline allows pixel readback. OSR supports scene transforms, opacity, clips,
effects, overlays and snapshots. Native children draw above scene content,
use rectangular clipping and cannot be captured by `Node.snapshot`. They
need a visible attached `WebView`. System navigation requested before
attachment is queued. Hiding or detaching the window releases the browser
and reattaching reloads the document. In-page state may be lost.

### Scripting and editing

- `getDocument()` returns `null`. Use `executeScript` for page queries.
  Scripts run through a nested FX event loop with a default 5000 ms deadline
  configurable with `-Dpurefx.web.scriptTimeoutMillis`. Timeouts, stale handles
  and reentrant synchronous script calls throw `JSException`.
- Return values include strings, numbers, booleans, null, the string
  `undefined` and page-scoped `JSObject` handles. A `Consumer<String>` set as a
  member becomes a one-way function. Only expose callbacks to trusted pages.
  Arbitrary Java object reflection and a live mutable W3C DOM are unsupported.
- `HTMLEditor` uses an editable HTML body and browser editing commands. Its
  toolbar exposes common formatting and list operations. Command availability
  depends on the browser. Printing uses the offscreen view.
- Browser profiles, cache paths and user agents can be fixed at browser startup.
  Set them before attaching the view. JCEF settings may be shared across views.
  Do not use the script property as a security boundary for untrusted content.

Run `./gradlew :javafx-web:test` for the headless mock or use a desktop
smoke test with an installed engine, for example
`./gradlew :javafx-web:webSmoke "-Ppurefx.web.backend=webview2-osr" "-Ppurefx.gpu.backend=d3d11"`.

## 5. `javafx.media`

Use `org.glavo.purefx:javafx-media` on the module path (or include it in `jlink`
from `build/jmods`). It requires neither `java.desktop` nor any bundled native
binaries (no GStreamer, GLib, libffi, or JNI libraries are shipped).

```sh
java --module-path build/sdk/lib --add-modules javafx.media,javafx.controls \
    --enable-native-access=javafx.graphics,javafx.media -cp out example.Player
```

On the class path use `--enable-native-access=ALL-UNNAMED`.

### Media Backends & Audio Sinks

`-Dpurefx.media.backend` selects decoding backends (`auto`, `none`, a single ID,
or a comma-separated fallback list). Defaults are `mf,wav,ffmpeg` on Windows,
`avfoundation,wav,ffmpeg` on macOS, and `gstreamer,wav,ffmpeg` on Linux/FreeBSD.

| Backend ID | Runtime requirement | Notes |
| --- | --- | --- |
| `mf` | Windows Vista+ (`mfplat.dll`, `mfreadwrite.dll`, `ole32.dll`, `shlwapi.dll`) | H.264/AAC MP4, M4A, M4V, MP3, WAV; `file:`, `http(s):`, and in-memory `jar:`/`jrt:`/`resource:` streams (zero temp files) |
| `avfoundation` | macOS 10.9+ (`AVFoundation`, `CoreMedia`, `CoreVideo`) | Architecture-aware `objc_msgSend_stret` dispatch for `CMTime`/`CMTimeRange` on x86_64 |
| `gstreamer` | Linux / FreeBSD system GStreamer 1.0 (`libgstreamer-1.0.so.0`, `libgstapp-1.0.so.0`, `libgobject-2.0.so.0`, `libglib-2.0.so.0`) | `appsink` pull pipeline; never starts a GLib/GTK main loop |
| `wav` | Built-in pure Java | Uncompressed PCM 8/16/24/32-bit, IEEE Float 32/64-bit, `WAVE_FORMAT_EXTENSIBLE`, AIFF/AIFC (`NONE`/`sowt`/`fl32`/`fl64`), ID3v2 tag reader |
| `ffmpeg` | Optional system `libavformat`/`libavcodec`/`libavutil`/`libswscale`/`libswresample` | Version probe only. Playback skips this entry and can use a later decoder. |
| `synthetic` | Built-in pure Java (`synthetic://`) | Deterministic audio/video generator for headless CI and smoke tests |

`-Dpurefx.media.audio` selects audio output (`auto`, `null`, `wasapi`, `waveout`,
`audioqueue`, `pulse`, `alsa`, `oss`). Audio falls back cleanly to a silent
`NullAudioSink` when no hardware audio endpoint is available.

### Pure-Java DSP & Graceful Errors

- Equalization (`AudioEqualizer` / `EqualizerBand`), spectrum analysis
  (`AudioSpectrumListener`, Hann-windowed radix-2 FFT), playback rate
  resampling (`0.0` to `8.0`), volume/balance/mute, `AudioClip` polyphonic
  mixing (up to 32 voices with priority eviction), and BT.601/BT.709 NV12/I420
  conversion are all implemented in pure Java.
- `BGRA_PRE` video frames share the same memory byte order as little-endian
  `INT_ARGB_PRE`, enabling zero-copy `MediaFrame` views and direct GPU upload.
- Missing codecs or unsupported formats throw standard JavaFX `MediaException`
  (`MEDIA_UNSUPPORTED`, `MEDIA_UNAVAILABLE`, `MEDIA_INACCESSIBLE`) without
  `UnsatisfiedLinkError`.

Run `./gradlew :javafx-media:test` for the headless suite, or exercise desktop
playback with:

```sh
./gradlew :javafx-media:mediaSmoke -Ppurefx.media.backend=mf,wav -Ppurefx.gpu.backend=d3d11 -Ppurefx.media.file=file:///path/to/video.mp4
```
