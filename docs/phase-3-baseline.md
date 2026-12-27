# Phase 3 verification

The initial release candidate uses the repository version
`27.0.1.1-pure.1`. The following checks ran on a Windows x64 workstation
and its WSL Linux environment. The Central bundle used a disposable signing
key. No artifacts were published.

## Rendering

| Environment | Backends | System results per backend |
| --- | --- | --- |
| Windows x64, NVIDIA RTX 5060 Ti | D3D11, Vulkan, OpenGL, software | 18 passed |
| Linux X11, Mesa software drivers | Vulkan, OpenGL, software | 17 passed, 1 platform assumption |
| Linux Wayland, Mesa software drivers | Vulkan, OpenGL, software | 17 passed, 1 platform assumption |

The system suite here is the 18 tests in `internal/purefx-system-tests`.
`RenderLock1Test` requires Windows or macOS. Linux runs used the JUnit
launcher with a fresh JVM for each test class. The Wayland checks include
a 1.75 scale override on a compositor with a viewporter and no fractional
scale manager.

The GPU probe compares Modena controls, tiles, paints and effects with
a software reference in the same environment. Across these scenes, the
largest fraction of pixels with an absolute channel difference over 16
was 0.4745% on Windows and 0.5104% on Linux. The depth-buffered SubScene
checks a box, sphere, cylinder and triangle mesh, Phong maps, lighting,
occlusion and face culling. Hardware pipelines were also exercised with
MSAA. Single-lane, four-lane and linked headless software captures of the
3D scene were byte-identical.

D3DCompiler compiled all 355 generated HLSL programs. Windows also passed
a WARP offscreen comparison. The DXBC cache and Vulkan pipeline cache can
be disabled with `-Dpurefx.d3d11.shaderCache=false` and
`-Dpurefx.vulkan.pipelineCache=false`.

## Reproduction

Use JDK 25 without bundled JavaFX. Run these commands on a desktop.
Change `d3d11` to `vk`, `gl` or `mtl` as appropriate. For the software
system suite set the backend to `sw` and omit `gpuSmoke`.

```sh
bash gradlew check --configuration-cache
bash gradlew :purefx-smoke:gpuSmoke :purefx-smoke:desktopSmoke :purefx-system-tests:test -Ppurefx.system.test=true -Ppurefx.gpu.backend=d3d11 --max-workers=1
bash gradlew :purefx-arch-checks:headlessSmoke :purefx-arch-checks:classpathSmoke
```

Enable the conditional HAL tests with `PUREFX_TEST_D3D11=true`,
`PUREFX_TEST_VK=true`, `PUREFX_TEST_GL=gl` or `PUREFX_TEST_METAL=true`.
The SWT test profile uses `-Ppurefx.swt.test=true` and the pinned Windows
x64 SWT dependency.

## Native Image and distribution

* GraalVM 25.0.5.1 on Windows and 25.0.4 on Linux built the native probe.
  Headless and desktop probes covered controls, text, animation, popups,
  modal event loops and 3D. Windows ran D3D11, Vulkan and GL. Linux ran
  Vulkan and GL on both X11 and Wayland.
* Gradle and Maven launched a FormsFX 11.6.0 application against the local
  Maven repository. The SDK example compiled on the module path. Local
  validation checked the 42 detached signatures, Maven checksums, all
  eight module descriptors and the SDK/JMOD class contents.
* Linux cross-linked all eight modules with Temurin 25 target JMODs for
  Windows x64, Linux x64 and macOS ARM64. Windows and Linux launched the
  resulting runtimes. The macOS checks covered the Mach-O architecture
  and module image contents.

## Limits and legacy hosts

* Metal and Cocoa need testing on a Mac. Only compilation and static ABI
  checks ran locally. Metal caches pipeline states in memory. There is no
  persistent Metal binary archive. Older macOS releases need a compatible
  JDK 25 build. On 10.9 and 10.10 use GL 3.3 if available or software.
  On 10.11 and later the Metal driver probes optional selectors.
* Windows x86 requires an Encore JDK with the stdcall linker extension
  for desktop access. Other x86 JDKs select headless mode. On XP use GL
  3.3 or software. The D3D11 path needs a suitable system runtime and
  D3DCompiler 47 or 43, or packaged DXBC. Legacy Windows, Windows ARM64,
  FreeBSD and macOS 10.x were not available for execution.
* WSL results cover software Vulkan and GL drivers. Driver-specific
  behavior on physical Linux GPUs remains unverified.
