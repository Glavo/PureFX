# Rendering, Shaders, and Software Rasterizer

This document defines PureFX's graphics subsystem inside `javafx.graphics`: a unified modern GPU Prism pipeline backed by thin FFM HAL drivers, a modernized pure-Java JSL shader compiler, a rewritten high-performance pure-Java software rasterizer, and pure-Java image decoding.

---

## 1. High-Level Rendering Architecture

Upstream OpenJFX maintains separate, heavily duplicated native Prism pipelines (`prism_d3d`, `prism_es2`, `prism_mtl`, `prism_sw`), each reimplementing resource management, shader binding, render targets, and 3D Phong pipelines in C/C++/Objective-C.

PureFX shares a GPU pipeline implementation across five backends and provides a separate software pipeline.

```text
┌─────────────────────────────────────────────────────────────────────────┐
│  JavaFX SceneGraph (NGNode, QuantumToolkit, Canvas, Decora Effects, 3D) │
├───────────────────────────────────┬─────────────────────────────────────┤
│  GPUPipeline (Hardware)           │  SWPipeline (Software Fallback)     │
│  BaseShaderContext / Graphics     │  Tiled Pure-Java 2D + Phong 3D     │
│  Unified 2D + Decora + 3D Phong   │  Sparse Strips + Damage Coalescing  │
├───────────────────────────────────┼─────────────────────────────────────┤
│  Modernized JSL -> Pure Shader IR │  Pure-Java Decora (JSW + Fast Paths)│
│  SPIR-V / HLSL5 / MSL / GLSL / ES │  Zero-Alloc Multi-Lane Tile Workers │
├───────────────────────────────────┴─────────────────────────────────────┤
│  GPU HAL SPI (HALDevice / HALSurface / HALTexture / HALPipelineState)   │
│    ├── D3D11 HAL   (Win32 x64/ARM64 primary)                            │
│    ├── Vulkan HAL  (XDG Linux/FreeBSD primary; optional Win32)          │
│    ├── Metal HAL   (macOS 10.11+ primary)                               │
│    └── GL / GLES HAL (OpenGL 3.3 Core & OpenGL ES 3.0 unified driver)   │
└─────────────────────────────────────────────────────────────────────────┘
```

### Identifying the active pipeline

After JavaFX startup, `GraphicsPipeline.getPipeline()` returns the pipeline that initialized successfully.
Its `getBackendName()` reports the canonical name after alias expansion and fallback.

| Backend | Runtime class | `isHardwareAccelerated()` |
|---|---|---|
| `d3d11` | `D3D11Pipeline` | `true` |
| `vk` | `VulkanPipeline` | `true` |
| `mtl` | `MetalPipeline` | `true` |
| `gl` | `GLPipeline` | `true` |
| `gles` | `GLESPipeline` | `true` |
| `sw` | `SWPipeline` | `false` |

The five GPU classes extend `GPUPipeline`. A GPU pipeline can run on a software driver such as WARP or llvmpipe.
Prism is internal. When using JavaFX modules, grant the caller access to `com.sun.prism`, for example with
`--add-exports javafx.graphics/com.sun.prism=ALL-UNNAMED` for a classpath application.

### Why Preserve Prism's `BaseShaderContext` Seam?

Retaining `BaseShaderContext` / `BaseShaderFactory` / `BaseShaderGraphics` / `MeshView` above our GPU HAL preserves full compatibility with JavaFX semantics that diverge significantly from immediate/SDF-only engines:

- Arbitrary `javafx.scene.effect.*` filter graphs (Decora peers: `Blend`, `Lighting`, `DisplacementMap`, `ColorAdjust`, `DropShadow`, `GaussianBlur`, `PerspectiveTransform`, etc.)
- `javafx.scene.canvas.Canvas` imperative drawing streams and `BlendMode`s
- `NGNode` offscreen `RTTexture` caching, clip/mask layers, and `Node.snapshot(...)`
- JavaFX 3D (`SubScene`, `TriangleMesh`, `PhongMaterial`, specular/bump/self-illum maps, up to 3 lights)
- `WritableImage` / `PixelBuffer` zero-copy or direct pixel upload

---

## 2. Modernized JSL Compiler and Pure-Java Shader IR

### 2.1 The Problem with Upstream `jslc`

The two OpenJFX shader directories contain 73 files, including 62 JSL templates
and 11 generator or support files. The upstream compiler has several limitations.

- `HLSLBackend` emits legacy **D3D9 Shader Model 3.0** (`sampler2D`, `tex2D`, no constant buffers), incompatible with D3D11 SM 5.0.
- `GLSLBackend` emits legacy **GLSL 1.20** (`gl_TexCoord[0]`, `gl_FragColor`, `gl_Color`), incompatible with OpenGL 3.3 Core, OpenGL ES 3.0, and Vulkan.
- Compiling shaders during the build requires native platform tools (`fxc.exe` on Windows, `xcrun metal` on macOS).

### 2.2 PureFX Shader Pipeline (`tools/purefx-jslc`)

PureFX replaces the legacy hardware backends of `jslc` with a single **JSL AST → Pure-Java Shader IR** lowering pass (adapted from `oruto-shader`), running entirely on JDK 25 during the Gradle build with **zero external shader compilers**:

1. **Input**:
   - The 30 Prism and 32 Decora templates expand to 216 and 73 fragment shaders respectively.
   - Built-in 2D quad/passthrough vertex shader and 3D Phong vertex/fragment shader variants authored directly in the typed Java Shader IR.
2. **Uniform & Binding Normalization**:
   - The build assigns integer parameter IDs and generates std140 byte offsets in `PureShaderLayout`. The GL driver resolves block and sampler names once at program setup.
   - Samplers are assigned sequential binding slots compatible across Vulkan descriptor sets, D3D11 SRV/Sampler registers, Metal texture/sampler indices, and GL texture units.
3. **Generated Build Outputs** (bundled as classpath resources inside `javafx.graphics`):
   - **Binary SPIR-V 1.3** (`.spv`) for Vulkan
   - **HLSL SM 5.0** (`.hlsl5`) for D3D11
   - **MSL** (`.msl`) for Metal
   - **GLSL 330 Core** (`.glsl330`) for OpenGL 3.3 Core
   - **ESSL 300** (`.essl300`) for OpenGL ES 3.0
   - **JSW Java classes** (for Decora software fallback)
   - *(Future Tier 3)* **WGSL** for WebGPU/Wasm

---

## 3. GPU Hardware Abstraction Layer (HAL) & Backend Matrix

### 3.1 Minimal GPU HAL Contract

The internal SPI lives in `org.glavo.purefx.internal.prism.hal`.

- `HALProvider` opens a `HALDevice`, which exposes adapter details through `GPUAdapterInfo`.
- `HALSurface` handles window resizing, VSync and presentation with damage hints.
- `HALTexture` supports sampled images, render targets, depth and multisample resolve.
- `HALBuffer` provides vertex, index and uniform storage.
- `HALPipelineState` pairs shaders with a vertex layout.
- `HALCommandEncoder` controls render passes, scissor, viewport, blending, depth testing, culling, indexed drawing, blits and readback.
- `ResourceLifecycleTracker` releases remaining resources in reverse order on the owning thread.

### 3.2 Backend Selection & Fallback Order

When `prism.order` is unset, PureFX selects the default order by Glass host and pointer width.
An explicit list replaces the defaults. For example, `-Dprism.order=vk` requires Vulkan,
while `-Dprism.order=vk,gl,sw` allows OpenGL and software fallback.
See the [verification results](phase-3-baseline.md).

| Platform | Primary | Secondary | Fallback |
| :--- | :--- | :--- | :--- |
| **Windows x64 / ARM64 (Vista SP2–Win11)** | `d3d11` | `gl` (OpenGL 3.3 Core) | `sw` (GDI present) |
| **Windows x86 (WinXP–Win11, Encore JDK)** | `gl` (OpenGL 3.3 Core if driver supports) | `d3d11` (Vista SP2+ only, optional) | `sw` (GDI present) |
| **Windows x86 (Non-Encore JDK)** | Explicit `web` or `headless` host | — | See host rows |
| **Linux / FreeBSD (XDG Wayland / X11)** | `vk` | `gl` (GL 3.3) / `gles` (GLES 3.0) | `sw` (SHM / XCB putImage) |
| **macOS** | `mtl` (Metal on 10.11+) | `gl` (OpenGL 3.3 Core) | `sw` (`CALayer` / `CGImage`) |
| **Browser** (`-Dglass.platform=web`) | `webgl2` | — | `sw` (Canvas 2D) |
| **Headless** | `sw` | — | — |

Names are case-insensitive. Prism trims each comma-separated entry, expands aliases
in place and tries each backend once, in order. Vulkan is opt-in on Windows.

| Alias | Backends |
| --- | --- |
| `d3d` | `d3d11` |
| `vulkan` | `vk` |
| `metal` | `mtl` |
| `opengl` | `gl` |
| `es2` | `gl,gles` on desktops, `gles` on embedded platforms |

Prism skips unknown entries and warns about the retired `j2d` pipeline.
Use `-Dprism.verbose=true` to see alias expansion, ignored names, the resolved
order, each attempt, the selected pipeline and GPU adapter details.
As in OpenJFX, `-Dprism.noFallback=true` disables toolkit fallback after all
candidates fail. It preserves every entry in `prism.order`, including an explicit `sw`.

### 3.3 Backend-Specific Implementation Notes

#### Browser presentation

The first compatible browser selects the pipeline for the session. With the default
`webgl2,sw` order, a browser without WebGL 2 selects software rendering.
Use `-Dprism.order=sw` for mixed clients. With `-Dprism.order=webgl2`,
incompatible browsers see an error and a compatible browser can still connect.
A later viewer cannot change the pipeline used by existing surfaces.

- **WebGL 2** reuses the 355 ESSL 300 shaders. The JVM sends binary command batches
  through `WebGL2Transport`. The browser draws into single-sample framebuffers
  and flips the final image vertically for display. Uploads and readbacks exchange
  red and blue channels for BGRA textures.
- **Recovery** replays live resources and requests a repaint after a page reload
  or WebGL context restoration. Offscreen draw history is limited to 16 MiB.
  Older draws can be lost on replay if this limit is exceeded.
  A GPU snapshot needs a synchronized browser. Readback fails on disconnect or
  after five seconds without a response.
- **Software** sends PNG updates to a Canvas 2D surface. Each viewer can have two
  frames awaiting acknowledgement. A slow viewer gets merged dirty regions in
  software mode or a replay in WebGL mode.

See the [browser verification results](phase-5-baseline.md).

#### D3D11 (`pure-gpu-d3d11`)
- Direct FFM COM vtable invocation to `d3d11.dll` and `dxgi.dll`.
- Swapchain ladder: `DXGI_SWAP_EFFECT_FLIP_DISCARD` (Win10+) → `DXGI_SWAP_EFFECT_FLIP_SEQUENTIAL` (Win8+) → `DXGI_SWAP_EFFECT_DISCARD` (Vista SP2/Win7) → WARP software adapter fallback before giving up to `gl`/`sw`.
- **Shader Compilation**: Probe `d3dcompiler_47.dll` (built into Win10/11 and updated Win7/8) with fallback to `d3dcompiler_43.dll` to compile HLSL SM 5.0 at runtime into a persistent on-disk DXBC pipeline cache; also support loading optional precompiled `.dxbc` resources if bundled.

#### Vulkan (`pure-gpu-vulkan`)
- Direct FFM to `libvulkan.so.1` (Linux), `libvulkan.so` (FreeBSD), or `vulkan-1.dll` (Windows).
- Consumes build-time binary **SPIR-V** directly (zero runtime shader compiler needed!).
- WSI surface extensions: `VK_KHR_wayland_surface`, `VK_KHR_xcb_surface`, `VK_KHR_win32_surface`.
- Uses `VkPipelineCache` persisted on disk to minimize shader-pipeline creation stalls across launches.

#### Metal (`pure-gpu-metal`)
- Direct FFM Objective-C runtime calls into `Metal.framework` and `QuartzCore.framework` (`CAMetalLayer`).
- Compiles MSL source at runtime via `newLibraryWithSource:options:error:` (zero `xcrun metal` build dependency) and caches compiled `MTLRenderPipelineState` objects in memory.
- Checks optional selectors via `respondsToSelector:`. Older macOS releases require a compatible JDK and hardware.

#### Unified OpenGL 3.3 Core & OpenGL ES 3.0 (`pure-gpu-gl`)
- **Single Shared Driver**: OpenGL 3.3 Core and OpenGL ES 3.0 share ~90% of command recording (VAO, UBO, FBO, instanced draws, blend/scissor, `glTexSubImage2D`), differing only in shader headers (`#version 330 core` vs `#version 300 es`), minor texture swizzle/format details, and context bootstrap.
- Context creation via FFM:
  - Windows: `opengl32.dll` + WGL (`wglCreateContextAttribsARB` for 3.3 Core; if unavailable on legacy XP drivers/VMs, fail initialization cleanly and fall back to `sw`).
  - XDG Linux/FreeBSD: EGL (`libEGL.so.1` for Wayland, X11, and KMS/GBM) with GLX (`libGLX.so.0` / `libGL.so.1`) fallback on legacy X11 setups.
  - macOS: `OpenGL.framework` / `NSOpenGLPixelFormat` (`NSOpenGLProfileVersion3_2Core`).
- Supports `GL_ARB_get_program_binary` / GLES program binary caching when exposed by the driver.

---

## 4. High-Performance Pure-Java Software Rasterizer (`SWPipeline`)

Instead of porting upstream's slow, single-threaded C Pisces implementation (`native-prism-sw`), PureFX writes a **modern, high-performance pure-Java software rasterizer** directly inspired by `oruto-render-cpu` and `oruto-3d`.

### 4.1 Core Design Principles

1. **Tiled 2D Architecture (32 × 32 Tiles)**:
   - Divides render targets into 32 × 32 pixel tiles with explicit dirty-region tracking (`IntDamageRegion` coalescing) so small UI edits (cursor blinks, hover highlights, scrolling) only rasterize and upload touched tiles.
   - Front-to-back opaque span/tile culling avoids overdraw on stacked cards, windows, and opaque controls.
2. **4 × 4 Sparse Strip Analytical Anti-Aliasing**:
   - Arbitrary vector paths (`Shape` fills and strokes) flatten in pure Java (0.003 px default tolerance, double-precision area integration) into compact 4 × 4 sparse coverage strips with 256-level analytical AA—matching or exceeding Marlin/Pisces quality with drastically lower memory bandwidth.
   - Fast specialized paths for axis-aligned rectangles, rounded rectangles, circles/ellipses, horizontal/vertical lines, and textured quads bypass general path flattening completely.
3. **Deterministic Multi-Lane Parallel Execution**:
   - Uses a bounded shared worker pool (default up to 4 lanes including caller; configurable; single-lane for small damage regions below threshold, e.g., < 64 tiles) so full-frame repaints scale across cores without contention.
   - Single-lane and multi-lane execution must produce **byte-identical pixels** for deterministic visual regression tests.
4. **Zero Steady-State Frame Allocations**:
   - Primitive Structure-of-Arrays (SOA) scratch buffers, tile bins, and reusable span rows yield `0 B/frame` steady-state GC pressure after warmup.
   - Bounded LRU caches for path coverage strips, rasterized glyph masks (grayscale & RGB/BGR LCD subpixel), and 1,025-entry linear/radial gradient LUT ramps, with explicit `trimScratchMemory()` when windows hide/hibernate.
5. **Color Accuracy & Image Sampling**:
   - Premultiplied ARGB/BGRA compositing covering all JavaFX `CompositeMode`s (`SRC`, `SRC_OVER`, `CLEAR`, `ADD`, etc.).
   - Fast paths for aligned 1:1 blits, nearest/bilinear transforms, and high-quality area-prefiltered Catmull–Rom bicubic downscaling.
6. **Decora Software Effects**:
   - Uses `jslc`'s pure-Java `JSW` effect peers out of the box for 100% functional parity with all `javafx.scene.effect.*` nodes.
   - Replaces the hottest effect peers (`BoxBlur`, `GaussianBlur`, `DropShadow`, `InnerShadow`, `ColorAdjust`) with separable, tile-parallel, allocation-free Java implementations (optionally leveraging Java 25 auto-vectorizable loops).
7. **Software 3D**
   - `SWPipeline` rasterizes depth-tested triangles in 64 × 64 tiles. Meshes use perspective-correct interpolation and Blinn–Phong shading. Translucent triangles are sorted back to front and read the depth buffer without writing to it.
   - The software pipeline supports headless 3D snapshots with single-sample rendering. Intersecting translucent surfaces can expose the limits of triangle sorting.

---

## 5. Pure-Java Image I/O (`com.sun.javafx.iio`)

Upstream OpenJFX already implements PNG, GIF, and BMP decoding in pure Java; only JPEG (`jpegloader.c` + bundled `libjpeg`) and iOS loaders use native code.

- **Retained**: Pure-Java `PNGImageLoader2`, `GIFImageLoader2`, `BMPImageLoader`, plus existing scalers (`PushbroomScaler`, `SmoothMinifier`, `RoughScaler`).
- **Removed**: `native-iio` (`libjpeg`), `ios` native loader, and `java2d` (`javax.imageio`) fallback loader.
- **Added**: A zero-dependency pure-Java JPEG decoder supporting Baseline DCT (SOF0), Extended Sequential (SOF1), Progressive DCT (SOF2), grayscale / YCbCr / RGB / CMYK / YCCK color transforms, EXIF orientation awareness, and bounded pixel-bomb limits.
