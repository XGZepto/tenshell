#!/bin/sh
# stubs.sh DEX2JAR_DIR: creates stubs/framework.jar from the Android framework on the phone.
# The build needs this file for hidden Android APIs.
# Requires a connected phone and dex2jar 2.4 (https://github.com/pxb1988/dex2jar).
# Set ADB to use a specific adb program.
set -eu
here=$(cd "$(dirname "$0")/.." && pwd); A=${ADB:-adb}
t=$(mktemp -d "${XDG_CACHE_HOME:-$HOME/.cache}/stubs.XXXXXX"); trap 'rm -r "$t"' EXIT
$A pull /system/framework/framework.jar "$t/dex.jar" >/dev/null
JAVA_OPTS=-Xmx6g sh "$1/d2j-dex2jar.sh" --force --no-code -o "$t/raw.jar" "$t/dex.jar"
mkdir -p "$here/stubs"
# Raise the class version to Java 8, so that Kotlin can use default interface methods.
python3 -I - "$t/raw.jar" "$here/stubs/framework.jar" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as z, zipfile.ZipFile(sys.argv[2], "w", zipfile.ZIP_DEFLATED) as w:
    for i in z.infolist():
        d = z.read(i)
        if i.filename.endswith(".class") and int.from_bytes(d[6:8], "big") < 52:
            d = d[:6] + (52).to_bytes(2, "big") + d[8:]
        w.writestr(i.filename, d)
PY
echo "Created stubs/framework.jar."
