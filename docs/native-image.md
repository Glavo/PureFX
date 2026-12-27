# Native Image with GraalVM 25

Install GraalVM for JDK 25 and its host C/C++ toolchain. Set
`GRAALVM_HOME` to that installation. The Gradle tasks fall back to
`JAVA_HOME`. Use a matching target machine for each native executable.
SDK JARs and JMODs are portable across operating systems.

## Verify this checkout

```sh
bash gradlew :purefx-smoke:buildNativeImage
bash gradlew :purefx-smoke:nativeHeadlessSmoke
bash gradlew :purefx-smoke:nativeDesktopSmoke :purefx-smoke:nativeGpuSmoke -Ppurefx.gpu.backend=vk
```

On Windows use `.\gradlew` and `-Ppurefx.gpu.backend=d3d11`. Select
`mtl` on macOS. With a display connected, use `gl` to test OpenGL.
On Linux pass `-Dpurefx.xdg.backend=x11` or
`-Dpurefx.xdg.backend=wayland` to select the display server.

The binary, PNGs and reference pixels are under
`internal/purefx-smoke/build/native/`. Headless mode checks controls,
text, upload and a depth-tested 3D scene. The desktop probe opens and
closes real windows. The GPU probe compares its output with the software
renderer and rejects a fallback to another pipeline. These tasks are opt-in.

## Package an application

Put the PureFX JARs and your application on the image builder's class path.
For example, a launcher that calls `Application.launch(Example.class, args)`
can be built with the following command on Unix.

```sh
native-image --enable-native-access=ALL-UNNAMED -cp 'app.jar:sdk/lib/*' -o example example.Main
```

Use `;` as the Windows class-path separator. For a modular image, use
`--module-path`, `--enable-native-access=javafx.graphics` and
`-m example/example.Main`. Keep the JARs' `META-INF/native-image` trees
when repackaging. PureFX registers its own foreign calls, callbacks, CSS
skins, resource bundles, shaders and font data. The graphics JAR enables
shared arenas for GraalVM 25 builds which require the feature switch.

### Application classes and FXML

Register application constructors invoked by JavaFX and include each
FXML document, stylesheet, image and bundle loaded by name. Register
controller constructors, injected fields, event methods and custom
types that the loader constructs. Add the file below to your application at
`src/main/resources/META-INF/native-image/example/app/reachability-metadata.json`
and adapt the class names and paths.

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

Named applications also need `requires javafx.fxml;` and
`opens example.ui to javafx.fxml;` in their module descriptor. Register
reflective property accessors and builder methods used by your particular
FXML files, including those on JavaFX controls. Exercise the relevant
views with GraalVM's tracing agent and review the recorded metadata.

```sh
java -agentlib:native-image-agent=config-output-dir=build/tracing --enable-native-access=ALL-UNNAMED -cp 'app.jar:sdk/lib/*' example.Main
```

The smoke executable builds against base, graphics and controls. It does
not validate arbitrary application FXML, external SWT binaries or Swing/AWT
native-image support.
