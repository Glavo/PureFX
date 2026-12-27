# Phase 1B verification

Measured on Windows x64 with Gradle 9.9.4 and Liberica JDK 25.0.1 without bundled JavaFX.

## Test results

| Project | Passed | Failed | Skipped |
| --- | ---: | ---: | ---: |
| `purefx-arch-checks` | 5 | 0 | 0 |
| `purefx-jslc` | 159 | 0 | 0 |
| `javafx-base` | 5,524 | 0 | 22 |
| `javafx-fxml` | 97 | 0 | 4 |
| `javafx-graphics` | 24,041 | 0 | 98 |
| `javafx-controls` | 9,260 | 0 | 183 |
| `jfx-incubator-richtext` | 186 | 0 | 0 |
| **Total** | **39,272** | **0** | **307** |

Both remaining [Phase 1A](phase-1a-baseline.md) failures,
`ImageLoaderScalingTest.testNoScaleJPG` and `ImageLoaderScalingTest.testRT20295_JPG`,
pass with an empty native library path. The graphics suite adds 74 font and text
tests and 13 JPEG tests. SWT tests remain opt-in.

## Reproduction

```sh
./gradlew :purefx-arch-checks:test compileJava compileTestJava --configuration-cache
./gradlew check --configuration-cache
./gradlew assembleJmods assembleSdk :purefx-arch-checks:headlessSmoke :purefx-arch-checks:classpathSmoke --configuration-cache
```

The compile and check commands both reused the configuration cache on repeat runs.
The graphics JAR, JMOD and SDK contain the Unicode and Brotli licenses.

## Coverage and limits

Both smoke tests run without `java.desktop`. They check stream and file URL font
loading, text bounds and hit testing in `Text` and `TextFlow`, creation of text
controls and progressive JPEG decoding through `Image`.

Glyph tests exercise grayscale and LCD masks, color layers and embedded bitmaps.
The temporary software pipeline still uses inert rendering resources. These
tests do not verify compositing onto a window.

System discovery ran on Windows. Synthetic resource forks cover macOS font
containers. macOS, Linux and FreeBSD discovery still need on-platform runs,
including the optional fontconfig path with native access enabled. Glyph coverage
depends on installed or application-provided fonts. With no fonts, missing glyphs
have zero advance and an empty line retains its height.
