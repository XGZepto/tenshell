#!/usr/bin/env python3
"""letters.py [off]: turns on exact letter widths in all apps.

Android rounds letter widths to whole pixels. This makes the letter spacing uneven at 240 dpi. This script patches
the graphics library (libhwui.so) on the phone. It sets the LINEAR_TEXT and SUBPIXEL_TEXT flags for all text.

Requires adb root and remount. Restart the phone afterwards. Run it again after a LineageOS update.
"off" restores the original library.
"""
import os, struct, subprocess, sys, tempfile
ADB = os.environ.get("ADB", "adb")
LIB = "/system/lib64/libhwui.so"; KEPT = LIB + ".android"
JUMP = 0x14000001   # b .+4
FLAGS = 0x321A0421  # orr w1, w1, #0xc0
NEXT = [None, 0x4E040C20]  # adrp x8, ...; dup v0.4s, w1

def adb(*a): return subprocess.run([ADB, *a], check=True, capture_output=True, text=True).stdout.strip()

def place(d):
    """Finds the file offset of nSetFlags in the JNI method table."""
    phoff, = struct.unpack_from("<Q", d, 32); n, = struct.unpack_from("<H", d, 56); segs = []
    for i in range(n):
        t, _, o, v, _, f = struct.unpack_from("<IIQQQQ", d, phoff + 56 * i)
        if t == 1: segs.append((v, o, f))
    def off(v): return next(v - a + o for a, o, f in segs if a <= v < a + f)
    def va(x): return next(x - o + a for a, o, f in segs if o <= x < o + f)
    name = d.index(b"\0nSetFlags\0") + 1; entry = d.index(struct.pack("<Q", va(name)))
    sig, fn = struct.unpack_from("<QQ", d, entry + 8)
    if d[off(sig):off(sig) + 6] != b"(JI)V\0": sys.exit("Unexpected function signature. Nothing was changed.")
    return off(fn)

def main():
    adb("root"); adb("wait-for-device"); adb("remount")
    if sys.argv[1:] == ["off"]:
        adb("shell", f"[ -f {KEPT} ] && mv {KEPT} {LIB} && sync"); print("The original library is restored. Restart the phone."); return
    with tempfile.TemporaryDirectory() as t:
        at = os.path.join(t, "l"); adb("pull", LIB, at); d = bytearray(open(at, "rb").read()); p = place(d)
        a, _, c = struct.unpack_from("<III", d, p)
        if a == FLAGS: print("The library is already patched."); return
        if a != JUMP or c != NEXT[1]: sys.exit(f"Unknown library version ({a:08x} {c:08x}). Nothing was changed.")
        struct.pack_into("<I", d, p, FLAGS); open(at, "wb").write(d); adb("push", at, LIB + ".new")
        adb("shell", f"cp -p {LIB} {KEPT} && chmod 644 {LIB}.new && chown root:root {LIB}.new && chcon u:object_r:system_lib_file:s0 {LIB}.new {KEPT} && mv {LIB}.new {LIB} && sync")
    print("The library is patched. Restart the phone.")
main()
