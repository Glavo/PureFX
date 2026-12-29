# PureFX

**PureFX** is a pure-Java fork of OpenJFX for **Java 25** with **zero bundled native libraries**.

Instead of shipping platform-specific `.dll`, `.so`, and `.dylib` binaries, PureFX implements typography, text shaping, image codecs, shader compilation, and software rendering in pure Java, and binds directly to OS windowing and GPU libraries via the Java 25 Foreign Function & Memory (FFM) API. The exact same JARs, SDK, and `jmods` run across Windows, Linux, FreeBSD, and macOS.

## Why PureFX

- **One universal distribution**: No OS or CPU-architecture Maven classifiers, and no per-platform SDK or `jmods` archives—build once and run or `jlink` anywhere.
- **Modern native backends, zero GTK**: Direct FFM bindings for **Win32**, **Wayland / X11 + D-Bus Portals** (Linux & FreeBSD, no GTK), and **Cocoa** (macOS), paired with **D3D11**, **Vulkan**, **Metal**, **OpenGL 3.3**, **OpenGL ES 3.0**, and a multi-threaded pure-Java **software rasterizer** (2D + 3D).
- **Pure-Java typography and codecs**: Built-in font parsing (TTF/OTF/TTC/WOFF/WOFF2, variable & color fonts), OpenType complex shaping, and pure-Java JPEG/PNG/GIF/BMP decoding—consistent across platforms without DirectWrite, CoreText, FreeType, Pango, or `libjpeg`.
- **Small footprint & AOT-ready**: Core modules do not require `java.desktop` (`requires static`), ship GraalVM 25 `native-image` reachability metadata, and include a built-in headless backend for CI and servers.
- **Broad platform reach**: Targets modern desktops as well as legacy systems (including 32-bit Windows via [Encore JDK](https://github.com/Glavo/encore-jdk) `stdcall` FFM, explicit `-Dglass.platform=headless` support on non-Encore 32-bit JVMs and servers, and older macOS).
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

For native desktop hosts, pass `--enable-native-access=javafx.graphics` on the module path (add `,javafx.web` and/or `,javafx.media` when using those modules, or `--enable-native-access=ALL-UNNAMED` on the classpath) so Java 25 permits FFM calls to system libraries without warnings.

```sh
java --enable-native-access=javafx.graphics --module-path sdk/lib:out -m example/example.Hello
```

PureFX also publishes universal cross-platform `purefx-sdk` and `purefx-jmods` archives for direct CLI compilation and `jlink` custom runtimes.

### Running in a Browser

Launch the same application with `-Dglass.platform=web` and open the URL printed to standard error.

```sh
java -Dglass.platform=web --module-path sdk/lib:out -m example/example.Hello
```

The built-in [Web host](docs/platform-and-windowing.md#35-web-host-web) runs the application on the JVM without a display server or native access flag. It binds to loopback on a free port and generates a new access token at startup. To share on a trusted LAN, add `-Dpurefx.web.host=0.0.0.0` and open a printed `Network` URL. The URL grants access to the running application. Plain HTTP does not encrypt the connection.

### Local SDK and JMODs

Run `./gradlew assembleLocal` with JDK 25 to build both directories without creating ZIP archives.
You can also run either task separately.

| Task | Output | Usage |
| --- | --- | --- |
| `createSDK` | `build/sdk/` | Pass `--module-path build/sdk/lib` to `javac` or `java`. |
| `createJMODs` | `build/jmods/` | Pass `--module-path build/jmods` to `jlink`. |

For release ZIPs, use `assembleSDK` and `assembleJMODs`.

## Migrating from OpenJFX

Replace the Maven group `org.openjfx` with `org.glavo.purefx` and drop all OS classifiers (`win`, `linux`, `mac`, etc.). JavaFX packages and JPMS module names stay unchanged.

If a third-party library pulls in `org.openjfx:javafx-*` transitively, rewrite it with Gradle `dependencySubstitution` or Maven `<exclusion>` so both implementations are not placed on the module path together. See the working [FormsFX migration example](internal/migration-tests/README.md) ([Gradle](internal/migration-tests/build.gradle.kts) / [Maven](internal/migration-tests/pom.xml)).

## Rendering Backends

| Host | Default `prism.order` |
| --- | --- |
| Windows (x64 / ARM64) | `d3d11, gl, sw` |
| Windows (x86 with Encore JDK) | `gl, d3d11, sw` |
| Linux / FreeBSD (Wayland / X11) | `vk, gl, gles, sw` |
| macOS | `mtl, gl, sw` |
| Headless | `sw` |
| Web browser (`-Dglass.platform=web`) | `webgl2, sw` |

An explicit `-Dprism.order` replaces the defaults. Include `sw` for software fallback, as in `-Dprism.order=d3d,sw` or `-Dprism.order=es2,sw`. See [backend selection](docs/rendering-and-shaders.md#32-backend-selection--fallback-order) for aliases and diagnostics.

When a desktop display is unavailable, PureFX fails at startup. Select `-Dglass.platform=headless` for offscreen rendering or `-Dglass.platform=web` for browser interaction. Both hosts require explicit selection.

## Documentation

- [Architecture & Module Layout](docs/architecture.md)
- [Rendering, Shaders & Software Rasterizer](docs/rendering-and-shaders.md)
- [Platform Hosts & Typography](docs/platform-and-windowing.md)
- [Optional Modules (`javafx.swing`, `javafx.swt`, `javafx.web`, `javafx.media`)](docs/optional-modules-and-interop.md)
- [GraalVM Native Image & FXML](docs/native-image.md)
- [System Test Baseline](docs/system-tests-baseline.md)
- [Media Verification Baseline](docs/phase-4b-baseline.md)
- [Web Platform Verification](docs/phase-5-baseline.md)
- [Verification Status & Known Limits](docs/phase-3-baseline.md)
- [Building & Releasing](docs/releasing.md)

## License

PureFX is licensed under the **GNU General Public License, version 2, with the Classpath Exception**—see [LICENSE](LICENSE) and [ASSEMBLY_EXCEPTION](ASSEMBLY_EXCEPTION).
