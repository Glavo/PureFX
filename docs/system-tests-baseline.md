# System test baseline

The suite tracks [OpenJFX 27.0.1.1-ga](https://github.com/openjdk/jfx27u/tree/9f42a138279b6666543a6863dcd7c0fc24cc8171/tests/system).
The reference checkout is only needed to update imports. Gradle builds the
tests from the sources in `internal/purefx-system-tests`.

Each test class runs in a separate JVM. Use a visible desktop and avoid
interacting with the windows during a run. The aggregate task runs core and
launcher tests when `-Ppurefx.system.test=true` is set. Add
`-Ppurefx.robot.test=true` for Robot tests, which control the mouse and
keyboard and can read screen pixels.

```sh
bash gradlew :purefx-system-tests:test -Ppurefx.system.test=true --configuration-cache
bash gradlew :purefx-system-tests:coreSystemTest -Ppurefx.gpu.backend=d3d11
bash gradlew :purefx-system-tests:launcherSystemTest
bash gradlew :purefx-system-tests:robotTest -Ppurefx.robot.test=true
```

## Wave 1

The initial run covers the 15 existing source files and six new ones,
including the upstream screenshot helpers, platform thread checks and CSS
image cache collection. The only upstream `memoryleak` test,
`JSCallbackMemoryTest`, requires WebView and is outside this port.

| Windows x64 | Suite | Passed | Failed | Skipped |
| --- | --- | ---: | ---: | ---: |
| SW | Core | 25 | 0 | 0 |
| SW | Launcher | 1 | 0 | 0 |
| D3D11 | Core | 25 | 0 | 0 |
| D3D11 | Launcher | 1 | 0 | 0 |

The first SW run timed out waiting for the JFXPanel mouse event and the
initial stage to show. Both passed on an unchanged rerun and on D3D11.
No timeouts or assertions were relaxed.
