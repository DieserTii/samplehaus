#!/bin/zsh
# SampleHaus: Kotlin-Framework bauen, Xcode-Build, IPA verpacken.
# Aufruf:  ./rebuild-ipa.sh   (aus der Repo-Wurzel ~/Documents/samplehaus)
set -e
cd "$(dirname "$0")"

echo "== 1/5 Kotlin-Framework =="
# falls Java-Fehler: export JAVA_HOME=$(/usr/libexec/java_home -v 21)
./gradlew :ios:linkReleaseFrameworkIosArm64 --no-configuration-cache

echo "== 2/5 Framework nach ios/build/kit kopieren =="
cp -R ios/build/bin/iosArm64/releaseFramework/TubeHausKit.framework/TubeHausKit ios/build/kit/TubeHausKit.framework/TubeHausKit

echo "== 3/5 Pruefen: Framework muss HEUTE datiert sein =="
ls -l ios/build/kit/TubeHausKit.framework/TubeHausKit
TODAY=$(date +%Y-%m-%d)
STAMP=$(ls -l ios/build/kit/TubeHausKit.framework/TubeHausKit | awk '{print $6" "$7}')
echo "Datum des Frameworks: $STAMP (heute: $TODAY)"

echo "== 4/5 Xcode-Build =="
xcodebuild -project ios/app/SampleHaus.xcodeproj -scheme SampleHaus -sdk iphoneos \
  -configuration Release -derivedDataPath build/xcode \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" build

echo "== 5/5 IPA verpacken =="
rm -rf out/Payload && mkdir -p out/Payload
cp -R build/xcode/Build/Products/Release-iphoneos/SampleHaus.app out/Payload/
cd out && rm -f SampleHaus.ipa && zip -qr SampleHaus.ipa Payload
cd ..

echo ""
echo "Fertig: $(pwd)/out/SampleHaus.ipa"
