#!/bin/bash
# Build manual do Alarme 1.5 (correção da regressão da v1.4: interruptor esticando o card do próximo alarme na aba Hoje): núcleo Rust + casca Kotlin framework-only.
# Sem Gradle. Pipeline: cargo test -> cargo (aarch64) -> aapt2 -> kotlinc
# -> d8 -> zipalign -> apksigner.
set -euo pipefail

export JAVA_HOME="$HOME/workspace/android/jdk17"
export ANDROID_HOME="$HOME/workspace/android/sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export RUSTUP_HOME="$HOME/workspace/android/toolchains/rustup"
export CARGO_HOME="$HOME/workspace/android/toolchains/cargo"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/build-tools/34.0.0:$ANDROID_HOME/platform-tools:$CARGO_HOME/bin:$PATH"

PROJ="$HOME/workspace/android/alarme"
AAPT2="$ANDROID_HOME/build-tools/34.0.0/aapt2"
D8="$ANDROID_HOME/build-tools/34.0.0/d8"
ZIPALIGN="$ANDROID_HOME/build-tools/34.0.0/zipalign"
APKSIGNER="$ANDROID_HOME/build-tools/34.0.0/apksigner"
KOTLINC="$HOME/workspace/android/kotlinc/bin/kotlinc"
ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
KOTLIN_STDLIB="$HOME/workspace/android/kotlinc/lib/kotlin-stdlib.jar"
KEYSTORE="$PROJ/alarme-debug.keystore"
BUILD_DIR="$PROJ/build/manual"
OUT_APK="$PROJ/alarme-v1.5.apk"
SO_SRC="$PROJ/rust/alarme_core/target/aarch64-linux-android/release/libalarme_core.so"

cd "$PROJ"

# Keystore própria do app (criada uma vez; atualizações instalam por cima).
if [ ! -f "$KEYSTORE" ]; then
  echo "== criando keystore =="
  "$JAVA_HOME/bin/keytool" -genkeypair -v -keystore "$KEYSTORE" \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass android -keypass android -dname "CN=Nadson, O=Alarme, C=BR"
fi

rm -rf "$BUILD_DIR/gen" "$BUILD_DIR/classes" "$BUILD_DIR/dex" "$BUILD_DIR/lib"
mkdir -p "$BUILD_DIR/gen" "$BUILD_DIR/classes" "$BUILD_DIR/dex" "$BUILD_DIR/lib/arm64-v8a"

echo "== cargo test (host) =="
(cd rust/alarme_core && cargo test --quiet)

echo "== cargo build aarch64-linux-android (release) =="
(cd rust/alarme_core && cargo build --release --target aarch64-linux-android)
cp "$SO_SRC" "$BUILD_DIR/lib/arm64-v8a/libalarme_core.so"
ls -lh "$BUILD_DIR/lib/arm64-v8a/libalarme_core.so"

echo "== aapt2 compile =="
"$AAPT2" compile --dir app/src/main/res -o "$BUILD_DIR/compiled.zip"

echo "== aapt2 link =="
"$AAPT2" link -o "$BUILD_DIR/linked.apk" -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code 6 --version-name 1.5 \
  --auto-add-overlay \
  -R "$BUILD_DIR/compiled.zip" --java "$BUILD_DIR/gen"

echo "== kotlinc (casca) =="
mapfile -t KT_FILES < <(find app/src/main/java -name "*.kt" | sort)
mapfile -t R_JAVA < <(find "$BUILD_DIR/gen" -name "R.java" | sort)
"$KOTLINC" -cp "$ANDROID_JAR" -d "$BUILD_DIR/classes" "${KT_FILES[@]}" "${R_JAVA[@]}"

echo "== jar + d8 =="
(cd "$BUILD_DIR/classes" && jar --create --file "$BUILD_DIR/classes.jar" .)
"$D8" --lib "$ANDROID_JAR" --min-api 26 --output "$BUILD_DIR/dex" \
  "$KOTLIN_STDLIB" "$BUILD_DIR/classes.jar"

echo "== empacotando dex + .so =="
cp "$BUILD_DIR/linked.apk" "$BUILD_DIR/base.apk"
python3 - "$BUILD_DIR/base.apk" "$BUILD_DIR/dex" "$BUILD_DIR/lib" <<'PYEOF'
import glob
import os
import sys
import zipfile

apk, dexdir, libdir = sys.argv[1], sys.argv[2], sys.argv[3]
with zipfile.ZipFile(apk, "a", zipfile.ZIP_DEFLATED) as z:
    for dex in sorted(glob.glob(os.path.join(dexdir, "classes*.dex"))):
        z.write(dex, os.path.basename(dex))
        print("  adicionado:", os.path.basename(dex))
    so = os.path.join(libdir, "arm64-v8a", "libalarme_core.so")
    z.write(so, "lib/arm64-v8a/libalarme_core.so")
    print("  adicionado: lib/arm64-v8a/libalarme_core.so")
PYEOF

echo "== zipalign =="
"$ZIPALIGN" -f 4 "$BUILD_DIR/base.apk" "$BUILD_DIR/aligned.apk"

echo "== apksigner =="
"$APKSIGNER" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --min-sdk-version 26 --out "$OUT_APK" "$BUILD_DIR/aligned.apk"

echo "== verificando =="
"$APKSIGNER" verify --verbose "$OUT_APK"
"$AAPT2" dump badging "$OUT_APK" > "$BUILD_DIR/badging.txt"
head -8 "$BUILD_DIR/badging.txt"
ls -lh "$OUT_APK"
md5sum "$OUT_APK"
