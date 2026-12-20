#!/bin/sh
set -eu
cd "$(dirname "$0")"

sdk=.sdk/mochypck
revision=d5f80e93a5fb65c5f901b893fe2272ed1a6a3790
if [ ! -d "$sdk/.git" ]; then
    git clone --revision="$revision" https://github.com/realidkroo/mochypck.git "$sdk"
fi
[ "$(git -C "$sdk" rev-parse HEAD)" = "$revision" ] || {
    echo "Expected mochypck $revision in $sdk" >&2
    exit 1
}

./gradlew :mochypck:compiler:installDist testDebugUnitTest assembleRelease
compiler="$sdk/compiler/build/install/mochypck/bin/mochypck"
"$compiler" compile --spec pack.json --apk build/outputs/apk/release/nullbeat-release.apk --out NullBeat.mochypck
"$compiler" verify NullBeat.mochypck
