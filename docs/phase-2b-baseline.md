# Phase 2B verification

Phase 2B used software rendering by default. For current [backend selection](rendering-and-shaders.md#32-backend-selection--fallback-order),
use `-Dprism.order=gl` for OpenGL 3.3 Core or `-Dprism.order=gles` for
OpenGL ES 3.0 on EGL. Append `,sw` to allow software fallback.
For a modular application, pass `--enable-native-access=javafx.graphics`.
Class path applications use `--enable-native-access=ALL-UNNAMED`.
Use `-Dprism.verbose=true` to check the selected pipeline, renderer and version.

## Reproduction

Use Java 25 without bundled JavaFX. The following tasks generate the
catalog, run structural tests and exercise real graphics contexts.

```sh
./gradlew :purefx-jslc:test :javafx-graphics:compileJava :purefx-arch-checks:test --configuration-cache
./gradlew :purefx-smoke:gpuSmoke --configuration-cache
./gradlew :purefx-smoke:desktopSmoke '-Ppurefx.gpu.backend=gl'
./gradlew :purefx-smoke:desktopGallery '-Ppurefx.gpu.backend=gl'
```

On Linux or FreeBSD, select an available display and profile explicitly
when comparing backends. For example, run the following in a Wayland session.

```sh
./gradlew :purefx-smoke:gpuSmoke '-Ppurefx.gpu.backend=gles' '-Dpurefx.xdg.backend=wayland'
```

The Windows validation run included isolated system tests, SWT and the
optional driver tests. The environment variable also accepts `gles` on EGL.

```powershell
$env:PUREFX_TEST_GL = 'gl'
./gradlew check '-Ppurefx.system.test=true' '-Ppurefx.swt.test=true' assembleSDK assembleJMODs :purefx-arch-checks:headlessSmoke :purefx-arch-checks:classpathSmoke --configuration-cache
```

The Windows x64 run on Liberica JDK 25.0.1 and Gradle 9.9.4 recorded
39,379 passes, 308 skips and no failures or errors. This includes 162
compiler tests, six architecture checks, 18 isolated system tests and
five HAL tests. The two driver tests are opt-in. The system suite retains
its software baseline. The GPU smoke tasks run separately.

## Shader and runtime checks

- The source directories contain 30 Prism and 32 Decora JSL templates.
  Expansion yields 216 Prism fragments and 73 effect fragments. Two
  vertex shaders and 64 Phong fragments bring the total to 355 entries.
  Each entry has SPIR-V, HLSL 5, MSL, GLSL 330 and ESSL 300 resources.
- The SDK graphics JAR and graphics JMOD each contain all 1,775 programs,
  the generated catalog and layouts, and no legacy shader loader classes.
  No bundled native libraries were found. A linked image without
  `java.desktop` presented a Win32 window, popup and modal dialog using GL.
- Generation uses Java only. The compiler verifies SPIR-V entry points
  and structure during the build. Independent checks passed for all 355
  SPIR-V modules with `spirv-val --target-env vulkan1.1` and all 355 HLSL
  sources with the glslang HLSL front end. No Apple compiler was available.
- All 353 fragment programs linked with their corresponding vertex stages
  on WGL, EGL OpenGL and EGL GLES. Prism updates parameters by generated
  integer ID and std140 byte offset. GL resolves uniform block and sampler
  names once during program setup. Driver binary caching can be disabled
  with `-Dpurefx.gl.pipelineCache=false` or relocated with
  `-Dpurefx.gl.pipelineCacheDir=...`.
- Headless Modena and tile output remained identical in BGRA and PNG
  across one software worker, four workers and the linked runtime.

## Pixel comparisons

`gpuSmoke` starts separate JVMs for the software reference and GPU result
and checks the actual pipeline. Images are written under
`internal/purefx-smoke/build/snapshots`. Values below are mean absolute
channel errors on premultiplied BGRA bytes (0–255). The tile test requires
byte equality. Other scenes allow mean error up to 1 and at most 1.5% of
pixels with any channel differing by more than 16.

| Device and API | Modena | Canvas tiles | Paint | Effects |
| --- | ---: | ---: | ---: | ---: |
| Windows x64, RTX 5060 Ti, WGL 3.3 | 0.1629 | 0 | 0.3636 | 0.1874 |
| WSL Ubuntu, Mesa llvmpipe, EGL GL 4.6 | 0.1854 | 0 | 0.3929 | 0.1903 |
| WSL Ubuntu, Mesa llvmpipe, EGL GLES 3.2 | 0.1857 | 0 | 0.3918 | 0.1858 |

Both Linux profiles passed on X11 and Wayland. The scenes cover controls,
images, clipped shapes, gradients, CJK and LCD text, Canvas clearing,
all JavaFX blend modes, shadows, blur, displacement, lighting and other
effects. The highest fraction over the 16-level threshold was 0.5104%.

The 3D probe uses a depth-buffered SubScene with a box, sphere, cylinder
and triangle mesh, all four material maps, point and ambient light.
It checks visibility, occlusion and front-face culling with MSAA enabled
and disabled. A separate HAL test compares pixel readback for single-sample
and four-sample render targets.

## Platform coverage

- The desktop gallery passed on Windows WGL and on WSL Wayland and X11
  with both EGL profiles. Disabling the EGL vendor in an isolated X11
  process exercised GLX. Limiting Mesa to GL 2.1 selected software on both
  display protocols. The Linux runs used a software GL driver.
- macOS, FreeBSD, 32-bit Windows, legacy Windows and physical embedded
  devices were not available. The Cocoa path requests 4.1 Core, then
  3.2 Core. The shared GL capability check still requires 3.3 or newer.
  The EGL path currently requires a 64-bit process.
- GLES wireframes use triangle edges. Face culling applies to filled
  triangles. The visual probes exercise representative combinations,
  while the driver tests cover linking every generated program.
