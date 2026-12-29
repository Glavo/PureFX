# Platform Hosts, Typography, and Cross-Platform Targets

This document covers PureFX's Glass windowing layer, pure-Java typography and text shaping engine, legacy OS compatibility, GraalVM `native-image` readiness, and Tier-3 target seams (WasmGC and Android).

---

## 1. Platform Support Tiers

| Tier | Target Platforms | Runtime | Windowing / Presentation | GPU / Rendering |
| :--- | :--- | :--- | :--- | :--- |
| **Tier 1** | Windows x64/ARM64 (Win10/11), Linux x64/ARM64 (Wayland & X11), macOS ARM64 (macOS 12+) | Java 25 JVM | Direct FFM (`pure-win32`, `pure-xdg`, `pure-macos`) | D3D11 / Vulkan / Metal → GL 3.3 / GLES 3.0 → SW |
| **Tier 1** | Headless (Any OS / CPU architecture) | Java 25 JVM | `headless` Glass | Pure-Java SW |
| **Tier 2** | FreeBSD (Wayland & X11), macOS x64, GraalVM 25 `native-image` desktop binaries | Java 25 JVM / GraalVM 25 AOT | Direct FFM + bundled `reachability-metadata.json` | Vulkan / Metal / D3D11 / GL 3.3 → SW |
| **Tier 2** | Legacy Windows (XP / Vista / 7, 32-bit x86 & 64-bit) | Encore JDK 25 (`stdcall` FFM on x86) / Java 25 | `pure-win32` with lazy API probes (use `web` or `headless` on 32-bit without `stdcall`) | D3D11 (Vista SP2+) / GL 3.3 → SW (GDI) |
| **Tier 2** | Legacy macOS 10.x (x64) | Custom / Encore JDK 25 | `pure-macos` with `objc_msgSend_stret`/`_fpret` + selector probing | Metal (10.11+) / GL 3.3 → SW (`CALayer`) |
| **Tier 2** | Embedded Linux / FreeBSD (Console / Single-board) | Java 25 JVM | `pure-xdg` or optional DRM/KMS (`libdrm`/GBM/EGL) | GLES 3.0 / Vulkan → SW |
| **Tier 3** | Browser-side execution (WasmGC + JS) | GraalVM Web Image *(Experimental)* | Future single-canvas Web host + single-threaded Quantum mode | WebGPU / WebGL2 / Canvas 2D SW |
| **Tier 3** | Android | Future `native-image` AOT `.so` *(Exploratory)* | Future Android NDK (`ANativeWindow` / `ALooper`) + minimal Activity bridge | GLES 3.0 / Vulkan → SW |

---

## 2. Glass Platform Architecture & FFM Safety Rules

### 2.1 Static Backend Discovery & Fail-Fast Policy

Upstream [PlatformFactory.java](file:///D:/Projects/PureFX/local/upstream/modules/javafx.graphics/src/main/java/com/sun/glass/ui/PlatformFactory.java) constructs factories via `Class.forName("com.sun.glass.ui." + ...)`. PureFX replaces this with an explicit, AOT-friendly registry (`PurePlatformRegistry`) + optional `ServiceLoader<PurePlatformProvider>` (using a constant class literal) honoring `-Dglass.platform=...` overrides:

- Built-in names are `win32`, `xdg`, `macos`, `headless` and [`web`](#35-web-host-web). Names are case-insensitive. Only an explicit `-Dglass.platform=web` starts the browser server.
- **Upstream compatibility aliases**: `windows` → `win32`, `macosx` → `macos`, `linux` / `gtk` → `xdg`.
- **Fail-Fast Semantics (Matching Upstream OpenJFX)**: When `-Dglass.platform` is unset, PureFX selects the host OS desktop platform (`win32` on Windows, `macos` on macOS, `xdg` on Linux/FreeBSD) and **never silently falls back to `headless`** if a display server is missing, desktop connection fails, or 32-bit Windows lacks Encore `stdcall` FFM support. Instead, initialization fails fast with an actionable `UnsupportedOperationException` explaining that `-Dglass.platform=headless` may be passed explicitly for offscreen execution. Similarly, requesting a mismatched desktop platform (e.g., `-Dglass.platform=win32` on Linux) fails fast rather than silently switching to `headless`.

### 2.2 FFM Engineering Guardrails

Every native host and GPU HAL follows strict safety invariants (verified statically by `internal/purefx-arch-checks`):

1. **Cached Downcalls Only**: All `MethodHandle` downcalls are linked lazily and cached in `static final` holders or device-scoped structs; `invokeWithArguments` is banned.
2. **Upcall Exception Barriers**: Every native callback stub (`WndProc`, Wayland listener, Cocoa delegate, X11 handler) wraps Java execution in an outer `Throwable` catch barrier so an exception never unwinds across foreign stack frames.
3. **Deterministic Arena Lifecycles**: Native listeners, timers, and window handles must be unregistered and drained before closing their owning `Arena`.
4. **Zero Idle Wakeups**: Event loops block natively (`GetMessageW`/`MsgWaitForMultipleObjects`, POSIX `poll()`, `NSApplication` run loop) when no animations or timers are active.
5. **Graceful Optional Symbol Probing**: OS APIs introduced after the baseline OS version (WinXP, macOS 10.9, older Linux distros) are resolved with `SymbolLookup.find(...)` returning `Optional`, never `findOrThrow(...)`.

---

## 3. Desktop Glass Hosts

### 3.1 Win32 Host (`pure-win32`)

- **System Libraries**: `kernel32.dll`, `user32.dll`, `gdi32.dll`, `shell32.dll`, `ole32.dll`, `imm32.dll`, `comdlg32.dll`; lazily probed optional libraries: `dwmapi.dll`, `shcore.dll`, `uxtheme.dll`, `winmm.dll`.
- **32-Bit Windows (`x86`) Calling Convention**:
  - Uses a Win32 ABI helper (adapted from `oruto-win32-abi` and [Encore JDK extensions](file:///D:/Projects/encore-jdk/docs/extensions.md)):
    - On 64-bit Windows (`ADDRESS.byteSize() == 8`), no extra `Linker.Option` is required.
    - On 32-bit Windows (`ADDRESS.byteSize() == 4`), probes `jdk.encore.foreign.ExtendedLinkerOptions.stdcall()` once via `MethodHandles.publicLookup()`.
    - **Fail-Fast Without `stdcall`**: If running on 32-bit Windows where `ExtendedLinkerOptions.stdcall()` is unavailable (e.g., a non-Encore 32-bit JVM), `win32` desktop initialization fails fast with an explicit `UnsupportedOperationException` instead of risking stack corruption or hanging invisibly in headless mode. Pass `-Dglass.platform=headless` explicitly to run offscreen on non-Encore 32-bit Windows.
- **Windows XP / Vista / 7 Compatibility**:
  - All structures use pointer-size-aware layouts (`MemoryLayout` computed from `ValueLayout.ADDRESS.byteSize()`) supporting both ILP32 and LLP64.
  - DPI scaling ladder: `GetDpiForWindow` / `SetProcessDpiAwarenessContext` (Win10 1703+) → `GetDpiForMonitor` via `shcore.dll` (Win8.1+) → `SetProcessDPIAware` + `GetDeviceCaps(LOGPIXELSX)` (Vista/Win7) → 96 DPI default (WinXP).
  - Window presentation: D3D11/Vulkan/WGL OpenGL 3.3 surface when GPU-accelerated; `BitBlt`/`StretchDIBits` DIB section blitting when running on `SWPipeline` (works back to WinXP).
  - Supports Win32 IME (`ImmGetContext`/`WM_IME_COMPOSITION`), OLE clipboard & drag-and-drop, common file dialogs (`IFileDialog` on Vista+ with `GetOpenFileNameW` fallback on XP), system dark-mode/accent-color platform preferences (`Platform.Preferences`), and UI Automation accessibility (Vista+/UIAutomationCore when present).

### 3.2 XDG Host (`pure-xdg`, Linux & FreeBSD)

PureFX completely drops GTK (`native-glass/gtk`), targeting XDG desktop standards directly:

- **Session Discovery**: Automatically prefers **Wayland** (`WAYLAND_DISPLAY` + `libwayland-client`) when available and falls back to **X11/XCB** (`DISPLAY` + `libxcb`) when `-Dpurefx.xdg.backend=auto` (default). Overridable via `-Dpurefx.xdg.backend=wayland|x11` (explicit protocols never fall back to the other protocol). If neither display server is reachable, initialization fails fast with an explicit error rather than silently entering `headless` mode.
- **Portable POSIX Event Loop**: Uses POSIX `poll()` (never Linux-only `epoll` in core loop) and probes both standard Linux library names (`lib*.so.N`) and FreeBSD paths (`/usr/local/lib/lib*.so`), giving first-class Linux and FreeBSD parity.
- **Wayland Support**:
  - Core protocols: `wl_compositor`, `wl_shm`, `wl_seat`, `wl_output`, `wl_data_device_manager`, `xdg_wm_base`.
  - Modern desktop extensions (probed dynamically): `xdg_decoration_unstable_v1` (SSD when supported), `wp_fractional_scale_v1` + `wp_viewporter` (crisp fractional HiDPI), `zwp_text_input_v3` (native IME), `wp_cursor_shape_v1`, `xdg_activation_v1`.
  - **Client-Side Decorations (CSD)**: On compositors without server-side decorations (e.g., GNOME Mutter) and for JavaFX's `StageStyle.EXTENDED`, PureFX renders lightweight pure-Java window decorations and drives interactive move/resize (`xdg_toplevel.move` / `resize`).
- **X11 Support**:
  - Transparent stages and popups use per-pixel alpha with a compositing manager and a 32-bit TrueColor visual at startup. Otherwise, X11 SHAPE can clip pixels below 50% opacity. This fallback has hard edges and does not advertise full transparency support.
  - Direct `libxcb` + `libxkbcommon` (`xcb-xkb`, `xcb-randr`, `xcb-icccm`, `xcb-ewmh`, `xcb-sync`, `xcb-present`/MIT-SHM).
  - Supports multi-monitor RandR topology, EWMH window states, `Xdnd` drag-and-drop, ICCCM clipboard selections, and IME via D-Bus IBus/Fcitx5 (with minimal XIM fallback where required).
- **Pure-Java D-Bus Integration**:
  - Connects directly to the session D-Bus socket (`UnixDomainSocketAddress` in Java 25 `java.nio.channels`) without linking `libdbus` or GLib!
  - Powers:
    - **XDG Desktop Portals**: Native file chooser (`org.freedesktop.portal.FileChooser`), dark/light theme & accent color (`org.freedesktop.portal.Settings` for JavaFX `Platform.Preferences`), URI opening, and Wayland `Robot` still capture via `org.freedesktop.portal.Screenshot` where permitted. ScreenCast and PipeWire support remain planned.
    - **Accessibility**: Lazy `AT-SPI2` bridge over D-Bus.

### 3.3 macOS Host (`pure-macos`)

- **Objective-C Runtime FFM Bridge**:
  - Binds `/usr/lib/libobjc.A.dylib` (`objc_getClass`, `sel_registerName`, `objc_allocateClassPair`, `class_addMethod`, `objc_registerClassPair`).
  - **Architecture-Aware Message Dispatch (Critical for macOS 10.x `x86_64`)**:
    - On `aarch64` (Apple Silicon): All calls route through `objc_msgSend`.
    - On `x86_64` (Intel macOS, including macOS 10.x): Struct returns larger than 16 bytes (such as `NSRect` = 32 bytes) **must** dispatch via `objc_msgSend_stret`; `double`/`long double` returns follow System V AMD64 ABI (`objc_msgSend_fpret` where required).
    - The internal ObjC bridge abstracts this completely behind typed helper methods so AppKit/Metal code never branches on CPU architecture.
- **Windowing, Menus & Presentation**:
  - AppKit (`NSApplication`, `NSWindow`, `NSView`, `NSScreen`, `NSMenu` for macOS global menu bar, `NSOpenPanel`/`NSSavePanel`, `NSPasteboard`, `NSDraggingDestination`, `NSTextInputClient` for IME, `NSAccessibility`).
  - Presentation layer adapts to active Prism backend: `CAMetalLayer` (Metal), `NSOpenGLContext` (OpenGL 3.3 Core for pre-Metal 10.x or fallback), or `CALayer.contents` / `CGImage` (`SWPipeline`).
  - Uses `respondsToSelector:` / `dlsym` checks for post-10.9 APIs (dark mode `NSAppearance`, `NSScreen.safeAreaInsets`, Metal 2+, etc.) so legacy macOS 10.x degrades gracefully.

### 3.4 Headless Host (`headless`)

- Retains and adapts OpenJFX 27's `com.sun.glass.ui.headless` as a first-class built-in host.
- Activated explicitly via `-Dglass.platform=headless` on any OS or CPU architecture (CI, servers, containers, and non-Encore 32-bit Windows JVMs), matching upstream OpenJFX's opt-in headless contract.

### 3.5 Web Host (`web`)

Add `-Dglass.platform=web` to the application's JVM options. The application runs on Java 25 and serves the browser client from `javafx.graphics`. The host needs no display server, native access flag or `javafx.web` dependency.

Open the full URL printed to standard error. By default the server binds to `127.0.0.1` on an available port. To share the same application on a trusted LAN, bind to a specific interface or use all interfaces and open a printed `Network` URL.

```sh
java -Dglass.platform=web -Dpurefx.web.host=0.0.0.0 -Dpurefx.web.port=8080 --module-path sdk/lib:out -m example/example.Hello
```

#### Configuration and discovery

Set properties before `Application.launch` or `Platform.startup`. JVM properties override environment variables.

| Property | Environment variable | Default and behavior |
| --- | --- | --- |
| `purefx.web.host` | `PUREFX_WEB_HOST` | `127.0.0.1`. Wildcard binds advertise local and LAN IPv4 URLs. |
| `purefx.web.port` | `PUREFX_WEB_PORT` | `0` lets the OS select a free port. |
| `purefx.web.socket` | `PUREFX_WEB_SOCKET` | Unset. A Unix domain socket path replaces the TCP listener. |
| `purefx.web.auth` | `PUREFX_WEB_AUTH` | `token` generates a fresh token at startup. `none` disables token checks. |
| `purefx.web.quiet` | `PUREFX_WEB_QUIET` | `false`. Set to `true` to suppress the startup banner. Runtime logs use `org.glavo.purefx.web`. |
| `purefx.web.endpointFile` | `PUREFX_WEB_ENDPOINT_FILE` | Unset. Atomically publish a Java properties file in an existing directory. |
| `purefx.web.openBrowser` | `PUREFX_WEB_OPEN_BROWSER` | `false`. Set to `true` to try opening the default browser for TCP listeners. |

In `Application.start(Stage)`, read `System.getProperty("purefx.web.bound.url")` for the preferred TCP URL. The endpoint file contains `host`, `port`, `socket`, `token`, `url` and comma-separated `urls`. Prefix these keys with `purefx.web.bound.` to read the corresponding system properties. Unused values are empty. Normal shutdown clears the properties and removes the endpoint file.

#### Access and interaction

Static client files are public. WebSocket upgrades require a matching HTTP `Host` and `Origin` and, by default, the startup token. The browser stores the token in `sessionStorage` and removes it from the address bar. Use the original URL to open another tab. Protect that URL, endpoint file and logs. Plain HTTP exposes the token and application traffic to the network.

For TLS, keep token authentication enabled, serve the client at the proxy root, preserve `Host` and `Origin`, and forward WebSocket upgrades at `/ws` including the query string. With a Unix socket and token authentication, append `?token=...` to the proxy URL yourself.

- All tabs share one application. The first controls input and viewport size. Other tabs display the same windows and the oldest remaining tab takes control on disconnect. Reloading reconnects to the running JVM.
- The main stage fills the viewport. Child windows, popups and modal dialogs appear inside it. The client forwards pointer, wheel, keyboard and IME input, tracks display scale and appearance preferences, and exposes controls through ARIA.
- Copy, cut and paste use browser events. Clipboard access depends on browser policy and user gestures. PNG paste accepts up to 5 MiB.
- File selection and drops upload temporary copies to the JVM, up to 256 files and 256 MiB per transfer. Folder uploads flatten paths. Saving a file of up to 256 MiB triggers a browser download after 750 ms without file changes. A pause during writing can produce a partial download.
- With the optional modules, the controlling tab displays `WebView` content in sandboxed frames and plays audio via Web Audio. Sites can forbid framing. Script evaluation is limited to inline `loadContent` documents. Audio may require a click or key press.

---

## 4. Pure-Java Typography and Text Shaping Engine

PureFX eliminates `native-font` (`directwrite.cpp`, `coretext.c`, `freetype.c`, `pango.c`, `fontpath*.c`, `dfontdecoder.c`) and replaces them with a single cross-platform pure-Java engine adapted from `oruto-font` and `oruto-text`.

### 4.1 Integration with JavaFX Font & Text Contracts

PureFX implements JavaFX's existing internal contracts cleanly so `javafx.scene.text.Text`, `TextFlow`, `TextField`, `TextArea`, and `jfx.incubator.richtext` work seamlessly:

- `FontFactory` / `PrismFontFactory` → `PureFontFactory`
- `FontResource` / `FontStrike` / `Glyph` → zero-copy `MemorySegment`-backed font faces, variation instances, and rasterized/outline glyphs
- `GlyphLayout` → `PureGlyphLayout` backed by OpenType `GSUB`/`GPOS`/`GDEF` shaping

### 4.2 Capabilities

- **Font Formats**: `TTF`, `OTF`, `TTC`, `OTC`, `WOFF`, `WOFF2` (pure-Java Brotli decoder), and pure-Java macOS `.dfont` resource-fork parsing.
- **Glyph Outlines & Color Fonts**: TrueType `glyf` (quadratic), PostScript `CFF`/`CFF2` (cubic), OpenType Variable Fonts (`fvar`/`gvar`/`HVAR`/`AVAR`), and Color Emoji (`COLRv0`/`COLRv1`, `CPAL`, `CBDT`/`CBLC`, `sbix`).
- **OpenType SVG**: Glyphs use COLR, embedded SVG, bitmap strikes and finally monochrome outlines in that order. SVG supports local references, paths, fills, strokes, gradients, clips, group opacity, blend modes and CPAL palette variables. Solid text and selection colors supply `currentColor`. Other paints use black. SVG glyphs are static and do not load external resources.
- **Unicode & Complex Shaping**: Precompiled Unicode tries for UAX #9 (Bidi), UAX #14 (Line Breaking, including Thai/Lao/Khmer/Myanmar dictionaries), UAX #29 (Grapheme Clusters), and UAX #50 (Vertical Orientation); full OpenType `GSUB`/`GPOS`/`GDEF` shaping covering Latin, Cyrillic, Greek, Arabic/Hebrew RTL, CJK, Hangul, Indic/USE scripts, Mongolian, and Emoji ZWJ sequences.
- **Glyph Rasterization**: Prism uses physical pixel sizes for grayscale and LCD masks. At up to 32 ppem, uniform upright strikes use smooth TrueType or CFF fitting when available and script-specific automatic fitting otherwise, subject to the font's `gasp` policy. Design outlines and layout advances stay independent of mask fitting.

### 4.3 Platform System Font Discovery

- **Windows**: Reads system fonts directory (`%WINDIR%\Fonts` and per-user `%LOCALAPPDATA%\Microsoft\Windows\Fonts`) and registry `Fonts` / `FontLink\SystemLink` mappings (via FFM `advapi32.dll` or direct directory scan fallback).
- **macOS**: Scans `/System/Library/Fonts`, `/Library/Fonts`, `~/Library/Fonts` and resolves standard Apple system/UI font aliases (`System`, `.SF NS`, PingFang, Helvetica Neue, etc.) across macOS 10.x through modern macOS.
- **Linux / FreeBSD**:
  - **Preferred**: Lightweight FFM lookup against installed `libfontconfig.so.1` / `libfontconfig.so` to faithfully respect user aliases (`sans-serif`, `serif`, `monospace`, CJK fallback ordering).
  - **Fallback**: Pure-Java scan of standard XDG font paths (`/usr/share/fonts`, `/usr/local/share/fonts`, `~/.local/share/fonts`, `~/.fonts`) when `libfontconfig` is unavailable.
- **Headless / Wasm / Embedded**: Supports explicit user-registered fonts (`Font.loadFont(...)`) and configurable font directories.

---

## 5. GraalVM `native-image`, Wasm, and Android Considerations

### 5.1 GraalVM 25 `native-image` (Tier 2)

1. **Reflection Audit & Elimination**:
   - Replace all ~46 `Class.forName` calls in `javafx.graphics` (pipeline selection, Glass platform selection, font factory, Decora effect peers, toolkit bootstrap) with static factories or constant `ServiceLoader` calls.
   - Keep `internal/purefx-arch-checks` enforcing zero unauthorized `Class.forName` / dynamic FFM calls in PureFX backend packages.
2. **Bundled Reachability Metadata**:
   - Each module ships `META-INF/native-image/org.glavo.purefx/<artifact>/reachability-metadata.json` declaring:
     - All FFM downcall and upcall function descriptors required by enabled platform/GPU backends
     - Built-in CSS (`modena.css`, `caspian.css`), shader bundles, Unicode trie tables, cursor/decoration resources
     - Minimal unavoidable reflection entries inside `javafx.base` / `javafx.graphics` / `javafx.controls`
3. **Documented FXML Caveat**: `FXMLLoader` and `PropertyValueFactory` reflectively access user-defined controllers and model classes; applications using FXML with `native-image` must still register their own controller/model reflection metadata (or construct UIs programmatically).

### 5.2 Tier-3 Exploratory Seams: WasmGC & Android

PureFX does **not** let Tier-3 experimental targets distort Tier-1/2 desktop architecture, but preserves clean seams so they remain viable later:

- **GraalVM Web Image (WasmGC)**:
  - *Core Architectural Gap*: OpenJFX's `QuantumToolkit` assumes separate JavaFX Application and Prism Render threads synchronized via `CountDownLatch`/`RenderLock`, plus blocking nested event loops (`Stage.showAndWait()`). Browser WasmGC runs on a single non-blocking JS event loop.
  - *Planned Seam*: Introduce an optional single-threaded cooperative frame-driver mode in `QuantumToolkit` (inline render triggered by host `requestAnimationFrame`) alongside a future `pure-wasm` Glass host and `WebGPU`/`WebGL2`/Canvas-2D backend; explicitly document that synchronous `showAndWait()` is unsupported in single-threaded browser hosts.
- **Android**:
  - *Core Architectural Gap*: Android's ART runtime does not support Java 25 FFM (`java.lang.foreign`).
  - *Planned Seam*: Target Android only via future GraalVM `native-image` AOT `.so` compilation binding Android NDK (`ANativeWindow`, `ALooper`, `EGL`/GLES 3.0 or Vulkan) through the same pluggable `PurePlatformProvider` and `HALProvider` SPIs, paired with a minimal Android Java `Activity` glue layer.
