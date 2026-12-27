# Phase 1C verification

Measured on Windows x64 with Liberica JDK 25.0.1 (without JavaFX), Gradle 9.9.4
and JMH 1.37. The default Prism pipeline is `sw`. The software pipeline supports
2D and Decora effects. It reports no 3D, MSAA or hardware shader support.

## Test results

| Project | Passed | Failed | Skipped |
| --- | ---: | ---: | ---: |
| `purefx-arch-checks` | 5 | 0 | 0 |
| `purefx-jslc` | 159 | 0 | 0 |
| `javafx-base` | 5,524 | 0 | 22 |
| `javafx-fxml` | 97 | 0 | 4 |
| `javafx-graphics` | 24,077 | 0 | 98 |
| `javafx-controls` | 9,260 | 0 | 183 |
| `jfx-incubator-richtext` | 186 | 0 | 0 |
| `purefx-smoke` | 2 | 0 | 0 |
| **Total** | **39,310** | **0** | **307** |

The skipped count is unchanged from [Phase 1B](phase-1b-baseline.md).
Three FXML script tests require Nashorn. The graphics tests in `ServiceTest`,
`TaskSwampEventQueueTest` and `TextTest` require the opt-in `unstable.test`
flag. The remaining skips come from upstream disabled tests, including CSS
metadata, layout and control behavior tests. SWT tests remain opt-in.

## Rendering checks

```sh
./gradlew check --configuration-cache
./gradlew check --configuration-cache
./gradlew assembleSdk assembleJmods --configuration-cache
./gradlew :purefx-arch-checks:headlessSmoke :purefx-arch-checks:classpathSmoke --configuration-cache
```

The repeated check reused the configuration cache. The two classpath runs use
one and four raster lanes. The jlink run uses four lanes without `java.desktop`.
All three produced identical premultiplied BGRA bytes for each scene and
round-tripped the PNG files. The tile scene matches an independent reference
at all 163,889 pixels. The Modena scene checks controls, a chart, images, text,
clipping and soft edges. It uses system fonts, so glyphs can vary across hosts.
The window probe also verifies a Glass upload by reading a visible pixel from a
partially off-screen stage with `Robot`.

Images are written under `internal/purefx-smoke/build/snapshots/` in
`threads-1`, `threads-4` and `jlink`. The linked runtime is in
`build/test-jlink-no-desktop`.

## Software raster workloads

Measurements used the JMH command-line runner directly. The Gradle tasks below
reproduce the same settings and run the separate allocation probe.

```sh
./gradlew :purefx-benchmarks:benchmark --args="SoftwareRasterizerBenchmark -wi 2 -w 1s -i 3 -r 1s -f 1 -prof gc -jvmArgsAppend -Dpurefx.sw.threads=1"
./gradlew :purefx-benchmarks:benchmark --args="SoftwareRasterizerBenchmark -wi 2 -w 1s -i 3 -r 1s -f 1 -prof gc -jvmArgsAppend -Dpurefx.sw.threads=4"
./gradlew :purefx-benchmarks:allocations "-Dpurefx.sw.threads=1"
./gradlew :purefx-benchmarks:allocations "-Dpurefx.sw.threads=4"
```

One JMH invocation draws and flushes one frame. The lane count includes the
submitting thread. These short runs measure the raster workloads on this host.
They exclude scene layout, presentation and PNG encoding.

| Workload | 1 lane | 4 lanes | JMH B/op, 1 lane | JMH B/op, 4 lanes |
| --- | ---: | ---: | ---: | ---: |
| 1080p cards, shadow and text | 34.254 ms | 12.116 ms | 284.880 | 101.258 |
| 4K caret | 0.191 µs | 0.197 µs | 0.002 | 0.002 |
| 4K control | 115.763 µs | 92.710 µs | 0.996 | 0.785 |
| Dashed paths | 2.815 ms | 0.926 ms | 23.582 | 7.815 |
| Gradients | 12.214 ms | 3.537 ms | 101.930 | 30.269 |
| Aligned image | 1.439 ms | 0.611 ms | 12.215 | 5.168 |
| Rotated image | 23.407 ms | 6.055 ms | 194.331 | 50.828 |
| Reduced image | 17.774 ms | 7.862 ms | 148.821 | 65.991 |

JMH reported one 4 ms collection in the single-lane card wall run and none in
the remaining runs. The GC profiler reported about 0.008 MB/s across workloads
and includes allocations outside the draw calls.

The separate `ThreadMXBean` probe measures the caller and all raster workers
around fixed batches after warmup, with no baseline subtraction.
The one-lane batches recorded zero bytes in all eight
workloads. In the four-lane run all worker counters were zero. The caller
allocated 56 bytes across 316 gradient frames (0.177 B/frame) and zero bytes
in the other seven batches. A second four-lane run recorded 56 bytes over
284 gradient frames (0.197 B/frame) on the caller and zero elsewhere.

These measurements do not establish zero allocation for every frame. Cache
misses, resource creation and Decora graph wrappers can allocate.
