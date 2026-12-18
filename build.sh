#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
SDK_DIR="/home/nawa316/Android/Sdk"
JDK_BIN="/home/nawa316/Android/jdk21/bin"
BUILD_TOOLS="$SDK_DIR/build-tools/35.0.0"
ANDROID_JAR="$SDK_DIR/platforms/android-34/android.jar"

BUILD_DIR="$PROJECT_DIR/build"
GEN_DIR="$BUILD_DIR/gen"
OBJ_DIR="$BUILD_DIR/obj"
DEX_DIR="$BUILD_DIR/dex"
RES_COMPILED="$BUILD_DIR/res.zip"
KEYSTORE="$PROJECT_DIR/doomcleaner-debug.jks"
APK_OUT="$PROJECT_DIR/DoomCleaner.apk"

rm -rf "$BUILD_DIR"
mkdir -p "$GEN_DIR" "$OBJ_DIR" "$DEX_DIR" "$PROJECT_DIR/res/drawable"

# Generate crisp 192x192 DoomCleaner launcher icon (dark rounded square + stacked swipe cards + green/red accents)
python3 - "$PROJECT_DIR/res/drawable/ic_launcher.png" <<'PY'
import sys, struct, zlib, math

W, H = 192, 192
pixels = bytearray(W * H * 4)

def blend_px(x, y, r, g, b, a=255):
    if 0 <= x < W and 0 <= y < H:
        idx = (y * W + x) * 4
        if a >= 255:
            pixels[idx:idx+4] = bytes((r, g, b, 255))
        elif a > 0:
            fa = a / 255.0
            br, bg, bb, ba = pixels[idx], pixels[idx+1], pixels[idx+2], pixels[idx+3]
            nr = int(r * fa + br * (1.0 - fa))
            ng = int(g * fa + bg * (1.0 - fa))
            nb = int(b * fa + bb * (1.0 - fa))
            na = min(255, int(a + ba * (1.0 - fa)))
            pixels[idx:idx+4] = bytes((nr, ng, nb, na))

def in_round_rect(x, y, x0, y0, x1, y1, rad):
    if x < x0 or x > x1 or y < y0 or y > y1:
        return False
    cx = min(max(x, x0 + rad), x1 - rad)
    cy = min(max(y, y0 + rad), y1 - rad)
    return (x - cx) ** 2 + (y - cy) ** 2 <= rad ** 2

def rot_pt(x, y, cx, cy, deg):
    rad = math.radians(deg)
    dx, dy = x - cx, y - cy
    c, s = math.cos(rad), math.sin(rad)
    return cx + dx * c - dy * s, cy + dx * s + dy * c

for y in range(H):
    for x in range(W):
        # App icon squircle backdrop
        if in_round_rect(x, y, 8, 8, 184, 184, 42):
            # Subtle vertical dark gradient
            t = y / float(H)
            r = int(15 + t * 12)
            g = int(20 + t * 14)
            b = int(32 + t * 18)
            blend_px(x, y, r, g, b, 255)

            # Left coral-red corner glow
            d_left = math.hypot(x - 36, y - 42)
            if d_left < 56:
                a = int((1.0 - d_left / 56.0) * 95)
                blend_px(x, y, 239, 68, 68, a)

            # Right emerald corner glow
            d_right = math.hypot(x - 156, y - 42)
            if d_right < 56:
                a = int((1.0 - d_right / 56.0) * 95)
                blend_px(x, y, 16, 185, 129, a)

            # Back left-tilted card (coral delete tint)
            lx, ly = rot_pt(x, y, 96, 102, 12)
            if in_round_rect(lx, ly, 46, 54, 124, 148, 14):
                blend_px(x, y, 239, 68, 68, 210)
                if in_round_rect(lx, ly, 50, 58, 120, 144, 11):
                    blend_px(x, y, 42, 18, 26, 255)

            # Front right-tilted card (emerald keep accent)
            rx, ry = rot_pt(x, y, 96, 100, -8)
            if in_round_rect(rx, ry, 62, 46, 144, 146, 15):
                blend_px(x, y, 16, 185, 129, 255)
                if in_round_rect(rx, ry, 66, 50, 140, 142, 12):
                    blend_px(x, y, 22, 32, 48, 255)
                    # Photo mountain & sun motif inside card
                    if math.hypot(rx - 122, ry - 70) <= 9:
                        blend_px(x, y, 56, 189, 248, 255)
                    # Mountain 1
                    if ry > 106 and (ry - 106) >= abs(rx - 92) * 0.9:
                        blend_px(x, y, 16, 185, 129, 220)
                    # Mountain 2
                    if ry > 114 and (ry - 114) >= abs(rx - 118) * 1.1:
                        blend_px(x, y, 56, 189, 248, 200)

def chunk(tag, data):
    return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xffffffff)

raw = b"".join(b"\x00" + bytes(pixels[y*W*4:(y+1)*W*4]) for y in range(H))
png = (
    b"\x89PNG\r\n\x1a\n"
    + chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 6, 0, 0, 0))
    + chunk(b"IDAT", zlib.compress(raw, 9))
    + chunk(b"IEND", b"")
)
with open(sys.argv[1], "wb") as f:
    f.write(png)
PY

echo "[1/5] Compiling resources with aapt2..."
"$BUILD_TOOLS/aapt2" compile --dir "$PROJECT_DIR/res" -o "$RES_COMPILED"
"$BUILD_TOOLS/aapt2" link \
    -o "$BUILD_DIR/unaligned.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$PROJECT_DIR/AndroidManifest.xml" \
    --min-sdk-version 21 \
    --target-sdk-version 34 \
    --java "$GEN_DIR" \
    "$RES_COMPILED"

echo "[2/5] Compiling Java sources..."
"$JDK_BIN/javac" -source 8 -target 8 -Xlint:-options \
    -bootclasspath "$ANDROID_JAR" \
    -classpath "$ANDROID_JAR" \
    -d "$OBJ_DIR" \
    "$GEN_DIR"/com/doomcleaner/app/R.java \
    "$PROJECT_DIR"/src/com/doomcleaner/app/*.java

echo "[3/5] Converting bytecode to DEX..."
find "$OBJ_DIR" -name "*.class" > "$BUILD_DIR/classes.list"
"$BUILD_TOOLS/d8" \
    --release \
    --min-api 21 \
    --lib "$ANDROID_JAR" \
    --output "$DEX_DIR" \
    $(cat "$BUILD_DIR/classes.list")

echo "[4/5] Packaging and aligning APK..."
(cd "$DEX_DIR" && zip -q -u "$BUILD_DIR/unaligned.apk" classes.dex)
"$BUILD_TOOLS/zipalign" -f 4 "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/aligned.apk"

echo "[5/5] Signing APK..."
if [ ! -f "$KEYSTORE" ]; then
    "$JDK_BIN/keytool" -genkeypair -noprompt \
        -keystore "$KEYSTORE" \
        -storepass doomcleaner123 \
        -keypass doomcleaner123 \
        -alias doomcleaner \
        -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=DoomCleaner,O=DoomCleaner,C=ID"
fi

"$BUILD_TOOLS/apksigner" sign \
    --ks "$KEYSTORE" \
    --ks-key-alias doomcleaner \
    --ks-pass pass:doomcleaner123 \
    --key-pass pass:doomcleaner123 \
    --v1-signing-enabled true \
    --v2-signing-enabled true \
    --v3-signing-enabled true \
    --out "$APK_OUT" \
    "$BUILD_DIR/aligned.apk"

"$BUILD_TOOLS/apksigner" verify --verbose "$APK_OUT" | head -n 8
ls -lh "$APK_OUT"
