#!/usr/bin/env bash
# Creates the release signing key outside the repo, once. Safe to re-run: it never replaces an existing key.
#   ~/.config/bar-icons/release.jks           the keystore
#   ~/.config/bar-icons/keystore.properties   its random password and alias (read by app/build.gradle.kts)
# Back both up somewhere private: losing them means future updates can't install over the current app
# (uninstall, then reinstall).
set -euo pipefail

dir="${BAR_ICONS_KEY_DIR:-$HOME/.config/bar-icons}"
jks="$dir/release.jks"
props="$dir/keystore.properties"

keytool_bin="keytool"
if ! command -v keytool >/dev/null 2>&1; then
  for candidate in "$HOME/.local/jdk-17/bin/keytool" "${JAVA_HOME:-}/bin/keytool"; do
    [ -x "$candidate" ] && keytool_bin="$candidate" && break
  done
fi

mkdir -p "$dir"
chmod 700 "$dir"

if [ -f "$jks" ] && [ -f "$props" ]; then
  echo "Keystore already exists: $jks"
  exit 0
fi
if [ -f "$jks" ] || [ -f "$props" ]; then
  echo "Only one of $jks and $props exists. Refusing to guess; restore the missing one from backup." >&2
  exit 1
fi

umask 077
password="$(head -c 32 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 32)"
alias_name="bar-icons"

# The password goes through the environment of keytool alone (`:env`), not its command line, so it never shows
# in `ps` or /proc/<pid>/cmdline.
BAR_ICONS_KS_PASS="$password" "$keytool_bin" -genkeypair -noprompt \
  -keystore "$jks" -storetype PKCS12 \
  -storepass:env BAR_ICONS_KS_PASS -keypass:env BAR_ICONS_KS_PASS \
  -alias "$alias_name" -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "CN=Bar Icons"

cat > "$props" <<PROPS
storeFile=$jks
storePassword=$password
keyAlias=$alias_name
keyPassword=$password
PROPS
chmod 600 "$jks" "$props"
echo "Created $jks and $props (mode 600). Back them up privately."
