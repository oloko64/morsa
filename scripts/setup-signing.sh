#!/usr/bin/env bash
# Creates the key that signs releases and stores it in the GitHub repository secrets. Run it once.
# Android only installs an update signed with the same key, so keep a backup of the file and its password.
set -euo pipefail

keystore=${1:-$HOME/morsa-release.jks}
if [ -e "$keystore" ]; then
    echo "$keystore already exists. Refusing to replace it." >&2
    exit 1
fi

read -rsp "New keystore password (at least 6 characters): " password && echo
read -rsp "Repeat the password: " repeated && echo
if [ "$password" != "$repeated" ]; then
    echo "The passwords do not match." >&2
    exit 1
fi

MORSA_PASSWORD=$password keytool -genkeypair -keystore "$keystore" -storetype PKCS12 -alias morsa \
    -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=Morsa" \
    -storepass:env MORSA_PASSWORD -keypass:env MORSA_PASSWORD
chmod 600 "$keystore"

cd "$(dirname "$0")/.."
base64 --wrap=0 "$keystore" | gh secret set MORSA_KEYSTORE_BASE64
printf %s "$password" | gh secret set MORSA_KEYSTORE_PASSWORD
echo "Done. Back up $keystore and its password: without them, installed copies cannot be updated."
