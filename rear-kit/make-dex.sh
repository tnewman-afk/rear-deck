#!/bin/sh
# Builds dist/rearfit.dex from the kit's source. Run from the project root; needs ANDROID_HOME.
set -e
./gradlew :rear-kit:assembleRelease -q
AAR=$(ls rear-kit/build/outputs/aar/*release.aar "${TMPDIR:-/tmp}"/reardeck-build/rear-kit/outputs/aar/*release.aar "$TEMP"/reardeck-build/rear-kit/outputs/aar/*release.aar 2>/dev/null | head -1)
WORK=$(mktemp -d); unzip -qo "$AAR" classes.jar -d "$WORK"
TOOLS=$(ls -d "$ANDROID_HOME"/build-tools/* | tail -1); D8="$TOOLS/d8"; [ -f "$D8.bat" ] && D8="$D8.bat"
"$D8" --release --min-api 30 --lib "$ANDROID_HOME/platforms/android-36/android.jar" --output "$WORK" "$WORK/classes.jar"
mkdir -p rear-kit/dist && cp "$WORK/classes.dex" rear-kit/dist/rearfit.dex && ls -l rear-kit/dist/rearfit.dex
