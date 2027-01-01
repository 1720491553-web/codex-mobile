#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
xcodegen generate --spec project.yml
xcodebuild -project CodexRemote.xcodeproj -scheme CodexRemote -configuration Release -sdk iphoneos -destination 'generic/platform=iOS' -derivedDataPath DerivedData CODE_SIGNING_ALLOWED=NO build
mkdir -p ../dist
echo '作者没有 iOS 设备，iOS 版本未经真机验证，不保证可以正常使用。' > 'DerivedData/Build/Products/Release-iphoneos/CodexRemote.app/未验证声明.txt'
ditto -c -k --keepParent DerivedData/Build/Products/Release-iphoneos/CodexRemote.app '../dist/Codex 远程-iOS-未签名.app.zip'
