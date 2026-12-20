#!/bin/bash
set -eu
cd "$(dirname "$0")"
sdk=${ANDROID_HOME:?Use Android SDK platform 35 and build tools 35.0.0}
bt=${BT:-$sdk/build-tools/35.0.0}
platform=${PLATFORM:-$sdk/platforms/android-35/android.jar}
out=$(mktemp -d)
mkdir -p "$out"/{classes,dex} lib
for path in eu/agno3/jcifs/jcifs-ng/2.1.10/jcifs-ng-2.1.10 org/slf4j/slf4j-api/1.7.36/slf4j-api-1.7.36 org/slf4j/slf4j-nop/1.7.36/slf4j-nop-1.7.36 org/bouncycastle/bcprov-jdk18on/1.78.1/bcprov-jdk18on-1.78.1; do
 file=lib/${path##*/}.jar
 test -s "$file" || curl -fsSL "https://repo.maven.apache.org/maven2/$path.jar" -o "$file"
done
sha256sum -c dependencies.sha256
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -bootclasspath "$platform:$bt/core-lambda-stubs.jar" -classpath "$(echo lib/*.jar|tr ' ' :)" -d "$out/classes" *.java
(cd "$out/classes"; zip -qr ../app.jar .)
java -Xmx1500m -cp "$bt/lib/d8.jar" com.android.tools.r8.R8 --release --min-api 26 --lib "$platform" --pg-conf rules --output "$out/dex" "$out/app.jar" lib/*.jar
"$bt/aapt" package -f -M AndroidManifest.xml -S res -I "$platform" -F "$out/base.apk"
(cd "$out/dex"; zip -q ../base.apk *.dex)
"$bt/zipalign" -f 4 "$out/base.apk" "$out/aligned.apk"
"$bt/apksigner" sign --ks "$KEYSTORE" --ks-pass env:STOREPASS --out PhotoPier.apk "$out/aligned.apk"
"$bt/apksigner" verify --verbose PhotoPier.apk
