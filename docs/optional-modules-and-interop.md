# Optional Modules and Ecosystem Interop

This document describes PureFX's compatibility strategy for `javafx.swing`, `javafx.swt`, and `javafx.print`, as well as the deferred architecture for `javafx.web` and `javafx.media`.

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
- Ensure `FXCanvas` interacts cleanly with PureFX's `PureSWPipeline` / GPU readback path when uploading rendered JavaFX frames to SWT `ImageData`.

---

## 3. `javafx.print` Without `PrismPrint.c`

Upstream `J2DPrinterJob` bridges `javafx.print` to `java.awt.print` / `javax.print` and uses a 48-line JNI helper (`PrismPrint.c`) solely to invoke the package-private constructor `javax.print.attribute.standard.DialogOwner(long)` on Windows.

- Because `javafx.graphics` declares `requires static java.desktop;`, printing remains available whenever `java.desktop` is present in the runtime.
- PureFX removes `PrismPrint.c`: `J2DPrinterJob.getAlwaysOnTop(long)` first checks reflective access if `java.desktop/javax.print.attribute.standard` is opened, and otherwise falls back cleanly to the public no-arg `new DialogOwner()` constructor (which upstream already uses on non-Windows platforms).
- When `java.desktop` is absent (e.g., stripped `jlink` or `native-image` builds), calling `Printer.getAllPrinters()` / `PrinterJob.createPrinterJob()` fails gracefully with an informative `UnsupportedOperationException` or returns no printers rather than breaking unrelated `javafx.graphics` startup.

---

## 4. Deferred Module: `javafx.web`

`javafx.web` (and `jdk.jsobject`) are **excluded from initial releases** to avoid dragging WebKit's massive C++ dependency tree into PureFX. When implemented in a later phase, `javafx.web` will use a pluggable pure-Java provider SPI (`PureWebEngineProvider` discovered via `ServiceLoader`):

### 4.1 Planned Provider Priority

1. **JCEF Provider (Opt-In / Auto-Detected when Present)**:
   - Detects JetBrains Runtime (JBR) bundled JCEF or user-packaged `jcef` (`jcefmaven` / classpath JCEF) at runtime.
   - Uses Off-Screen Rendering (OSR) frames composited directly into the JavaFX scene graph (via `PixelBuffer` or GPU shared textures), supporting JavaFX clipping, transforms, opacity, overlays, and `Node.snapshot(...)` without native airspace issues.
2. **System WebView Provider (Zero-Bundle FFM, Adapted from `oruto-webview-system`)**:
   - **Windows**: Microsoft Edge **WebView2** (probing Evergreen `EmbeddedBrowserWebView.dll` via FFM COM without bundling `WebView2Loader.dll`; supports both native child window and Windows Graphics Capture OSR to DXGI shared texture).
   - **macOS**: **`WKWebView`** via FFM Objective-C bridge.
   - **Linux / FreeBSD**: Optional system **`WebKitGTK`** probe via FFM where installed.
3. **Unsupported Platforms**:
   - Platforms lacking both JCEF and a supported system WebView (e.g., WinXP, headless servers, minimal Linux/BSD containers) cleanly report unavailability (`UnsupportedOperationException`) without affecting the rest of PureFX.

### 4.2 Explicit Semantic Boundaries vs. Upstream WebKit

Because both system WebViews and JCEF execute web content out-of-process over asynchronous IPC, PureFX's future `javafx.web` must clearly document unavoidable differences from upstream in-process WebKit:

- **Supported Well**: Navigation, HTML/URL loading, custom resource schemes, history, zoom, console/alert/confirm/prompt handlers, user-agent, cookies/storage, and JS evaluation (`executeScript` with bounded synchronous wait or async PureFX extension APIs).
- **Constrained / Best-Effort**:
  - `WebEngine.getDocument()` (synchronous live `org.w3c.dom.Document` proxy) and re-entrant synchronous Java↔JS `JSObject` round-trips cannot be implemented without deadlock risk over async multi-process engines; these APIs will be explicitly scoped as limited or unsupported depending on the provider.
  - Native child-window WebView hosts (non-OSR) are subject to OS airspace rules (always painted above JavaFX nodes) unless OSR composition is active.

---

## 5. Deferred Module: `javafx.media`

`javafx.media` is also **excluded from initial releases**.

- Upstream `javafx.media` bundles GStreamer, GLib, libffi, and platform codec glue.
- If added in a later phase, it will follow the same zero-bundle, provider-SPI pattern (FFM bindings to native OS media frameworks such as Windows Media Foundation, macOS AVFoundation, or system GStreamer/FFmpeg libraries where present, returning clean unsupported errors elsewhere).
