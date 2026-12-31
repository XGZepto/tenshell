"""Reads files from a BlackBerry 10 autoloader (.exe). It does not run any code from the file.

An autoloader contains signed images. Each image has a table ('mfcq') of partitions ('pfcq').
Partition type 9 is the system (compressed RCFS). Partition type 5 contains the apps (QNX6).
"""
import mmap
import re
import stat
import struct

MAGIC = (0x68191122, 0x97e6eedd)


class Image:
    """An open autoloader. Paths that start with "apps/" are in the app partition. Other paths are in the system partition."""

    def __init__(self, path):
        with open(path, "rb") as f, mmap.mmap(f.fileno(), 0, access=mmap.ACCESS_READ) as m:
            parts = [p for _, ps in images(m) for p in ps]
            system = [p["off"] for p in parts if p["type"] == 9 and m[p["off"]:p["off"] + 4] == b"rimh"]
            apps = [p["off"] for p in parts if p["type"] == 5
                    and struct.unpack("<I", m[p["off"] + 0x2000:p["off"] + 0x2004])[0] in MAGIC]
        if not system or not apps:
            raise ValueError("no BlackBerry 10 system in this file")
        self.system = RCFS(path, system[0])
        self.files = {e["path"].lstrip("/"): e for e in self.system.walk() if stat.S_ISREG(e["mode"])}
        self.user = QNX6(path, apps[0])
        # A package's folder name is the package name and a hash.
        self.apps = {n.rsplit(".gYAB", 1)[0]: ino for n, ino in self.user.listdir(self.user.lookup("/apps"))}
        self.seen = {}

    def _list(self, ino):
        if ino not in self.seen:
            self.seen[ino] = dict(self.user.listdir(ino))
        return self.seen[ino]

    def read(self, path):
        """Returns the file contents, or None if the file is missing."""
        if not path.startswith("apps/"):
            e = self.files.get(path)
            return self.system.read(e) if e else None
        _, app, *rest = path.split("/")
        ino = self.apps.get(app)
        for part in rest:
            ino = self._list(ino).get(part) if ino else None
        return self.user.read(ino) if ino else None


def images(m):
    out = []
    for x in re.finditer(b"mfcq\x00\x00\x00\x00\x01\x00\x00\x00", m):
        o = x.start()
        hdrlen = struct.unpack("<I", m[o + 16:o + 20])[0]
        if m[o + 32:o + 36] != b"mfcq" or hdrlen > 0x10000:
            continue
        nparts = struct.unpack("<I", m[o + 48:o + 52])[0]
        p = o + 60
        data = o + hdrlen
        parts = []
        for _ in range(nparts):
            assert m[p:p + 4] == b"pfcq", hex(p)
            _, plen, ptype, _, nr = struct.unpack("<5I", m[p + 4:p + 24])
            bsz = struct.unpack("<I", m[p + 40:p + 44])[0]
            q = p + 44
            cnt = 0
            for _ in range(nr):
                assert m[q:q + 4] == b"rrcq"
                _, a, b = struct.unpack("<3I", m[q + 4:q + 16])
                cnt += b - a
                q += 16
            size = cnt * bsz
            parts.append(dict(type=ptype, off=data, size=size))
            data += size
            p = q
        out.append((o, parts))
    return out


class RCFS:
    def __init__(s, path, off):
        s.f = open(path, 'rb'); s.off = off
        s.f.seek(off + 0x1020); h = s.f.read(0x40)
        assert h[:7] == b'r-c-f-s'
        (s.ver, _, s.fssize, s.ninodes, s.dir_off, s.dir_size, s.name_off, s.name_size,
         s.data_off, _x, s.chunk) = struct.unpack_from('<11I', h, 8)
        s.f.seek(off + s.name_off); s.names = s.f.read(s.name_size)
    def name(s, noff):
        i = noff - s.name_off; j = s.names.index(b'\0', i)
        return s.names[i:j].decode('utf-8', 'replace')
    def ents(s, doff, dsize):
        s.f.seek(s.off + doff); d = s.f.read(dsize)
        for i in range(0, dsize, 32):
            a, mode, noff, o, sz, mt = struct.unpack_from('<6I', d, i)
            yield dict(mode=mode & 0xffff, flags=mode >> 16, name=s.name(noff), off=o, size=sz, mtime=mt)
    def walk(s, doff=None, dsize=None, path=''):
        if doff is None:
            s.f.seek(s.off + s.dir_off); r = s.f.read(32)
            _, mode, noff, doff, dsize, _ = struct.unpack_from('<6I', r, 0)
        for e in s.ents(doff, dsize):
            p = path + '/' + e['name']; e['path'] = p
            yield e
            if stat.S_ISDIR(e['mode']) and e['size']:
                yield from s.walk(e['off'], e['size'], p)
    def read(s, e):
        size = e['size']
        if size == 0: return b''
        nch = (size + s.chunk - 1) // s.chunk
        s.f.seek(s.off + e['off']); hdr = s.f.read((nch + 1) * 4)
        tbl = struct.unpack('<%dI' % (nch + 1), hdr)
        if tbl[0] != (nch + 1) * 4 or any(tbl[i] > tbl[i + 1] for i in range(nch)):
            s.f.seek(s.off + e['off']); return s.f.read(size)  # stored raw
        out = bytearray()
        s.f.seek(s.off + e['off'] + tbl[0]); blob = s.f.read(tbl[-1] - tbl[0])
        for i in range(nch):
            c = blob[tbl[i] - tbl[0]:tbl[i + 1] - tbl[0]]
            want = min(s.chunk, size - i * s.chunk)
            if len(c) == want:
                out += c  # chunk stored uncompressed
            else:
                out += decompress(c)
        return bytes(out[:size])


class QNX6:
    def __init__(self, path, base):
        self.f = open(path, "rb")
        self.base = base
        sb = self._rd(base + 0x2000, 512)
        # Signed images use a different magic number for the user partition's superblock.
        if struct.unpack("<I", sb[:4])[0] not in MAGIC:
            raise ValueError("not a QNX6 partition")
        self.bs = struct.unpack("<I", sb[48:52])[0]
        self.blkoff = base + 0x3000
        sb2 = self._rd(self.blkoff + struct.unpack("<I", sb[60:64])[0] * self.bs, 512)
        if len(sb2) == 512 and struct.unpack("<I", sb2[:4])[0] == MAGIC[0] and \
                struct.unpack("<Q", sb2[8:16])[0] > struct.unpack("<Q", sb[8:16])[0]:
            sb = sb2
        self.inode_root = self._root(sb[72:152])
        self.long_root = self._root(sb[232:312])

    def _rd(self, off, n):
        self.f.seek(off)
        return self.f.read(n)

    def _root(self, b):
        size = struct.unpack("<Q", b[0:8])[0]
        ptrs = struct.unpack("<16I", b[8:72])
        levels = b[72]
        return size, ptrs, levels

    def block(self, n):
        return self._rd(self.blkoff + n * self.bs, self.bs)

    def _map(self, ptrs, levels, idx):
        per = self.bs // 4
        span = per ** levels
        p = ptrs[idx // span]
        idx %= span
        for _ in range(levels):
            span //= per
            if p == 0xffffffff:
                return None
            arr = struct.unpack("<%dI" % per, self.block(p))
            p = arr[idx // span]
            idx %= span
        return None if p == 0xffffffff else p

    def read_tree(self, root, size):
        _, ptrs, levels = root if len(root) == 3 else (0,) + root
        out = bytearray()
        nb = (size + self.bs - 1) // self.bs
        for i in range(nb):
            p = self._map(ptrs, levels, i)
            out += self.block(p) if p is not None else bytes(self.bs)
        return bytes(out[:size])

    def inode(self, ino):
        idx = ino - 1
        bi, off = divmod(idx * 128, self.bs)
        p = self._map(self.inode_root[1], self.inode_root[2], bi)
        d = self.block(p)[off:off + 128]
        size = struct.unpack("<Q", d[0:8])[0]
        mode = struct.unpack("<H", d[32:34])[0]
        ptrs = struct.unpack("<16I", d[36:100])
        levels = d[100]
        return dict(size=size, mode=mode, ptrs=ptrs, levels=levels)

    def read(self, ino):
        i = self.inode(ino)
        return self.read_tree((i["ptrs"], i["levels"]), i["size"])

    def longname(self, n):
        p = self._map(self.long_root[1], self.long_root[2], n)
        b = self.block(p)
        ln = struct.unpack("<H", b[0:2])[0]
        return b[2:2 + ln].decode("latin1")

    def listdir(self, ino):
        d = self.read(ino)
        out = []
        for o in range(0, len(d), 32):
            e = d[o:o + 32]
            dino, sz = struct.unpack("<IB", e[0:5])
            if dino == 0:
                continue
            if sz > 27:
                lb = struct.unpack("<I", e[8:12])[0]
                name = self.longname(lb)
            else:
                name = e[5:5 + sz].decode("latin1")
            if name in (".", ".."):
                continue
            out.append((name, dino))
        return out

    def lookup(self, path):
        ino = 1
        for part in [p for p in path.split("/") if p]:
            ents = dict(self.listdir(ino))
            ino = ents[part]
        return ino

    def walk(self, ino=1, pre=""):
        for name, c in self.listdir(ino):
            i = self.inode(c)
            fmt = i["mode"] & 0o170000
            yield pre + "/" + name, c, i
            if fmt == 0o040000:
                yield from self.walk(c, pre + "/" + name)


def decompress(src, out_len=None):
    out = bytearray(); ip = 0; n = len(src)
    def ext(ip, base):
        t = 0
        while src[ip] == 0:
            t += 255; ip += 1
        return t + base + src[ip], ip + 1
    state = 0
    t = src[ip]
    if t > 17:
        ip += 1; t -= 17
        out += src[ip:ip + t]; ip += t
        state = 4 if t >= 4 else t
        # continue into the main loop with the current state
    while ip < n:
        t = src[ip]; ip += 1
        if t < 16:
            if state == 0:
                # literal run
                if t == 0:
                    t, ip = ext(ip, 15)
                t += 3
                out += src[ip:ip + t]; ip += t
                state = 4
                continue
            elif state < 4:
                # M1 short match, 2 bytes, after small literal
                d = (t >> 2) + (src[ip] << 2) + 1; ip += 1
                ln = 2; nl = t & 3
            else:
                d = (t >> 2) + (src[ip] << 2) + 2049; ip += 1
                ln = 3; nl = t & 3
        elif t >= 64:
            ln = (t >> 5) + 1
            d = ((t >> 2) & 7) + (src[ip] << 3) + 1; ip += 1
            nl = t & 3
        elif t >= 32:
            ln = t & 31
            if ln == 0:
                ln, ip = ext(ip, 31)
            ln += 2
            v = src[ip] | (src[ip + 1] << 8); ip += 2
            d = (v >> 2) + 1; nl = v & 3
        else:  # 16..31
            ln = t & 7
            if ln == 0:
                ln, ip = ext(ip, 7)
            ln += 2
            v = src[ip] | (src[ip + 1] << 8); ip += 2
            d = ((t & 8) << 11) + (v >> 2)
            nl = v & 3
            if d == 0:
                break  # end of stream
            d += 16384
        # copy match
        start = len(out) - d
        if start < 0: raise ValueError('bad lzo offset')
        if d >= ln:
            out += out[start:start + ln]
        else:
            for k in range(ln): out.append(out[start + k])
        if nl:
            out += src[ip:ip + nl]; ip += nl
        state = nl
    return bytes(out)
