# Phase 5 web platform verification

The [web host](platform-and-windowing.md#35-web-host-web) runs the application in the JVM. A browser connects to the same process over HTTP and WebSocket. See [browser presentation](rendering-and-shaders.md#browser-presentation) for the renderer selection rules.

## Reproduce the checks

Use JDK 25 and the Gradle wrapper. The default checks need no browser.

```sh
./gradlew check :purefx-arch-checks:test --configuration-cache
./gradlew :purefx-smoke:webPlatformSmoke --configuration-cache
```

The opt-in task requires Node.js and Chromium. Set `CHROME_BIN` if the executable is outside the usual locations. The task uses a private DevTools pipe, a fresh browser profile and a random port for each run. It needs no npm packages. Set `PUREFX_SMOKE_MODE` to `sw`, `webgl2`, `fallback` or `services` to run a single case.

## Local results

Verified on Windows x64 with JDK 25.0.5.1, Node.js 26.15.1 and headless Chrome using ANGLE SwiftShader. The browser resolves `purefx.test` to loopback and checks that `isSecureContext` is false. This exercises browser restrictions on plain HTTP without opening a LAN listener.

| Check | Result |
| --- | --- |
| Gradle checks | Passed, including the module and restricted FFM checks, HTTP and WebSocket rejection cases, endpoint lifecycle, flow control, WebGL command encoding and resource replay. |
| `sw` | Passed on loopback using PNG updates. |
| `webgl2` | Passed over plain HTTP, including GPU readback, page reload and forced context loss and restoration. |
| `fallback` | Passed over plain HTTP with WebGL disabled and no explicit Prism order. |
| `services` | Passed over plain HTTP, including sandboxed inline WebView content, script results, messages, repositioning, reconnect and playback of non-silent stereo buffers through Web Audio. |

The rendering cases use a Modena scene with a text field, a selected checkbox, a multilingual label, gradients, a Canvas, a drop shadow, Gaussian blur, multiply blending, diffuse lighting and a depth-buffered Phong box. They sample pixels before and after a reload, exercise a scale change to 1.5, verify keyboard and composition events, paste text, inspect ARIA roles, open and dismiss a modal stage, take a snapshot and compare uploaded and downloaded bytes.

### Local timing samples

In one run per mode, the time from requesting a reload to passing the title and pixel checks was 336 ms for software, 758 ms for WebGL 2 and 434 ms for automatic fallback. These wall times include the test's 300 ms navigation delay.

With no browser attached, a static label scene consumed 0 ms of process CPU time in WebGL mode and 15.6 ms in software mode over 15 seconds after a six-second warm-up. The full probe with its focused text field consumed 141 ms and 313 ms respectively. These figures are single samples at the OS timer resolution.

## Packaging

All four browser cases passed in a `jlink` runtime without `java.desktop`. The three rendering cases also passed in a GraalVM 25 native executable. Neither run used `--enable-native-access`. The commands below use POSIX paths. On Windows, use `;` between classpath entries and append `.exe` to the executable paths.

```sh
./gradlew :purefx-arch-checks:linkHeadlessMedia :purefx-smoke:classes :purefx-smoke:webSmokeClasses --configuration-cache
probe=internal/purefx-smoke/build/classes/java/main
runner=internal/purefx-smoke/src/webSmoke/web-platform.mjs
node "$runner" build/test-jlink-with-media/bin/java "$probe" build/web-jlink internal/purefx-smoke/build/classes/java/webSmoke
native-image -Ob -cp "$probe:modules/javafx-base/build/libs/*:modules/javafx-graphics/build/libs/*:modules/javafx-controls/build/libs/*" -o build/web-native org.glavo.purefx.smoke.WebPlatformProbe
node "$runner" build/web-native --native build/web-aot
```

## Application checks

Both applications passed with each of `-Dprism.order=webgl2` and `-Dprism.order=sw` on the web platform. These runs used a 1100 × 760 Chrome viewport over plain HTTP on loopback. We checked the initialized Prism pipeline and the browser canvas context in each run. Chrome used ANGLE SwiftShader for WebGL 2.

| Application | Interactions checked in both modes |
| --- | --- |
| [FormsFX v11.6.0](https://github.com/dlsc-software-consulting-gmbh/FormsFX/tree/v11.6.0) Country Form | Edit and save a country name, change and reset the capital, switch languages, open the calendar, scroll and reload twice. |
| Repository MonkeyTester | Open the File menu, visit AnchorPane, Button, Canvas and DatePicker, open the calendar, toggle AreaChart symbols and reload the initial and chart views twice each. |

The upstream MonkeyTester also logged a `NumberFormatException` for an empty numeric option on the Button page. This reproduced in headless mode. The repository copy now displays an empty field and passed without that exception.

Run these applications separately from `check`. Build MonkeyTester with `./gradlew :purefx-manual-tests:monkeyClasses`. Set `MODULE_PATH` to include the PureFX jars and the application modules (FormsFX core and demo, or `internal/purefx-manual-tests/build/classes/java/monkey`). Run each command with both Prism orders.

```sh
java -Dglass.platform=web -Dprism.order=webgl2 --module-path "$MODULE_PATH" -m com.dlsc.formsfx.demo/com.dlsc.formsfx.demo.Demo
java -Dglass.platform=web -Dprism.order=sw -Ddisable.settings=true --module-path "$MODULE_PATH" -m monkey_tester/com.oracle.tools.fx.monkey.MonkeyTesterApp
```

### HMCL animation, reload and popups

HMCL 3.18.0.371 ran in an isolated profile with both Prism orders. A test driver invoked the launcher's toast and navigation methods while the first-run dialog remained open. We checked the home, settings, instance list and account list views. No login or game launch was exercised.

With WebGL acknowledgements delayed by 75 ms, the toast and page transitions caused no additional resource resets. In each mode the settings screenshots before and after a browser reload were identical. After the startup warning closed, the main scene filled the 1100 × 760 viewport even when the launcher requested its preferred size of 800 × 490.

A separate run mounted HMCL's `LauncherSettingsPage` in the primary stage and clicked two `LineSelectButton` controls in Chrome at 100% and 150% scale. In both rendering modes the menus stayed aligned with their buttons after a desktop position was requested. We verified item selection, reopening and dismissal by clicking outside.

## Coverage limits

Synthetic composition and clipboard events exercise the bridge. Native IME candidate placement, OS clipboard permissions and physical audio devices still need manual checks. The pixel samples do not establish full desktop image parity. Physical GPUs, separate LAN devices, other operating systems and 32-bit JVMs were outside this run.
