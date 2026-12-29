# PureFX

**PureFX** is a pure-Java fork of OpenJFX for **Java 25** with **zero bundled native libraries**.

Instead of shipping platform-specific `.dll`, `.so`, and `.dylib` binaries, PureFX implements typography, text shaping, image codecs, shader compilation, and software rendering in pure Java, and binds directly to OS windowing and GPU libraries through the Java 25 Foreign Function & Memory (FFM) API. The same JARs, SDK, and `jmods` run across Windows, Linux, FreeBSD, and macOS.

## Highlights

- **One universal distribution**: No OS or CPU-architecture Maven classifiers, and no per-platform SDK or `jmods` archives.
- **Direct OS backends, zero GTK**: FFM bindings for **Win32**, **Wayland / X11 + D-Bus** (Linux & FreeBSD), and **Cocoa** (macOS), paired with **D3D11**, **Vulkan**, **Metal**, **OpenGL 3.3**, **OpenGL ES 3.0**, and a multi-threaded pure-Java **software rasterizer** (2D + 3D).
- **Pure-Java typography and image codecs**: Built-in font parsing (TTF/OTF/TTC/WOFF/WOFF2, variable & color fonts), OpenType shaping, and JPEG/PNG/GIF/BMP decoding without DirectWrite, CoreText, FreeType, Pango, or `libjpeg`.
- **Small footprint & AOT-ready**: Core modules do not require `java.desktop` (`requires static`), bundle GraalVM 25 `native-image` reachability metadata, and include built-in headless and browser hosts.
- **Drop-in JavaFX compatibility**: Preserves standard `javafx.*` packages and JPMS module names (`javafx.base`, `javafx.graphics`, `javafx.controls`, `javafx.fxml`, `javafx.swing`, `javafx.swt`, `javafx.web`, `jdk.jsobject`, `javafx.media`, `jfx.incubator.input`, `jfx.incubator.richtext`).

## Quick Start

Requires **JDK 25** without bundled JavaFX. Until the first Maven Central release is published, install the local snapshot from a checkout with `./gradlew publishToMavenLocal` (Windows: `.\gradlew publishToMavenLocal`).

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

For native desktop hosts, pass `--enable-native-access=javafx.graphics` on the module path (add `,javafx.web` and/or `,javafx.media` when using those modules, or `--enable-native-access=ALL-UNNAMED` on the classpath):

```sh
java --enable-native-access=javafx.graphics --module-path sdk/lib:out -m example/example.Hello
```

### Running in a Browser

Launch the same application with `-Dglass.platform=web` and open the URL printed to standard error:

```sh
java -Dglass.platform=web --module-path sdk/lib:out -m example/example.Hello
```

The built-in [Web host](docs/platform-and-windowing.md#web-host) runs on the JVM with no display server or native-access flag. It binds to loopback on a free port with a generated startup token; add `-Dpurefx.web.host=0.0.0.0` to expose it on a trusted LAN.

### Local SDK and JMODs

Run `./gradlew assembleLocal` with JDK 25 to build both unpacked outputs, or run either task separately:

| Task | Output | Usage |
| --- | --- | --- |
| `createSDK` | `build/sdk/` | Pass `--module-path build/sdk/lib` to `javac` or `java`. |
| `createJMODs` | `build/jmods/` | Pass `--module-path build/jmods` to `jlink`. |

Use `assembleSDK` and `assembleJMODs` for release ZIP archives.

## Migrating from OpenJFX

Replace the Maven group `org.openjfx` with `org.glavo.purefx` and remove OS classifiers (`win`, `linux`, `mac`, etc.). Package and JPMS module names are unchanged.

If a third-party library pulls in `org.openjfx:javafx-*` transitively, rewrite it with Gradle `dependencySubstitution` or Maven `<exclusion>` so duplicate JavaFX modules are not placed on the module path. See [internal/migration-tests/README.md](internal/migration-tests/README.md) ([Gradle](internal/migration-tests/build.gradle.kts) / [Maven](internal/migration-tests/pom.xml)).

## Rendering Backends

| Host | Default `prism.order` |
| --- | --- |
| Windows (x64 / ARM64) | `d3d11, gl, sw` |
| Windows (x86 with Encore JDK) | `gl, d3d11, sw` |
| Linux / FreeBSD (Wayland / X11) | `vk, gl, gles, sw` |
| macOS | `mtl, gl, sw` |
| Headless (`-Dglass.platform=headless`) | `sw` |
| Web browser (`-Dglass.platform=web`) | `webgl2, sw` |

An explicit `-Dprism.order` replaces the defaults; include `sw` to allow software fallback. See [backend selection](docs/rendering-and-shaders.md#backend-selection) for aliases and diagnostics.

When no desktop display is available, PureFX fails fast at startup. Select `-Dglass.platform=headless` or `-Dglass.platform=web` explicitly when running without a display.

## Documentation

- [Architecture & Module Layout](docs/architecture.md)
- [Rendering & Shaders](docs/rendering-and-shaders.md)
- [Platform Hosts & Typography](docs/platform-and-windowing.md)
- [Optional Modules (`javafx.swing`, `javafx.swt`, `javafx.web`, `javafx.media`)](docs/optional-modules-and-interop.md)
- [GraalVM Native Image](docs/native-image.md)
- [Building & Releasing](docs/releasing.md)

## License

PureFX is licensed under the **GNU General Public License, version 2, with the Classpath Exception**—see [LICENSE](LICENSE) and [ASSEMBLY_EXCEPTION](ASSEMBLY_EXCEPTION).
