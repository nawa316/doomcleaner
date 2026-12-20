#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
SDK_DIR="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/home/nawa316/Android/Sdk}}"
PLATFORM_VERSION="${PLATFORM_VERSION:-34}"
ANDROID_JAR="$SDK_DIR/platforms/android-${PLATFORM_VERSION}/android.jar"

# Resolve build-tools (prefer BUILD_TOOLS_VERSION or 35.0.0, fallback to latest installed)
if [ -n "${BUILD_TOOLS_VERSION:-}" ] && [ -d "$SDK_DIR/build-tools/$BUILD_TOOLS_VERSION" ]; then
    BUILD_TOOLS="$SDK_DIR/build-tools/$BUILD_TOOLS_VERSION"
elif [ -d "$SDK_DIR/build-tools/35.0.0" ]; then
    BUILD_TOOLS="$SDK_DIR/build-tools/35.0.0"
else
    LATEST_BT="$(ls -1 "$SDK_DIR/build-tools" 2>/dev/null | sort -V | tail -n 1 || true)"
    if [ -z "$LATEST_BT" ]; then
        echo "Error: No Android build-tools found in $SDK_DIR/build-tools" >&2
        exit 1
    fi
    BUILD_TOOLS="$SDK_DIR/build-tools/$LATEST_BT"
fi

# Resolve JDK tools (javac, keytool)
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
    JAVAC="$JAVA_HOME/bin/javac"
    KEYTOOL="$JAVA_HOME/bin/keytool"
elif [ -x "/home/nawa316/Android/jdk21/bin/javac" ]; then
    JAVAC="/home/nawa316/Android/jdk21/bin/javac"
    KEYTOOL="/home/nawa316/Android/jdk21/bin/keytool"
else
    JAVAC="$(command -v javac)"
    KEYTOOL="$(command -v keytool)"
fi

if [ ! -f "$ANDROID_JAR" ]; then
    echo "Error: Android platform jar not found at $ANDROID_JAR" >&2
    exit 1
fi

BUILD_DIR="$PROJECT_DIR/build"
GEN_DIR="$BUILD_DIR/gen"
OBJ_DIR="$BUILD_DIR/obj"
DEX_DIR="$BUILD_DIR/dex"
RES_COMPILED="$BUILD_DIR/res.zip"

# Prefer release keystore if configured or present locally, else fallback to local debug keystore
if [ -n "${KEYSTORE_PATH:-}" ]; then
    KEYSTORE="$KEYSTORE_PATH"
elif [ -f "$PROJECT_DIR/dumbcleaner-release.jks" ]; then
    KEYSTORE="$PROJECT_DIR/dumbcleaner-release.jks"
else
    KEYSTORE="$PROJECT_DIR/dumbcleaner-debug.jks"
fi

KEY_ALIAS="${KEY_ALIAS:-dumbcleaner}"
KEYSTORE_PASSWORD="${KEYSTORE_PASSWORD:-dumbcleaner123}"
KEY_PASSWORD="${KEY_PASSWORD:-$KEYSTORE_PASSWORD}"
APK_OUT="${APK_OUT:-$PROJECT_DIR/DumbCleaner.apk}"

if [ "${REQUIRE_RELEASE_KEYSTORE:-0}" = "1" ] && [ ! -f "$KEYSTORE" ]; then
    echo "Error: REQUIRE_RELEASE_KEYSTORE=1 but keystore not found at $KEYSTORE" >&2
    exit 1
fi

rm -rf "$BUILD_DIR"
mkdir -p "$GEN_DIR" "$OBJ_DIR" "$DEX_DIR" "$PROJECT_DIR/res/drawable"

# Generate crisp 192x192 DumbCleaner launcher icon (dark rounded square + stacked swipe cards + green/red accents)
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
        if in_round_rect(x, y, 8, 8, 184, 184, 42):
            t = y / float(H)
            r = int(15 + t * 12)
            g = int(20 + t * 14)
            b = int(32 + t * 18)
            blend_px(x, y, r, g, b, 255)

            d_left = math.hypot(x - 36, y - 42)
            if d_left < 56:
                a = int((1.0 - d_left / 56.0) * 95)
                blend_px(x, y, 239, 68, 68, a)

            d_right = math.hypot(x - 156, y - 42)
            if d_right < 56:
                a = int((1.0 - d_right / 56.0) * 95)
                blend_px(x, y, 16, 185, 129, a)

            lx, ly = rot_pt(x, y, 96, 102, 12)
            if in_round_rect(lx, ly, 46, 54, 124, 148, 14):
                blend_px(x, y, 239, 68, 68, 210)
                if in_round_rect(lx, ly, 50, 58, 120, 144, 11):
                    blend_px(x, y, 42, 18, 26, 255)

            rx, ry = rot_pt(x, y, 96, 100, -8)
            if in_round_rect(rx, ry, 62, 46, 144, 146, 15):
                blend_px(x, y, 16, 185, 129, 255)
                if in_round_rect(rx, ry, 66, 50, 140, 142, 12):
                    blend_px(x, y, 22, 32, 48, 255)
                    if math.hypot(rx - 122, ry - 70) <= 9:
                        blend_px(x, y, 56, 189, 248, 255)
                    if ry > 106 and (ry - 106) >= abs(rx - 92) * 0.9:
                        blend_px(x, y, 16, 185, 129, 220)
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

echo "[1/5] Compiling resources with aapt2 ($BUILD_TOOLS)..."
"$BUILD_TOOLS/aapt2" compile --dir "$PROJECT_DIR/res" -o "$RES_COMPILED"

AAPT_LINK_ARGS=(
    -o "$BUILD_DIR/unaligned.apk"
    -I "$ANDROID_JAR"
    --manifest "$PROJECT_DIR/AndroidManifest.xml"
    --min-sdk-version 21
    --target-sdk-version 34
    --java "$GEN_DIR"
)
if [ -n "${VERSION_CODE:-}" ]; then
    AAPT_LINK_ARGS+=(--version-code "$VERSION_CODE")
fi
if [ -n "${VERSION_NAME:-}" ]; then
    AAPT_LINK_ARGS+=(--version-name "$VERSION_NAME")
fi

"$BUILD_TOOLS/aapt2" link "${AAPT_LINK_ARGS[@]}" "$RES_COMPILED"

echo "[2/5] Compiling Java sources (release)..."
"$JAVAC" -g:none -source 8 -target 8 -Xlint:-options \
    -bootclasspath "$ANDROID_JAR" \
    -classpath "$ANDROID_JAR" \
    -d "$OBJ_DIR" \
    "$GEN_DIR"/com/dumbcleaner/app/R.java \
    "$PROJECT_DIR"/src/com/dumbcleaner/app/*.java

echo "[3/5] Converting bytecode to DEX (release)..."
find "$OBJ_DIR" -name "*.class" > "$BUILD_DIR/classes.list"
"$BUILD_TOOLS/d8" \
    --release \
    --min-api 21 \
    --lib "$ANDROID_JAR" \
    --output "$DEX_DIR" \
    $(cat "$BUILD_DIR/classes.list")

echo "[4/5] Packaging and aligning APK..."
(cd "$DEX_DIR" && zip -q -u "$BUILD_DIR/unaligned.apk" classes.dex)
"$BUILD_TOOLS/zipalign" -p -f 4 "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/aligned.apk"

echo "[5/5] Signing APK (v1 + v2 + v3)..."
if [ ! -f "$KEYSTORE" ]; then
    "$KEYTOOL" -genkeypair -noprompt \
        -keystore "$KEYSTORE" \
        -storepass "$KEYSTORE_PASSWORD" \
        -keypass "$KEY_PASSWORD" \
        -alias "$KEY_ALIAS" \
        -keyalg RSA -keysize 4096 -validity 10000 \
        -dname "CN=DumbCleaner,O=DumbCleaner,C=ID"
fi

export KEYSTORE_PASSWORD KEY_PASSWORD
"$BUILD_TOOLS/apksigner" sign \
    --ks "$KEYSTORE" \
    --ks-key-alias "$KEY_ALIAS" \
    --ks-pass "env:KEYSTORE_PASSWORD" \
    --key-pass "env:KEY_PASSWORD" \
    --v1-signing-enabled true \
    --v2-signing-enabled true \
    --v3-signing-enabled true \
    --out "$APK_OUT" \
    "$BUILD_DIR/aligned.apk"

"$BUILD_TOOLS/apksigner" verify --verbose --print-certs "$APK_OUT"
ls -lh "$APK_OUT"
