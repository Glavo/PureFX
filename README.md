# PureFX

PureFX implements JavaFX on JDK 25. The same JARs run on Windows,
Linux, FreeBSD and macOS. Glass and Prism call system libraries through
the Foreign Function & Memory API. The headless renderer needs neither
a display server nor `java.desktop`.

The initial distribution includes `javafx.base`, `javafx.graphics`,
`javafx.controls`, `javafx.fxml`, `javafx.swing`, `javafx.swt`,
`jfx.incubator.input` and `jfx.incubator.richtext`. Media and WebView are
outside this release. See [test coverage and limitations](docs/phase-3-baseline.md).

## Quick start

Use a JDK 25 installation without bundled JavaFX. From a checkout, run
`bash gradlew publishToMavenLocal` on Unix or `.\gradlew publishToMavenLocal`
on Windows. The examples below use that local snapshot. For a published
version use its release number and Maven Central.

### Gradle Kotlin DSL

```kotlin
plugins { application }

repositories {
    mavenLocal()
    mavenCentral()
}

dependencies {
    implementation(platform("org.glavo.purefx:purefx-bom:27.0.1.1-pure.1-SNAPSHOT"))
    implementation("org.glavo.purefx:javafx-controls")
}

java.toolchain.languageVersion = JavaLanguageVersion.of(25)
application {
    mainModule = "example"
    mainClass = "example.Hello"
    applicationDefaultJvmArgs = listOf("--enable-native-access=javafx.graphics")
}
```

### Maven

```xml
<properties>
  <maven.compiler.release>25</maven.compiler.release>
</properties>
<dependencies>
  <dependency>
    <groupId>org.glavo.purefx</groupId>
    <artifactId>javafx-controls</artifactId>
    <version>27.0.1.1-pure.1-SNAPSHOT</version>
  </dependency>
</dependencies>
```

### JitPack

To build against the latest commit on `main` via [JitPack](https://jitpack.io/#Glavo/PureFX),
use the following Gradle repositories and dependencies. Replace
`main-SNAPSHOT` with a commit hash or tag to pin a revision.

```kotlin
repositories {
    mavenCentral()
    maven("https://jitpack.io") {
        content { includeGroup("com.github.Glavo.PureFX") }
    }
}

dependencies {
    implementation("com.github.Glavo.PureFX:javafx-controls:main-SNAPSHOT")
}
```

For Maven, add `https://jitpack.io` to your repositories and use the same
group ID and version. The `com.github.Glavo.PureFX` group includes all
eight modules and `purefx-bom`.

### Application

Create `src/main/java/module-info.java` and `src/main/java/example/Hello.java`.

```java
module example {
    requires javafx.controls;
    exports example to javafx.graphics;
}
```

```java
package example;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;

public final class Hello extends Application {
    @Override public void start(Stage stage) {
        stage.setScene(new Scene(new Label("Hello, PureFX"), 320, 160));
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
```

Run the Gradle application with `gradle run`. To use the SDK directly,
unpack it in `sdk/` and run these commands from the example directory.

```sh
javac --module-path sdk/lib -d out src/main/java/module-info.java src/main/java/example/Hello.java
java --enable-native-access=javafx.graphics --module-path sdk/lib:out -m example/example.Hello
```

On Windows use `"sdk/lib;out"` for the module path. For a class-path
launcher use `--enable-native-access=ALL-UNNAMED` and a main class that
does not extend `Application`. SWT hosts supply their own SWT libraries.
See [optional modules](docs/optional-modules-and-interop.md).

## Replacing OpenJFX

Keep the JavaFX package and module names. Replace the Maven group with
`org.glavo.purefx` and remove OS classifiers. Mixing both implementations
creates duplicate JavaFX modules. Apply Gradle dependency substitution
to transitive OpenJFX dependencies, or exclude them from the Maven
dependency and declare the corresponding PureFX modules explicitly.

The [FormsFX example](internal/migration-tests/README.md) exercises both
[Gradle substitution](internal/migration-tests/build.gradle.kts) and
[Maven exclusions](internal/migration-tests/pom.xml) on the module path.

## Rendering

| Host | Default Prism order |
| --- | --- |
| Windows x64 / ARM64 | `d3d11,vk,gl,sw` |
| Windows x86 with Encore JDK | `gl,d3d11,sw` |
| Linux / FreeBSD with X11 or Wayland | `vk,gl,gles,sw` |
| macOS | `mtl,gl,sw` |
| Headless | `sw` |

Choose a pipeline with `-Dprism.order=sw` or a list such as
`-Dprism.order=vk,gl,sw`. Add `-Dprism.verbose=true` to diagnose fallback.
For offscreen rendering use `-Dglass.platform=headless -Dprism.order=sw`.
The [rendering design](docs/rendering-and-shaders.md) covers shader
formats, caching and platform requirements.

* [Native Image and FXML](docs/native-image.md)
* [Legacy systems and verification](docs/phase-3-baseline.md)
* [Build and release](docs/releasing.md)
* [License](LICENSE) — GPL version 2 with the Classpath Exception
