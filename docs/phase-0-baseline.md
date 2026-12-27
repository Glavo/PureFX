# Phase 0 bootstrap baseline

The import tracks OpenJFX `27.0.1.1-ga` at `9f42a138279b6666543a6863dcd7c0fc24cc8171`.
The baseline was measured on Windows x64 with Gradle 9.9.4 and Liberica JDK 25.0.1.

## Reproduce the build

Use a JDK 25 distribution without bundled JavaFX for both Gradle and the toolchain.
Bundled modules can shadow the modules under test. The modular tests clear
`java.library.path` because an installed JavaFX SDK on `PATH` can hide missing libraries.

```sh
./gradlew compileJava compileShimsJava compileTestJava jar assembleSdk assembleJmods --configuration-cache
./gradlew compileJava compileTestJava --configuration-cache
./gradlew compileJava compileTestJava --configuration-cache
./gradlew :purefx-jslc:test :javafx-base:test --configuration-cache
./gradlew :javafx-fxml:test :javafx-graphics:test :javafx-controls:test :jfx-incubator-richtext:test --continue --configuration-cache
```

The second identical compile invocation reused the configuration cache. The SDK in
`build/distributions` contains eight JARs. The JMOD archive contains seven modules.
SWT uses an external platform dependency and has no module descriptor.

The following smoke test succeeded with the JDK 25 tools on `PATH`. The imported
descriptors still require `java.desktop`.

```sh
jlink --module-path build/jmods --add-modules javafx.base,javafx.graphics,javafx.controls,javafx.fxml --output local/phase-0-runtime
local/phase-0-runtime/bin/java --validate-modules
```

## Test results

| Project | Passed | Failed | Skipped |
| --- | ---: | ---: | ---: |
| `purefx-jslc` | 159 | 0 | 0 |
| `javafx-base` | 5,524 | 0 | 22 |
| `javafx-fxml` | 97 | 0 | 4 |
| `javafx-graphics` | 23,950 | 17 | 98 |
| `javafx-controls` | 9,260 | 0 | 183 |
| `jfx-incubator-richtext` | 186 | 0 | 0 |
| **Total** | **39,176** | **17** | **307** |

SWT tests are opt-in with `-Ppurefx.swt.test=true`. Swing and incubator input
have no imported unit tests.

## Phase 1 follow-up

All 17 failures in `javafx-graphics` trace back to three native library loads.
The first load in each group threw `UnsatisfiedLinkError`. The other 14 tests
encountered `NoClassDefFoundError` after class initialization failed.

- [x] Remove the `prism_common` dependency from `J2DPrinterJob` initialization.
  Recheck `JobSettingsTest` (10) and `PrinterJobTest` (3).
- [x] Provide font discovery and text support without `javafx_font`.
  Recheck `PrismFontFactoryTest` (1) and `CanvasTest` (1).
- [x] Decode JPEG without `javafx_iio`. Recheck both JPEG cases in `ImageLoaderScalingTest`.
- [x] Rerun the full suite with the same library isolation after removing the native loads.

[Phase 1A](phase-1a-baseline.md) resolved printing and font initialization.
[Phase 1B](phase-1b-baseline.md) resolved both JPEG failures. All 17 original
failures now pass with the native library path empty.

## Import compatibility

The build adapts copies of JSLC and its tests under `build/generated` for the Java
shader backends, ANTLR 4 and JUnit Jupiter. The imported sources remain unchanged.
Local builds use the `internal` suffix required by `VersionInfoTest` for
`not_hudson`. The runtime version embeds the upstream commit timestamp and PureFX
revision, independently of the Maven version.
