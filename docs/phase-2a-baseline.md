# Phase 2A verification

PureFX now selects a desktop Glass host by default on supported desktops.
Use `-Dglass.platform=headless` for deterministic offscreen rendering.
The other supported names are `win32`, `xdg` and `macos`. XDG tries Wayland
before X11 and falls back to headless when neither session is available.
Windows x86 requires Encore's `stdcall` option to activate the Win32 host.

Use Java 25 without bundled JavaFX. Enable native access for
`javafx.graphics` on the module path or `ALL-UNNAMED` on the class path.
The core desktop hosts do not require `java.desktop`. Swing and SWT have
their own dependencies.

## Reproduction

Run the first two commands on a desktop with the pinned Windows x64 SWT
artifact. The system tests and SWT tests are opt-in. Run each smoke task
separately so other windows do not obscure the pixel probe.

```sh
./gradlew check '-Ppurefx.system.test=true' '-Ppurefx.swt.test=true' --configuration-cache
./gradlew :purefx-smoke:swtSmoke
./gradlew :purefx-smoke:swingSmoke
./gradlew :purefx-smoke:desktopSmoke
./gradlew :purefx-arch-checks:headlessSmoke :purefx-arch-checks:classpathSmoke assembleSDK assembleJMODs --configuration-cache
```

Use `desktopGallery`, `swingGallery` or `swtGallery` in `:purefx-smoke`
to keep the corresponding windows open for interactive testing. To select
a specific XDG session, run one of the following commands in that session.

```sh
./gradlew :purefx-smoke:desktopSmoke '-Dpurefx.xdg.backend=wayland'
./gradlew :purefx-smoke:desktopSmoke '-Dpurefx.xdg.backend=x11'
```

## Results

Windows x64, Liberica JDK 25.0.1, Gradle 9.9.4, software Prism.

| Project | Passed | Failed | Skipped |
| --- | ---: | ---: | ---: |
| `purefx-arch-checks` | 6 | 0 | 0 |
| `purefx-jslc` | 159 | 0 | 0 |
| `javafx-base` | 5,524 | 0 | 22 |
| `javafx-fxml` | 97 | 0 | 4 |
| `javafx-graphics` | 24,113 | 0 | 98 |
| `javafx-controls` | 9,260 | 0 | 183 |
| `jfx-incubator-richtext` | 186 | 0 | 0 |
| `purefx-smoke` | 2 | 0 | 0 |
| `purefx-system-tests` | 18 | 0 | 0 |
| `javafx-swt` | 2 | 0 | 1 |
| **Total** | **39,367** | **0** | **308** |

The system suite runs selected launcher, shutdown, render lock, scene,
stage and Swing tests in isolated JVMs. The extra skip over Phase 1C is
the upstream disabled SWT cursor test (JDK-8367599).

The SDK and JMOD archives contain all three hosts and the software pipeline.
No bundled native libraries were found. Headless Modena and tile snapshots
matched byte for byte in BGRA and PNG across one worker, four workers and
the linked runtime.

## Desktop observations

| Environment | Checks | Idle Glass thread CPU in two 3 s samples |
| --- | --- | --- |
| Windows x64 | HWND, four displays, 150% primary scale, GDI pixel readback, popup, modal dialog, JFXPanel, SwingNode, FXCanvas | 0.000 ms, 0.000 ms |
| Ubuntu under WSL, Wayland | Wayland surface, popup, modal dialog | 0.000 ms, 0.112 ms |
| Ubuntu under WSL, X11 | XCB window, popup, modal dialog | 5.598 ms, 13.471 ms |

The gallery samples the Glass event thread with `ThreadMXBean` after
stopping animation. These samples do not measure process-wide CPU or count
wakeups. A zero reading is subject to timer resolution.

The Win32 desktop probe also passed in a linked runtime without
`java.desktop`. On Linux, clearing both display variables selected headless.
An isolated Xvfb test transferred text (copy) and file URIs (move) between
two XCB surfaces.

## Coverage limits

- Native execution on macOS arm64 and Intel, FreeBSD, older Windows releases
  and 32-bit Windows with and without Encore remains unverified. ABI and
  callback checks alone cannot validate those environments.
- Manual checks remain for CJK composition and candidate placement, system
  clipboard exchange, external drag and drop, file dialogs, live appearance
  changes, assistive technologies and dragging across monitors.
- XDG still capture uses the Screenshot portal. ScreenCast sessions and
  PipeWire streams are not implemented. The WSL test session lacked a
  portal backend and an active PipeWire socket. Portal capture was not
  exercised. Wayland does not expose general
  input injection through this host. X11 synthetic input requires XTEST.
- Custom image cursors are supported on Win32. Other hosts fall back to a
  standard pointer. The current SWT dependency targets Windows x64.
