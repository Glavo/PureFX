# Platform Hosts and Typography

This document covers PureFX's Glass windowing hosts, browser host, and pure-Java typography engine.

## Supported Platforms

| Platform | Windowing Host | Rendering |
| --- | --- | --- |
| Windows x64 / ARM64 | `win32` (FFM) | D3D11, OpenGL 2.1+, Vulkan (opt-in), SW |
| Windows x86 (Encore JDK) | `win32` (FFM + `stdcall`) | OpenGL 2.1+, D3D11 (Vista SP2+), SW |
| Linux / FreeBSD (Wayland & X11) | `xdg` (FFM, zero GTK) | Vulkan, OpenGL 2.1+, GLES 2.0+, SW |
| macOS (ARM64 & x64) | `macos` (FFM ObjC/AppKit) | Metal (10.11+), OpenGL 2.1+, SW |
| Haiku and other 64-bit desktops with SDL 3.2+ | `sdl` (FFM, experimental) | SW |
| Any OS (offscreen) | `headless` | SW |
| Any OS (browser) | `web` | WebGL 2, SW (Canvas 2D) |

## Glass Platform Selection

PureFX discovers Glass hosts through an AOT-friendly registry and `ServiceLoader` instead of `Class.forName`. Use `-Dglass.platform=...` (case-insensitive) to override selection:

- Built-in hosts: `win32`, `xdg`, `macos`, `sdl`, `headless`, and `web`.
- Upstream compatibility aliases: `windows` → `win32`, `macosx` → `macos`, `linux` / `gtk` → `xdg`.
- **Fail-fast policy**: When `-Dglass.platform` is unset, PureFX selects the native desktop host and never falls back silently to `headless` or `web` if no display is available or a 32-bit JVM lacks Encore `stdcall` support. Pass `-Dglass.platform=headless` or `-Dglass.platform=web` explicitly when running without a desktop display.

## Desktop Hosts

### Win32 (`win32`)

- Direct FFM bindings to core Win32 libraries with optional API probing for older Windows versions (DPI scaling ladder, dark-mode preferences, `IFileDialog` with `GetOpenFileNameW` fallback, UI Automation when present).
- Supports Win32 IME, OLE clipboard and drag-and-drop, and GDI DIB presentation for `SWPipeline`.
- On 32-bit x86 Windows, requires an [Encore JDK](https://github.com/Glavo/encore-jdk) providing `stdcall` FFM support; non-Encore 32-bit JVMs fail fast unless `headless` or `web` is selected explicitly.

### SDL3

Use `-Dglass.platform=sdl` (alias `sdl3`) with a 64-bit JDK and SDL 3.2 or later in the SDL3 series. Install SDL separately and make its shared library available to the system loader. PureFX looks for `SDL3.dll` on Windows, `libSDL3.0.dylib` or `libSDL3.dylib` on macOS, and `libSDL3.so.0` or `libSDL3.so` on other hosts. The default Prism pipeline is `sw`.

Haiku tries SDL3 first. If initialization fails, automatic selection retries the XDG compatibility host. Explicit `-Dglass.platform=sdl` and `-Dglass.platform=xdg` keep startup on the requested host. Other desktops retain their usual defaults.

The SDL host owns the video event queue. It supports software window surfaces, popups, keyboard and mouse input, text composition, system cursors, and text clipboard exchange. Driver support varies. Transparent windows, native file choosers, drag and drop, and GPU presentation are not implemented on this host.

Set `PUREFX_TEST_SDL=1` and run `./gradlew :javafx-graphics:test --tests 'test.org.glavo.purefx.glass.sdl.*'` to exercise the installed SDL3 library with its dummy video driver.

### XDG (`xdg` — Unix desktops)

Unix hosts other than macOS and Haiku default to XDG. This host requires a 64-bit JVM with native FFM support and a known `poll()` ABI. Linux and FreeBSD are the primary targets. OpenBSD, NetBSD, DragonFly BSD, SunOS (including illumos), AIX, GNU Hurd, Haiku and Redox have experimental ABI mappings. These mappings do not imply a working JDK port or a native desktop backend. XDG on Haiku and Redox requires an X11 or Wayland compatibility layer and uses ordinary XCB transfers on X11.

For other LP64 ports, implement `org.glavo.purefx.spi.UnixABIProvider` in a module that requires `javafx.graphics` and register it with `provides org.glavo.purefx.spi.UnixABIProvider with ...`. Classpath providers use `META-INF/services/org.glavo.purefx.spi.UnixABIProvider`. Built-in profiles take precedence. The first provider matching `os.name` supplies the process ABI. Unknown hosts fail before the event loop starts.

Use the target C headers for errno values, pipe flags and limits, pollfd layout, and shared memory. Leave `systemV` empty to use ordinary XCB transfers. Providers require the existing LP64 function signatures and a compatible Wayland or X11 client library.

Wayland probes a shared mapping before connecting, trying a private POSIX shared object if a memory file is unavailable. In automatic mode, a failed probe allows X11 selection. X11 uses ordinary image uploads when MIT-SHM or System V shared memory is unavailable. Software presentation and capture support 24- and 32-bit depths stored in 32-bit pixels in either server byte order.

PureFX resolves shared libraries by name through the system loader. On AIX, it also tries matching archive members such as `libxcb.a(libxcb.so.1)`. Libraries installed in nonstandard directories must be on the loader search path.

- **Session selection**: Glass and EGL share `-Dpurefx.xdg.backend=auto` by default. They try Wayland when `WAYLAND_SOCKET` or `WAYLAND_DISPLAY` is set, then X11 when `DISPLAY` is set. If all three are unset or blank, they try the default Wayland connection, then X11. This allows in-process compatibility layers such as HaiWay on Haiku to provide a display without a socket name. Setting `wayland` or `x11` tries only that protocol, even without environment variables. X11 requires an XCB implementation.
- **Wayland**: Direct `libwayland-client` bindings supporting HiDPI fractional scaling, server-side and client-side decorations (including `StageStyle.EXTENDED`), `text-input-v3` IME, clipboard, and drag-and-drop.
- **X11**: Direct `libxcb` and `libxkbcommon` bindings supporting RandR multi-monitor layouts, EWMH states, ICCCM clipboard, `Xdnd`, and D-Bus IBus/Fcitx5 IME. Transparent stages use per-pixel alpha with a compositor and 32-bit TrueColor visual, falling back to hard-edged X11 SHAPE clipping when compositing is unavailable.
- **Pure-Java D-Bus**: Connects directly over Java 25 Unix domain sockets (no `libdbus` or GLib) for XDG Desktop Portals (file chooser, theme/accent preferences, URI opening, Screenshot capture) and lazy AT-SPI2 accessibility.

### macOS (`macos`)

- Direct FFM bindings to the Objective-C runtime (`libobjc.A.dylib`) and AppKit (`NSApplication`, `NSWindow`, `NSView`, global `NSMenu`, file panels, pasteboard, drag-and-drop, IME, and accessibility).
- Automatically handles `x86_64` struct/float message dispatch (`objc_msgSend_stret` / `_fpret`) alongside `aarch64` `objc_msgSend`, and probes post-10.9 selectors dynamically.
- Presents via `CAMetalLayer` (Metal), `NSOpenGLContext` (OpenGL), or `CALayer` (`SWPipeline`).

### Headless (`headless`)

- Adapted from OpenJFX's built-in headless Glass host for CI, servers, and offscreen rendering via `-Dglass.platform=headless`.

## Web Host

Launch with `-Dglass.platform=web` to run the application on the JVM and interact with it from a browser. No display server, native-access flag, or `javafx.web` dependency is required.

By default the server binds to `127.0.0.1` on an ephemeral port and prints a tokenized URL to standard error. To share on a trusted LAN, bind a network interface:

```sh
java -Dglass.platform=web -Dpurefx.web.host=0.0.0.0 -Dpurefx.web.port=8080 --module-path sdk/lib:out -m example/example.Hello
```

### Configuration

Set system properties before `Application.launch` or `Platform.startup` (JVM properties override environment variables):

| Property | Environment variable | Default and behavior |
| --- | --- | --- |
| `purefx.web.host` | `PUREFX_WEB_HOST` | `127.0.0.1`. Wildcard binds advertise local and LAN IPv4 URLs. |
| `purefx.web.port` | `PUREFX_WEB_PORT` | `0` (OS selects a free port). |
| `purefx.web.socket` | `PUREFX_WEB_SOCKET` | Unset. Unix domain socket path replacing the TCP listener. |
| `purefx.web.auth` | `PUREFX_WEB_AUTH` | `token` (random startup token). `none` disables token checks. |
| `purefx.web.quiet` | `PUREFX_WEB_QUIET` | `false`. Suppresses the startup banner (`org.glavo.purefx.web` handles logs). |
| `purefx.web.endpointFile` | `PUREFX_WEB_ENDPOINT_FILE` | Unset. Atomically writes bound connection details as a properties file. |
| `purefx.web.openBrowser` | `PUREFX_WEB_OPEN_BROWSER` | `false`. Attempts to open the default browser for TCP listeners. |

After startup, bound details are exposed via `purefx.web.bound.*` system properties (`host`, `port`, `socket`, `token`, `url`, `urls`) and cleared on normal shutdown.

### Access and Behavior

- **Security & reverse proxies**: WebSocket upgrades require matching `Host` and `Origin` headers and, by default, the startup token. Plain HTTP does not encrypt traffic. Behind a TLS proxy, keep token auth enabled, serve at the proxy root, preserve `Host`/`Origin`, and forward WebSocket upgrades at `/ws` with query parameters.
- **Sessions**: All connected tabs share one JVM application; the oldest tab controls input and viewport size, and reloading reconnects seamlessly.
- **Interaction & files**: Forwards pointer, wheel, keyboard, IME, HiDPI scale, theme preferences, ARIA semantics, and browser clipboard events. File pickers and drops upload temporary copies to the JVM; saving triggers a browser download.
- **Optional modules**: With `javafx.web` or `javafx.media`, the controlling tab displays `WebView` content in sandboxed frames (inline script evaluation only) and plays audio through Web Audio.

## Pure-Java Typography and Text Shaping

PureFX replaces native font engines (`DirectWrite`, `CoreText`, `FreeType`, `Pango`) with a single cross-platform pure-Java engine implementing JavaFX's `FontFactory`, `FontStrike`, and `GlyphLayout` contracts:

- **Font formats**: `TTF`, `OTF`, `TTC`, `OTC`, `WOFF`, `WOFF2` (pure-Java Brotli), and macOS `.dfont` resource forks.
- **Outlines, color, and SVG**: TrueType (`glyf`), PostScript (`CFF`/`CFF2`), variable fonts, color fonts (`COLRv0`/`COLRv1`, `CPAL`, `CBDT`/`CBLC`, `sbix`), and static OpenType SVG glyphs.
- **Unicode & shaping**: Precompiled Unicode tries (Bidi, Line Breaking, Grapheme Clusters, Vertical Orientation) and OpenType `GSUB`/`GPOS`/`GDEF` shaping across Latin, RTL, CJK, Hangul, Indic/USE, Mongolian, and Emoji ZWJ sequences.
- **Glyph rasterization**: Grayscale and LCD subpixel masks with smooth TrueType/CFF and script-specific auto-fitting at small sizes (honoring `gasp`), while keeping layout advances independent of mask fitting.
- **System font discovery**:
  - **Windows**: System and user `Fonts` directories plus Windows registry font/fallback links.
  - **macOS**: Standard system and user `Library/Fonts` paths with Apple UI font aliases.
  - **Unix desktops**: FFM lookup via `libfontconfig` when available, with pure-Java XDG font directory scan fallback.
  - **Headless / Web**: Explicit `Font.loadFont(...)` and system/configured font directories.
