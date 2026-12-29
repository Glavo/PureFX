# PureFX Architecture

**PureFX** (`org.glavo.purefx`) is a pure-Java fork of OpenJFX targeting **Java 25**. It replaces bundled native libraries with pure-Java subsystems and Java 25 FFM bindings to produce platform-independent JARs, SDKs, and `jmods`.

## Architectural Principles

1. **Zero bundled native binaries**: No JNI libraries, C/C++ build toolchains, or platform-specific Maven classifiers. OS windowing, GPU, and system calls go directly to pre-installed OS libraries via `java.lang.foreign`.
2. **Pure-Java graphics, typography, and codecs**: Font parsing, OpenType shaping and layout, JPEG/PNG/GIF/BMP decoding, build-time shader compilation, Decora software effects, and the software rasterizer are implemented in Java.
3. **Zero GTK on XDG systems**: Unix desktops using XDG bind directly to Wayland, X11/XCB, `libxkbcommon`, POSIX `poll()`, and a pure-Java D-Bus client.
4. **Java 25 LTS baseline**: All modules compile with `--release 25` on Gradle 9, even as PureFX tracks newer upstream OpenJFX releases.
5. **AOT-ready and minimal footprint**:
   - Backend discovery uses static registries and constant-literal `ServiceLoader` lookups instead of `Class.forName`.
   - Core modules avoid hard dependencies on `java.desktop`.
   - Restricted FFM calls are isolated inside non-exported internal packages (`org.glavo.purefx.internal.*`) with bundled GraalVM `reachability-metadata.json`.

## Modules and Repository Layout

PureFX preserves standard OpenJFX JPMS module names so OpenJDK's `LauncherHelper` and third-party JavaFX libraries work without modification.

```text
PureFX/
├── build-logic/                  # Gradle 9 Kotlin DSL convention plugins
├── docs/                         # Project documentation
├── modules/
│   ├── javafx-base/              # javafx.base
│   ├── javafx-graphics/          # javafx.graphics (Glass, Prism, Font, Text, IIO, SW, GPU HAL)
│   ├── javafx-controls/          # javafx.controls
│   ├── javafx-fxml/              # javafx.fxml
│   ├── javafx-swing/             # javafx.swing
│   ├── javafx-swt/               # javafx.swt
│   ├── javafx-web/               # javafx.web
│   ├── jdk-jsobject/             # jdk.jsobject
│   ├── javafx-media/             # javafx.media
│   ├── jfx-incubator-input/      # jfx.incubator.input
│   ├── jfx-incubator-richtext/   # jfx.incubator.richtext
│   └── purefx-bom/               # Gradle/Maven BOM
├── tools/
│   └── purefx-jslc/              # Build-time pure-Java JSL -> Shader IR -> GPU/JSW compiler
└── internal/
    ├── migration-tests/          # Gradle & Maven OpenJFX migration tests
    ├── purefx-arch-checks/       # Static bytecode, FFM boundary, AOT metadata & smoke checks
    ├── purefx-benchmarks/        # JMH software rasterizer benchmarks
    ├── purefx-manual-tests/      # Interactive test apps (MonkeyTester, DnD, clipboard)
    ├── purefx-smoke/             # Headless, desktop, GPU, web, and native-image smoke probes
    └── purefx-system-tests/      # Ported OpenJFX system and Robot test suites
```

All published modules include a `module-info.java` and work on both the module path and the class path. On Java 25+, pass `--enable-native-access=javafx.graphics` (plus `javafx.web` and/or `javafx.media` when used, or `ALL-UNNAMED` on the class path) for native desktop hosts.

## `java.desktop` Decoupling

| Module | Strategy |
| --- | --- |
| `javafx.base` | Uses `requires static java.desktop;` (only needed for `javafx.beans.property.adapter.*`). |
| `javafx.graphics` | Removes the retired J2D rendering and image-I/O paths; uses `requires static java.desktop;` so `javafx.print` remains available when `java.desktop` is present. |
| `javafx.swing` | Keeps `requires transitive java.desktop;` and `requires jdk.unsupported.desktop;`. |

Applications that do not use Swing or printing can build `jlink` runtimes and native executables without `java.desktop`.

## Packaging and Upstream Sync

- **Coordinates & versioning**: Published under `org.glavo.purefx` without OS classifiers, using `<upstream-javafx-version>-pure.<revision>` (see [Building & Releasing](releasing.md)).
- **Universal archives**: Each release ships one cross-platform `purefx-sdk` ZIP and one cross-platform `purefx-jmods` ZIP.
- **Upstream sync**: Imported `javafx.*` APIs and controls stay close to upstream OpenJFX (tracked in `gradle.properties`), while PureFX-specific backends live under non-exported `org.glavo.purefx.internal.*` packages.

## Related Documents

- [Rendering & Shaders](rendering-and-shaders.md)
- [Platform Hosts & Typography](platform-and-windowing.md)
- [Optional Modules and Ecosystem Interop](optional-modules-and-interop.md)
- [GraalVM Native Image](native-image.md)
- [Building & Releasing](releasing.md)
