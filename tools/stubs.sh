#!/bin/sh
# stubs.sh DEX2JAR_DIR: the phone's own framework, hidden members included, as stubs/framework.jar to compile against.
# Needs dex2jar 2.4 (https://github.com/pxb1988/dex2jar), unpacked, and the phone plugged in.
set -eu
here=$(cd "$(dirname "$0")/.." && pwd); A=${ADB:-$HOME/lineageos-q25/platform-tools/adb}; [ -x "$A" ] || A=$(command -v adb)
t=$(mktemp -d "${XDG_CACHE_HOME:-$HOME/.cache}/stubs.XXXXXX"); trap 'rm -r "$t"' EXIT
$A pull /system/framework/framework.jar "$t/dex.jar" >/dev/null
JAVA_OPTS=-Xmx6g sh "$1/d2j-dex2jar.sh" --force --no-code -o "$t/raw.jar" "$t/dex.jar"
mkdir -p "$here/stubs"
# Kotlin does not see interfaces' own methods in classes older than Java 8's.
python3 -I - "$t/raw.jar" "$here/stubs/framework.jar" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as z, zipfile.ZipFile(sys.argv[2], "w", zipfile.ZIP_DEFLATED) as w:
    for i in z.infolist():
        d = z.read(i)
        if i.filename.endswith(".class") and int.from_bytes(d[6:8], "big") < 52:
            d = d[:6] + (52).to_bytes(2, "big") + d[8:]
        w.writestr(i.filename, d)
PY
ls -l "$here/stubs/framework.jar"
