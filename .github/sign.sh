#!/usr/bin/env bash
# Firma definitiva degli APK: sign.sh <chiave.p12> <file.apk>...
# signing/lineage.bin (pubblico) dimostra ad Android che la chiave nuova subentra a quella delle
# prime build: chi le aveva installate aggiorna senza disinstallare.
set -euo pipefail
KEY=$1; shift
T=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)/apksigner
for f in "$@"; do
  "$T" sign --ks "$KEY" --ks-type PKCS12 --ks-pass pass:albyrss --lineage "${LINEAGE:-signing/lineage.bin}" \
    --min-sdk-version 28 --rotation-min-sdk-version 28 --v1-signing-enabled false --v2-signing-enabled false --v3-signing-enabled true "$f"
  "$T" verify --min-sdk-version 28 --print-certs "$f" | head -4
done
