# PureFX

**PureFX** is a pure-Java fork of OpenJFX for **Java 25**. It bundles **zero native libraries**, calling OS APIs directly through the JDK 25 Foreign Function & Memory (FFM) API.

## Highlights

- **Universal distribution**: Each module is a single platform-independent JAR with no OS or architecture classifiers, ready to bundle in a shadow JAR.
- **Broad platform support**: Supports Windows (XP+), Linux, macOS, FreeBSD, OpenBSD, Oracle Solaris, AIX, Haiku, and more across CPU architectures, with native Wayland support (no XWayland required).
- **Web browser support**: Renders applications directly in a browser with WebGL 2 acceleration.
- **Modern GPU backends**: Supports Direct3D 11, Vulkan, Metal, OpenGL, OpenGL ES, and WebGL 2 for hardware acceleration across more platforms.
- **Fast software rasterizer**: Replaces OpenJFX's legacy software renderer with a high-performance pure-Java rasterizer when GPU acceleration is unavailable.
- **Small footprint & AOT-ready**: Core modules have no hard dependency on `java.desktop` (`requires static`), bundle GraalVM 25 `native-image` reachability metadata, and include a built-in headless host.
- **Drop-in compatibility**: Preserves standard `javafx.*` packages and JPMS module names.

## Quick Start

Requires **JDK 25** without bundled JavaFX. Until the first Maven Central release is published, install local snapshots from a checkout with `./gradlew publishToMavenLocal`.

### Gradle (Kotlin DSL)

```kotlin
dependencies {
    implementation(platform("org.glavo.purefx:purefx-bom:27.0.1.1-pure.1-SNAPSHOT"))
    implementation("org.glavo.purefx:javafx-controls")
}
```

### Maven

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.glavo.purefx</groupId>
      <artifactId>purefx-bom</artifactId>
      <version>27.0.1.1-pure.1-SNAPSHOT</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>

<dependencies>
  <dependency>
    <groupId>org.glavo.purefx</groupId>
    <artifactId>javafx-controls</artifactId>
  </dependency>
</dependencies>
```

### Running

Native desktop hosts require `--enable-native-access=javafx.graphics` (add `,javafx.web` or `,javafx.media` if used, or use `ALL-UNNAMED` on the classpath):

```sh
java --enable-native-access=javafx.graphics --module-path sdk/lib:out -m example/example.Hello
```

Without a desktop display, PureFX fails fast unless you select the browser or headless host explicitly:

```sh
# Browser host — prints a tokenized local URL to stderr (no display or --enable-native-access needed)
java -Dglass.platform=web --module-path sdk/lib:out -m example/example.Hello

# Headless host — offscreen rendering for CI and servers
java -Dglass.platform=headless --module-path sdk/lib:out -m example/example.Hello
```

See [Web host](docs/platform-and-windowing.md#web-host) for LAN binding, authentication, and reverse-proxy configuration.

### Local SDK and JMODs

Run `./gradlew assembleLocal` to build unpacked local distributions (`assembleSDK` and `assembleJMODs` produce release ZIPs):

- `createSDK` → `build/sdk/` (pass `--module-path build/sdk/lib` to `javac` / `java`)
- `createJMODs` → `build/jmods/` (pass `--module-path build/jmods` to `jlink`)

## Migrating from OpenJFX

Switch the Maven group from `org.openjfx` to `org.glavo.purefx` and remove OS classifiers (`win`, `linux`, `mac`, etc.).

If a transitive dependency pulls in `org.openjfx:javafx-*`, replace it via Gradle `dependencySubstitution` or Maven `<exclusion>` to avoid duplicate modules—see the [migration examples](internal/migration-tests/README.md) ([Gradle](internal/migration-tests/build.gradle.kts) / [Maven](internal/migration-tests/pom.xml)).

## Rendering Backends

| Host | Default `prism.order` |
| --- | --- |
| Windows (x64 / ARM64) | `d3d11, gl, sw` |
| Windows (x86, Encore JDK) | `gl, d3d11, sw` |
| Unix / Wayland & X11 (`xdg`) | `vk, gl, gles, sw` |
| macOS | `mtl, gl, sw` |
| Web browser (`web`) | `webgl2, sw` |
| Headless / SDL3 (`headless`, `sdl`) | `sw` |

Setting `-Dprism.order` replaces the default list; include `sw` to allow software fallback. See [backend selection](docs/rendering-and-shaders.md#backend-selection) for aliases and diagnostics.

## Documentation

- [Architecture & Module Layout](docs/architecture.md)
- [Rendering & Shaders](docs/rendering-and-shaders.md)
- [Platform Hosts & Typography](docs/platform-and-windowing.md)
- [Optional Modules & Interop](docs/optional-modules-and-interop.md) (`javafx.swing`, `javafx.swt`, `javafx.web`, `javafx.media`)
- [GraalVM Native Image](docs/native-image.md)
- [Building & Releasing](docs/releasing.md)

## License

PureFX is licensed under the **GNU General Public License, version 2, with the Classpath Exception**. See [LICENSE](LICENSE) and [ASSEMBLY_EXCEPTION](ASSEMBLY_EXCEPTION).
