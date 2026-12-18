#!/usr/bin/env bash
# Signs and notarizes the macOS Playground from a release, then replaces the release asset.
# Needs a "Developer ID Application" identity in the keychain and an App Store Connect API key.
# Usage: scripts/notarize-macos.sh v0.4.18 "Developer ID Application: Name (TEAM)" KEY_ID ISSUER_ID path/to/AuthKey.p8
set -euo pipefail
tag=$1 identity=$2 key_id=$3 issuer=$4 key=$5
asset=openui-fx-playground-macos-arm64.zip
app="OPENUI-FX Playground.app"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"

gh release download "$tag" -R icantcodefyi/openui-javafx -p "$asset"
ditto -x -k "$asset" . && rm "$asset"

cat > entitlements.plist <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>com.apple.security.cs.allow-jit</key><true/>
<key>com.apple.security.cs.allow-unsigned-executable-memory</key><true/>
<key>com.apple.security.cs.disable-library-validation</key><true/>
</dict></plist>
PLIST
sign() { codesign -f --timestamp -o runtime --entitlements entitlements.plist -s "$identity" "$@"; }

# JavaFX keeps its native libraries inside a jar. Apple checks those too.
for jar in "$app"/Contents/app/javafx/javafx-*-mac-*.jar; do
  mkdir natives
  (cd natives && unzip -q "../$jar" '*.dylib' 2>/dev/null || true)
  if compgen -G "natives/*.dylib" >/dev/null; then
    for lib in natives/*.dylib; do sign "$lib"; done
    (cd natives && zip -q "../$jar" ./*.dylib)
  fi
  rm -rf natives
done

# Inside out: libraries first, then the Java runtime bundle, then the app.
while IFS= read -r -d '' file; do
  file "$file" | grep -q Mach-O && sign "$file"
done < <(find "$app/Contents/runtime/Contents/Home" "$app/Contents/app" -type f -print0)
sign "$app/Contents/runtime"
sign "$app"
codesign --verify --deep --strict "$app"

ditto -c -k --keepParent "$app" "$asset"
xcrun notarytool submit "$asset" --key "$key" --key-id "$key_id" --issuer "$issuer" --wait
xcrun stapler staple "$app"
rm "$asset" && ditto -c -k --keepParent "$app" "$asset"
spctl --assess --type execute "$app"

gh release upload "$tag" -R icantcodefyi/openui-javafx "$asset" --clobber
