#!/bin/bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR"

mkdir -p /tmp/livesub_modcache /tmp/livesub_tmp "$SCRIPT_DIR/build"
export CLANG_MODULE_CACHE_PATH="/tmp/livesub_modcache"
export SWIFT_MODULECACHE_PATH="/tmp/livesub_modcache"
export TMPDIR="/tmp/livesub_tmp"

APP_DIR="$SCRIPT_DIR/build/LiveSub.app"
rm -rf "$APP_DIR"
mkdir -p "$APP_DIR/Contents/MacOS" "$APP_DIR/Contents/Resources"

echo "🎨 Generating LiveSub AppIcon.icns..."
python3 - "$APP_DIR/Contents/Resources/AppIcon.icns" << 'PYEOF'
from PIL import Image, ImageDraw
import sys

def render_icon(size: int) -> Image.Image:
    s = max(size * 2, 256)
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)

    pad = int(s * 0.085)
    radius = int(s * 0.225)
    draw.rounded_rectangle([pad, pad, s - pad, s - pad], radius=radius, fill=(14, 14, 17, 255))
    draw.rounded_rectangle([pad, pad, s - pad, s - pad], radius=radius, outline=(63, 63, 70, 180), width=max(2, s // 180))

    def tx(v): return int(s * (0.5 + (v - 54.0) * 0.72 / 108.0))
    def ty(v): return int(s * (0.49 + (v - 54.0) * 0.72 / 108.0))

    bx1, by1, bx2, by2 = tx(22), ty(30), tx(86), ty(74)
    br = int(s * 0.085)
    draw.rounded_rectangle([bx1, by1, bx2, by2], radius=br, fill=(255, 255, 255, 255))
    draw.polygon([(tx(36), ty(72)), (tx(47), ty(72)), (tx(36), ty(82))], fill=(255, 255, 255, 255))

    l1r = max(2, (ty(49.5) - ty(43)) // 2)
    draw.rounded_rectangle([tx(33), ty(43), tx(75), ty(49.5)], radius=l1r, fill=(9, 9, 11, 255))
    draw.rounded_rectangle([tx(33), ty(55), tx(58), ty(61.5)], radius=l1r, fill=(161, 161, 170, 255))

    return img.resize((size, size), Image.Resampling.LANCZOS)

out_icns = sys.argv[1]
base = render_icon(1024)
extra = [render_icon(px) for px in (512, 256, 128, 64, 32, 16)]
base.save(out_icns, format="ICNS", append_images=extra)
PYEOF

echo "🔨 Compiling LiveSubMac with swiftc (+ TinyASR C-API)..."
TINYASR_DIR="$SCRIPT_DIR/build/tinyasr"
swiftc \
  -O \
  -swift-version 5 \
  -target arm64-apple-macosx13.0 \
  -module-cache-path /tmp/livesub_modcache \
  -parse-as-library \
  -import-objc-header "$TINYASR_DIR/tinyasr.h" \
  -L "$TINYASR_DIR" \
  -ltinyasr \
  -Xlinker -dead_strip \
  -framework AppKit \
  -framework SwiftUI \
  -framework ScreenCaptureKit \
  -framework AVFoundation \
  -framework Speech \
  -framework CoreMedia \
  -o "$APP_DIR/Contents/MacOS/LiveSubMac" \
  "$SCRIPT_DIR"/Sources/LiveSubMac/*.swift

strip -x "$APP_DIR/Contents/MacOS/LiveSubMac" || true

chmod +x "$APP_DIR/Contents/MacOS/LiveSubMac"

if [ -f "$SCRIPT_DIR/Resources/wechat_tip.jpg" ]; then
  cp "$SCRIPT_DIR/Resources/wechat_tip.jpg" "$APP_DIR/Contents/Resources/wechat_tip.jpg"
fi

cat > "$APP_DIR/Contents/Info.plist" << 'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>CFBundleDevelopmentRegion</key>
    <string>zh_CN</string>
    <key>CFBundleDisplayName</key>
    <string>LiveSub</string>
    <key>CFBundleExecutable</key>
    <string>LiveSubMac</string>
    <key>CFBundleIconFile</key>
    <string>AppIcon</string>
    <key>CFBundleIdentifier</key>
    <string>com.livesub.mac</string>
    <key>CFBundleInfoDictionaryVersion</key>
    <string>6.0</string>
    <key>CFBundleName</key>
    <string>LiveSub</string>
    <key>CFBundlePackageType</key>
    <string>APPL</string>
    <key>CFBundleShortVersionString</key>
    <string>5.2.0</string>
    <key>CFBundleVersion</key>
    <string>12</string>
    <key>LSMinimumSystemVersion</key>
    <string>13.0</string>
    <key>LSUIElement</key>
    <true/>
    <key>NSHighResolutionCapable</key>
    <true/>
    <key>NSSpeechRecognitionUsageDescription</key>
    <string>LiveSub 使用 Apple 本地神经引擎进行实时离线语音转写。</string>
    <key>NSMicrophoneUsageDescription</key>
    <string>LiveSub 可在麦克风收音模式下捕获语音并生成实时双语字幕。</string>
    <key>NSScreenCaptureUsageDescription</key>
    <string>LiveSub 使用系统录音权限捕获 YouTube / X Space / 会议等系统内部声音以生成实时字幕（不上传任何画面与音频）。</string>
</dict>
</plist>
EOF

echo "🧹 Clearing xattrs & signing LiveSub.app..."
xattr -cr "$APP_DIR" 2>/dev/null || true
codesign --force --deep --sign - "$APP_DIR"
codesign --verify --deep --strict "$APP_DIR"
touch "$APP_DIR"

echo "📦 Packaging LiveSub-Mac.dmg..."
DMG_STAGING="/tmp/livesub_tmp/dmg_staging"
DMG_PATH="$SCRIPT_DIR/build/LiveSub-Mac.dmg"
rm -rf "$DMG_STAGING" "$DMG_PATH"
mkdir -p "$DMG_STAGING"
cp -R "$APP_DIR" "$DMG_STAGING/LiveSub.app"
ln -s /Applications "$DMG_STAGING/Applications"
cat > "$DMG_STAGING/首次打开说明.txt" << 'TXTEOF'
LiveSub for Mac (开源免费实时悬浮字幕)

安装步骤：
1. 将 LiveSub.app 拖入右侧 Applications（应用程序）文件夹。
2. 由于项目完全开源免费、暂未购买苹果年费签名，首次打开若提示"无法验证开发者"或"已损坏"：
   - 方式 A：在应用程序文件夹中「右键 LiveSub.app → 打开」；
   - 方式 B：打开「终端」粘贴运行以下一行命令即可永久解除拦截：
     xattr -cr /Applications/LiveSub.app
3. 首次点击「点击启动」时，按系统弹窗勾选「语音识别」与「屏幕录制与系统录音」权限即可畅享系统内录实时字幕！

GitHub: https://github.com/MagNorns/LiveSub
X: https://x.com/MagNornsX
TXTEOF

hdiutil create \
  -volname "LiveSub" \
  -srcfolder "$DMG_STAGING" \
  -ov \
  -format UDZO \
  "$DMG_PATH"

echo "✅ Built & verified:"
ls -lh "$APP_DIR/Contents/MacOS/LiveSubMac" "$DMG_PATH"
