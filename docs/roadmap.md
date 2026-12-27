# PureFX Implementation Roadmap & Verification Plan

This roadmap sequences PureFX into incremental, testable milestones so that every phase produces a working, verifiable build rather than accumulating an unrunnable monolith.

---

## Phase 0 — Repository Bootstrap, Build System & Static Guardrails

**Objective**: Establish a clean Gradle 9 / Java 25 multi-module build importing non-media/non-web OpenJFX 27.0.1.1 Java sources, stripped of all native C/C++/Objective-C code.

### Key Deliverables
- Gradle 9 Kotlin DSL `build-logic` plugins for Java 25 (`--release 25`), JPMS compilation, test execution, `jmod` creation, SDK zip assembly, and Maven Central publishing under `org.glavo.purefx`.
- Module scaffolding under `modules/` (`javafx-base`, `javafx-graphics`, `javafx-controls`, `javafx-fxml`, `javafx-swing`, `javafx-swt`, `jfx-incubator-input`, `jfx-incubator-richtext`, `purefx-bom`).
- `requires static java.desktop` applied to `javafx.base` and `javafx.graphics`; `PrismPrint.c` and `SwingInterop.c` replaced by pure-Java reflective-with-fallback helpers; `NativeLibLoader` neutralized.
- `tools/purefx-jslc` initial setup capable of generating pure-Java `JSW` Decora peers (and laying the Shader IR foundation).
- `internal/purefx-arch-checks` enforcing zero native library loading, quarantined FFM calls, and AOT metadata consistency.

### Exit Criteria
- `./gradlew check --configuration-cache` compiles all 8 modules on JDK 25 with zero native toolchains.
- Upstream `javafx.base` and `javafx.fxml` unit test suites pass.
- Universal `purefx-sdk` and `purefx-jmods` archives build cleanly, and a `jlink` smoke test succeeds without `java.desktop`.

---

## Phase 1 — Pure-Java Engine Closure (Headless + Software Rasterizer + Typography + JPEG)

**Objective**: Achieve a 100% functional, pixel-accurate, zero-native JavaFX runtime in headless mode.

### Key Deliverables
- **Pure-Java Typography & Shaping** (adapted from `oruto-font` + `oruto-text` under GPLv2+CE with Glavo copyright): `PureFontFactory`, `PureFontResource`, `PureFontStrike`, `PureGlyphLayout`, variable/color font support, system font discovery.
- **Pure-Java JPEG Decoder** replacing `native-iio` (`libjpeg`).
- **High-Performance Pure-Java Software Rasterizer (`PureSWPipeline`)**:
  - 32 × 32 tiled renderer, 4 × 4 sparse-strip analytical AA, multi-lane deterministic worker pool, `IntDamageRegion` coalescing, zero steady-state frame allocations, LCD & grayscale text blitting, Decora `JSW` + optimized blur/shadow fast paths.
- **Headless Glass** (`com.sun.glass.ui.headless`) wired via static `PurePlatformRegistry` (no `Class.forName`).
- `internal/purefx-benchmarks` JMH suites for software rasterizer & text shaping.

### Exit Criteria
- Upstream `javafx.graphics` and `javafx.controls` headless unit tests run and pass against `PureSWPipeline` + `PureFontFactory`.
- Offscreen `Node.snapshot(...)` visual golden tests verify Modena controls, CJK/RTL/Emoji text, gradients, clips, Canvas, JPEG/PNG/GIF images, and Decora effects.
- Single-lane and multi-lane `PureSWPipeline` produce byte-identical frames with `0 B/frame` steady-state hot-loop allocations.

---

## Phase 2 — Desktop Glass Hosts & Unified Modern GPU Pipeline (OpenGL 3.3 / GLES 3.0)

**Objective**: Run real interactive desktop JavaFX applications across Windows, Linux (Wayland & X11), FreeBSD, and macOS with both software and first hardware GPU acceleration.

### Key Deliverables
- **Modernized `purefx-jslc` + Pure-Java Shader IR**: Compiles all 62 JSL templates and 3D Phong shaders into SPIR-V, HLSL SM 5.0, MSL, GLSL 330 Core, and ESSL 300 at build time.
- **Unified Hardware Prism Pipeline (`PureGPUPipeline`)**: Single `BaseShaderContext` / `BaseShaderFactory` / `BaseShaderGraphics` + 3D `MeshView` implementation talking to the internal `PureGPUHAL` SPI.
- **First GPU HAL — Unified OpenGL 3.3 Core / GLES 3.0 (`pure-gpu-gl`)**: Immediately enables hardware acceleration across Windows (including WinXP drivers supporting GL 3.3), Linux/FreeBSD (EGL/GLX), macOS (10.x+), and embedded GLES 3.0 targets.
- **Desktop Glass Hosts (Zero-Bundle FFM)**:
  - `pure-win32`: Full Win32 windowing, HiDPI ladder, IME, clipboard/DnD, file dialogs, Encore JDK 32-bit `stdcall` runtime probe with automatic `headless` fallback, WinXP/Vista/7 graceful degradation, GDI SW presentation.
  - `pure-xdg`: Direct Wayland (`libwayland-client`, fractional scale, CSD, `text-input-v3`) + X11 (`libxcb`, `xkbcommon`) + POSIX `poll()` (Linux & FreeBSD) + pure-Java D-Bus (XDG Portals, AT-SPI2).
  - `pure-macos`: Architecture-aware ObjC runtime bridge (`objc_msgSend` / `_stret` / `_fpret`), AppKit windows, global MenuBar, IME, `CALayer` SW + `NSOpenGLContext` presentation, macOS 10.x selector probing.
- **`javafx.swing` & `javafx.swt` Desktop Verification**: Interactive smoke tests for `JFXPanel`, `SwingNode`, and `FXCanvas`.

### Exit Criteria
- Interactive demo gallery (controls, tables, scrolling, text editing with CJK IME, popups, dialogs, 3D `SubScene`, animations) runs smoothly on Windows x64, Linux Wayland, Linux X11, FreeBSD, and macOS on both `gl` and `sw` pipelines.
- 32-bit Windows smoke test confirms: Encore JDK launches Win32 GUI (GL 3.3 or GDI SW); non-Encore 32-bit Windows cleanly falls back to `headless`.

---

## Phase 3 — Primary Native GPU Backends, AOT (`native-image`) & Public 1.0 Release

**Objective**: Deliver platform-native modern GPU backends, production GraalVM `native-image` support, and official Maven Central + GitHub Release artifacts.

### Key Deliverables
- **D3D11 HAL (`pure-gpu-d3d11`)**: Win32 x64/ARM64 primary backend (flip-discard/sequential/legacy DXGI/WARP, `d3dcompiler_47`/`43` + disk DXBC cache).
- **Vulkan HAL (`pure-gpu-vulkan`)**: XDG Linux/FreeBSD primary backend consuming build-time SPIR-V with persistent `VkPipelineCache` and Wayland/XCB/Win32 WSI.
- **Metal HAL (`pure-gpu-metal`)**: macOS 10.11+ primary backend with `CAMetalLayer`, runtime MSL compilation + pipeline caching, and selector gating for macOS 10.11–10.15.
- **Software 3D Z-Buffer Fallback (Optional/Stretch)**: Enable 3D `SubScene` rendering on `PureSWPipeline` for GPU-less and headless environments.
- **GraalVM 25 `native-image` Hardening**: Complete `reachability-metadata.json` across all modules, zero internal `Class.forName` in backends, CI jobs building and executing standalone native binaries on Windows, Linux, and macOS.
- **Release Infrastructure**: Maven Central publishing (`org.glavo.purefx:javafx-*` + `purefx-bom`), universal `purefx-sdk` and `purefx-jmods` GitHub Release archives, cross-platform `jlink` verification, and migration guide (including `org.openjfx` substitution recipes).

### Exit Criteria
- Default auto-selection activates D3D11 on modern Windows, Vulkan on Linux/FreeBSD, Metal on macOS, GL 3.3/GLES 3.0 on older/embedded devices, and SW where no GPU is available.
- Native-image smoke apps build and pass UI/rendering verification on all Tier-1 desktop OSes.
- First tagged release (`27.x.y.z-pure.1`) published to Maven Central and GitHub Releases.

---

## Phase 4 — Ecosystem Extensions & Tier-3 Exploration (Post-1.0)

**Objective**: Incrementally add optional heavy modules and experimental targets without destabilizing the core desktop runtime.

### Candidate Tracks
1. **`javafx.web`**: Pluggable `PureWebEngineProvider` SPI with JCEF OSR (JBR or user-bundled) and system WebView (WebView2 / WKWebView / WebKitGTK) providers; clean unsupported-platform behavior.
2. **`javafx.media`**: Optional FFM-backed OS media framework providers (Media Foundation / AVFoundation / system GStreamer).
3. **Direct Console (`pure-kms`)**: DRM/KMS + `libinput` + GBM/EGL host for embedded Linux/FreeBSD devices without Wayland/X11.
4. **Tier-3 Targets**:
   - Cooperative single-threaded `QuantumToolkit` mode + GraalVM Web Image (WasmGC) experimental host.
   - Android AOT `native-image` `.so` + NDK (`ANativeWindow` / GLES 3.0 / Vulkan) exploration.
5. **Upstream Tracking**: Merge OpenJFX 28 / 29 scene-graph, control, and API updates while keeping PureFX's bytecode baseline on Java 25.

---

## Verification Matrix Summary

| Layer | Verification Mechanism |
| :--- | :--- |
| **Static Architecture** | `internal/purefx-arch-checks`: FFM quarantine, zero `NativeLibLoader`, zero backend `Class.forName`, `reachability-metadata.json` validation |
| **API & Behavioral Compatibility** | Imported upstream OpenJFX unit tests (`base`, `fxml`, `graphics`, `controls`, `swing`) |
| **Visual Correctness** | Deterministic headless pixel-golden suite comparing `PureSWPipeline` and GPU HAL backends across 2D, text, effects, and 3D |
| **Performance** | `internal/purefx-benchmarks` JMH suites (`-prof gc` verifying `0 B/frame` steady-state software rasterizer allocations) |
| **Packaging & AOT** | Cross-platform `jlink` without `java.desktop`, Maven dependency-substitution tests, GraalVM 25 `native-image` CI smoke tests |
| **Platform Matrix** | Windows 11 x64, Windows XP/7 x86 (Encore JDK + non-Encore headless check), Linux Wayland & X11, FreeBSD, macOS ARM64 & 10.x x64 |
