#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# Ember3 — local no-Gradle debug APK build
#
# Produces a signed, installable debug APK on a machine that only has a JDK
# and the Android platform android.jar (no Gradle, no kotlinc, no Android
# Studio). It is the "offline" path documented in README §3.C; the canonical
# build remains `gradle :app:assembleDebug` / GitHub Actions.
#
# Pipeline:
#   1. fetch Kotlin 1.9.24 compiler jars (if missing) -> $KOTLIN_DIR
#   2. kotlinc (K2JVMCompiler) compiles core + app -> build/local-build/classes
#   3. aapt2 compile res + link manifest/assets -> base.apk
#   4. d8 (classes + kotlin-stdlib) -> classes*.dex
#   5. package_apk.py repacks base.apk + dex with zipalign-style alignment
#      (resources.arsc and classes*.dex stored + 4-byte aligned; this matters
#       for targetSdk >= 30 / Android 11+)
#   6. apksigner signs -> build/Ember3-debug.apk
#   7. verify signature + badging + alignment
#
# On this aarch64 phone the SDK's aapt2/zipalign are x86_64 binaries and
# cannot run. We therefore use the aarch64 Termux aapt2 already present at
# /root/workspace/txl (with its shared libraries) when the SDK binary cannot
# execute; on x86_64 hosts the SDK aapt2 is used. zipalign is replaced by
# tools/package_apk.py in both cases.
#
# Override paths with env vars if your machine differs (see config below).
# ---------------------------------------------------------------------------
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

# ------------------------------- configuration -----------------------------
ANDROID_JAR="${ANDROID_JAR:-/root/workspace/sdk/p30/android-11/android.jar}"
SDK_TOOLS="${SDK_TOOLS:-/root/workspace/sdk/bt30/android-11}"
D8_JAR="${D8_JAR:-$SDK_TOOLS/lib/d8.jar}"
APKSIGNER_JAR="${APKSIGNER_JAR:-$SDK_TOOLS/lib/apksigner.jar}"
AAPT2_ARM64="${AAPT2_ARM64:-/root/workspace/txl/pkg/bin/aapt2}"
AAPT2_ARM64_LIBS="${AAPT2_ARM64_LIBS:-/root/workspace/txl/libs:/root/workspace/txl/pkg/lib}"
KOTLIN_DIR="${KOTLIN_DIR:-/root/kotlin}"
KEYSTORE="${KEYSTORE:-/root/workspace/rb5/build/cyber.keystore}"
KS_ALIAS="${KS_ALIAS:-cyber}"
KS_PASS="${KS_PASS:-android}"
KEY_PASS="${KEY_PASS:-android}"
APP_ID="${APP_ID:-com.cyrene.ember3}"
VERSION_CODE="${VERSION_CODE:-1}"
VERSION_NAME="${VERSION_NAME:-0.1.0}"
MIN_SDK="${MIN_SDK:-26}"
TARGET_SDK="${TARGET_SDK:-30}"
OUT_APK="${OUT_APK:-$PROJECT_DIR/build/Ember3-debug.apk}"
JAVA_BIN="${JAVA_BIN:-java}"
PYTHON_BIN="${PYTHON_BIN:-python3}"

BUILD_DIR="$PROJECT_DIR/build/local-build"
APP_MANIFEST="$PROJECT_DIR/app/src/main/AndroidManifest.xml"
APP_SRC="$PROJECT_DIR/app/src/main/kotlin"
CORE_SRC="$PROJECT_DIR/core/src/main/kotlin"
APP_RES="$PROJECT_DIR/app/src/main/res"
APP_ASSETS="$PROJECT_DIR/app/src/main/assets"

KOTLIN_COMPILER_CP="$KOTLIN_DIR/kotlin-compiler-1.9.24.jar:$KOTLIN_DIR/kotlin-stdlib-1.9.24.jar:$KOTLIN_DIR/kotlin-script-runtime-1.9.24.jar:$KOTLIN_DIR/kotlin-reflect-1.9.24.jar:$KOTLIN_DIR/trove4j-1.0.20200330.jar:$KOTLIN_DIR/annotations-13.0.jar"
KOTLIN_STDLIB_JAR="$KOTLIN_DIR/kotlin-stdlib-1.9.24.jar"

# --------------------------------- helpers ---------------------------------
step() { printf '\n==> %s\n' "$*"; }
die() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }

# ----------------------------- preflight checks ----------------------------
step "Preflight"
command -v "$JAVA_BIN" >/dev/null 2>&1 || die "java not found (set JAVA_BIN)"
command -v "$PYTHON_BIN" >/dev/null 2>&1 || die "python3 not found (set PYTHON_BIN)"
[[ -f "$ANDROID_JAR" ]] || die "android.jar not found: $ANDROID_JAR"
[[ -f "$D8_JAR" ]] || die "d8.jar not found: $D8_JAR"
[[ -f "$APKSIGNER_JAR" ]] || die "apksigner.jar not found: $APKSIGNER_JAR"
[[ -f "$KEYSTORE" ]] || die "keystore not found: $KEYSTORE"
[[ -f "$APP_MANIFEST" ]] || die "app manifest not ready: $APP_MANIFEST"
[[ -d "$APP_SRC" ]] || die "app Kotlin sources not ready: $APP_SRC"

mapfile -t APP_KTS < <(find "$APP_SRC" -type f -name '*.kt' 2>/dev/null | sort)
mapfile -t CORE_KTS < <(find "$CORE_SRC" -type f -name '*.kt' 2>/dev/null | sort)
(( ${#APP_KTS[@]} > 0 )) || die "no Kotlin files under $APP_SRC (app UI not ready)"
(( ${#CORE_KTS[@]} > 0 )) || die "no Kotlin files under $CORE_SRC"

echo "java:        $("$JAVA_BIN" -version 2>&1 | head -n 1)"
echo "project:     $PROJECT_DIR"
echo "sources:     ${#CORE_KTS[@]} core + ${#APP_KTS[@]} app .kt files"
echo "app output:  $OUT_APK"

# ---- locate a runnable aapt2 ----------------------------------------------
AAPT2_BIN="${AAPT2:-}"
AAPT2_LIB_PATH=""
if [[ -z "$AAPT2_BIN" ]]; then
    if [[ -x "$SDK_TOOLS/aapt2" ]] && "$SDK_TOOLS/aapt2" version >/dev/null 2>&1; then
        AAPT2_BIN="$SDK_TOOLS/aapt2"
    elif [[ -x "$AAPT2_ARM64" ]]; then
        AAPT2_BIN="$AAPT2_ARM64"
    elif command -v aapt2 >/dev/null 2>&1 && aapt2 version >/dev/null 2>&1; then
        AAPT2_BIN="$(command -v aapt2)"
    else
        die "no runnable aapt2 found (SDK aapt2 is x86_64; expected aarch64 fallback at $AAPT2_ARM64)"
    fi
fi
if [[ "$AAPT2_BIN" == "$AAPT2_ARM64" ]]; then
    # Termux aapt2 needs its shared-library set; assemble symlinks in build dir.
    AAPT2_LIB_PATH="$BUILD_DIR/aapt2-libs"
fi

run_aapt2() {
    if [[ -n "$AAPT2_LIB_PATH" ]]; then
        LD_LIBRARY_PATH="$AAPT2_LIB_PATH${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}" "$AAPT2_BIN" "$@"
    else
        "$AAPT2_BIN" "$@"
    fi
}

# ------------------------------ fresh workdir ------------------------------
rm -rf "$BUILD_DIR"
mkdir -p "$BUILD_DIR/classes" "$BUILD_DIR/dex"
if [[ -n "$AAPT2_LIB_PATH" ]]; then
    mkdir -p "$AAPT2_LIB_PATH"
    IFS=':' read -r -a _lib_dirs <<< "$AAPT2_ARM64_LIBS"
    for _d in "${_lib_dirs[@]}"; do
        [[ -d "$_d" ]] || die "aapt2 library dir not found: $_d"
        for _f in "$_d"/*; do
            [[ -e "$_f" ]] || continue
            ln -sf "$_f" "$AAPT2_LIB_PATH/$(basename "$_f")"
        done
    done
fi
echo "aapt2:       $AAPT2_BIN ($(run_aapt2 version 2>&1 | head -n 1))"

# --------------------------- 1. Kotlin compiler jars ------------------------
step "Kotlin compiler jars ($KOTLIN_DIR)"
"$PYTHON_BIN" "$SCRIPT_DIR/fetch-kotlin.py" --dest "$KOTLIN_DIR"
for _j in "$KOTLIN_DIR/kotlin-compiler-1.9.24.jar" "$KOTLIN_STDLIB_JAR" \
          "$KOTLIN_DIR/kotlin-script-runtime-1.9.24.jar" "$KOTLIN_DIR/kotlin-reflect-1.9.24.jar" \
          "$KOTLIN_DIR/trove4j-1.0.20200330.jar" "$KOTLIN_DIR/annotations-13.0.jar"; do
    [[ -f "$_j" ]] || die "missing Kotlin jar: $_j"
done

# ----------------------------- 2. temp manifest -----------------------------
step "Prepare manifest (inject package=$APP_ID; drop uses-sdk/tools attrs in temp copy)"
"$PYTHON_BIN" - "$APP_MANIFEST" "$BUILD_DIR/AndroidManifest.xml" "$APP_ID" <<'PY'
import re
import sys

src, dst, app_id = sys.argv[1], sys.argv[2], sys.argv[3]
with open(src, encoding="utf-8-sig") as fh:
    m = fh.read()

# AGP injects minSdk/targetSdk from build.gradle.kts; aapt2 link flags do the same.
m = re.sub(r"<uses-sdk\b[^>]*/>", "", m)
m = re.sub(r"<uses-sdk\b[^>]*>.*?</uses-sdk>", "", m, flags=re.S)

# `tools:` attributes are stripped by AGP's manifest merger before aapt2 sees the
# manifest; drop them here so a direct aapt2 link does not reject them.
m = re.sub(r"\s+tools:[A-Za-z0-9_]+=\"[^\"]*\"", "", m)
m = re.sub(r"\s+xmlns:tools=\"[^\"]*\"", "", m)

# aapt2 link needs an explicit package (AGP 8 gets it from `namespace`).
if re.search(r"<manifest\b[^>]*\bpackage\s*=", m):
    m = re.sub(r"(<manifest\b[^>]*?)\bpackage\s*=\s*\"[^\"]*\"",
               lambda mo: mo.group(1) + f'package="{app_id}"', m, count=1)
else:
    m, n = re.subn(r"<manifest\b", f'<manifest package="{app_id}"', m, count=1)
    if n != 1:
        raise SystemExit("could not find <manifest> element in AndroidManifest.xml")

if f'package="{app_id}"' not in m:
    raise SystemExit("package injection failed")
with open(dst, "w", encoding="utf-8") as fh:
    fh.write(m)
PY
echo "package injected into temp manifest: $(grep -o 'package="[^"]*"' "$BUILD_DIR/AndroidManifest.xml" | head -n 1)"

# ------------------------------ 3. aapt2 res -------------------------------
step "aapt2 compile resources"
RES_ARGS=()
if [[ -d "$APP_RES" ]] && [[ -n "$(find "$APP_RES" -type f -print -quit)" ]]; then
    run_aapt2 compile --dir "$APP_RES" -o "$BUILD_DIR/res.zip"
    RES_ARGS=(-R "$BUILD_DIR/res.zip")
    echo "compiled resource files: $(find "$APP_RES" -type f | wc -l | tr -d ' ')"
else
    echo "no res/ directory (or empty); linking without -R"
fi

ASSET_ARGS=()
if [[ -d "$APP_ASSETS" ]] && [[ -n "$(find "$APP_ASSETS" -type f -print -quit)" ]]; then
    ASSET_ARGS=(-A "$APP_ASSETS")
    echo "bundling assets: $(find "$APP_ASSETS" -type f | wc -l | tr -d ' ') files"
fi

step "aapt2 link -> base.apk"
run_aapt2 link \
    -o "$BUILD_DIR/base.apk" \
    --manifest "$BUILD_DIR/AndroidManifest.xml" \
    -I "$ANDROID_JAR" \
    "${RES_ARGS[@]}" \
    "${ASSET_ARGS[@]}" \
    --min-sdk-version "$MIN_SDK" \
    --target-sdk-version "$TARGET_SDK" \
    --version-code "$VERSION_CODE" \
    --version-name "$VERSION_NAME" \
    --auto-add-overlay
[[ -s "$BUILD_DIR/base.apk" ]] || die "aapt2 link produced no APK"

# --------------------------- 4. compile Kotlin -----------------------------
step "Kotlin compile (core + app) -> build/local-build/classes"
"$JAVA_BIN" -Xmx2g -XX:MaxMetaspaceSize=512m -cp "$KOTLIN_COMPILER_CP" \
    org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib \
    -classpath "$ANDROID_JAR:$KOTLIN_STDLIB_JAR" \
    -jvm-target 1.8 \
    -d "$BUILD_DIR/classes" \
    "${CORE_KTS[@]}" "${APP_KTS[@]}"
echo "compiled classes: $(find "$BUILD_DIR/classes" -name '*.class' | wc -l | tr -d ' ')"

# ------------------------------ 5. dex -------------------------------------
step "d8 dex (app+core classes + kotlin-stdlib)"
if command -v jar >/dev/null 2>&1; then
    jar cf "$BUILD_DIR/classes.jar" -C "$BUILD_DIR/classes" .
else
    "$PYTHON_BIN" - "$BUILD_DIR/classes" "$BUILD_DIR/classes.jar" <<'PY'
import os, sys, zipfile
root, out = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as zf:
    for dp, _, files in os.walk(root):
        for f in files:
            p = os.path.join(dp, f)
            zf.write(p, os.path.relpath(p, root))
PY
fi
"$JAVA_BIN" -Xmx2g -cp "$D8_JAR" com.android.tools.r8.D8 \
    --min-api "$MIN_SDK" \
    --lib "$ANDROID_JAR" \
    --output "$BUILD_DIR/dex" \
    "$BUILD_DIR/classes.jar" \
    "$KOTLIN_STDLIB_JAR"
ls -l "$BUILD_DIR"/dex/*.dex

# --------------------------- 6. repack + align -----------------------------
step "Repack + align -> unsigned.apk (resources.arsc / dex stored & 4-byte aligned)"
"$PYTHON_BIN" "$SCRIPT_DIR/package_apk.py" \
    --base "$BUILD_DIR/base.apk" \
    --dex-dir "$BUILD_DIR/dex" \
    --out "$BUILD_DIR/unsigned.apk"

# ------------------------------- 7. sign -----------------------------------
step "apksigner sign -> $OUT_APK"
mkdir -p "$(dirname "$OUT_APK")"
"$JAVA_BIN" -jar "$APKSIGNER_JAR" sign \
    --ks "$KEYSTORE" \
    --ks-key-alias "$KS_ALIAS" \
    --ks-pass "pass:$KS_PASS" \
    --key-pass "pass:$KEY_PASS" \
    --min-sdk-version "$MIN_SDK" \
    --v1-signing-enabled true \
    --v2-signing-enabled true \
    --v3-signing-enabled true \
    --out "$OUT_APK" \
    "$BUILD_DIR/unsigned.apk"

# ------------------------------ 8. verify ----------------------------------
step "Verify signature"
"$JAVA_BIN" -jar "$APKSIGNER_JAR" verify --verbose --print-certs "$OUT_APK"

step "Verify package / alignment of final APK"
run_aapt2 dump badging "$OUT_APK" > "$BUILD_DIR/badging.txt"
grep -E "^(package:|minSdkVersion:|targetSdkVersion:|application-label:|launchable-activity:)" "$BUILD_DIR/badging.txt" | head -n 8
"$PYTHON_BIN" - "$OUT_APK" <<'PY'
import struct, sys, zipfile
path = sys.argv[1]
LH = struct.Struct("<IHHHHHIIIHH")
bad = []
with zipfile.ZipFile(path) as zf:
    err = zf.testzip()
    if err:
        bad.append(f"CRC failure: {err}")
    for info in zf.infolist():
        off = info.header_offset + LH.size + len(info.filename.encode("utf-8")) + len(info.extra)
        if info.filename == "resources.arsc":
            if info.compress_type != 0:
                bad.append("resources.arsc is compressed (must be stored)")
            if off % 4 != 0:
                bad.append(f"resources.arsc not 4-byte aligned (offset {off})")
            print(f"resources.arsc: stored={info.compress_type == 0} aligned4={off % 4 == 0} offset={off}")
        elif info.filename.endswith(".dex"):
            if info.compress_type != 0:
                bad.append(f"{info.filename} is compressed (must be stored)")
            if off % 4 != 0:
                bad.append(f"{info.filename} not 4-byte aligned (offset {off})")
            print(f"{info.filename}: stored={info.compress_type == 0} aligned4={off % 4 == 0} offset={off} size={info.file_size}")
if bad:
    for b in bad:
        print("BAD:", b)
    sys.exit(1)
print("zip + alignment checks: OK")
PY

# ------------------------------- summary -----------------------------------
APK_SIZE="$(stat -c '%s' "$OUT_APK" 2>/dev/null || wc -c < "$OUT_APK")"
APK_SHA="$(sha256sum "$OUT_APK" | awk '{print $1}')"
printf '\n== BUILD OK ==\n'
echo "APK:      $OUT_APK"
echo "size:     $APK_SIZE bytes ($(awk -v b="$APK_SIZE" 'BEGIN { printf "%.2f MiB", b/1048576 }'))"
echo "sha256:   $APK_SHA"
