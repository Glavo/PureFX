# Rendering and Shaders

PureFX replaces upstream OpenJFX's per-platform native Prism pipelines with a unified GPU pipeline backed by thin FFM Hardware Abstraction Layer (HAL) drivers, a pure-Java build-time shader compiler, a rewritten pure-Java software rasterizer, and pure-Java image decoding.

## Pipeline Overview

```text
JavaFX SceneGraph (NGNode, QuantumToolkit, Canvas, Decora Effects, 3D)
  ├── GPUPipeline (BaseShaderContext / Graphics + 3D Phong)
  │     └── GPU HAL (D3D11 | Vulkan | Metal | OpenGL 2.1+ / GLES 2.0+ | WebGL 2)
  └── SWPipeline (Tiled Pure-Java 2D + Decora JSW + Software 3D)
```

Retaining Prism's `BaseShaderContext` seam preserves full compatibility with Decora effects, `Canvas`, offscreen `RTTexture` caching, `Node.snapshot(...)`, `WritableImage`/`PixelBuffer`, and JavaFX 3D (`SubScene`, `TriangleMesh`, `PhongMaterial`).

After startup, `GraphicsPipeline.getPipeline().getBackendName()` reports the active canonical backend (`d3d11`, `vk`, `mtl`, `gl`, `gles`, `webgl2`, or `sw`). All GPU backends extend `GPUPipeline` and report `isHardwareAccelerated() == true` (even when backed by a driver-level software adapter such as WARP or llvmpipe).

## Backend Selection

When `prism.order` is unset, PureFX chooses a default order from the Glass host and pointer width. Setting `-Dprism.order` replaces the default; include `sw` to permit software fallback (for example `-Dprism.order=vk,gl,sw`).

| Host | Primary | Secondary | Fallback |
| --- | --- | --- | --- |
| Windows x64 / ARM64 | `d3d11` | `gl` (OpenGL 2.1+) | `sw` (GDI) |
| Windows x86 (Encore JDK) | `gl` | `d3d11` (Vista SP2+) | `sw` (GDI) |
| Linux / FreeBSD (Wayland / X11) | `vk` | `gl` / `gles` | `sw` (SHM / XCB) |
| macOS | `mtl` (10.11+) | `gl` (OpenGL 2.1+) | `sw` (`CALayer`) |
| Web browser (`-Dglass.platform=web`) | `webgl2` | — | `sw` (Canvas 2D) |
| Headless (`-Dglass.platform=headless`) | `sw` | — | — |

Backend names are case-insensitive. Supported aliases:

| Alias | Expands to |
| --- | --- |
| `d3d` | `d3d11` |
| `vulkan` | `vk` |
| `metal` | `mtl` |
| `opengl` | `gl` |
| `es2` | `gl,gles` on desktops, `gles` on embedded platforms |

Unknown entries are skipped, and the retired `j2d` pipeline logs a warning. Use `-Dprism.verbose=true` to inspect alias expansion, probe attempts, and the selected adapter. As in OpenJFX, `-Dprism.noFallback=true` disables toolkit fallback after all entries fail while preserving any explicit `sw` in `prism.order`.

## GPU Backends

- **D3D11 (`d3d11`)**: Primary Windows x64/ARM64 backend over `d3d11.dll` and `dxgi.dll`, with flip-model swapchains on modern Windows, legacy swapchain and WARP fallback, and runtime HLSL SM 5.0 compilation via `d3dcompiler_47.dll` / `d3dcompiler_43.dll` cached on disk (`-Dpurefx.d3d11.shaderCache=false` disables caching).
- **Vulkan (`vk`)**: Primary Linux/FreeBSD backend (opt-in on Windows). Consumes build-time binary SPIR-V directly with a persistent `VkPipelineCache` (`-Dpurefx.vulkan.pipelineCache=false` disables caching).
- **Metal (`mtl`)**: Primary macOS 10.11+ backend over `Metal.framework` and `CAMetalLayer`. Compiles bundled MSL source at runtime with in-memory pipeline state caching.
- **OpenGL 2.1+ / OpenGL ES 2.0+ (`gl`, `gles`)**: Shared driver over WGL (Windows), EGL with GLX fallback (Linux/FreeBSD), and `NSOpenGLContext` (macOS). Supports driver program binary caching (`-Dpurefx.gl.pipelineCache=false`, `-Dpurefx.gl.pipelineCacheDir=...`).
- **WebGL 2 (`webgl2`)**: Used by the [Web host](platform-and-windowing.md#web-host). Streams binary GPU commands over WebSocket using the bundled ESSL 300 shaders, replays live resources on reload or context loss (offscreen history capped at 16 MiB), and falls back to Canvas 2D PNG frames (`sw`) when a browser lacks WebGL 2. The first compatible browser fixes the session's pipeline.

Disk caches are stored under `~/.openjfx/purefx/cache`.

### OpenGL compatibility

`gl` requests OpenGL 3.3 Core first and accepts older contexts down to 2.1. OpenGL 2.1 requires `GL_ARB_framebuffer_object` or `GL_EXT_framebuffer_object`. On EGL hosts, `gles` tries ES 3.0 before ES 2.0. Use `-Dprism.verbose=true` to check the actual context version.

OpenGL 3.3+ and ES 3.0+ retain sampler objects, texture swizzles and uniform buffers. OpenGL 3.1 and 3.2 retain uniform buffers. OpenGL 2.1 and ES 2.0 use single-sample targets and textured copies. On devices with limited fragment uniforms, Prism can use software effects and rasterized gradients. ES 2.0 requires support for repeating non-power-of-two textures and 32-bit indices to enable 3D.

## Build-Time Shader Compilation (`tools/purefx-jslc`)

PureFX replaces upstream `jslc`'s legacy D3D9/GLSL 1.20 backends and external shader compilers (`fxc.exe`, `xcrun metal`) with a pure-Java **JSL → Shader IR** pipeline running on JDK 25 during the Gradle build.

All Prism, Decora, and 3D Phong shaders are normalized to shared std140 uniform layouts and sampler slots, then emitted as bundled resources inside `javafx.graphics`:

- **SPIR-V 1.3** (`.spv`) for Vulkan
- **HLSL SM 5.0** (`.hlsl5`) for D3D11
- **MSL** (`.msl`) for Metal
- **GLSL 120** (`.glsl120`) for OpenGL 2.1 and 3.0
- **GLSL 140** (`.glsl140`) for OpenGL 3.1 and 3.2
- **GLSL 330 Core** (`.glsl330`) for OpenGL 3.3 Core
- **ESSL 100** (`.essl100`) for OpenGL ES 2.0
- **ESSL 300** (`.essl300`) for OpenGL ES 3.0 and WebGL 2
- **JSW Java peers** for Decora software fallback

## Software Rasterizer (`SWPipeline`)

Instead of porting OpenJFX's single-threaded C Pisces rasterizer, PureFX provides a pure-Java software renderer:

- **Tiled 2D rendering**: 32 × 32 pixel tiles with dirty-region coalescing and opaque culling so small updates only rasterize touched tiles.
- **Analytical anti-aliasing**: Sparse coverage strips for arbitrary vector paths, with fast paths for rectangles, rounded rectangles, circles, lines, and textured quads.
- **Deterministic multi-lane execution**: Shared worker pool (configurable via `-Dpurefx.sw.threads`, single-lane for small damage) producing byte-identical pixels regardless of lane count, with reusable scratch buffers to minimize steady-state GC pressure.
- **Decora software effects**: Full parity via generated `JSW` peers plus optimized tile-parallel Java implementations for common blurs, shadows, and color adjustments.
- **Software 3D**: Single-sample depth-buffered Blinn–Phong triangle rasterizer supporting headless and GPU-less 3D `SubScene` rendering.

## Image I/O

PureFX retains OpenJFX's pure-Java PNG, GIF, and BMP loaders, removes the native `libjpeg` and Java2D loaders, and adds a pure-Java JPEG decoder supporting Baseline, Extended Sequential, and Progressive DCT, standard color spaces (grayscale, YCbCr, RGB, CMYK, YCCK), EXIF orientation, and bounded image-size limits.
