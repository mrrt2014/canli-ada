#!/bin/bash
# Gereken araçlar (Ubuntu): apt install aapt dalvik-exchange zipalign apksigner android-sdk-platform-23
set -e
cd "$(dirname "$0")"
AJ=/usr/lib/android-sdk/platforms/android-23/android.jar
rm -rf build && mkdir -p build/gen build/classes
aapt package -f -m -J build/gen -M AndroidManifest.xml -S res -I $AJ -F build/res.apk
javac -encoding UTF-8 --release 8 -nowarn -Xlint:-options -d build/classes -classpath $AJ -sourcepath src:build/gen $(find src build/gen -name '*.java')
dalvik-exchange --dex --min-sdk-version=26 --output=build/classes.dex build/classes
cp build/res.apk build/unsigned.apk
(cd build && zip -q -j unsigned.apk classes.dex)
zipalign -f 4 build/unsigned.apk build/aligned.apk
# kalıcı imza anahtarı varsa onunla imzala (anahtar ve şifre depoda değil, ../imza klasöründe)
IMZA=../imza
if [ -f $IMZA/canli-ada-release.keystore ] && [ -f $IMZA/sifre.txt ]; then
  . $IMZA/sifre.txt; export KS_PASS KS_ALIAS
  apksigner sign --ks $IMZA/canli-ada-release.keystore --ks-pass env:KS_PASS --key-pass env:KS_PASS --ks-key-alias "$KS_ALIAS" --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --out build/DynamicIsland.apk build/aligned.apk
  apksigner verify --verbose build/DynamicIsland.apk | head -5
  exit 0
fi
[ -f debug.keystore ] || keytool -genkeypair -keystore debug.keystore -storepass android -keypass android -alias sabah -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Canli Ada" 2>/dev/null
apksigner sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android --ks-key-alias sabah --out build/DynamicIsland.apk build/aligned.apk
apksigner verify --verbose build/DynamicIsland.apk | head -5
