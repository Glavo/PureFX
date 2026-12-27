# PureFX Architecture

**PureFX** (`org.glavo.purefx`) is a pure-Java fork of OpenJFX targeting **Java 25**, eliminating all bundled native binaries (`.dll`, `.so`, `.dylib`), replacing native C/C++/Objective-C subsystems with pure Java and Java 25 FFM bindings, and delivering truly platform-independent JARs, SDKs, and `jmods`.

---

## 1. Goals, Principles, and Scope

### 1.1 Core Architectural Invariants

1. **Zero Bundled Native Binaries**: PureFX ships no JNI libraries, no C/C++ build toolchains, and no platform-specific Maven classifiers. All OS windowing, GPU, and system-integration calls go directly to pre-installed OS libraries via the Java 25 Foreign Function & Memory (FFM) API (`java.lang.foreign`).
2. **Pure-Java Graphics, Typography, and Codecs**: Font parsing, OpenType shaping and layout, JPEG/PNG/GIF/BMP decoding, shader IR lowering/generation, Decora software effects, and the software rasterizer are implemented entirely in Java.
3. **Zero GTK Dependency on XDG Systems**: Linux and FreeBSD desktops bind directly to `libwayland-client`, `libxcb`, `libxkbcommon`, POSIX `poll()`, and a pure-Java D-Bus client (XDG Desktop Portals, AT-SPI2, IME), rather than GTK.
4. **Java 25 LTS Baseline**: All modules target `--release 25` on Gradle 9. Even as PureFX tracks upstream OpenJFX 27, 28, and 29, the runtime and bytecode baseline remains pinned to Java 25 whenever feasible.
5. **AOT-Ready (`native-image`) & Minimal JDK Footprint**:
   - Internal service/backend discovery avoids dynamic `Class.forName(...)` in favor of explicit registries or constant-literal `ServiceLoader` calls.
   - Core modules (`javafx.base`, `javafx.graphics`, `javafx.controls`, `javafx.fxml`) avoid hard dependencies on `java.desktop` (`requires static java.desktop` only for legacy desktop-facing APIs such as `javafx.print` and `javafx.beans.property.adapter`).
   - All FFM restricted calls (`Linker`, `SymbolLookup`, `MemorySegment.reinterpret`) are quarantined inside dedicated internal backend packages with canonical GraalVM `reachability-metadata.json`.
6. **Broad Platform Reach**: Supports modern desktops (Windows, Linux, FreeBSD, macOS), legacy desktops (Windows XP/Vista/7 including 32-bit x86 via Encore JDK or headless fallback, macOS 10.x), embedded/console targets, and reserves clean architectural seams for experimental Tier-3 targets (GraalVM Web Image WasmGC and Android).

### 1.2 Scope & Deferred Modules

- **Initial Release Scope**:
  - `javafx.base`
  - `javafx.graphics`
  - `javafx.controls`
  - `javafx.fxml`
  - `javafx.swing`
  - `javafx.swt`
  - `jfx.incubator.input`
  - `jfx.incubator.richtext`
- **Deferred (Not Implemented Initially)**:
  - `javafx.web` (and `jdk.jsobject`) — planned later via pluggable system WebView and JCEF providers; see [Optional Modules & Interop](optional-modules-and-interop.md).
  - `javafx.media` — deferred; unsupported platforms will fail cleanly.

### 1.3 Licensing and Provenance

- **License**: PureFX is distributed under **GNU General Public License version 2 with the Classpath Exception (GPLv2+CE)**, matching upstream OpenJFX.
- **Copyright Attribution**:
  - Files imported from upstream OpenJFX retain their original Oracle/contributor copyright notices and GPLv2+CE headers.
  - PureFX-original files and subsystems adapted/copied from the author's sibling project `oruto` carry `Copyright (c) 2026 Glavo` with the GPLv2+CE license header.
- **Independent Codebase**: Because `oruto` is still in early development, PureFX copies and adapts required engine components directly into this repository rather than introducing an external shared-library dependency.

---

## 2. Repository Layout and Simplified Build System

PureFX is maintained as a **clean-slate repository** rather than inheriting upstream OpenJFX's 260 KB monolithic `build.gradle`, `buildSrc` C++ cross-compilation scripts, or `native-*` source trees.

### 2.1 Planned Directory Structure

```text
PureFX/
├── build-logic/                  # Gradle 9 Kotlin DSL convention plugins (Java 25, JPMS, JSL, jmod, publishing)
├── docs/                         # Architecture and subsystem design documents
├── modules/
│   ├── javafx-base/              # JPMS: javafx.base
│   ├── javafx-graphics/          # JPMS: javafx.graphics (includes Glass, Prism, Font, Text, IIO, SW, GPU HAL)
│   ├── javafx-controls/          # JPMS: javafx.controls
│   ├── javafx-fxml/              # JPMS: javafx.fxml
│   ├── javafx-swing/             # JPMS: javafx.swing
│   ├── javafx-swt/               # Non-JPMS / automatic-module compatible SWT bridge
│   ├── jfx-incubator-input/      # JPMS: jfx.incubator.input
│   ├── jfx-incubator-richtext/   # JPMS: jfx.incubator.richtext
│   └── purefx-bom/               # Gradle/Maven BOM + optional upstream substitution metadata
├── tools/
│   └── purefx-jslc/              # Build-time pure-Java JSL -> Shader IR -> SPIR-V/HLSL5/MSL/GLSL330/ESSL300/JSW compiler
├── internal/
│   ├── purefx-arch-checks/       # Static bytecode/metadata checks (no Class.forName in backends, FFM boundaries, AOT JSON)
│   ├── purefx-benchmarks/        # JMH suites (software rasterizer, text shaping, layout)
│   └── purefx-smoke/             # Headless, desktop, jlink, and native-image verification apps
└── local/                        # Gitignored workspace (e.g., local/upstream OpenJFX reference checkout)
```

> **Note on Internal Modularity Inside `javafx.graphics`**: Standard JPMS consumers and OpenJDK's `LauncherHelper` expect `javafx.graphics` to be a single JPMS module with standard `javafx.*` exports. Within `modules/javafx-graphics`, PureFX can organize source sets cleanly (e.g., `upstream` Java sources, `pure-engine` pure-Java font/text/jpeg/sw/shader sources, `pure-platform` FFM hosts, `pure-gpu` FFM GPU HALs, and generated JSL outputs) while compiling them into one standard `javafx.graphics` JAR/jmod.

### 2.2 Build System Principles

- **Pure Java Gradle 9 Build**: No MSVC, Xcode, GCC, CMake, Ninja, `fxc.exe`, `xcrun metal`, or `glslang` needed on build machines. Any host OS with JDK 25 produces byte-identical, platform-independent outputs.
- **Configuration Cache Clean**: Every build, shader-generation, test, `jmod`, and SDK packaging task must pass `./gradlew check --configuration-cache`.
- **Standard JAR + JPMS Duality**:
  - Every published module (except `javafx-swt`, matching Eclipse SWT's non-modular ecosystem) includes a valid `module-info.java`.
  - PureFX relaxes unnecessary classpath restrictions so applications can run on **either** the module path or the classpath without artificial launch blockers, while still fully supporting `jlink` and named-module execution.
- **Native Access Boundary**: All FFM downcall/upcall and `MemorySegment.reinterpret` usage is encapsulated inside `javafx.graphics` (specifically non-exported internal packages `org.glavo.purefx.internal.ffi.*`, `org.glavo.purefx.internal.glass.*`, and `org.glavo.purefx.internal.prism.hal.*`). On Java 25+, users should pass `--enable-native-access=javafx.graphics` (or `--enable-native-access=ALL-UNNAMED` on the classpath) to avoid restricted-method warnings.

---

## 3. JPMS Graph and `java.desktop` Decoupling

### 3.1 Preserved Standard Module Names

PureFX keeps the official JPMS module names (`javafx.base`, `javafx.graphics`, `javafx.controls`, `javafx.fxml`, `javafx.swing`, `jfx.incubator.input`, `jfx.incubator.richtext`) because:

1. OpenJDK's `java.base` (`sun.launcher.LauncherHelper`) has built-in recognition for `javafx.graphics` and `com.sun.javafx.application.LauncherImpl`.
2. Third-party JavaFX libraries declare `requires javafx.controls;` / `requires javafx.graphics;` in their own `module-info.java`.

### 3.2 Eliminating Hard `java.desktop` Dependencies

Audit of upstream OpenJFX 27 shows that `java.desktop` usage in core modules is tiny:

| Module | Upstream `java.desktop` Usage | PureFX Strategy |
| :--- | :--- | :--- |
| `javafx.base` | Only `java.beans.*` in `PropertyDescriptor` / `ReadOnlyPropertyDescriptor` (for `javafx.beans.property.adapter.*`) | Change `requires java.desktop;` to **`requires static java.desktop;`** |
| `javafx.graphics` | `com.sun.prism.j2d.*` (deprecated J2D pipeline & `javafx.print`), `com.sun.javafx.iio.java2d`, and 2 minor font references | Remove `prism.j2d` rendering & `iio.java2d`; keep `javafx.print` bridged lazily when `java.desktop` is present; change to **`requires static java.desktop;`** |
| `javafx.swing` | Core Swing/AWT interop (`JFXPanel`, `SwingNode`) | Keeps `requires transitive java.desktop;` and `requires jdk.unsupported.desktop;` |

This single change removes ~30+ MB of AWT/Swing/2D runtime bloat from `jlink` images and `native-image` binaries for desktop, headless, and future Wasm/embedded apps while preserving full API compatibility when `java.desktop` is on the module path.

---

## 4. Packaging, Versioning, and Distribution

### 4.1 Versioning Scheme

PureFX tracks upstream OpenJFX versions using the format:

```text
<upstream-javafx-version>-pure.<purefx-revision>
```

For example: `27.0.1.1-pure.1` (snapshot: `27.0.1.1-pure.1-SNAPSHOT`). This immediately identifies both the OpenJFX API/behavior baseline and the PureFX release revision.

### 4.2 Maven Central Publishing (`org.glavo.purefx`)

Artifacts are published under group ID `org.glavo.purefx` using standard OpenJFX artifact names, **without OS/architecture classifiers**:

- `org.glavo.purefx:javafx-base`
- `org.glavo.purefx:javafx-graphics`
- `org.glavo.purefx:javafx-controls`
- `org.glavo.purefx:javafx-fxml`
- `org.glavo.purefx:javafx-swing`
- `org.glavo.purefx:javafx-swt`
- `org.glavo.purefx:jfx-incubator-input`
- `org.glavo.purefx:jfx-incubator-richtext`
- `org.glavo.purefx:purefx-bom`

**Mitigating Transitive `org.openjfx` Collisions**: Third-party JavaFX libraries (ControlsFX, AtlantaFX, etc.) typically depend on `org.openjfx:javafx-*`. Because Maven/Gradle do not deduplicate across different `groupId`s, mixing them causes duplicate `javafx.*` modules. PureFX will document standard Gradle `dependencySubstitution` and Maven `<exclusion>` snippets and may provide a small Gradle convenience plugin to rewrite `org.openjfx:javafx-*` to `org.glavo.purefx:javafx-*` automatically.

### 4.3 GitHub Releases: Cross-Platform SDK & `jmods`

Because PureFX contains zero native libraries, each GitHub Release publishes **one universal SDK archive** and **one universal `jmods` archive** usable on every OS and CPU architecture:

- `purefx-sdk-<version>.zip` — `lib/` containing standard modular JARs and `legal/` notices (matching standard OpenJFX SDK layout minus native `.dll`/`.so`/`.dylib` files).
- `purefx-jmods-<version>.zip` — platform-independent `.jmod` files (created without `--target-platform` so `jlink` can assemble custom runtimes across target OSes; cross-platform `jlink` behavior must be verified in CI on JDK 25).

---

## 5. Upstream Synchronization Discipline

To track OpenJFX 27 → 28 → 29 with minimal merge friction:

1. **Strict Isolation of PureFX Code**: Keep upstream `javafx.base`, `javafx.controls`, `javafx.fxml`, `jfx.incubator.*`, and public `javafx.scene.*` classes as close to verbatim upstream as possible. Only apply minimal, well-commented patches (e.g., removing reflection lookups, replacing `NativeLibLoader` calls, guarding `java.desktop` optionality).
2. **Replace, Don't Patch Legacy Native Layers**: Remove upstream `com.sun.glass.ui.{win,mac,gtk,ios,android,monocle}`, `com.sun.prism.{d3d,es2,mtl,j2d}`, `com.sun.pisces`, `com.sun.javafx.font.{directwrite,coretext,freetype}`, and `com.sun.scenario.effect.impl.sw.sse`. Place all PureFX-authored and Oruto-adapted internal implementations strictly under non-exported `org.glavo.purefx.internal.*` packages (`org.glavo.purefx.internal.glass.*`, `org.glavo.purefx.internal.prism.*`, `org.glavo.purefx.internal.font.*`, `org.glavo.purefx.internal.text.*`, `org.glavo.purefx.internal.iio.*`, `org.glavo.purefx.internal.ffi.*`), keeping `javafx.*` and `com.sun.*` reserved for upstream OpenJFX classes and thin compatibility facades.
   - Keep subpackages under `org.glavo.purefx.internal.*` disjoint across modules to prevent JPMS split packages (e.g., `tools/purefx-jslc` uses `org.glavo.purefx.internal.jslc.*` and `org.glavo.purefx.internal.shader.*`). Reserve `org.glavo.purefx.*` (outside `.internal.*`) for any future public PureFX extension APIs.
3. **Track Upstream Baseline Explicitly**: Record the exact upstream OpenJFX tag/commit imported into each PureFX release so future upgrades can inspect a bounded diff of `javafx.*` API and scene-graph changes.

---

## 6. Related Design Documents

- [Rendering, Shaders, and Software Rasterizer](rendering-and-shaders.md)
- [Platform Hosts, Typography, and Cross-Platform Targets](platform-and-windowing.md)
- [Optional Modules and Ecosystem Interop](optional-modules-and-interop.md)
- [Implementation Roadmap and Verification Plan](roadmap.md)
