#!/usr/bin/env bash
# Klucz podpisu APK. Wartości trafiają do schowka, a Ty wklejasz je w sekretach GitHuba:
#   tools/setup-signing.sh klucz   -> KEYSTORE_BASE64 (za pierwszym razem tworzy klucz)
#   tools/setup-signing.sh haslo   -> KEYSTORE_PASSWORD
# Zachowaj kopię katalogu z kluczem. Bez niego nowa wersja nie zainstaluje się na starej.
set -euo pipefail
DIR="${KEY_DIR:-$HOME/mariusz-runner-klucz}"
LINK="https://github.com/mariusz-blaszczak/mariusz-runner/settings/secrets/actions/new"
umask 077

instrukcja() {
  echo
  echo "Otwórz w Chrome (konto mariusz-blaszczak): $LINK"
  echo "  Name:   $1"
  echo "  Secret: wklej schowek (Cmd+V)"
}

case "${1:-}" in
  klucz)
    if [ ! -f "$DIR/runner.p12" ]; then
      mkdir -p "$DIR"
      TMP="$(mktemp -d)"
      trap 'rm -rf "$TMP"' EXIT
      openssl rand -hex 24 > "$DIR/haslo.txt"
      openssl req -x509 -newkey rsa:4096 -sha256 -days 10950 -nodes -subj "/CN=Runner" \
        -keyout "$TMP/key.pem" -out "$TMP/cert.pem" 2>/dev/null
      openssl pkcs12 -export -name runner -inkey "$TMP/key.pem" -in "$TMP/cert.pem" \
        -out "$DIR/runner.p12" -passout "file:$DIR/haslo.txt"
      echo "Utworzono klucz. Zrób kopię katalogu: $DIR"
    fi
    base64 < "$DIR/runner.p12" | tr -d '\n' | pbcopy
    instrukcja KEYSTORE_BASE64 ;;
  haslo)
    tr -d '\n' < "$DIR/haslo.txt" | pbcopy
    instrukcja KEYSTORE_PASSWORD ;;
  *)
    echo "Użycie: $0 klucz | haslo" >&2
    exit 1 ;;
esac
