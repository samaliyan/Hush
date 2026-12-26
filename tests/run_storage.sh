#!/usr/bin/env bash
# Real SQLite via JDBC, in-memory SMS provider. No Android device or signing credentials required.
set -euo pipefail
cd "$(dirname "$0")/.."
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
jar() {
  local url="$1" sha="$2" file="$OUT/${1##*/}"
  if [[ -n "${HUSH_TEST_JARS:-}" ]]; then
    cp "$HUSH_TEST_JARS/${url##*/}" "$file"
  else
    curl -fsSL --retry 2 "https://repo.maven.apache.org/maven2/$url" -o "$file"
  fi
  echo "$sha  $file" | sha256sum -c -
}
jar org/xerial/sqlite-jdbc/3.50.3.0/sqlite-jdbc-3.50.3.0.jar a3f53a2aa15ae9425a9e793bbe9c8e5288febeb4b65ef5c1a4e80d4c2045cf08
jar org/slf4j/slf4j-api/2.0.17/slf4j-api-2.0.17.jar 7b751d952061954d5abfed7181c1f645d336091b679891591d63329c622eb832
S=app/src/main/java/io/github/samaliyan/hush
javac --release 17 -encoding UTF-8 -d "$OUT" "$S"/{Cleaner,Rules,MessageIdentity,Vault,Prefs,Restorer,SmsStore,Transfer}.java $(find tests/storage -name '*.java')
sep=:
case "$OSTYPE" in msys*|cygwin*) sep=';' ;; esac
(cd "$OUT" && java --enable-native-access=ALL-UNNAMED -cp ".${sep}*" io.github.samaliyan.hush.StorageTest && java --enable-native-access=ALL-UNNAMED -cp ".${sep}*" io.github.samaliyan.hush.Release22Test && java --enable-native-access=ALL-UNNAMED -cp ".${sep}*" io.github.samaliyan.hush.Release23Test)
