"""Extension data as the PC gives it out (x-…, SYNC.md 5.4): python tools/ext_check/leveldb.py out.zip '{"hide": false}': a LevelDB log in a zip."""
import json, struct, sys, zipfile
def crc32c(b):
    c = 0xffffffff
    for x in b:
        c ^= x
        for _ in range(8): c = c >> 1 ^ (0x82f63b78 & -(c & 1))
    return c ^ 0xffffffff
def v(n):
    out = b''
    while n > 127: out += bytes([n & 127 | 128]); n >>= 7
    return out + bytes([n])
items = json.loads(sys.argv[2])
batch = struct.pack('<QI', 1, len(items)) + b''.join(b'\1' + v(len(k.encode())) + k.encode() + v(len(x)) + x for k, x in ((k, json.dumps(x).encode()) for k, x in items.items()))
assert len(batch) < 32000
body = b'\1' + batch
c = crc32c(body); c = ((c >> 15 | c << 17) + 0xa282ead8) & 0xffffffff
with zipfile.ZipFile(sys.argv[1], 'w') as z: z.writestr('Local Extension Settings/000003.log', struct.pack('<IH', c, len(batch)) + body)
