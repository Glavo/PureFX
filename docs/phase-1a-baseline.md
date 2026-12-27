# Phase 1A verification

Measured on Windows x64 with Gradle 9.9.4 and Liberica JDK 25.0.1 without bundled JavaFX.

## Test results

| Project | Passed | Failed | Skipped |
| --- | ---: | ---: | ---: |
| `purefx-arch-checks` | 5 | 0 | 0 |
| `purefx-jslc` | 159 | 0 | 0 |
| `javafx-base` | 5,524 | 0 | 22 |
| `javafx-fxml` | 97 | 0 | 4 |
| `javafx-graphics` | 23,952 | 2 | 98 |
| `javafx-controls` | 9,260 | 0 | 183 |
| `jfx-incubator-richtext` | 186 | 0 | 0 |
| **Total** | **39,183** | **2** | **307** |

Compared with [Phase 0](phase-0-baseline.md), 13 printing tests and two font-related
tests now pass. Removing the Java2D image loader removed its 13 tests. The other
existing suites have unchanged counts. SWT tests remain opt-in.

The full `check` task fails on `ImageLoaderScalingTest.testNoScaleJPG` and
`ImageLoaderScalingTest.testRT20295_JPG`. Both reach the Phase 1B decoder
placeholder through `ImageStorageException`. Neither test is excluded.

## Reproduction

```sh
./gradlew check --configuration-cache
./gradlew :purefx-arch-checks:test :purefx-jslc:test :javafx-base:test --configuration-cache
./gradlew :purefx-arch-checks:test compileJava --configuration-cache
./gradlew :purefx-arch-checks:test compileJava --configuration-cache
./gradlew :purefx-arch-checks:headlessSmoke :purefx-arch-checks:classpathSmoke --configuration-cache
```

The repeated compile command reused the configuration cache. Both smoke tasks
verified property binding, FX event dispatch, an explicit error for unavailable
printing, and shutdown. The linked image in `build/test-jlink-no-desktop` contains
`java.base`, `java.scripting`, `java.xml`, `javafx.base`, `javafx.graphics`,
`javafx.controls`, and `javafx.fxml`. Class loading logs showed no `java.beans`
or AWT classes during this run.

Headless Glass is the only built-in host. The temporary `sw` pipeline supplies
inert resources until Phase 1C. These checks do not exercise pixel rendering or
real font layout.
