# GraalVM Native Image

Install GraalVM for JDK 25 and the host C/C++ toolchain, and set `GRAALVM_HOME` (Gradle tasks fall back to `JAVA_HOME`). While PureFX SDK JARs and JMODs are cross-platform, native executables must be built on a matching target OS and architecture.

## Verify a Checkout

```sh
./gradlew :purefx-smoke:buildNativeImage
./gradlew :purefx-smoke:nativeHeadlessSmoke
./gradlew :purefx-smoke:nativeDesktopSmoke :purefx-smoke:nativeGPUSmoke -Ppurefx.gpu.backend=vk
```

On Windows, use `.\gradlew` and `-Ppurefx.gpu.backend=d3d11`; on macOS, use `mtl`; use `gl` for OpenGL. On Linux, pass `-Dpurefx.xdg.backend=x11` or `-Dpurefx.xdg.backend=wayland` to select the display server.

Outputs are written under `internal/purefx-smoke/build/native/`. The opt-in probes verify headless 2D/3D rendering, native window lifecycle, and GPU output against the software reference.

## Packaging an Application

Include the PureFX JARs and your application on the class path (use `;` on Windows):

```sh
native-image --enable-native-access=ALL-UNNAMED -cp 'app.jar:sdk/lib/*' -o example example.Main
```

For a modular image, pass `--module-path`, `--enable-native-access=javafx.graphics` (plus `javafx.web` / `javafx.media` if used), and `-m example/example.Main`. Preserve each JAR's `META-INF/native-image` directory when repackaging—PureFX bundles its own FFM, CSS, shader, font, and resource reachability metadata.

## Application Classes and FXML

Register your `Application` constructor along with any FXML documents, stylesheets, resources, controllers, injected fields, event handlers, and custom types loaded reflectively. Place the metadata at `src/main/resources/META-INF/native-image/<group>/<artifact>/reachability-metadata.json`:

```json
{
  "reflection": [
    {"type": "example.Example", "methods": [{"name": "<init>", "parameterTypes": []}]},
    {
      "type": "example.ui.LoginController",
      "methods": [
        {"name": "<init>", "parameterTypes": []},
        {"name": "login", "parameterTypes": ["javafx.event.ActionEvent"]}
      ],
      "fields": [{"name": "username"}]
    }
  ],
  "resources": [{"glob": "example/ui/**"}]
}
```

Named modules using FXML also need `requires javafx.fxml;` and `opens <controller-package> to javafx.fxml;`. To capture reflective access used by your views, run with GraalVM's tracing agent and review the generated metadata:

```sh
java -agentlib:native-image-agent=config-output-dir=build/tracing --enable-native-access=ALL-UNNAMED -cp 'app.jar:sdk/lib/*' example.Main
```
