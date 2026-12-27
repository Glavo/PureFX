#!/usr/bin/env bash
set -euo pipefail

gradle=(bash gradlew --configuration-cache --max-workers=1 --continue)
profiles=(sw "$BACKEND")
if [[ $RUNNER_OS == Linux ]]; then
    export XDG_RUNTIME_DIR="$RUNNER_TEMP/xdg"
    mkdir -m 700 "$XDG_RUNTIME_DIR"
    export DISPLAY=:99
    Xvfb :99 -screen 0 1600x1000x24 &
    if [[ $HOST == wayland ]]; then
        export WAYLAND_DISPLAY=wayland-purefx
        weston --backend=headless-backend.so --socket="$WAYLAND_DISPLAY" --width=1600 --height=1000 --idle-time=0 &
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

"${gradle[@]}" :purefx-smoke:nativeHeadlessSmoke
for profile in "${profiles[@]}"; do
    tests=(:purefx-smoke:desktopSmoke :purefx-smoke:nativeDesktopSmoke :purefx-system-tests:test)
    if [[ $profile != sw ]]; then
        tests+=(:purefx-smoke:gpuSmoke :purefx-smoke:nativeGpuSmoke)
    fi
    "${gradle[@]}" -Ppurefx.system.test=true "-Ppurefx.gpu.backend=$profile" "${tests[@]}"
done
