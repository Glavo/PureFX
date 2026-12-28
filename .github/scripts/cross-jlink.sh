#!/usr/bin/env bash
set -euo pipefail

download_jmods() {
    local os=$1 arch=$2 dir=$3
    local url="https://api.adoptium.net/v3/assets/latest/25/hotspot?architecture=$arch&os=$os&image_type=jmods&vendor=eclipse"
    local package checksum link
    package=$(curl -fsSL --retry 3 "$url" | jq -e '.[0].binary.package')
    checksum=$(jq -er '.checksum' <<< "$package")
    link=$(jq -er '.link' <<< "$package")
    mkdir -p "$dir"
    curl -fsSL --retry 3 "$link" -o "$dir/archive"
    echo "$checksum  $dir/archive" | sha256sum -c -
    case $os in
        windows) unzip -q "$dir/archive" -d "$dir" ;;
        mac|linux) tar -xzf "$dir/archive" -C "$dir" ;;
    esac
}

if [[ $# != 1 || ! -f $1 ]]; then
    echo "Expected one PureFX jmods archive" >&2
    exit 1
fi

work=$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/purefx-jlink.XXXXXX")
unzip -q "$1" -d "$work/purefx"
modules=(javafx.base javafx.controls javafx.fxml javafx.graphics javafx.media javafx.swing javafx.swt javafx.web jdk.jsobject jfx.incubator.input jfx.incubator.richtext)
roots=$(IFS=,; echo "${modules[*]}")

link_runtime() {
    local os=$1 arch=$2 launcher=$3 format=$4
    local dir="$work/$os" image="$work/$os/runtime"
    download_jmods "$os" "$arch" "$dir"
    local base
    base=$(find "$dir" -name java.base.jmod -print -quit)
    test -n "$base"
    "$JAVA_HOME/bin/jlink" --module-path "$work/purefx:${base%/*}" --add-modules "$roots" --output "$image"
    file -b "$image/bin/$launcher" | grep -E "$format"
    "$JAVA_HOME/bin/jimage" list "$image/lib/modules" > "$dir/modules.txt"
    for module in "${modules[@]}"; do
        grep -Fx "Module: $module" "$dir/modules.txt"
    done
    grep -F 'org/glavo/purefx/internal/prism/hal/PureGPUDevice.class' "$dir/modules.txt"
}

link_runtime linux x64 java '^ELF 64-bit .*x86-64'
"$work/linux/runtime/bin/java" --validate-modules
link_runtime windows x64 java.exe '^PE32\+ .*x86-64'
link_runtime mac aarch64 java '^Mach-O .*arm64'
