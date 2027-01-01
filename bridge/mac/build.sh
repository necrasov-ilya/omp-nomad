#!/bin/bash
set -euo pipefail

# Run from the repository root with an optional output directory.
here=$(cd "$(dirname "$0")" && pwd)
dest=${1:-"$here/../../build/mac"}
mkdir -p "$dest"
dest=$(cd "$dest" && pwd)
cd "$here"
export GOCACHE="${GOCACHE:-$dest/gocache}"
stage=$(mktemp -d "$dest/stage.XXXXXXXX")
app="$stage/Bivak Bridge.app"
bundle="$app/Contents"
cache="$dest/swift"
mkdir -p "$bundle"/{MacOS,Helpers,Library/LaunchAgents,Resources} "$cache"/{modules,Bivak.iconset}
cp Info.plist "$bundle/"
cp dev.bivak.bridge.login.plist "$bundle/Library/LaunchAgents/"
plutil -lint "$bundle/Info.plist" "$bundle/Library/LaunchAgents/dev.bivak.bridge.login.plist"
cp ../../LICENSE "$bundle/Resources/"

compile() {
    local tool=$1
    shift
    local output="$cache/$tool"
    if [[ -x "$output" && "$output" -nt build.sh && -z "$(find "${@:2}" -newer "$output" -print -quit)" ]]; then
        return 0
    fi
    local arch=$1
    shift
    if [[ "$tool" == app-* ]]; then set -- -parse-as-library "$@"; fi
    swiftc -target "$arch-apple-macosx13.0" -module-cache-path "$cache/modules" \
        -swift-version 5 -O "$@" -o "$output"
}

# Run only stateless checks with disposable data. No app, login item or keychain access.
swiftc -parse-as-library -module-cache-path "$cache/modules" -swift-version 5 \
    Sources/Device.swift Sources/Helper.swift Tools/Check.swift -o "$cache/check"
"$cache/check"
swiftc -module-cache-path "$cache/modules" Tools/Icon.swift -o "$cache/icon"
"$cache/icon" "$cache"
cp "$cache/Bivak.icns" "$cache/Mark.png" "$bundle/Resources/"
for arch in arm64 x86_64; do
    echo "Building $arch"
    compile "app-$arch" "$arch" Sources/*.swift
    compile "login-$arch" "$arch" Tools/Login.swift
    goarch=$arch
    if [[ "$arch" = x86_64 ]]; then goarch=amd64; fi
    (cd .. && CGO_ENABLED=0 GOOS=darwin GOARCH=$goarch \
        go build -trimpath -ldflags '-s -w' -o "$stage/helper-$arch" .)
done
(cd .. &&
    for module in github.com/coder/websocket golang.org/x/sys golang.org/x/term; do
        dir=$(go list -m -f '{{.Dir}}' "$module")
        echo "$module"
        cat "$dir"/LICENSE*
        printf '\n\n'
    done
) > "$bundle/Resources/THIRD_PARTY.txt"

universal() {
    lipo -create "$1-arm64" "$1-x86_64" -output "$2"
    local archs
    archs=$(lipo -archs "$2")
    [[ "$archs" = "arm64 x86_64" || "$archs" = "x86_64 arm64" ]]
}
universal "$cache/app" "$bundle/MacOS/BivakBridge"
universal "$cache/login" "$bundle/Helpers/BivakLogin"
universal "$stage/helper" "$bundle/Resources/bivak-bridge"

for path in "$bundle/Helpers/BivakLogin" "$bundle/Resources/bivak-bridge" "$app"; do
    codesign --force --sign - --timestamp=none "$path"
done
codesign --verify --deep --strict --verbose=2 "$app"
archive="Bivak-Bridge-macOS-Preview-10.zip"
ditto -c -k --norsrc --noextattr --keepParent "$app" "$stage/$archive"
ditto -x -k "$stage/$archive" "$stage/check"
codesign --verify --deep --strict --verbose=2 "$stage/check/Bivak Bridge.app"
mv "$stage/$archive" "$dest/$archive"
echo "Bundle: $app"
shasum -a 256 "$dest/$archive"
