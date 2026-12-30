#!/usr/bin/env bash
set -euo pipefail

gradle=(bash .github/scripts/gradle.sh --configuration-cache --max-workers=1 --continue)
profiles=(sw "$BACKEND")
full=${FULL_SYSTEM_TESTS:-false}
if [[ $RUNNER_OS == Linux ]]; then
    if [[ ${RUNNER_ENVIRONMENT:-} == github-hosted ]]; then
        # Skip hardware probing on hosted runners while exercising the Prism GL pipeline.
        export LIBGL_ALWAYS_SOFTWARE=true
    fi
    export XDG_RUNTIME_DIR="$RUNNER_TEMP/xdg"
    mkdir -m 700 "$XDG_RUNTIME_DIR"
    export DISPLAY=:99
    Xvfb :99 -screen 0 1600x1000x24 &
    for _ in {1..50}; do
        xprop -root >/dev/null 2>&1 && break
        sleep 0.1
    done
    openbox --sm-disable &
    for _ in {1..50}; do
        xprop -root _NET_SUPPORTING_WM_CHECK | grep -q "window id" && break
        sleep 0.1
    done
    xprop -root _NET_SUPPORTING_WM_CHECK | grep -q "window id"
    if [[ $HOST == wayland ]]; then
        export WAYLAND_DISPLAY=wayland-purefx
        # Nested Weston provides a keyboard seat for activation and focus tests.
        renderer=--use-pixman
        if weston --help | grep -- '--renderer' >/dev/null; then renderer=--renderer=pixman; fi
        weston --backend=x11-backend.so --socket="$WAYLAND_DISPLAY" --width=1400 --height=900 --idle-time=0 "$renderer" &
        for _ in {1..60}; do
            [[ -S $XDG_RUNTIME_DIR/$WAYLAND_DISPLAY ]] && break
            sleep 0.5
        done
        test -S "$XDG_RUNTIME_DIR/$WAYLAND_DISPLAY"
    fi
    gradle+=("-Dpurefx.xdg.backend=$HOST")
    profiles+=(gl)
elif [[ $RUNNER_OS == Windows ]]; then
    gradle=(./gradlew.bat --configuration-cache --max-workers=1 --continue)
    # Hosted Windows runners can use the D3D11 WARP adapter.
    if [[ ${RUNNER_ENVIRONMENT:-} == self-hosted ]]; then profiles+=(gl); fi
else
    profiles+=(gl)
fi

if [[ $full == true ]]; then
    profiles=("$BACKEND")
else
    "${gradle[@]}" :purefx-smoke:nativeHeadlessSmoke
fi

if [[ $RUNNER_OS == Linux && $HOST == x11 && $full != true ]]; then
    # Require the requested dialect so a newer Mesa context cannot mask a compatibility regression.
    legacy=(:javafx-graphics:test --tests test.org.glavo.purefx.prism.hal.GPUHALTest :purefx-smoke:gpuSmoke)
    MESA_GL_VERSION_OVERRIDE=2.1 MESA_GLSL_VERSION_OVERRIDE=120 PUREFX_TEST_GL=gl PUREFX_TEST_GL_PROFILE=glsl120 \
        "${gradle[@]}" -Ppurefx.gpu.backend=gl "${legacy[@]}"
    MESA_GLES_VERSION_OVERRIDE=2.0 PUREFX_TEST_GL=gles PUREFX_TEST_GL_PROFILE=essl100 \
        "${gradle[@]}" -Ppurefx.gpu.backend=gles "${legacy[@]}"
fi

for profile in "${profiles[@]}"; do
    tests=(:purefx-system-tests:coreSystemTest :purefx-system-tests:launcherSystemTest :purefx-system-tests:robotTest)
    if [[ $full == true ]]; then
        tests+=(-Ppurefx.system.screenshots=true)
    else
        tests+=(--tests test.robot.helloworld.RectangleTest --tests test.robot.painttest.ImagePaintTest)
        tests+=(:purefx-smoke:desktopSmoke :purefx-smoke:nativeDesktopSmoke)
        if [[ $profile != sw ]]; then
            tests+=(:purefx-smoke:gpuSmoke :purefx-smoke:nativeGPUSmoke)
        fi
    fi
    if [[ $profile == sw && $HOST != wayland ]]; then
        tests+=(:javafx-swt:test :purefx-smoke:swtSmoke -Ppurefx.swt.test=true)
    fi
    "${gradle[@]}" -Ppurefx.system.test=true -Ppurefx.robot.test=true "-Ppurefx.gpu.backend=$profile" "${tests[@]}"
done
