#!/usr/bin/env bash
# Run from the repository root, with Android build-tools on PATH.
set -euo pipefail
umask 077
version=${1:?Please provide a version without v}
[[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || exit 2
: "${KEYSTORE_FILE:?Missing keystore}" "${PASSWORD_FILE:?Missing password file}"
[[ -s $KEYSTORE_FILE && -s $PASSWORD_FILE ]] || exit 2
certificate=40fc0192d870b20e4522aad411f8796494976de55a23a61f94a319963fc49a43
mkdir dist
for abi in arm64-v8a armeabi-v7a x86_64 x86 universal; do
    apk="app/build/outputs/apk/release/app-$abi-release-unsigned.apk"
    file="dist/ProxDeck-$version-$abi.apk"
    package=$(aapt dump badging "$apk" | sed -n '1p')
    if [[ $package != "package: name='de.proxdeck' versionCode='"* ]]; then
        echo "Unexpected application ID" >&2
        exit 1
    fi
    [[ $package == *" versionName='$version'"* ]] || { echo "Version mismatch" >&2; exit 1; }
    zipalign -P 16 -c 4 "$apk"
    apksigner sign --ks "$KEYSTORE_FILE" --ks-pass "file:$PASSWORD_FILE" \
        --v4-signing-enabled false --out "$file" "$apk"
    digest=$(apksigner verify --print-certs "$file" | sed -n 's/^Signer #[0-9]* certificate SHA-256 digest: //p')
    [[ $digest == "$certificate" ]] || { echo "Unexpected signing certificate" >&2; exit 1; }
    zipalign -P 16 -c 4 "$file"
    echo "Verified $abi"
done
git archive --prefix="ProxDeck-$version/" --format=zip -o "dist/ProxDeck-$version-Quellcode.zip" HEAD
cd dist
python3 - "$version" <<'PY'
import io
import sys
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED
prefix = 'ProxDeck-' + sys.argv[1]
apk = Path(prefix + '-arm64-v8a.apk')
archive = Path(prefix + '-ARM64.zip')
with ZipFile(archive, 'w', ZIP_DEFLATED, compresslevel=9) as z:
    z.write(apk)
data = archive.read_bytes()
size = 1_900_000
parts = []
for number, start in enumerate(range(0, len(data), size), 1):
    part = Path(f'{archive}.{number:03}')
    part.write_bytes(data[start:start+size])
    parts.append(part)
with ZipFile(io.BytesIO(b''.join(p.read_bytes() for p in parts))) as z:
    if z.read(apk.name) != apk.read_bytes():
        raise ValueError("Invalid split archive")
PY
sha256sum ProxDeck-*.apk ProxDeck-*.zip* > "ProxDeck-$version-SHA256.txt"
sha256sum -c "ProxDeck-$version-SHA256.txt"
