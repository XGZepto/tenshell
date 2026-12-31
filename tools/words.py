"""Packs the keyboard's word lists so that the phone can read them where they lie.

    words.py EN.lex FR.lex DE.lex ES.lex ZH.pinyin OUTDIR

The .lex and .pinyin files come from Marathon's build-lexicon.py and build-pinyin.py (AOSP's word lists,
Apache 2.0; jieba and mozillazg's pinyin data, MIT). See typing/Words.kt and typing/Pinyin.kt for the readers.
"""
import re, struct, sys, unicodedata
from array import array
from pathlib import Path

FOLD = {}
for to, them in dict(a="àáâãäåāăą", c="çćčĉ", d="ďđð", e="èéêëēėęě", g="ğģ", i="ìíîïīįı", k="ķ", l="łľļĺ", n="ñńňņ",
                     o="òóôõöøōő", r="řŕ", s="śšşș", t="ťţțþ", u="ùúûüūůűų", y="ýÿ", z="źżž").items():
    for c in them: FOLD[c] = to
FOLD |= {"ß": "ss", "œ": "oe", "æ": "ae"}


def fold(word):
    return "".join(FOLD.get(c, c) for c in word.lower() if c not in "'’-.")


def ints(xs): return array("i", xs).tobytes()


def text(rows):
    """Where each begins, and all of them end to end."""
    at, out = [0], bytearray()
    for r in rows:
        out += r.encode("utf-8"); at.append(len(out))
    return ints(at), bytes(out)


def pack(parts, name):
    head = 4 + 4 * len(parts); body = bytearray(); at = []
    for p in parts:
        while (head + len(body)) % 4: body.append(0)
        at.append(head + len(body)); body += p
    Path(name).write_bytes(struct.pack("<i", len(parts)) + ints(at) + bytes(body))
    print(name, head + len(body))


def lex(src, out):
    rows, follow, after = [], [], False
    for line in open(src, encoding="utf-8"):
        line = line.rstrip("\n")
        if line == "%next": after = True; continue
        a, _, b = line.partition("\t")
        if after: follow.append((a, b.split(" ")))
        elif b:
            f = fold(a)
            if f: rows.append((f.encode("utf-8"), -int(b.rstrip("!") or 0), a, b.endswith("!")))
    rows.sort(key=lambda r: (r[0], r[1]))
    ids = {r[2]: n for n, r in enumerate(rows)}
    folded = [r[0].decode("utf-8") for r in rows]
    fa, fb = text(folded); wa, wb = text([r[2] for r in rows])
    size = bytes(min(255, len(f)) for f in folded); freq = bytes(-r[1] for r in rows); bad = bytes(int(r[3]) for r in rows)
    # The words by first letter and length, and where each such run begins.
    order = sorted(range(len(rows)), key=lambda n: (folded[n][0], size[n], n)); runs = []
    for at, n in enumerate(order):
        k = (ord(folded[n][0]), size[n])
        if not runs or (runs[-1][0], runs[-1][1]) != k: runs.append([*k, at, 0])
        runs[-1][3] += 1
    # What follows each: only of the words that are at all common, the four likeliest.
    nexts = [[] for _ in rows]
    for a, b in follow:
        n = ids.get(a)
        if n is not None and freq[n] >= 40: nexts[n] = [ids[w] for w in b if w in ids][:4]
    na, nb = [0], []
    for x in nexts: nb += x; na.append(len(nb))
    pack([fa, fb, wa, wb, size, freq, bad, ints(order), ints(sum(runs, [])), ints(na), ints(nb)], out)


def pinyin(src, out):
    words = {}
    for line in open(src, encoding="utf-8"):
        k, w, f = line.rstrip("\n").split("\t"); words.setdefault(k, []).append((-int(f), w))
    keys = sorted(words, key=lambda k: k.encode("utf-8")); flat, first = [], [0]
    for k in keys: flat += sorted(words[k]); first.append(len(flat))
    ka, kb = text(keys); wa, wb = text([w for _, w in flat])
    pack([ka, kb, ints(first), wa, wb, ints([-f for f, _ in flat])], out)


if __name__ == "__main__":
    en, fr, de, es, zh, out = sys.argv[1:]
    for src, name in ((en, "en"), (fr, "fr"), (de, "de"), (es, "es")): lex(src, f"{out}/{name}.words")
    pinyin(zh, f"{out}/zh.words")
