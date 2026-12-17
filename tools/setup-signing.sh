#!/usr/bin/env bash
# Jednorazowo: tworzy klucz podpisu APK i zapisuje go w sekretach GitHuba.
# Zachowaj kopię katalogu z kluczem. Bez niego nowa wersja nie zainstaluje się na starej.
set -euo pipefail
cd "$(dirname "$0")/.."
DIR="${1:-$HOME/mariusz-runner-klucz}"
umask 077
if [ ! -f "$DIR/runner.p12" ]; then
  mkdir -p "$DIR"
  TMP="$(mktemp -d)"
  trap 'rm -rf "$TMP"' EXIT
  openssl rand -hex 24 > "$DIR/haslo.txt"
  openssl req -x509 -newkey rsa:4096 -sha256 -days 10950 -nodes -subj "/CN=Runner" \
    -keyout "$TMP/key.pem" -out "$TMP/cert.pem"
  openssl pkcs12 -export -name runner -inkey "$TMP/key.pem" -in "$TMP/cert.pem" \
    -out "$DIR/runner.p12" -passout "file:$DIR/haslo.txt"
fi
base64 < "$DIR/runner.p12" | tr -d '\n' | gh secret set KEYSTORE_BASE64
tr -d '\n' < "$DIR/haslo.txt" | gh secret set KEYSTORE_PASSWORD
echo "Gotowe. Zrób kopię katalogu: $DIR"
